package com.pdns.switcher.storage

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.MediaScannerConnection
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.util.LruCache
import android.util.Size
import android.webkit.MimeTypeMap
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest

data class ScannedFile(
    val path: String,
    val name: String,
    val relativePath: String,
    val size: Long,
    val modified: Long,
    val category: FileCategory,
) {
    val folder: String get() = CleanupLogic.folderOf(relativePath).ifEmpty { CleanupLogic.MAIN_FOLDER }
    val isVisual: Boolean get() = category == FileCategory.Images || category == FileCategory.Videos
}

data class ScanSummary(
    val totalBytes: Long = 0,
    val totalFiles: Int = 0,
    val folders: Int = 0,
    val bytesByCategory: Map<FileCategory, Long> = emptyMap(),
    val filesByCategory: Map<FileCategory, Int> = emptyMap(),
    val bytesByFolder: Map<String, Long> = emptyMap(),
) {
    fun without(files: Collection<ScannedFile>): ScanSummary {
        if (files.isEmpty()) return this
        val cat = bytesByCategory.toMutableMap()
        val catCount = filesByCategory.toMutableMap()
        val folder = bytesByFolder.toMutableMap()
        files.forEach { f ->
            cat[f.category] = ((cat[f.category] ?: 0L) - f.size).coerceAtLeast(0)
            catCount[f.category] = ((catCount[f.category] ?: 0) - 1).coerceAtLeast(0)
            val top = CleanupLogic.topLevelFolder(f.relativePath)
            folder[top] = ((folder[top] ?: 0L) - f.size).coerceAtLeast(0)
        }
        return copy(
            totalBytes = (totalBytes - files.sumOf { it.size }).coerceAtLeast(0),
            totalFiles = (totalFiles - files.size).coerceAtLeast(0),
            bytesByCategory = cat,
            filesByCategory = catCount,
            bytesByFolder = folder,
        )
    }
}

data class ScanProgress(val folders: Int = 0, val files: Int = 0, val currentFolder: String = "")

data class ScanOutput(val large: List<ScannedFile>, val photos: List<ScannedFile>, val summary: ScanSummary)

data class MediaEntry(val uri: Uri, val isMedia: Boolean)

object StorageScanner {
    val root: File get() = Environment.getExternalStorageDirectory()

    private val thumbnails = object : LruCache<String, Bitmap>(24 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = (value.allocationByteCount / 1024).coerceAtLeast(1)
    }

    fun hasAccess(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else ctx.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    val legacyPermissions = arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)

