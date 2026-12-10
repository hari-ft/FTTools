package com.pdns.switcher

import android.app.Application
import com.pdns.switcher.callrec.archive.CallArchiveWorker
import com.pdns.switcher.screentime.data.AppLog
import com.pdns.switcher.screentime.tracking.MidnightCleanupWorker
import com.pdns.switcher.screentime.tracking.SyncWorker

class FtToolsApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        val version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName.orEmpty() }.getOrDefault("")
        AppLog.i("App", "Started: ${AppLog.deviceSummary(version)}")
        SyncWorker.schedule(this)
        MidnightCleanupWorker.schedule(this)
        CallArchiveWorker.schedule(this)
        KeepAwake.restoreIfExpired(this)
    }
}
