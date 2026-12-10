package com.pdns.switcher.qr.data

import android.content.Context
import com.google.mlkit.vision.barcode.common.Barcode
import com.pdns.switcher.qr.parse.ContentParser
import com.pdns.switcher.qr.parse.kind
import com.pdns.switcher.qr.parse.title
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class ScanRepository(private val dao: ScanDao) {

    fun observe(query: String, kind: String, createdOnly: Boolean = false): Flow<List<ScanEntity>> =
        dao.observe(escapeLike(query.trim()), kind, createdOnly)

    fun observeKinds(): Flow<List<String>> = dao.observeKinds()

    fun observeHasCreated(): Flow<Boolean> = dao.observeHasCreated()

    fun observeById(id: Long): Flow<ScanEntity?> = dao.observeById(id)

    suspend fun record(rawValue: String, format: Int, now: Long = System.currentTimeMillis()): Long = recordLock.withLock {
        val latest = dao.latest()
        if (latest != null && !latest.created && latest.rawValue == rawValue && now - latest.createdAt < REPEAT_WINDOW_MILLIS) {
            dao.touch(latest.id, now)
            return@withLock latest.id
        }
        insert(rawValue, format, created = false, now = now)
    }

    suspend fun recordCreated(rawValue: String, now: Long = System.currentTimeMillis()): Long = recordLock.withLock {
        val latest = dao.latest()
        if (latest != null && latest.created && latest.rawValue == rawValue) {
            dao.touch(latest.id, now)
            return@withLock latest.id
        }
        insert(rawValue, Barcode.FORMAT_QR_CODE, created = true, now = now)
    }

    private suspend fun insert(rawValue: String, format: Int, created: Boolean, now: Long): Long {
        val content = ContentParser.parse(rawValue, format)
        return dao.insert(
            ScanEntity(
                rawValue = rawValue,
                format = format,
                kind = content.kind().name,
                title = content.title(),
                createdAt = now,
                created = created,
            )
        )
    }

    suspend fun delete(id: Long) = dao.delete(id)

    suspend fun restore(scan: ScanEntity) {
        dao.insertOrReplace(scan)
    }

    suspend fun deleteAll() = dao.deleteAll()

    companion object {
        private const val REPEAT_WINDOW_MILLIS = 60_000L
        private val recordLock = Mutex()

        private fun escapeLike(value: String): String =
            value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

        fun from(context: Context) = ScanRepository(AppDatabase.get(context).scanDao())
    }
}
