package com.pdns.switcher.apps

import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Build
import android.os.Process
import android.os.storage.StorageManager
import android.provider.Settings
import android.util.LruCache
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class AppEntry(
    val packageName: String,
    val label: String,
    val versionName: String,
    val isSystem: Boolean,
    val isUpdatedSystem: Boolean,
    val isDebuggable: Boolean,
    val enabled: Boolean,
    val firstInstall: Long,
    val lastUpdate: Long,
)

data class StorageInfo(val appBytes: Long, val dataBytes: Long, val cacheBytes: Long) {
    val totalBytes: Long get() = appBytes + dataBytes
}

data class PermissionEntry(val name: String, val label: String, val granted: Boolean, val dangerous: Boolean)

data class AppDetail(
    val entry: AppEntry,
    val versionCode: Long,
    val targetSdk: Int,
    val minSdk: Int,
    val installSource: String,
    val apkPath: String,
    val apkBytes: Long,
    val storage: StorageInfo?,
    val permissions: List<PermissionEntry>,
    val hasLaunchIntent: Boolean,
)

enum class AppFilter(val label: String) {
    User("User apps"),
    System("System apps"),
    All("All"),
    Debug("Debug builds only"),
}

enum class AppSort(val label: String) {
    Name("Name"),
    Installed("Recently installed"),
    Updated("Recently updated"),
    Size("Size"),
}

