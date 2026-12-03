package com.pdns.switcher.screentime.tracking

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.pdns.switcher.screentime.data.AppLog
import com.pdns.switcher.screentime.data.BackgroundHealth
import com.pdns.switcher.screentime.data.Settings
import com.pdns.switcher.screentime.data.Permissions
import com.pdns.switcher.screentime.data.UsageRepository
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

class MidnightCleanupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        AppLog.i(TAG, "Midnight cleanup started")
        if (Permissions.hasUsageAccess(applicationContext)) {
            runCatching { UsageRepository.get(applicationContext).sync() }
                .onSuccess {
                    BackgroundHealth.recordSave(applicationContext, midnight = true)
                    AppLog.i(TAG, "Midnight cleanup done")
                }
                .onFailure { AppLog.e(TAG, "Midnight cleanup failed", it) }
        } else {
            AppLog.w(TAG, "Midnight cleanup skipped: usage access is off")
        }
        AppLog.prune(Settings.logRetentionDays(applicationContext))

        schedule(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }

    companion object {
        private const val NAME = "midnight-cleanup"
        private const val TAG = "Midnight"

        fun schedule(context: Context, policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP) {
            val now = ZonedDateTime.now()
            val midnight = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)
            val request = OneTimeWorkRequestBuilder<MidnightCleanupWorker>()
                .setInitialDelay(Duration.between(now, midnight).toMillis(), TimeUnit.MILLISECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, policy, request)
            AppLog.d(TAG, "Next midnight cleanup scheduled for $midnight ($policy)")
        }
    }
}
