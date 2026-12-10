package com.pdns.switcher.callrec

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Environment
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.Settings
import androidx.core.content.FileProvider
import com.pdns.switcher.storage.StorageScanner
import java.io.File
import java.util.Locale

object CallRecordingSource {
    private val audioExtensions = setOf("m4a", "mp3", "aac", "amr", "awb", "wav", "ogg", "oga", "opus", "3gp", "3gpp", "3ga", "flac", "wma")

    val callLogPermissions = arrayOf(Manifest.permission.READ_CALL_LOG, Manifest.permission.READ_CONTACTS)

    fun hasFilesAccess(ctx: Context): Boolean = StorageScanner.hasAccess(ctx)

    fun hasCallLog(ctx: Context): Boolean =
        ctx.checkSelfPermission(Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED

    fun hasContacts(ctx: Context): Boolean =
        ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    fun openFilesAccessSettings(ctx: Context): Boolean = StorageScanner.openAccessSettings(ctx)

    val legacyStoragePermissions: Array<String> get() = StorageScanner.legacyPermissions

    fun openAppSettings(ctx: Context): Boolean = try {
        ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
        true
    } catch (e: ActivityNotFoundException) {
        false
    }

    fun recordingsRoot(): File = File(Environment.getExternalStorageDirectory(), "Recordings")

    fun callFolder(): File = File(recordingsRoot(), "Record/Call")

    private fun isAudio(file: File): Boolean = file.isFile && file.extension.lowercase(Locale.ROOT) in audioExtensions

    fun listFiles(): List<RecordingFile> {
        val seen = HashSet<String>()
        val found = ArrayList<File>()
        val callDir = callFolder()
        if (callDir.isDirectory) {
            callDir.walkTopDown().onEnter { !it.name.startsWith(".") }.filter(::isAudio).forEach { if (seen.add(it.absolutePath)) found += it }
        }
        recordingsRoot().listFiles().orEmpty().filter(::isAudio).forEach { if (seen.add(it.absolutePath)) found += it }
        return found.map { file ->
            RecordingFile(
                path = file.absolutePath,
                fileName = file.name,
                size = file.length(),
                lastModified = file.lastModified(),
                metadataLengthMs = if (RecordingMatcher.hasTimestamp(file.name)) null else lengthOf(file),
            )
        }
    }

    private fun lengthOf(file: File): Long? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
        } catch (e: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun typeOf(value: Int): CallType = when (value) {
        CallLog.Calls.INCOMING_TYPE -> CallType.Incoming
        CallLog.Calls.OUTGOING_TYPE -> CallType.Outgoing
        CallLog.Calls.MISSED_TYPE -> CallType.Missed
        CallLog.Calls.REJECTED_TYPE, CallLog.Calls.BLOCKED_TYPE -> CallType.Rejected
        else -> CallType.Other
    }

    fun loadCalls(ctx: Context): List<CallEntry> {
        if (!hasCallLog(ctx)) return emptyList()
        val names = contactNames(ctx)
        val projection = arrayOf(
            CallLog.Calls._ID,
            CallLog.Calls.NUMBER,
            CallLog.Calls.CACHED_NAME,
            CallLog.Calls.DATE,
            CallLog.Calls.DURATION,
            CallLog.Calls.TYPE,
        )
        val calls = ArrayList<CallEntry>()
        try {
            ctx.contentResolver.query(CallLog.Calls.CONTENT_URI, projection, null, null, "${CallLog.Calls.DATE} DESC")?.use { c ->
                val id = c.getColumnIndexOrThrow(CallLog.Calls._ID)
                val number = c.getColumnIndexOrThrow(CallLog.Calls.NUMBER)
                val cached = c.getColumnIndexOrThrow(CallLog.Calls.CACHED_NAME)
                val date = c.getColumnIndexOrThrow(CallLog.Calls.DATE)
                val duration = c.getColumnIndexOrThrow(CallLog.Calls.DURATION)
                val type = c.getColumnIndexOrThrow(CallLog.Calls.TYPE)
                while (c.moveToNext()) {
                    val num = c.getString(number).orEmpty()
                    val name = c.getString(cached)?.takeIf { it.isNotBlank() }
                        ?: names[RecordingMatcher.digitsKey(num)]
                    calls += CallEntry(
                        id = c.getLong(id),
                        number = num,
                        name = name,
                        date = c.getLong(date),
                        durationSec = c.getLong(duration),
                        type = typeOf(c.getInt(type)),
                    )
                }
            }
        } catch (e: SecurityException) {
            return emptyList()
        }
        return calls
    }

    private fun contactNames(ctx: Context): Map<String, String> {
        if (!hasContacts(ctx)) return emptyMap()
        val names = HashMap<String, String>()
        try {
            ctx.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val key = RecordingMatcher.digitsKey(c.getString(0))
                    val name = c.getString(1)?.takeIf { it.isNotBlank() } ?: continue
                    if (key.isNotEmpty()) names.putIfAbsent(key, name)
                }
            }
        } catch (e: SecurityException) {
            return emptyMap()
        }
        return names
    }

    fun load(ctx: Context): CallRecLibrary {
        val files = if (hasFilesAccess(ctx)) listFiles().map { RecordingMatcher.parse(it) } else emptyList()
        return RecordingMatcher.build(loadCalls(ctx), files)
    }

    private fun mimeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
        "m4a", "aac" -> "audio/mp4"
        "mp3" -> "audio/mpeg"
        "amr" -> "audio/amr"
        "awb" -> "audio/amr-wb"
        "wav" -> "audio/wav"
        "ogg", "oga", "opus" -> "audio/ogg"
        "3gp", "3gpp", "3ga" -> "audio/3gpp"
        "flac" -> "audio/flac"
        else -> "audio/*"
    }

    fun shareIntent(ctx: Context, recording: CallRecording): Intent {
        val dir = File(ctx.cacheDir, "shared/callrec")
        dir.deleteRecursively()
        dir.mkdirs()
        val copy = File(dir, recording.fileName)
        File(recording.path).copyTo(copy, overwrite = true)
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", copy)
        val send = Intent(Intent.ACTION_SEND)
            .setType(mimeOf(recording.fileName))
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return Intent.createChooser(send, "Share recording").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