object AppManager {
    private const val PLAY_STORE = "com.android.vending"
    private val iconCache = LruCache<String, Bitmap>(300)
    private val dateFmt = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.ENGLISH)

    fun installedApps(ctx: Context): List<AppEntry> {
        val pm = ctx.packageManager
        return installedPackages(pm, 0).mapNotNull { info ->
            val app = info.applicationInfo ?: return@mapNotNull null
            toEntry(pm, info, app)
        }
    }

    private fun toEntry(pm: PackageManager, info: PackageInfo, app: ApplicationInfo): AppEntry = AppEntry(
        packageName = info.packageName,
        label = runCatching { app.loadLabel(pm).toString() }.getOrDefault(info.packageName),
        versionName = info.versionName ?: "",
        isSystem = app.flags and ApplicationInfo.FLAG_SYSTEM != 0,
        isUpdatedSystem = app.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0,
        isDebuggable = app.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0,
        enabled = app.enabled,
        firstInstall = info.firstInstallTime,
        lastUpdate = info.lastUpdateTime,
    )

    @Suppress("DEPRECATION")
    private fun installedPackages(pm: PackageManager, flags: Int): List<PackageInfo> =
        if (Build.VERSION.SDK_INT >= 33) pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(flags.toLong()))
        else pm.getInstalledPackages(flags)

    @Suppress("DEPRECATION")
    private fun packageInfo(pm: PackageManager, pkg: String, flags: Int): PackageInfo =
        if (Build.VERSION.SDK_INT >= 33) pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(flags.toLong()))
        else pm.getPackageInfo(pkg, flags)

    fun filterAndSort(
        apps: List<AppEntry>,
        query: String,
        filter: AppFilter,
        sort: AppSort,
        sizes: Map<String, Long>,
    ): List<AppEntry> {
        val q = query.trim()
        val filtered = apps.filter { app ->
            val matchesFilter = when (filter) {
                AppFilter.User -> !app.isSystem
                AppFilter.System -> app.isSystem
                AppFilter.All -> true
                AppFilter.Debug -> app.isDebuggable
            }
            matchesFilter && (q.isEmpty() || app.label.contains(q, ignoreCase = true) || app.packageName.contains(q, ignoreCase = true))
        }
        return when (sort) {
            AppSort.Name -> filtered.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
            AppSort.Installed -> filtered.sortedByDescending { it.firstInstall }
            AppSort.Updated -> filtered.sortedByDescending { it.lastUpdate }
            AppSort.Size -> filtered.sortedWith(
                compareByDescending<AppEntry> { sizes[it.packageName] ?: -1L }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.label }
            )
        }
    }

    fun storage(ctx: Context, pkg: String): StorageInfo? = runCatching {
        val ssm = ctx.getSystemService(Context.STORAGE_STATS_SERVICE) as StorageStatsManager
        val stats = ssm.queryStatsForPackage(StorageManager.UUID_DEFAULT, pkg, Process.myUserHandle())
        StorageInfo(stats.appBytes, stats.dataBytes, stats.cacheBytes)
    }.getOrNull()

    fun sizes(ctx: Context, packages: List<String>): Map<String, Long> =
        packages.mapNotNull { pkg -> storage(ctx, pkg)?.let { pkg to it.totalBytes } }.toMap()

    fun detail(ctx: Context, pkg: String, withStorage: Boolean): AppDetail? = runCatching {
        val pm = ctx.packageManager
        val info = packageInfo(pm, pkg, PackageManager.GET_PERMISSIONS)
        val app = info.applicationInfo ?: return null
        val apkPath = app.sourceDir ?: ""
        val apkBytes = (listOf(apkPath) + (app.splitSourceDirs?.toList() ?: emptyList()))
            .sumOf { path -> runCatching { File(path).length() }.getOrDefault(0L) }
        AppDetail(
            entry = toEntry(pm, info, app),
            versionCode = info.longVersionCode,
            targetSdk = app.targetSdkVersion,
            minSdk = app.minSdkVersion,
            installSource = installSource(pm, pkg),
            apkPath = apkPath,
            apkBytes = apkBytes,
            storage = if (withStorage) storage(ctx, pkg) else null,
            permissions = permissions(pm, info),
            hasLaunchIntent = pm.getLaunchIntentForPackage(pkg) != null,
        )
    }.getOrNull()

    private fun permissions(pm: PackageManager, info: PackageInfo): List<PermissionEntry> {
        val names = info.requestedPermissions ?: return emptyList()
        val flags = info.requestedPermissionsFlags
        return names.mapIndexed { i, name ->
            val permInfo = runCatching { pm.getPermissionInfo(name, 0) }.getOrNull()
            val label = permInfo?.let { runCatching { it.loadLabel(pm).toString() }.getOrNull() }
                ?.takeIf { it.isNotBlank() && it != name }
                ?.replaceFirstChar { it.uppercase() }
                ?: name.substringAfterLast('.')
            PermissionEntry(
                name = name,
                label = label,
                granted = flags != null && i < flags.size && flags[i] and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0,
                dangerous = permInfo?.protection == PermissionInfo.PROTECTION_DANGEROUS,
            )
        }.distinctBy { it.name }
            .sortedWith(compareByDescending<PermissionEntry> { it.dangerous }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.label })
    }

    @Suppress("DEPRECATION")
    private fun installSource(pm: PackageManager, pkg: String): String {
        val installer = runCatching {
            if (Build.VERSION.SDK_INT >= 30) {
                val src = pm.getInstallSourceInfo(pkg)
                src.installingPackageName ?: src.initiatingPackageName
            } else {
                pm.getInstallerPackageName(pkg)
            }
        }.getOrNull()
        return when (installer) {
            null -> "Installed from a computer or file (sideloaded)"
            PLAY_STORE -> "Play Store"
            else -> runCatching {
                pm.getApplicationLabel(pm.getApplicationInfo(installer, 0)).toString()
            }.getOrDefault(installer)
        }
    }

    fun cachedIcon(pkg: String): Bitmap? = iconCache.get(pkg)

    fun loadIcon(ctx: Context, pkg: String, sizePx: Int): Bitmap? {
        iconCache.get(pkg)?.let { return it }
        val drawable = runCatching { ctx.packageManager.getApplicationIcon(pkg) }.getOrNull() ?: return null
        val bitmap = if (drawable is BitmapDrawable && drawable.bitmap != null) {
            Bitmap.createScaledBitmap(drawable.bitmap, sizePx, sizePx, true)
        } else {
            Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).also { bmp ->
                val canvas = Canvas(bmp)
                drawable.setBounds(0, 0, sizePx, sizePx)
                drawable.draw(canvas)
            }
        }
        iconCache.put(pkg, bitmap)
        return bitmap
    }

    fun formatDate(millis: Long): String {
        if (millis <= 0) return "Unknown"
        return Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(dateFmt)
            .replace("AM", "am").replace("PM", "pm")
    }

    fun formatBytes(bytes: Long): String = when {
        bytes >= 1L shl 30 -> String.format(Locale.US, "%.2f GB", bytes / (1L shl 30).toDouble())
        bytes >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", bytes / (1L shl 20).toDouble())
        bytes >= 1L shl 10 -> "${bytes shr 10} KB"
        else -> "$bytes B"
    }

    fun canUninstall(entry: AppEntry): Boolean = !entry.isSystem || entry.isUpdatedSystem

    fun uninstallLabel(entry: AppEntry): String = if (entry.isSystem) "Uninstall updates" else "Uninstall"

    fun launchIntent(ctx: Context, pkg: String): Intent? = ctx.packageManager.getLaunchIntentForPackage(pkg)

    fun appInfoIntent(pkg: String): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null))

    fun notificationsIntent(pkg: String): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg)

    fun openByDefaultIntent(pkg: String): Intent =
        Intent(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, Uri.parse("package:$pkg"))

    fun uninstallIntent(pkg: String): Intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg"))

    fun usageAccessIntent(): Intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
}
