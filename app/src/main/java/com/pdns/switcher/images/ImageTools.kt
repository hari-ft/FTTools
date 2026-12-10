package com.pdns.switcher.images

import android.Manifest
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.lang.reflect.Modifier
import java.util.Locale

data class ImageDetails(
    val uri: Uri,
    val name: String,
    val sizeBytes: Long?,
    val dims: Dims?,
    val mime: String?,
    val location: Pair<Double, Double>?,
    val make: String?,
    val model: String?,
    val dateTaken: String?,
    val orientation: Int,
) {
    val formatLabel: String
        get() = when (mime?.lowercase(Locale.ROOT)) {
            null -> "Unknown"
            "image/jpeg", "image/jpg", "image/pjpeg" -> "JPEG"
            "image/png" -> "PNG"
            "image/webp" -> "WebP"
            "image/heic", "image/heif" -> "HEIC"
            "image/gif" -> "GIF"
            else -> mime.substringAfter('/').uppercase(Locale.ROOT)
        }

    val camera: String?
        get() {
            val m = make.orEmpty()
            val mod = model.orEmpty()
            val text = if (mod.startsWith(m, ignoreCase = true)) mod else "$m $mod"
            return text.trim().ifEmpty { null }
        }

    val hasPrivateDetails: Boolean get() = location != null || camera != null || dateTaken != null
}

data class ImageResult(
    val savedUri: Uri,
    val savedName: String,
    val beforeDims: Dims?,
    val beforeBytes: Long?,
    val afterDims: Dims?,
    val afterBytes: Long,
    val plan: ProcessPlan,
    val note: String?,
)

data class OutputPreview(
    val image: Bitmap,
    val dims: Dims?,
    val bytes: Long,
    val formatLabel: String,
    val sizeIsEstimate: Boolean,
    val note: String?,
)

object ImageTools {
    val FOLDER = "${Environment.DIRECTORY_PICTURES}/FTTools/Edited"
    private const val MAX_DECODE_PIXELS = 40_000_000L
    private const val MAX_TARGET_PASSES = 8

    private val excludedTags = setOf(
        "Orientation", "ImageWidth", "ImageLength", "PixelXDimension", "PixelYDimension",
        "ThumbnailImageLength", "ThumbnailImageWidth", "ThumbnailOrientation",
        "JPEGInterchangeFormat", "JPEGInterchangeFormatLength", "StripOffsets", "StripByteCounts",
        "RowsPerStrip", "Compression", "BitsPerSample", "PhotometricInterpretation", "SamplesPerPixel",
        "PlanarConfiguration", "YCbCrSubSampling", "YCbCrPositioning", "NewSubfileType", "SubfileType",
    )

    private val copyableTags: List<String> by lazy {
        ExifInterface::class.java.fields
            .filter { it.name.startsWith("TAG_") && it.type == String::class.java && Modifier.isStatic(it.modifiers) }
            .mapNotNull { runCatching { it.get(null) as? String }.getOrNull() }
            .distinct()
            .filterNot { it in excludedTags }
    }

    fun canReadLocation(ctx: Context): Boolean =
        ctx.checkSelfPermission(Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun declaresLocationPermission(ctx: Context): Boolean = runCatching {
        ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.GET_PERMISSIONS)
            .requestedPermissions?.contains(Manifest.permission.ACCESS_MEDIA_LOCATION) == true
    }.getOrDefault(false)

