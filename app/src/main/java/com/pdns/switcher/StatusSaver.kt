package com.pdns.switcher

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.LruCache

data class StatusItem(val uri: Uri, val name: String, val isVideo: Boolean, val modified: Long)

object StatusSaver {
    const val WHATSAPP_PACKAGE = "com.whatsapp"
    private const val STORAGE_AUTHORITY = "com.android.externalstorage.documents"
    private const val STATUS_DOC_ID = "primary:Android/media/com.whatsapp/WhatsApp/Media/.Statuses"
    private const val SAVE_FOLDER = "FTTools/Status"
    private val thumbnails = LruCache<Uri, Bitmap>(120)

    val initialFolderUri: Uri = DocumentsContract.buildDocumentUri(STORAGE_AUTHORITY, STATUS_DOC_ID)

    fun grantedFolder(ctx: Context): Uri? {
        val saved = StatusPrefs(ctx).folder ?: return null
        val stillGranted = ctx.contentResolver.persistedUriPermissions.any { it.uri == saved && it.isReadPermission }
        return saved.takeIf { stillGranted }
    }

    fun isStatusFolder(tree: Uri): Boolean =
        runCatching { DocumentsContract.getTreeDocumentId(tree).endsWith("/.Statuses") }.getOrDefault(false)

    fun keepAccess(ctx: Context, tree: Uri) {
        ctx.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val prefs = StatusPrefs(ctx)
        prefs.folder?.takeIf { it != tree }?.let { old ->
            runCatching { ctx.contentResolver.releasePersistableUriPermission(old, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
        prefs.folder = tree
    }

    fun list(ctx: Context, tree: Uri): List<StatusItem> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val columns = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        val items = mutableListOf<StatusItem>()
        ctx.contentResolver.query(children, columns, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val mime = c.getString(2).orEmpty()
                val isVideo = mime.startsWith("video/")
                if (!isVideo && !mime.startsWith("image/")) continue
                items += StatusItem(
                    uri = DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)),
                    name = c.getString(1).orEmpty(),
                    isVideo = isVideo,
                    modified = c.getLong(3),
                )
            }
        }
        return items.sortedByDescending { it.modified }
    }

    fun thumbnail(ctx: Context, item: StatusItem, sizePx: Int): Bitmap? {
        thumbnails.get(item.uri)?.let { return it }
        val bitmap = runCatching {
            if (item.isVideo) {
                MediaMetadataRetriever().run {
                    try {
                        setDataSource(ctx, item.uri)
                        getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, sizePx, sizePx)
                    } finally {
                        release()
                    }
                }
            } else {
                decodeImage(ctx, item.uri, sizePx)
            }
        }.getOrNull()
        bitmap?.let { thumbnails.put(item.uri, it) }
        return bitmap
    }

    fun decodeImage(ctx: Context, uri: Uri, maxPx: Int): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { decoder, info, _ ->
            val longest = maxOf(info.size.width, info.size.height)
            if (longest > maxPx) {
                val scale = maxPx.toFloat() / longest
                decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
            }
        }

    fun save(ctx: Context, item: StatusItem) {
        val resolver = ctx.contentResolver
        val collection = if (item.isVideo) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        else MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val baseDir = if (item.isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, item.name)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$baseDir/$SAVE_FOLDER")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val target = resolver.insert(collection, values) ?: throw IllegalStateException("Couldn't save to the gallery")
        try {
            resolver.openInputStream(item.uri)?.use { input ->
                resolver.openOutputStream(target)?.use { input.copyTo(it) } ?: throw IllegalStateException("Couldn't save to the gallery")
            } ?: throw IllegalStateException("This status is no longer available")
            resolver.update(target, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(target, null, null)
            throw e
        }
        StatusPrefs(ctx).markSaved(item.name)
    }

    fun savedNames(ctx: Context): Set<String> = StatusPrefs(ctx).saved

    fun saveFolderLabel(isVideo: Boolean) =
        "${if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES}/$SAVE_FOLDER"

    fun shareIntent(items: List<StatusItem>, toWhatsApp: Boolean): Intent {
        val mime = when {
            items.all { it.isVideo } -> "video/*"
            items.none { it.isVideo } -> "image/*"
            else -> "*/*"
        }
        val intent = if (items.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, items.first().uri)
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(items.map { it.uri }))
        }
        intent.setType(mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return if (toWhatsApp) intent.setPackage(WHATSAPP_PACKAGE) else Intent.createChooser(intent, "Share status")
    }
}

private class StatusPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("status_saver", Context.MODE_PRIVATE)

    var folder: Uri?
        get() = prefs.getString("folder", null)?.let(Uri::parse)
        set(value) = prefs.edit().putString("folder", value?.toString()).apply()

    val saved: Set<String> get() = prefs.getStringSet("saved", emptySet()).orEmpty()

    fun markSaved(name: String) {
        prefs.edit().putStringSet("saved", saved + name).apply()
    }
}
