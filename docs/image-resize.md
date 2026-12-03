# Image resize

An FTTools tool that resizes photos, changes their format, and removes the location and camera details hidden inside them.

## Using it

1. Open **Image resize** from the FTTools home screen, or share one or more photos to FTTools from your gallery.
2. Tap **Select images** to use the photo picker, or **Browse files** to pick image files from any folder.
3. Each image shows its file name, file size, resolution, format, and any private details found in it:
   - **Location** (latitude and longitude), shown in red because it reveals where the photo was taken.
   - **Camera** make and model.
   - **Date taken**.

   The summary card at the top says how many of the images contain a location.
4. Choose the options:
   - **Size**:
     - **Keep original size**.
     - **Percentage**: a slider from 10% to 100%.
     - **Width and height**: type a width or height. With the lock on (default), the other side follows the first image's shape and every image fits inside that box keeping its own shape. With the lock off, images are stretched to exactly that size.
     - **Longest side**: 4096, 2048, 1600, 1280, 1080 or 720 px. Smaller images are not enlarged.
     - **Target file size**: a size in KB. The tool lowers JPEG or WebP quality step by step to the highest quality that fits, and shrinks the image when quality alone isn't enough. PNG is only shrunk.
   - **Format**: **Same as original** (default), **JPEG**, **PNG** or **WebP**. HEIC and other formats that Android can't write become JPEG.
   - **Quality** (JPEG and WebP): 90 by default. In target size mode it's the highest quality the tool will try.
   - **Remove location and camera details**: on by default.
5. Tap **Process and save**. Each image then shows **Before** and **After** sizes and resolutions, the saved file name, and a note such as "Lossless clean".
6. **Share all** sends every saved image to any app. **Run again** processes the list again with the current options.

## Lossless cleaning

With **Keep original size**, **Same as original** and removal on, JPEG photos are cleaned without re-compressing: the picture data is copied byte for byte and only the metadata blocks are left out, so there is no quality loss. If the photo was stored sideways with a rotation flag, just that flag is written back so it still shows the right way up. Other formats, and any resize or format change, are re-encoded; re-encoded images are saved upright and carry no metadata.

With removal off, re-encoded JPEGs get the original details copied back (except rotation and size, which no longer apply). PNG and WebP output can't keep them. With **Keep original size**, **Same as original** and removal off, the photo is saved unchanged.

## Where edited images go

`Pictures/FTTools/Edited` in the gallery. Each file keeps its original name with `-edited` added, for example `IMG_1234-edited.jpg`. The originals are never changed.

## Limits

- Android hides the location of photos from apps that don't hold the media location permission, so a photo may show no location even when it has one. The saved copy doesn't have it either way.
- Only standard photo metadata (EXIF, XMP and IPTC) is shown and removed. Lossless cleaning also drops data stored after the end of the JPEG, such as Samsung motion photo clips.
- Very large images are limited to 40 megapixels when re-encoded.
- Target file size may not be reachable for tiny targets; the note then says it couldn't get under the target.

## Permissions

None needed. The photo picker, file browser and sharing grant access to the chosen images only, and saving to the gallery needs no permission on Android 10 and newer. If the app declares the media location permission, the tool offers an **Allow** button so it can read and show locations.

## How it works

Details are read with `BitmapFactory` (size only) and the platform `android.media.ExifInterface`. Lossless cleaning walks the JPEG's segments: it keeps the start marker, every segment except APP1 (EXIF and XMP) and APP13 (IPTC/Photoshop), keeps ICC colour profiles in APP2, copies the compressed picture data of every scan as it is, and stops at the end marker. When the original EXIF orientation wasn't normal, `ExifInterface` writes only the orientation tag into the output file. Re-encoding uses `ImageDecoder`, which applies the EXIF rotation and decodes straight at the target size, then `Bitmap.compress`. Target size mode binary-searches the quality between 20 and the chosen quality, then scales the image by the square root of the size ratio and tries again, up to 8 times. Results are written to the app's cache and copied into the gallery through `MediaStore` with `IS_PENDING` set until the copy finishes.

## Code

| File | Purpose |
|---|---|
| `images/ImageMath.kt` | Options, size maths, aspect ratio, quality search, plan choice, file names (plain Kotlin, unit tested) |
| `images/JpegStrip.kt` | Lossless JPEG metadata removal on a byte array (plain Kotlin, unit tested) |
| `images/ImageTools.kt` | Reading details, decoding, encoding, EXIF copy, orientation write-back, saving and sharing |
| `images/ImageResizeViewModel.kt` | Image list, options, processing progress and results |
| `images/ImageResizeScreen.kt` | Tool screen: pick buttons, options, per-image details and before/after |
| `images/ImageControls.kt` | Thumbnail and dropdown composables, also used by Images to PDF |
