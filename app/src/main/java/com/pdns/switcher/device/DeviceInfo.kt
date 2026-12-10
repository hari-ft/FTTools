package com.pdns.switcher.device

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.os.storage.StorageManager
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Display
import android.view.WindowManager
import java.io.File
import java.net.NetworkInterface
import java.util.Locale

data class InfoRowData(val label: String, val value: String)

data class MemoryInfo(val total: Long, val available: Long, val threshold: Long, val low: Boolean)

data class StorageVolumeInfo(val name: String, val total: Long?, val free: Long?)

data class CoreInfo(val index: Int, val currentKhz: Long?, val maxKhz: Long?)

data class CpuInfo(val socManufacturer: String?, val socModel: String?, val hardware: String, val cores: List<CoreInfo>)

data class ScreenInfo(
    val widthPx: Int,
    val heightPx: Int,
    val windowWidthPx: Int,
    val windowHeightPx: Int,
    val densityDpi: Int,
    val inches: Double?,
    val refreshRate: Float,
    val supportedRates: List<Float>,
    val hdrTypes: List<String>,
    val isHdr: Boolean,
    val wideColour: Boolean,
)

data class WifiInfoBrief(
    val connected: Boolean,
    val ssid: String?,
    val linkMbps: Int?,
    val band: String?,
    val mac: String?,
)

object DeviceInfo {
    const val SERIAL_ADB_COMMAND = "adb shell getprop ro.serialno"
    const val IMEI_CODE = "*#06#"

    fun phoneRows(): List<InfoRowData> = listOf(
        InfoRowData("Manufacturer", Build.MANUFACTURER.capitalised()),
        InfoRowData("Brand", Build.BRAND.capitalised()),
        InfoRowData("Model", Build.MODEL),
        InfoRowData("Device codename", Build.DEVICE),
        InfoRowData("Product", Build.PRODUCT),
        InfoRowData("Android version", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"),
        InfoRowData("Security patch", DeviceMath.formatSecurityPatch(Build.VERSION.SECURITY_PATCH)),
        InfoRowData("Build number", Build.DISPLAY),
        InfoRowData("Build fingerprint", Build.FINGERPRINT),
        InfoRowData("Kernel version", System.getProperty("os.version").orEmpty().ifBlank { "Unknown" }),
        InfoRowData("Bootloader", Build.BOOTLOADER.orUnknown()),
        InfoRowData("Baseband", runCatching { Build.getRadioVersion() }.getOrNull().orUnknown()),
        InfoRowData("Uptime", DeviceMath.formatUptime(SystemClock.elapsedRealtime())),
        InfoRowData("Supported ABIs", Build.SUPPORTED_ABIS.joinToString(", ").ifBlank { "Unknown" }),
    )

    @SuppressLint("HardwareIds")
    fun androidId(ctx: Context): String =
        runCatching { Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ANDROID_ID) }.getOrNull().orUnknown()

    fun memory(ctx: Context): MemoryInfo? = runCatching {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        MemoryInfo(mi.totalMem, mi.availMem, mi.threshold, mi.lowMemory)
    }.getOrNull()

    fun internalStorage(): StorageVolumeInfo = statOf("Internal", Environment.getDataDirectory())