    fun readDetails(ctx: Context, uri: Uri): ImageDetails {
        val resolver = ctx.contentResolver
        val (name, size) = nameAndSize(resolver, uri)
        val mime = resolver.getType(uri)?.takeIf { it.startsWith("image/") } ?: mimeFromName(name)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openInput(ctx, uri).use { BitmapFactory.decodeStream(it, null, bounds) }
        val exif = runCatching { openInput(ctx, uri).use { ExifInterface(it) } }.getOrNull()
        val orientation = exif?.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            ?: ExifInterface.ORIENTATION_NORMAL
        val raw = if (bounds.outWidth > 0 && bounds.outHeight > 0) Dims(bounds.outWidth, bounds.outHeight) else null
        val dims = raw?.let { if (swapsSides(orientation)) Dims(it.height, it.width) else it }
        val latLong = FloatArray(2)
        val location = if (exif?.getLatLong(latLong) == true && !(latLong[0] == 0f && latLong[1] == 0f)) {
            latLong[0].toDouble() to latLong[1].toDouble()
        } else {
            null
        }
        return ImageDetails(
            uri = uri,
            name = name,
            sizeBytes = size,
            dims = dims,
            mime = mime,
            location = location,
            make = exif?.getAttribute(ExifInterface.TAG_MAKE)?.trim()?.ifEmpty { null },
            model = exif?.getAttribute(ExifInterface.TAG_MODEL)?.trim()?.ifEmpty { null },
            dateTaken = (exif?.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) ?: exif?.getAttribute(ExifInterface.TAG_DATETIME))
                ?.trim()?.ifEmpty { null },
            orientation = orientation,
        )
    }

    fun process(ctx: Context, details: ImageDetails, options: ResizeOptions): ImageResult {
        val workDir = File(ctx.cacheDir, "image-edit").apply { mkdirs() }
        val tmp = File(workDir, "out-${System.nanoTime()}")
        try {
            val plan = ImageMath.plan(details.mime, options)
            val outcome = when (plan) {
                ProcessPlan.Copy -> copyOriginal(ctx, details, tmp)
                ProcessPlan.LosslessStrip -> stripLossless(ctx, details, tmp) ?: reEncode(ctx, details, options, tmp)
                ProcessPlan.ReEncode -> reEncode(ctx, details, options, tmp)
            }
            val savedName = ImageMath.editedName(details.name, outcome.extension)
            val savedUri = saveToGallery(ctx, tmp, savedName, outcome.mime)
            return ImageResult(
                savedUri = savedUri,
                savedName = savedName,
                beforeDims = details.dims,
                beforeBytes = details.sizeBytes,
                afterDims = outcome.dims,
                afterBytes = tmp.length(),
                plan = outcome.plan,
                note = outcome.note,
            )
        } finally {
            tmp.delete()
        }
    }

    fun preview(ctx: Context, details: ImageDetails, options: ResizeOptions, displayLongest: Int = 1280): OutputPreview {
        val plan = ImageMath.plan(details.mime, options)
        if (plan != ProcessPlan.ReEncode) {
            val original = openInput(ctx, details.uri).use { it.readBytes() }
            val kept = if (plan == ProcessPlan.Copy) original else runCatching { JpegStrip.strip(original) }.getOrNull()
            if (kept != null) {
                return OutputPreview(
                    image = decodeForDisplay(ctx, details.uri, displayLongest),
                    dims = details.dims,
                    bytes = kept.size.toLong(),
                    formatLabel = if (plan == ProcessPlan.Copy) details.formatLabel else EncodedFormat.Jpeg.label,
                    sizeIsEstimate = plan == ProcessPlan.LosslessStrip &&
                        details.orientation != ExifInterface.ORIENTATION_NORMAL &&
                        details.orientation != ExifInterface.ORIENTATION_UNDEFINED,
                    note = if (plan == ProcessPlan.Copy) "Copied unchanged" else "Lossless clean, pixels untouched",
                )
            }
        }
        val rendered = render(ctx, details, options, displayLongest)
        return OutputPreview(
            image = rendered.display!!,
            dims = rendered.dims,
            bytes = rendered.bytes.size.toLong(),
            formatLabel = rendered.format.label,
            sizeIsEstimate = !options.removeDetails && rendered.format == EncodedFormat.Jpeg,
            note = rendered.note,
        )
    }

    fun share(ctx: Context, uris: List<Uri>) {
        if (uris.isEmpty()) return
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first())
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
        intent.setType("image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(intent, "Share images").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private class Outcome(val mime: String, val extension: String, val dims: Dims?, val plan: ProcessPlan, val note: String?)

    private fun copyOriginal(ctx: Context, details: ImageDetails, tmp: File): Outcome {
        openInput(ctx, details.uri).use { input -> tmp.outputStream().use { input.copyTo(it) } }
        val mime = details.mime ?: "image/jpeg"
        return Outcome(mime, extensionOf(details.name, mime), details.dims, ProcessPlan.Copy, "Copied unchanged")
    }

    private fun stripLossless(ctx: Context, details: ImageDetails, tmp: File): Outcome? {
        val bytes = openInput(ctx, details.uri).use { it.readBytes() }
        val stripped = runCatching { JpegStrip.strip(bytes) }.getOrNull() ?: return null
        tmp.writeBytes(stripped)
        if (details.orientation != ExifInterface.ORIENTATION_NORMAL && details.orientation != ExifInterface.ORIENTATION_UNDEFINED) {
            ExifInterface(tmp.path).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, details.orientation.toString())
                saveAttributes()
            }
        }
        return Outcome(EncodedFormat.Jpeg.mime, extensionOf(details.name, EncodedFormat.Jpeg.mime), details.dims, ProcessPlan.LosslessStrip, "Lossless clean, pixels untouched")
    }

    private class Rendered(val bytes: ByteArray, val format: EncodedFormat, val dims: Dims, val note: String?, val display: Bitmap?)

    private fun reEncode(ctx: Context, details: ImageDetails, options: ResizeOptions, tmp: File): Outcome {
        val rendered = render(ctx, details, options, null)
        tmp.writeBytes(rendered.bytes)
        if (!options.removeDetails && rendered.format == EncodedFormat.Jpeg) copyExif(ctx, details, tmp)
        return Outcome(rendered.format.mime, rendered.format.extension, rendered.dims, ProcessPlan.ReEncode, rendered.note)
    }

    private fun render(ctx: Context, details: ImageDetails, options: ResizeOptions, displayLongest: Int?): Rendered {
        val format = ImageMath.resolveFormat(options.format, details.mime)
        val src = details.dims
        val frame = src?.let { ImageMath.capPixels(ImageMath.targetDims(it, options), MAX_DECODE_PIXELS) }
        val framing = if (src != null && frame != null && ImageMath.framed(src, options)) src to frame else null
        val wanted = framing?.let { (from, to) -> ImageMath.capPixels(ImageMath.decodeDims(from, to, options.fit), MAX_DECODE_PIXELS) } ?: frame
        var bitmap = decode(ctx, details, wanted)
        if (framing != null) bitmap = frameBitmap(bitmap, framing.second, options, format)
        if (format == EncodedFormat.Jpeg && bitmap.hasAlpha()) bitmap = flattenOnWhite(bitmap)
        var note: String? = null
        val bytes: ByteArray
        val limitKb = ImageMath.sizeLimitKb(options)
        val mayShrink = options.mode == SizeMode.TargetSize
        if (limitKb != null) {
            val target = limitKb * 1024L
            var best: ByteArray? = null
            var pass = 0
            while (true) {
                val current = bitmap
                val found: ByteArray? = if (format.lossy) {
                    val cache = HashMap<Int, ByteArray>()
                    val high = options.quality.coerceAtLeast(ImageMath.MIN_SEARCH_QUALITY)
                    val q = ImageMath.bestQuality(target, ImageMath.MIN_SEARCH_QUALITY, high) { quality ->
                        cache.getOrPut(quality) { encode(current, format, quality) }.size.toLong()
                    }
                    if (q != null) cache.getValue(q) else {
                        best = cache[ImageMath.MIN_SEARCH_QUALITY] ?: encode(current, format, ImageMath.MIN_SEARCH_QUALITY)
                        null
                    }
                } else {
                    val encoded = encode(current, format, 100)
                    if (encoded.size <= target) encoded else {
                        best = encoded
                        null
                    }
                }
                if (found != null) {
                    best = found
                    break
                }
                if (!mayShrink) {
                    note = if (format.lossy) "Couldn't get under $limitKb KB at this size; lowest quality used" else "PNG can't be made smaller than this at this size; choose JPEG or WebP to reach $limitKb KB"
                    break
                }
                pass++
                val factor = ImageMath.shrinkFactor(best!!.size.toLong(), target)
                val next = ImageMath.scaled(Dims(current.width, current.height), factor)
                if (pass >= MAX_TARGET_PASSES || next.longest < 32) {
                    note = "Couldn't get under $limitKb KB; this is the smallest it went"
                    break
                }
                bitmap = Bitmap.createScaledBitmap(current, next.width, next.height, true)
                if (bitmap !== current) current.recycle()
            }
            bytes = best ?: encode(bitmap, format, ImageMath.MIN_SEARCH_QUALITY)
            if (pass > 0 && note == null) note = "Scaled down to reach $limitKb KB"
        } else {
            bytes = encode(bitmap, format, options.quality)
        }
        val outDims = Dims(bitmap.width, bitmap.height)
        val display = displayLongest?.let { displayCopy(bitmap, it) }
        bitmap.recycle()
        if (!options.removeDetails && format != EncodedFormat.Jpeg) {
            note = listOfNotNull(note, "Photo details are only kept for JPEG output").joinToString(". ")
        }
        return Rendered(bytes, format, outDims, note, display)
    }

    private fun decode(ctx: Context, details: ImageDetails, wanted: Dims?): Bitmap {
        val src = details.dims
        val source = ImageDecoder.createSource(ctx.contentResolver, details.uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val actual = Dims(info.size.width, info.size.height)
            val target = when {
                wanted == null -> ImageMath.capPixels(actual, MAX_DECODE_PIXELS)
                src != null && src != actual && src.width == actual.height && src.height == actual.width -> Dims(wanted.height, wanted.width)
                else -> wanted
            }
            if (target != actual) decoder.setTargetSize(target.width, target.height)
        }
    }

    private fun frameBitmap(bitmap: Bitmap, frame: Dims, options: ResizeOptions, format: EncodedFormat): Bitmap {
        val out = Bitmap.createBitmap(frame.width, frame.height, Bitmap.Config.ARGB_8888)
        val place = ImageMath.placement(Dims(bitmap.width, bitmap.height), frame, options.fit, options.align)
        Canvas(out).apply {
            if (options.fit == FitMode.Pad) {
                when (ImageMath.padColorFor(options.padColor, format)) {
                    PadColor.White -> drawColor(Color.WHITE)
                    PadColor.Black -> drawColor(Color.BLACK)
                    PadColor.Transparent -> Unit
                }
            }
            drawBitmap(bitmap, place.source.toRect(), place.destination.toRect(), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        bitmap.recycle()
        return out
    }

    private fun PixelRect.toRect(): Rect = Rect(left, top, right, bottom)

    private fun displayCopy(bitmap: Bitmap, longest: Int): Bitmap {
        val size = ImageMath.longestSide(Dims(bitmap.width, bitmap.height), longest)
        return if (size.width == bitmap.width && size.height == bitmap.height) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            Bitmap.createScaledBitmap(bitmap, size.width, size.height, true)
        }
    }

    private fun decodeForDisplay(ctx: Context, uri: Uri, longest: Int): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val size = ImageMath.longestSide(Dims(info.size.width, info.size.height), longest)
            if (size.width != info.size.width || size.height != info.size.height) decoder.setTargetSize(size.width, size.height)
        }

    private fun flattenOnWhite(bitmap: Bitmap): Bitmap {
        val flat = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        Canvas(flat).apply {
            drawColor(Color.WHITE)
            drawBitmap(bitmap, 0f, 0f, null)
        }
        bitmap.recycle()
        return flat
    }

    private fun encode(bitmap: Bitmap, format: EncodedFormat, quality: Int): ByteArray {
        val compress = when (format) {
            EncodedFormat.Jpeg -> Bitmap.CompressFormat.JPEG
            EncodedFormat.Png -> Bitmap.CompressFormat.PNG
            EncodedFormat.WebP -> webpFormat()
        }
        return ByteArrayOutputStream().also { bitmap.compress(compress, quality.coerceIn(1, 100), it) }.toByteArray()
    }

    @Suppress("DEPRECATION")
    private fun webpFormat(): Bitmap.CompressFormat =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP

    private fun copyExif(ctx: Context, details: ImageDetails, tmp: File) {
        val original = runCatching { openInput(ctx, details.uri).use { ExifInterface(it) } }.getOrNull() ?: return
        val out = ExifInterface(tmp.path)
        var changed = false
        copyableTags.forEach { tag ->
            val value = original.getAttribute(tag) ?: return@forEach
            runCatching {
                out.setAttribute(tag, value)
                changed = true
            }
        }
        if (changed) runCatching { out.saveAttributes() }
    }

    private fun saveToGallery(ctx: Context, file: File, displayName: String, mime: String): Uri {
        val resolver = ctx.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, mime)
            put(MediaStore.Images.Media.RELATIVE_PATH, FOLDER)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: throw IllegalStateException("Couldn't save to the gallery")
        try {
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                ?: throw IllegalStateException("Couldn't save to the gallery")
            resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return uri
    }

    private fun readableUri(ctx: Context, uri: Uri): Uri =
        if (uri.authority == MediaStore.AUTHORITY && uri.pathSegments.none { it.startsWith("picker") } && canReadLocation(ctx)) {
            runCatching { MediaStore.setRequireOriginal(uri) }.getOrDefault(uri)
        } else {
            uri
        }

    private fun openInput(ctx: Context, uri: Uri): InputStream {
        val resolver = ctx.contentResolver
        val original = readableUri(ctx, uri)
        if (original != uri) {
            runCatching { resolver.openInputStream(original) }.getOrNull()?.let { return it }
        }
        return resolver.openInputStream(uri) ?: throw IllegalStateException("Can't open this image")
    }

    private fun swapsSides(orientation: Int): Boolean = orientation in setOf(
        ExifInterface.ORIENTATION_TRANSPOSE,
        ExifInterface.ORIENTATION_ROTATE_90,
        ExifInterface.ORIENTATION_TRANSVERSE,
        ExifInterface.ORIENTATION_ROTATE_270,
    )

    private fun extensionOf(name: String, mime: String): String =
        name.substringAfterLast('.', "").lowercase(Locale.ROOT).takeIf { it.isNotEmpty() && it.length <= 5 }
            ?: MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
            ?: "jpg"

    private fun mimeFromName(name: String): String? =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase(Locale.ROOT))

    private fun nameAndSize(resolver: ContentResolver, uri: Uri): Pair<String, Long?> =
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (!c.moveToFirst()) null
                else (c.getString(0) ?: "image") to (if (c.isNull(1)) null else c.getLong(1))
            }
        }.getOrNull() ?: ((uri.lastPathSegment ?: "image") to null)
}
