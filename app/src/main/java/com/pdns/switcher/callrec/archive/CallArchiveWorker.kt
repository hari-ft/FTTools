package com.pdns.switcher.callrec.archive

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.pdns.switcher.screentime.data.AppLog
import java.util.concurrent.TimeUnit

class CallArchiveWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        if (!CallArchiver.hasAccess(ctx)) {
            CallArchiveNotifier.refresh(ctx)
            return Result.success()
        }
        when (val outcome = CallArchiver.runDue(ctx)) {
            null -> AppLog.d(TAG, "Nothing due")
            is ArchiveOutcome.Done -> AppLog.i(TAG, "Archived ${ArchiveMath.monthLabel(outcome.zip.month)}: ${outcome.moved} recordings")
            ArchiveOutcome.NoRecordings -> AppLog.i(TAG, "No recordings for the due month")
            ArchiveOutcome.Busy -> AppLog.i(TAG, "An archive is already running")
            ArchiveOutcome.NoAccess -> AppLog.w(TAG, "No storage access")
            is ArchiveOutcome.Failed -> AppLog.w(TAG, "Archive failed: ${outcome.reason}")
        }
        CallArchiveNotifier.refresh(ctx)
        return Result.success()
    }

    companion object {
        private const val NAME = "call-recording-archive"
        private const val TAG = "CallArchive"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<CallArchiveWorker>(1, TimeUnit.DAYS).build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
