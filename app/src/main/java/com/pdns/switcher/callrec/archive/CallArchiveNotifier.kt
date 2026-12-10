package com.pdns.switcher.callrec.archive

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import com.pdns.switcher.MainActivity
import java.time.YearMonth

object CallArchiveNotifier {
    const val CHANNEL_ID = "call_recording_archive"
    private const val CHANNEL_NAME = "Call recording archive"
    private const val TAG = "call_archive"
    const val ONEDRIVE_PACKAGE = "com.microsoft.skydrive"
    private const val ZIP_MIME = "application/zip"

    fun canPost(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return manager(ctx).areNotificationsEnabled()
    }

    fun hasOneDrive(ctx: Context): Boolean =
        runCatching { ctx.packageManager.getPackageInfo(ONEDRIVE_PACKAGE, 0) }.isSuccess

    private fun manager(ctx: Context) = ctx.getSystemService(NotificationManager::class.java)

    private fun ensureChannel(ctx: Context) {
        val channel = NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Monthly call recording zips waiting to be uploaded"
        }
        manager(ctx).createNotificationChannel(channel)
    }

    fun uploadIntent(ctx: Context, zip: ArchiveZip): Intent {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", zip.file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = ZIP_MIME
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, zip.file.name)
            clipData = ClipData.newUri(ctx.contentResolver, zip.file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val launch = if (hasOneDrive(ctx)) {
            send.setPackage(ONEDRIVE_PACKAGE)
        } else {
            Intent.createChooser(send, "Upload ${zip.file.name}").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun refresh(ctx: Context, alertFor: YearMonth? = null) {
        val zips = if (CallArchiver.hasAccess(ctx)) CallArchiver.zips() else emptyList()
        val wanted = zips.map { ArchiveMath.notificationId(it.month) }.toSet()
        val nm = manager(ctx)
        runCatching {
            nm.activeNotifications
                .filter { it.tag == TAG && it.id !in wanted }
                .forEach { nm.cancel(TAG, it.id) }
        }
        if (!canPost(ctx)) return
        ensureChannel(ctx)
        zips.distinctBy { it.month }.forEach { post(ctx, it, alert = it.month == alertFor) }
    }

    fun cancel(ctx: Context, month: YearMonth) {
        manager(ctx).cancel(TAG, ArchiveMath.notificationId(month))
    }

    private fun post(ctx: Context, zip: ArchiveZip, alert: Boolean) {
        val id = ArchiveMath.notificationId(zip.month)
        val open = PendingIntent.getActivity(
            ctx,
            id,
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val upload = runCatching {
            PendingIntent.getActivity(
                ctx,
                id + 1,
                uploadIntent(ctx, zip),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }.getOrNull()
        val title = "${ArchiveMath.monthLabel(zip.month)} call recordings are ready to upload"
        val text = "${ArchiveMath.countLabel(zip.count)}, ${ArchiveMath.formatSize(zip.sizeBytes)}. Delete the zip after uploading."
        val builder = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$text\n${zip.file.name}"))
            .setContentIntent(open)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setSilent(!alert)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
        if (upload != null) builder.addAction(0, "Upload", upload)
        runCatching { manager(ctx).notify(TAG, id, builder.build()) }
    }
}
