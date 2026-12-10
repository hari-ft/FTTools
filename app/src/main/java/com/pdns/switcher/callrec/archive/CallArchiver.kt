package com.pdns.switcher.callrec.archive

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.CallLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

data class ArchiveZip(val file: File, val month: YearMonth, val sizeBytes: Long, val count: Int)

data class ArchiveProgress(val stage: String, val fraction: Float)

sealed interface ArchiveOutcome {
    data class Done(val zip: ArchiveZip, val moved: Int, val folder: File) : ArchiveOutcome
    data object NoRecordings : ArchiveOutcome
    data object NoAccess : ArchiveOutcome
    data object Busy : ArchiveOutcome
    data class Failed(val reason: String) : ArchiveOutcome
}

object CallArchiver {
    private const val PREFS = "call_archive"
    private const val KEY_DONE = "done_months"
    private const val KEY_LAST_MONTH = "last_month"
    private const val KEY_LAST_AT = "last_at"
    private const val BUFFER = 64 * 1024
    private const val DAY_MS = 86_400_000L
    private val lock = Mutex()

    fun callDir(): File = File(Environment.getExternalStorageDirectory(), "Recordings/Record/Call")

    fun hasAccess(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager()
        else ctx.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    fun hasCallLog(ctx: Context): Boolean =
        ctx.checkSelfPermission(Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun doneMonths(ctx: Context): Set<YearMonth> =
        prefs(ctx).getStringSet(KEY_DONE, emptySet()).orEmpty().mapNotNull(ArchiveMath::parseMonthKey).toSet()

    private fun markDone(ctx: Context, month: YearMonth, archived: Boolean) {
        val keys = prefs(ctx).getStringSet(KEY_DONE, emptySet()).orEmpty().toMutableSet()
        keys += ArchiveMath.monthKey(month)
        val edit = prefs(ctx).edit().putStringSet(KEY_DONE, keys)
        if (archived) edit.putString(KEY_LAST_MONTH, ArchiveMath.monthKey(month)).putLong(KEY_LAST_AT, System.currentTimeMillis())
        edit.apply()
    }

    fun lastArchived(ctx: Context): Pair<YearMonth, Long>? {
        val month = prefs(ctx).getString(KEY_LAST_MONTH, null)?.let(ArchiveMath::parseMonthKey) ?: return null
        return month to prefs(ctx).getLong(KEY_LAST_AT, 0L)
    }

    fun recordings(dir: File = callDir()): List<File> =
        dir.listFiles()?.filter { it.isFile && ArchiveMath.isRecordingName(it.name) }.orEmpty()

    fun recordingsFor(month: YearMonth, zone: ZoneId = ZoneId.systemDefault()): List<File> =
        recordings().filter { ArchiveMath.recordingMonth(it.name, it.lastModified(), zone) == month }.sortedBy { it.name }

    fun pendingMonths(today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): Map<YearMonth, Int> {
        val byMonth = recordings().groupingBy { ArchiveMath.recordingMonth(it.name, it.lastModified(), zone) }.eachCount()
        return ArchiveMath.pastMonthsWithRecordings(byMonth.keys, today).associateWith { byMonth.getValue(it) }
    }

    fun zips(): List<ArchiveZip> =
        callDir().listFiles()?.mapNotNull { file ->
            val month = ArchiveMath.parseZipName(file.name) ?: return@mapNotNull null
            if (!file.isFile) return@mapNotNull null
            val count = runCatching {
                ZipFile(file).use { zip -> zip.entries().asSequence().count { it.name != CallIndex.FILE_NAME } }
            }.getOrDefault(0)
            ArchiveZip(file, month, file.length(), count)
        }.orEmpty().sortedByDescending { it.month }

    fun monthFolder(month: YearMonth): File = File(callDir(), ArchiveMath.folderName(month))

    fun folderRecordingCount(month: YearMonth): Int? {
        val folder = monthFolder(month)
        if (!folder.isDirectory) return null
        return folder.listFiles()?.count { it.isFile } ?: 0
    }

    fun deleteZip(ctx: Context, zip: ArchiveZip, alsoFolder: Boolean): Boolean {
        val zipGone = !zip.file.exists() || zip.file.delete()
        CallArchiveNotifier.refresh(ctx)
        if (!alsoFolder) return zipGone
        val folder = monthFolder(zip.month)
        val folderGone = !folder.exists() || folder.deleteRecursively()
        return zipGone && folderGone
    }

    suspend fun runDue(ctx: Context, today: LocalDate = LocalDate.now()): ArchiveOutcome? {
        if (!hasAccess(ctx)) return ArchiveOutcome.NoAccess
        val month = ArchiveMath.monthToArchive(today, doneMonths(ctx)) ?: return null
        return archive(ctx, month)
    }

    suspend fun archive(ctx: Context, month: YearMonth, onProgress: (ArchiveProgress) -> Unit = {}): ArchiveOutcome {
        if (!hasAccess(ctx)) return ArchiveOutcome.NoAccess
        if (!lock.tryLock()) return ArchiveOutcome.Busy
        return try {
            val outcome = withContext(Dispatchers.IO) {
                runCatching { archiveLocked(ctx, month, onProgress) }
                    .getOrElse { ArchiveOutcome.Failed(it.message ?: it.javaClass.simpleName) }
            }
            when (outcome) {
                is ArchiveOutcome.Done -> markDone(ctx, month, archived = true)
                ArchiveOutcome.NoRecordings -> markDone(ctx, month, archived = false)
                else -> Unit
            }
            CallArchiveNotifier.refresh(ctx, alertFor = (outcome as? ArchiveOutcome.Done)?.zip?.month)
            outcome
        } finally {
            lock.unlock()
        }
    }

    private class Source(
        val name: String,
        val size: Long,
        val crc: Long,
        val time: Long,
        val file: File? = null,
        val bytes: ByteArray? = null,
    ) {
        fun open(): InputStream = file?.let { FileInputStream(it) } ?: ByteArrayInputStream(bytes ?: ByteArray(0))
    }

    private fun readCallLog(ctx: Context, month: YearMonth, zone: ZoneId): List<CallLogEntry> {
        if (!hasCallLog(ctx)) return emptyList()
        val from = month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli() - DAY_MS
        val to = month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli() + DAY_MS
        val projection = arrayOf(
            CallLog.Calls.DATE,
            CallLog.Calls.DURATION,
            CallLog.Calls.TYPE,
            CallLog.Calls.NUMBER,
            CallLog.Calls.CACHED_NAME,
        )
        return runCatching {
            ctx.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                projection,
                "${CallLog.Calls.DATE} >= ? AND ${CallLog.Calls.DATE} < ?",
                arrayOf(from.toString(), to.toString()),
                "${CallLog.Calls.DATE} ASC",
            )?.use { c ->
                val list = ArrayList<CallLogEntry>(c.count)
                while (c.moveToNext()) {
                    list += CallLogEntry(
                        dateMillis = c.getLong(0),
                        durationSeconds = c.getLong(1),
                        type = c.getInt(2),
                        number = c.getString(3).orEmpty(),
                        cachedName = c.getString(4),
                    )
                }
                list
            }.orEmpty()
        }.getOrDefault(emptyList())
    }

    private fun archiveLocked(ctx: Context, month: YearMonth, onProgress: (ArchiveProgress) -> Unit): ArchiveOutcome {
        val zone = ZoneId.systemDefault()
        val dir = callDir()
        val files = recordingsFor(month, zone)
        if (files.isEmpty()) return ArchiveOutcome.NoRecordings
        val total = files.sumOf { it.length() }.coerceAtLeast(1L)

        var doneBytes = 0L
        val recordingSources = files.map { file ->
            val time = file.lastModified()
            val (crc, size) = checksum(file) { doneBytes += it; onProgress(ArchiveProgress("Reading recordings", doneBytes.toFloat() / total)) }
            Source(file.name, size, crc, time, file = file)
        }

        val infos = recordingSources.map {
            RecordingInfo(it.name, CallIndex.startMillis(it.name, zone), it.time, it.size)
        }
        val csvBytes = CallIndex.buildCsv(infos, readCallLog(ctx, month, zone), zone).toByteArray(Charsets.UTF_8)
        val csvCrc = CRC32().apply { update(csvBytes) }.value
        val csvSource = Source(CallIndex.FILE_NAME, csvBytes.size.toLong(), csvCrc, System.currentTimeMillis(), bytes = csvBytes)
        val sources = listOf(csvSource) + recordingSources

        val covering = zips().firstOrNull { it.month == month && coversAll(it.file, recordingSources) }?.file
        val zipName = covering?.name ?: ArchiveMath.uniqueName(ArchiveMath.zipName(month)) { File(dir, it).exists() }
        val part = File(dir, "$zipName.part")
        val target = File(dir, zipName)
        if (covering == null) try {
            part.delete()
            doneBytes = 0L
            writeZip(part, sources) { doneBytes += it; onProgress(ArchiveProgress("Writing zip", doneBytes.toFloat() / total)) }
            doneBytes = 0L
            verifyZip(part, sources) { doneBytes += it; onProgress(ArchiveProgress("Checking zip", doneBytes.toFloat() / total)) }
            if (!part.renameTo(target)) throw IOException("Could not rename ${part.name}")
            if (!target.isFile || target.length() <= 0L) throw IOException("Zip is missing after rename")
        } catch (e: Throwable) {
            part.delete()
            return ArchiveOutcome.Failed(e.message ?: e.javaClass.simpleName)
        }

        val folder = File(dir, ArchiveMath.folderName(month))
        if (!folder.isDirectory && !folder.mkdirs()) {
            return ArchiveOutcome.Failed("Zip saved, but could not create folder ${folder.name}; recordings left in place")
        }
        var moved = 0
        recordingSources.forEachIndexed { index, source ->
            onProgress(ArchiveProgress("Moving recordings", index.toFloat() / recordingSources.size))
            if (moveFile(source, folder)) moved++
        }
        onProgress(ArchiveProgress("Done", 1f))
        val zip = ArchiveZip(target, month, target.length(), recordingSources.size)
        if (moved < recordingSources.size) {
            return ArchiveOutcome.Failed("Zip saved, but only $moved of ${recordingSources.size} recordings were moved to ${folder.name}")
        }
        return ArchiveOutcome.Done(zip, moved, folder)
    }

    private fun coversAll(zipFile: File, sources: List<Source>): Boolean = runCatching {
        ZipFile(zipFile).use { zip ->
            sources.all { source ->
                val entry = zip.getEntry(source.name)
                entry != null && entry.size == source.size && entry.crc == source.crc
            }
        }
    }.getOrDefault(false)

    private fun checksum(file: File, onBytes: (Long) -> Unit): Pair<Long, Long> {
        val crc = CRC32()
        var size = 0L
        val buffer = ByteArray(BUFFER)
        BufferedInputStream(FileInputStream(file), BUFFER).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                crc.update(buffer, 0, read)
                size += read
                onBytes(read.toLong())
            }
        }
        return crc.value to size
    }

    private fun writeZip(target: File, sources: List<Source>, onBytes: (Long) -> Unit) {
        val buffer = ByteArray(BUFFER)
        val fileOut = FileOutputStream(target)
        ZipOutputStream(BufferedOutputStream(fileOut, BUFFER)).use { zip ->
            zip.setMethod(ZipOutputStream.STORED)
            sources.forEach { source ->
                val entry = ZipEntry(source.name).apply {
                    method = ZipEntry.STORED
                    size = source.size
                    compressedSize = source.size
                    crc = source.crc
                    time = source.time
                }
                zip.putNextEntry(entry)
                var written = 0L
                source.open().use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        zip.write(buffer, 0, read)
                        written += read
                        if (source.file != null) onBytes(read.toLong())
                    }
                }
                if (written != source.size) throw IOException("${source.name} changed while zipping")
                zip.closeEntry()
            }
            zip.finish()
            zip.flush()
            fileOut.fd.sync()
        }
    }

    private fun verifyZip(zipFile: File, sources: List<Source>, onBytes: (Long) -> Unit) {
        val buffer = ByteArray(BUFFER)
        ZipFile(zipFile).use { zip ->
            if (zip.size() != sources.size) throw IOException("Zip has ${zip.size()} entries, expected ${sources.size}")
            val names = zip.entries().asSequence().map { it.name }.toList()
            if (names != sources.map { it.name }) throw IOException("Zip entry names do not match")
            sources.forEach { source ->
                val entry = zip.getEntry(source.name) ?: throw IOException("Zip is missing ${source.name}")
                if (entry.size != source.size || entry.crc != source.crc) throw IOException("Zip entry ${entry.name} does not match")
                val crc = CRC32()
                var size = 0L
                zip.getInputStream(entry).use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        crc.update(buffer, 0, read)
                        size += read
                        if (source.file != null) onBytes(read.toLong())
                    }
                }
                if (size != source.size || crc.value != source.crc) throw IOException("Zip entry ${entry.name} failed the check")
            }
        }
    }

    private fun moveFile(source: Source, folder: File): Boolean {
        val original = source.file ?: return false
        val name = ArchiveMath.uniqueName(original.name) { File(folder, it).exists() }
        val target = File(folder, name)
        if (original.renameTo(target)) return true
        return runCatching {
            FileInputStream(original).use { input ->
                FileOutputStream(target).use { output ->
                    input.copyTo(output, BUFFER)
                    output.fd.sync()
                }
            }
            target.setLastModified(source.time)
            val (crc, size) = checksum(target) {}
            if (crc != source.crc || size != source.size) {
                target.delete()
                false
            } else {
                original.delete()
            }
        }.getOrElse {
            target.delete()
            false
        }
    }
}
