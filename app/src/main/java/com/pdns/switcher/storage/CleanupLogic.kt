package com.pdns.switcher.storage

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class FileCategory(val label: String) {
    Images("Images"),
    Videos("Videos"),
    Audio("Audio"),
    Documents("Documents"),
    Apks("APKs"),
    Archives("Archives"),
    Other("Other"),
}

enum class SizeThreshold(val bytes: Long, val label: String) {
    Mb10(10L * 1024 * 1024, "10 MB"),
    Mb50(50L * 1024 * 1024, "50 MB"),
    Mb100(100L * 1024 * 1024, "100 MB"),
    Mb500(500L * 1024 * 1024, "500 MB"),
}

enum class KeepRule(val label: String) {
    Oldest("Keep oldest"),
    Newest("Keep newest"),
    Camera("Keep the one in DCIM/Camera"),
}

data class KeepCandidate(val path: String, val modified: Long)

object CleanupLogic {
    private val imageExt = setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "gif", "bmp", "avif", "dng", "raw", "tif", "tiff")
    private val videoExt = setOf("mp4", "mkv", "mov", "avi", "3gp", "3gpp", "webm", "m4v", "ts", "flv", "wmv", "mpg", "mpeg")
    private val audioExt = setOf("mp3", "m4a", "aac", "wav", "ogg", "oga", "opus", "flac", "amr", "wma", "mid", "midi", "3ga")
    private val documentExt = setOf(
        "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp", "txt", "rtf", "csv", "epub", "md", "json", "xml", "html", "htm", "vcf",
    )
    private val apkExt = setOf("apk", "apks", "xapk", "apkm", "aab")
    private val archiveExt = setOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "zst", "iso", "obb", "img")
    private val duplicatePhotoExt = setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "gif")

    private val dateFormat = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US)

    const val QUICK_HASH_BYTES = 64 * 1024
    const val SIMILAR_MAX_DISTANCE = 6
    const val MAIN_FOLDER = "Main storage"
    const val WHATSAPP_FOLDER = "WhatsApp"

    fun extension(name: String): String {
        val dot = name.lastIndexOf('.')
        return if (dot <= 0 || dot == name.lastIndex) "" else name.substring(dot + 1).lowercase(Locale.ROOT)
    }

    fun categoryOf(name: String): FileCategory = when (extension(name)) {
        in imageExt -> FileCategory.Images
        in videoExt -> FileCategory.Videos
        in audioExt -> FileCategory.Audio
        in documentExt -> FileCategory.Documents
        in apkExt -> FileCategory.Apks
        in archiveExt -> FileCategory.Archives
        else -> FileCategory.Other
    }

    fun isDuplicateCandidate(name: String): Boolean = extension(name) in duplicatePhotoExt

    fun formatSize(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val units = listOf("KB", "MB", "GB", "TB")
        var value = bytes / 1024.0
        var unit = 0
        while (value >= 1024 && unit < units.lastIndex) {
            value /= 1024
            unit++
        }
        val text = if (value >= 100 || unit == 0) String.format(Locale.US, "%.0f", value) else String.format(Locale.US, "%.1f", value)
        return "$text ${units[unit]}"
    }

    fun formatDate(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        dateFormat.format(Instant.ofEpochMilli(millis).atZone(zone))

    fun normalisedRelative(relativePath: String): String = relativePath.replace('\\', '/').trim('/')

    fun isSkippedDirectory(relativePath: String, name: String): Boolean {
        val rel = normalisedRelative(relativePath).lowercase(Locale.ROOT)
        return rel == "android/data" || rel == "android/obb" || name.equals(".thumbnails", ignoreCase = true)
    }

    fun isSkippedFile(name: String): Boolean = name.startsWith(".trashed-") || name.startsWith(".pending-")

    fun topLevelFolder(relativePath: String): String {
        val parts = normalisedRelative(relativePath).split('/').filter { it.isNotEmpty() }
        if (parts.size <= 1) return MAIN_FOLDER
        if (parts.size >= 3 && parts[0].equals("Android", true) && parts[1].equals("media", true)) {
            val pkg = parts[2]
            return when {
                pkg.equals("com.whatsapp", true) -> WHATSAPP_FOLDER
                pkg.equals("com.whatsapp.w4b", true) -> "WhatsApp Business"
                else -> "Android/media/$pkg"
            }
        }
        if (parts[0].equals("WhatsApp", true)) return WHATSAPP_FOLDER
        return parts[0]
    }

    fun folderOf(relativePath: String): String {
        val rel = normalisedRelative(relativePath)
        val slash = rel.lastIndexOf('/')
        return if (slash < 0) "" else rel.substring(0, slash)
    }

    fun greyscale(argb: Int): Int {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return (r * 299 + g * 587 + b * 114) / 1000
    }

    fun dHash(grey: IntArray, width: Int = 9, height: Int = 8): Long {
        require(width == 9 && height == 8 && grey.size == width * height) { "dHash needs a 9x8 greyscale image" }
        var hash = 0L
        var bit = 0
        for (y in 0 until height) {
            for (x in 0 until width - 1) {
                val left = grey[y * width + x]
                val right = grey[y * width + x + 1]
                if (left > right) hash = hash or (1L shl bit)
                bit++
            }
        }
        return hash
    }

    fun dHashFromArgb(argb: IntArray): Long = dHash(IntArray(argb.size) { greyscale(argb[it]) })

    fun hamming(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

    fun groupWithUnionFind(count: Int, pairs: Sequence<Pair<Int, Int>>): List<List<Int>> {
        val parent = IntArray(count) { it }
        fun find(i: Int): Int {
            var root = i
            while (parent[root] != root) root = parent[root]
            var node = i
            while (parent[node] != root) {
                val next = parent[node]
                parent[node] = root
                node = next
            }
            return root
        }
        pairs.forEach { (a, b) ->
            val ra = find(a)
            val rb = find(b)
            if (ra != rb) parent[maxOf(ra, rb)] = minOf(ra, rb)
        }
        return (0 until count).groupBy { find(it) }.values.filter { it.size > 1 }.map { it.sorted() }.sortedBy { it.first() }
    }

    fun similarGroups(hashes: List<Long>, maxDistance: Int = SIMILAR_MAX_DISTANCE): List<List<Int>> {
        val bands = maxDistance + 1
        val pairs = sequence {
            val seen = HashSet<Long>()
            for (band in 0 until bands) {
                val start = band * 64 / bands
                val end = (band + 1) * 64 / bands
                val width = end - start
                val mask = if (width == 64) -1L else (1L shl width) - 1
                val buckets = HashMap<Long, MutableList<Int>>()
                hashes.forEachIndexed { i, h -> buckets.getOrPut((h ushr start) and mask) { mutableListOf() }.add(i) }
                for (bucket in buckets.values) {
                    if (bucket.size < 2) continue
                    for (x in 0 until bucket.size) {
                        for (y in x + 1 until bucket.size) {
                            val a = bucket[x]
                            val b = bucket[y]
                            val key = a.toLong() * hashes.size + b
                            if (key in seen) continue
                            seen.add(key)
                            if (hamming(hashes[a], hashes[b]) <= maxDistance) yield(a to b)
                        }
                    }
                }
            }
        }
        return groupWithUnionFind(hashes.size, pairs)
    }

    fun isCameraPath(path: String): Boolean = path.replace('\\', '/').contains("/DCIM/Camera/", ignoreCase = true)

    fun chooseKeeper(candidates: List<KeepCandidate>, rule: KeepRule): Int {
        require(candidates.isNotEmpty())
        val oldestFirst = compareBy<IndexedValue<KeepCandidate>>({ it.value.modified }, { it.value.path })
        val newestFirst = compareByDescending<IndexedValue<KeepCandidate>> { it.value.modified }.thenBy { it.value.path }
        val indexed = candidates.withIndex().toList()
        return when (rule) {
            KeepRule.Oldest -> indexed.minWith(oldestFirst).index
            KeepRule.Newest -> indexed.minWith(newestFirst).index
            KeepRule.Camera -> {
                val camera = indexed.filter { isCameraPath(it.value.path) }
                (camera.ifEmpty { indexed }).minWith(oldestFirst).index
            }
        }
    }

    fun <T> groupExactDuplicates(
        items: List<T>,
        sizeOf: (T) -> Long,
        quickHash: (T) -> String?,
        fullHash: (T) -> String?,
        quickBytes: Int = QUICK_HASH_BYTES,
    ): List<List<T>> {
        val result = mutableListOf<List<T>>()
        val bySize = items.groupBy(sizeOf).filter { it.value.size > 1 && it.key > 0 }
        for ((size, sameSize) in bySize.entries.sortedByDescending { it.key }) {
            val byQuick = sameSize.mapNotNull { item -> quickHash(item)?.let { it to item } }
                .groupBy({ it.first }, { it.second })
                .values.filter { it.size > 1 }
            for (quickGroup in byQuick) {
                if (size <= quickBytes) {
                    result.add(quickGroup)
                    continue
                }
                quickGroup.mapNotNull { item -> fullHash(item)?.let { it to item } }
                    .groupBy({ it.first }, { it.second })
                    .values.filter { it.size > 1 }
                    .forEach { result.add(it) }
            }
        }
        return result
    }
}
