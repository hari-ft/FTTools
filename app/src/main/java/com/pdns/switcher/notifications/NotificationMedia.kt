package com.pdns.switcher.notifications

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

object NotificationMedia {
    const val FOLDER = "notification_media"
    private const val MAX_BYTES = 25L * 1024 * 1024
    private const val MAX_SAVED_SIDE = 2048
    private const val ORPHAN_AGE_MS = 10 * 60 * 1000L

    fun dir(context: Context): File = File(context.applicationContext.filesDir, FOLDER)

    fun file(context: Context, name: String): File = File(dir(context), File(name).name)

    private fun newFile(context: Context, extension: String): File? {
        val folder = dir(context)
        if (!folder.isDirectory && !folder.mkdirs()) return null
        return File(folder, "${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.$extension")
    }

    fun copyImage(context: Context, ref: MediaRef): String? {
        if (!MediaNames.isImage(ref.mime)) return null
        val target = newFile(context, MediaNames.extension(ref.mime)) ?: return null
        return try {
            val uri = Uri.parse(ref.uri)
            val input = context.contentResolver.openInputStream(uri) ?: return null
            var total = 0L
            input.use { source ->
                target.outputStream().use { sink ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = source.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_BYTES) throw IllegalStateException("too large")
                        sink.write(buffer, 0, read)
                    }
                }
            }
            if (total == 0L) {
                target.delete()
                null
            } else {
                target.name
            }
        } catch (_: Throwable) {
            target.delete()
            null
        }
    }

    fun saveBitmap(context: Context, bitmap: Bitmap): String? {
        val target = newFile(context, "jpg") ?: return null
        return try {
            val longest = max(bitmap.width, bitmap.height)
            val scaled = if (longest > MAX_SAVED_SIDE) {
                val ratio = MAX_SAVED_SIDE.toFloat() / longest
                Bitmap.createScaledBitmap(bitmap, (bitmap.width * ratio).roundToInt().coerceAtLeast(1), (bitmap.height * ratio).roundToInt().coerceAtLeast(1), true)
            } else {
                bitmap
            }
            val ok = target.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            if (scaled !== bitmap) scaled.recycle()
            if (ok) target.name else {
                target.delete()
                null
            }
        } catch (_: Throwable) {
            target.delete()
            null
        }
    }

    fun delete(context: Context, names: Collection<String>) {
        names.forEach { runCatching { file(context, it).delete() } }
    }

    fun deleteAll(context: Context) {
        runCatching { dir(context).listFiles()?.forEach { it.delete() } }
    }

    fun deleteOrphans(context: Context, referenced: Collection<String>, now: Long) {
        val keep = referenced.toHashSet()
        runCatching {
            dir(context).listFiles()?.forEach { file ->
                if (file.name !in keep && now - file.lastModified() > ORPHAN_AGE_MS) file.delete()
            }
        }
    }

    fun decode(context: Context, name: String, maxSide: Int): Bitmap? = runCatching {
        val path = file(context, name).takeIf { it.isFile }?.absolutePath ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    }.getOrNull()

    fun share(context: Context, name: String, mime: String?): Boolean = runCatching {
        val file = file(context, name).takeIf { it.isFile } ?: return false
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType(mime?.takeIf(MediaNames::isImage) ?: "image/*")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val chooser = Intent.createChooser(send, "Share image").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
        true
    }.getOrDefault(false)
}