    fun openAccessSettings(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 30) return false
        val specific = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}"))
        val general = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
        for (intent in listOf(specific, general)) {
            try {
                ctx.startActivity(intent)
                return true
            } catch (e: ActivityNotFoundException) {
                continue
            }
        }
        return false
    }

    fun scan(
        onProgress: (ScanProgress) -> Unit,
        ensureActive: () -> Unit,
        keepLargerThan: Long = SizeThreshold.entries.minOf { it.bytes },
    ): ScanOutput {
        val base = root.toPath()
        val large = ArrayList<ScannedFile>()
        val photos = ArrayList<ScannedFile>()
        val bytesByCategory = HashMap<FileCategory, Long>()
        val filesByCategory = HashMap<FileCategory, Int>()
        val bytesByFolder = HashMap<String, Long>()
        var totalBytes = 0L
        var totalFiles = 0
        var folders = 0
        var lastReport = 0L
        val stack = ArrayDeque<Path>()
        stack.addLast(base)

        while (stack.isNotEmpty()) {
            ensureActive()
            val dir = stack.removeLast()
            folders++
            val dirRelative = base.relativize(dir).toString()
            val now = System.nanoTime()
            if (now - lastReport > 120_000_000L) {
                lastReport = now
                onProgress(ScanProgress(folders, totalFiles, dirRelative.ifEmpty { CleanupLogic.MAIN_FOLDER }))
            }
            val entries = try {
                Files.newDirectoryStream(dir).use { it.toList() }
            } catch (e: Exception) {
                continue
            }
            for (entry in entries) {
                val attrs = try {
                    Files.readAttributes(entry, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
                } catch (e: Exception) {
                    continue
                }
                if (attrs.isSymbolicLink) continue
                val name = entry.fileName?.toString() ?: continue
                val relative = if (dirRelative.isEmpty()) name else "$dirRelative/$name"
                if (attrs.isDirectory) {
                    if (!CleanupLogic.isSkippedDirectory(relative, name)) stack.addLast(entry)
                    continue
                }
                if (!attrs.isRegularFile || CleanupLogic.isSkippedFile(name)) continue
                val size = attrs.size()
                val category = CleanupLogic.categoryOf(name)
                totalFiles++
                totalBytes += size
                bytesByCategory.merge(category, size, Long::plus)
                filesByCategory.merge(category, 1, Int::plus)
                bytesByFolder.merge(CleanupLogic.topLevelFolder(relative), size, Long::plus)
                val keepLarge = size >= keepLargerThan
                val keepPhoto = size > 0 && CleanupLogic.isDuplicateCandidate(name)
                if (keepLarge || keepPhoto) {
                    val file = ScannedFile(entry.toString(), name, relative, size, attrs.lastModifiedTime().toMillis(), category)
                    if (keepLarge) large.add(file)
                    if (keepPhoto) photos.add(file)
                }
            }
        }
        onProgress(ScanProgress(folders, totalFiles, ""))
        large.sortByDescending { it.size }
        return ScanOutput(
            large,
            photos,
            ScanSummary(totalBytes, totalFiles, folders, bytesByCategory, filesByCategory, bytesByFolder),
        )
    }

    fun sha256(path: String, limit: Long = Long.MAX_VALUE, ensureActive: () -> Unit = {}): String? = try {
        val digest = MessageDigest.getInstance("SHA-256")
        File(path).inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            var remaining = limit
            while (remaining > 0) {
                ensureActive()
                val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (read < 0) break
                digest.update(buffer, 0, read)
                remaining -= read
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    } catch (e: java.io.IOException) {
        null
    } catch (e: SecurityException) {
        null
    }

    fun perceptualHash(path: String): Long? {
        val small = decodeSmall(path) ?: return null
        return try {
            val scaled = Bitmap.createScaledBitmap(small, 9, 8, true)
            val pixels = IntArray(72)
            scaled.getPixels(pixels, 0, 9, 0, 0, 9, 8)
            if (scaled !== small) scaled.recycle()
            CleanupLogic.dHashFromArgb(pixels)
        } finally {
            small.recycle()
        }
    }

    private fun decodeSmall(path: String): Bitmap? {
        val viaDecoder = try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(File(path))) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val shortSide = minOf(info.size.width, info.size.height)
                decoder.setTargetSampleSize((shortSide / 64).coerceAtLeast(1))
            }
        } catch (e: Exception) {
            null
        }
        if (viaDecoder != null) return viaDecoder
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            val shortSide = minOf(bounds.outWidth, bounds.outHeight)
            if (shortSide <= 0) return null
            var sample = 1
            while (shortSide / (sample * 2) >= 64) sample *= 2
            BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
        } catch (e: Exception) {
            null
        }
    }

    fun cachedThumbnail(file: ScannedFile, px: Int): Bitmap? = thumbnails.get("${file.path}@$px")

    fun thumbnail(file: ScannedFile, px: Int): Bitmap? {
        val key = "${file.path}@$px"
        thumbnails.get(key)?.let { return it }
        val size = Size(px, px)
        val bitmap = try {
            when (file.category) {
                FileCategory.Images -> ThumbnailUtils.createImageThumbnail(File(file.path), size, null)
                FileCategory.Videos -> ThumbnailUtils.createVideoThumbnail(File(file.path), size, null)
                else -> null
            }
        } catch (e: Exception) {
            null
        } ?: return null
        thumbnails.put(key, bitmap)
        return bitmap
    }

    fun mediaEntries(ctx: Context, paths: List<String>): Map<String, MediaEntry> {
        val found = HashMap<String, MediaEntry>()
        val collection = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DATA, MediaStore.Files.FileColumns.MEDIA_TYPE)
        paths.distinct().chunked(400).forEach { chunk ->
            val selection = "${MediaStore.Files.FileColumns.DATA} IN (${chunk.joinToString(",") { "?" }})"
            try {
                ctx.contentResolver.query(collection, projection, selection, chunk.toTypedArray(), null)?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        val data = c.getString(1) ?: continue
                        val uri = when (c.getInt(2)) {
                            MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE -> ContentUris.withAppendedId(MediaStore.Images.Media.getContentUri("external"), id)
                            MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO -> ContentUris.withAppendedId(MediaStore.Video.Media.getContentUri("external"), id)
                            MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO -> ContentUris.withAppendedId(MediaStore.Audio.Media.getContentUri("external"), id)
                            else -> null
                        }
                        found[data] = MediaEntry(uri ?: ContentUris.withAppendedId(collection, id), uri != null)
                    }
                }
            } catch (e: Exception) {
                return@forEach
            }
        }
        return found
    }

    fun mimeType(name: String): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(CleanupLogic.extension(name)) ?: "*/*"

    fun viewIntent(ctx: Context, file: ScannedFile): Intent? {
        val entry = mediaEntries(ctx, listOf(file.path))[file.path] ?: return null
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(entry.uri, mimeType(file.name))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun deleteFiles(files: List<ScannedFile>): List<ScannedFile> =
        files.filter { f -> runCatching { File(f.path).delete() || !File(f.path).exists() }.getOrDefault(false) }

    fun deleteMediaLegacy(ctx: Context, files: List<ScannedFile>, entries: Map<String, MediaEntry>): List<ScannedFile> =
        files.filter { f ->
            val uri = entries[f.path]?.uri
            val viaResolver = uri != null && runCatching { ctx.contentResolver.delete(uri, null, null) > 0 }.getOrDefault(false)
            viaResolver || runCatching { File(f.path).delete() }.getOrDefault(false) || !File(f.path).exists()
        }

    fun rescan(ctx: Context, paths: List<String>) {
        if (paths.isEmpty()) return
        MediaScannerConnection.scanFile(ctx.applicationContext, paths.toTypedArray(), null, null)
    }

    fun forget(paths: Collection<String>) {
        val keys = thumbnails.snapshot().keys
        val gone = paths.toSet()
        keys.filter { it.substringBeforeLast('@') in gone }.forEach { thumbnails.remove(it) }
    }
}
