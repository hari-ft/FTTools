package com.pdns.switcher.pdf

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.coroutines.coroutineContext

data class PdfOptions(
    val pageSize: PageSize = PageSize.A4,
    val margin: PageMargin = PageMargin.Small,
    val quality: PdfQuality = PdfQuality.Medium,
    val resolution: ImageResolution = ImageResolution.Px1600,
    val grayscale: Boolean = false,
)

data class PdfDraft(val file: File, val name: String, val bytes: Long, val pages: Int)

data class PdfResult(val uri: Uri, val name: String, val bytes: Long, val pages: Int)

class EncodedPage(val jpeg: ByteArray, val width: Int, val height: Int)

object PdfMaker {
    val FOLDER = "${Environment.DIRECTORY_DOCUMENTS}/FTTools"
    private const val DRAFT_DIR = "shared/pdf"

    suspend fun buildDraft(
        ctx: Context,
        images: List<Uri>,
        options: PdfOptions,
        fileName: String,
        onProgress: (done: Int, total: Int) -> Unit,
    ): PdfDraft = withContext(Dispatchers.IO) {
        require(images.isNotEmpty()) { "Add at least one image" }
        clearDrafts(ctx)
        val dir = File(ctx.cacheDir, "$DRAFT_DIR/${System.nanoTime()}").apply { mkdirs() }
        val name = "${cleanName(fileName)}.pdf"
        val file = File(dir, name)
        var ok = false
        try {
            JpegPdfWriter(file.outputStream().buffered()).use { writer ->
                images.forEachIndexed { index, uri ->
                    coroutineContext.ensureActive()
                    val page = encodePage(ctx, uri, options)
                    val layout = PdfLayout.layout(page.width, page.height, options.pageSize, options.margin)
                    writer.addPage(page.jpeg, page.width, page.height, layout)
                    withContext(Dispatchers.Main) { onProgress(index + 1, images.size) }
                }
                coroutineContext.ensureActive()
                writer.finish()
            }
            ok = true
            PdfDraft(file, name, file.length(), images.size)
        } finally {
            if (!ok) dir.deleteRecursively()
        }
    }

    suspend fun save(ctx: Context, draft: PdfDraft, displayName: String = draft.name): PdfResult = withContext(Dispatchers.IO) {
        val uri = saveToDocuments(ctx, draft.file, displayName)
        PdfResult(uri, displayName, draft.bytes, draft.pages)
    }

    suspend fun encodedSize(ctx: Context, uri: Uri, options: PdfOptions): Long = withContext(Dispatchers.IO) {
        encodePage(ctx, uri, options).jpeg.size.toLong()
    }

    fun clearDrafts(ctx: Context) {
        File(ctx.cacheDir, DRAFT_DIR).deleteRecursively()
    }

    fun deleteDraft(draft: PdfDraft) {
        draft.file.parentFile?.deleteRecursively()
    }

    fun open(ctx: Context, uri: Uri) {
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/pdf")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            ctx.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(ctx, "No app can open PDFs", Toast.LENGTH_SHORT).show()
        }
    }

    fun share(ctx: Context, uri: Uri) {
        val intent = Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uri)
            .setType("application/pdf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.clipData = ClipData.newRawUri("PDF", uri)
        ctx.startActivity(Intent.createChooser(intent, "Share PDF").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun shareDraft(ctx: Context, draft: PdfDraft) {
        val uri = runCatching { FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", draft.file) }.getOrNull()
        if (uri == null) {
            Toast.makeText(ctx, "Couldn't share the PDF", Toast.LENGTH_SHORT).show()
            return
        }
        share(ctx, uri)
    }

    fun cleanName(name: String): String =
        name.trim().removeSuffix(".pdf").replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifEmpty { "FTTools" }.take(100)

    fun encodePage(ctx: Context, uri: Uri, options: PdfOptions): EncodedPage {
        val decoded = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val target = PdfLayout.targetPixels(info.size.width, info.size.height, options.pageSize, options.margin, options.resolution)
            if (target.width != info.size.width || target.height != info.size.height) {
                decoder.setTargetSize(target.width, target.height)
            }
        }
        val flat = if (decoded.hasAlpha() || options.grayscale) {
            val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
                if (options.grayscale) colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
            }
            Bitmap.createBitmap(decoded.width, decoded.height, Bitmap.Config.ARGB_8888).also {
                Canvas(it).apply {
                    drawColor(Color.WHITE)
                    drawBitmap(decoded, 0f, 0f, paint)
                }
                decoded.recycle()
            }
        } else {
            decoded
        }
        try {
            val out = ByteArrayOutputStream(flat.width * flat.height / 4 + 1024)
            check(flat.compress(Bitmap.CompressFormat.JPEG, options.quality.jpegQuality, out)) { "Couldn't compress an image" }
            return EncodedPage(out.toByteArray(), flat.width, flat.height)
        } finally {
            flat.recycle()
        }
    }

    private fun saveToDocuments(ctx: Context, file: File, displayName: String): Uri {
        val resolver = ctx.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
            put(MediaStore.MediaColumns.RELATIVE_PATH, FOLDER)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: throw IllegalStateException("Couldn't save to Documents")
        try {
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                ?: throw IllegalStateException("Couldn't save to Documents")
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return uri
    }
}
