package com.pdns.switcher.pdf

import android.app.ActivityManager
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import kotlin.coroutines.coroutineContext
import kotlin.math.max

data class PdfOptions(
    val pageSize: PageSize = PageSize.A4,
    val margin: PageMargin = PageMargin.Small,
    val quality: PdfQuality = PdfQuality.Medium,
)

data class PdfResult(val uri: Uri, val name: String, val bytes: Long, val pages: Int, val longEdgePx: Int, val loweredForMemory: Boolean)

object PdfMaker {
    val FOLDER = "${Environment.DIRECTORY_DOCUMENTS}/FTTools"
    private const val BYTES_PER_PIXEL = 4L
    private const val MAX_BUDGET_BYTES = 600L * 1024 * 1024

    suspend fun build(
        ctx: Context,
        images: List<Uri>,
        options: PdfOptions,
        fileName: String,
        onProgress: (done: Int, total: Int) -> Unit,
    ): PdfResult = withContext(Dispatchers.IO) {
        require(images.isNotEmpty()) { "Add at least one image" }
        val longEdge = PdfLayout.longEdgeFor(options.quality, images.size, pixelBudget(ctx))
        val workDir = File(ctx.cacheDir, "pdf").apply { mkdirs() }
        val tmp = File(workDir, "build-${System.nanoTime()}.pdf")
        val doc = PdfDocument()
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        try {
            images.forEachIndexed { index, uri ->
                coroutineContext.ensureActive()
                val bitmap = pageBitmap(ctx, uri, longEdge, options.quality.jpegQuality)
                val layout = PdfLayout.layout(bitmap.width, bitmap.height, options.pageSize, options.margin)
                val page = doc.startPage(PdfDocument.PageInfo.Builder(layout.pageWidth, layout.pageHeight, index + 1).create())
                page.canvas.drawColor(Color.WHITE)
                page.canvas.drawBitmap(bitmap, null, RectF(layout.left, layout.top, layout.left + layout.width, layout.top + layout.height), paint)
                doc.finishPage(page)
                withContext(Dispatchers.Main) { onProgress(index + 1, images.size) }
            }
            coroutineContext.ensureActive()
            tmp.outputStream().use { doc.writeTo(it) }
            doc.close()
            val name = "${cleanName(fileName)}.pdf"
            val saved = saveToDocuments(ctx, tmp, name)
            PdfResult(saved, name, tmp.length(), images.size, longEdge, longEdge < options.quality.longEdgePx)
        } finally {
            runCatching { doc.close() }
            tmp.delete()
        }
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
        ctx.startActivity(Intent.createChooser(intent, "Share PDF").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun cleanName(name: String): String =
        name.trim().removeSuffix(".pdf").replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifEmpty { "FTTools" }.take(100)

    private fun pageBitmap(ctx: Context, uri: Uri, longEdge: Int, jpegQuality: Int): Bitmap {
        val decoded = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = max(info.size.width, info.size.height)
            if (longest > longEdge) {
                val scale = longEdge.toDouble() / longest
                decoder.setTargetSize(max(1, (info.size.width * scale).toInt()), max(1, (info.size.height * scale).toInt()))
            }
        }
        val flat = if (decoded.hasAlpha()) {
            Bitmap.createBitmap(decoded.width, decoded.height, Bitmap.Config.ARGB_8888).also {
                Canvas(it).apply {
                    drawColor(Color.WHITE)
                    drawBitmap(decoded, 0f, 0f, null)
                }
                decoded.recycle()
            }
        } else {
            decoded
        }
        val jpeg = ByteArrayOutputStream().also { flat.compress(Bitmap.CompressFormat.JPEG, jpegQuality, it) }.toByteArray()
        flat.recycle()
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(jpeg))) { decoder, _, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }

    private fun pixelBudget(ctx: Context): Long {
        val info = ActivityManager.MemoryInfo()
        (ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(info)
        val bytes = minOf(MAX_BUDGET_BYTES, info.totalMem / 6)
        return bytes / BYTES_PER_PIXEL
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