    fun removableStorage(ctx: Context): List<StorageVolumeInfo> = runCatching {
        val sm = ctx.getSystemService(Context.STORAGE_SERVICE) as StorageManager
        sm.storageVolumes.filter { it.isRemovable && it.state == Environment.MEDIA_MOUNTED }.map { v ->
            val label = v.getDescription(ctx).orEmpty().ifBlank { "SD card" }
            val dir = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) v.directory else null
            if (dir != null) statOf(label, dir) else StorageVolumeInfo(label, null, null)
        }
    }.getOrDefault(emptyList())

    private fun statOf(name: String, dir: File): StorageVolumeInfo = runCatching {
        val st = StatFs(dir.path)
        StorageVolumeInfo(name, st.totalBytes, st.availableBytes)
    }.getOrDefault(StorageVolumeInfo(name, null, null))

    fun cpu(): CpuInfo {
        val count = Runtime.getRuntime().availableProcessors().coerceAtLeast(possibleCores())
        val cores = (0 until count).map { i ->
            val base = "/sys/devices/system/cpu/cpu$i/cpufreq"
            CoreInfo(i, readKhz("$base/scaling_cur_freq"), readKhz("$base/cpuinfo_max_freq"))
        }
        val socMaker = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MANUFACTURER.takeUnless { it.isNullOrBlank() || it == Build.UNKNOWN } else null
        val socModel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL.takeUnless { it.isNullOrBlank() || it == Build.UNKNOWN } else null
        return CpuInfo(socMaker, socModel, Build.HARDWARE.orUnknown(), cores)
    }

    private fun possibleCores(): Int = runCatching {
        val text = File("/sys/devices/system/cpu/possible").readText().trim()
        text.split(",").sumOf { part ->
            val ends = part.split("-").map { it.trim().toInt() }
            if (ends.size == 2) ends[1] - ends[0] + 1 else 1
        }
    }.getOrDefault(0)

    private fun readKhz(path: String): Long? = runCatching { DeviceMath.parseKhz(File(path).readText()) }.getOrNull()

    @Suppress("DEPRECATION")
    fun display(ctx: Context): Display? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { ctx.display }.getOrNull()?.let { return it }
        }
        return (ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay
    }

    @Suppress("DEPRECATION")
    fun screen(ctx: Context): ScreenInfo? = runCatching {
        val d = display(ctx) ?: return null
        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val real = DisplayMetrics().also { d.getRealMetrics(it) }
        val mode = d.mode
        val pw = mode.physicalWidth
        val ph = mode.physicalHeight
        val (ww, wh) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.currentWindowMetrics.bounds
            b.width() to b.height()
        } else real.widthPixels to real.heightPixels
        val portraitPair = if ((real.widthPixels < real.heightPixels) == (pw < ph)) pw to ph else ph to pw
        val inches = DeviceMath.screenInches(portraitPair.first, portraitPair.second, real.xdpi, real.ydpi)
        val modes = d.supportedModes.filter { it.physicalWidth == pw && it.physicalHeight == ph }.ifEmpty { d.supportedModes.toList() }
        val rates = modes.map { it.refreshRate }.distinctBy { Math.round(it * 10) }.sorted()
        val hdr = d.hdrCapabilities?.supportedHdrTypes?.map { hdrName(it) }.orEmpty()
        ScreenInfo(
            widthPx = pw,
            heightPx = ph,
            windowWidthPx = ww,
            windowHeightPx = wh,
            densityDpi = ctx.resources.displayMetrics.densityDpi,
            inches = inches,
            refreshRate = d.refreshRate,
            supportedRates = rates,
            hdrTypes = hdr,
            isHdr = d.isHdr,
            wideColour = d.isWideColorGamut,
        )
    }.getOrNull()

    private fun hdrName(type: Int): String = when (type) {
        Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION -> "Dolby Vision"
        Display.HdrCapabilities.HDR_TYPE_HDR10 -> "HDR10"
        Display.HdrCapabilities.HDR_TYPE_HLG -> "HLG"
        Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS -> "HDR10+"
        else -> "Type $type"
    }

    @SuppressLint("HardwareIds", "MissingPermission")
    @Suppress("DEPRECATION")
    fun wifi(ctx: Context): WifiInfoBrief = runCatching {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val info = wm.connectionInfo
        val connected = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true || (info != null && info.networkId != -1)
        val mac = interfaceMac("wlan0") ?: DeviceMath.usableMac(info?.macAddress)
        if (!connected || info == null) WifiInfoBrief(false, null, null, null, mac)
        else WifiInfoBrief(
            connected = true,
            ssid = DeviceMath.cleanSsid(info.ssid),
            linkMbps = info.linkSpeed.takeIf { it > 0 },
            band = DeviceMath.wifiBand(info.frequency),
            mac = mac,
        )
    }.getOrDefault(WifiInfoBrief(false, null, null, null, null))

    private fun interfaceMac(name: String): String? = runCatching {
        DeviceMath.macFromBytes(NetworkInterface.getByName(name)?.hardwareAddress)
    }.getOrNull()

    fun String?.orUnknown(): String = this?.takeUnless { it.isBlank() || it == Build.UNKNOWN } ?: "Unknown"

    private fun String.capitalised(): String = replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
}
