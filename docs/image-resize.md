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
     - **Width and height**: type a width and height, and pick an **Aspect ratio** (see [Width and height](#width-and-height) below).
     - **Longest side**: 4096, 2048, 1600, 1280, 1080 or 720 px. Smaller images are not enlarged.
     - **Target file size**: a size in KB. The tool lowers JPEG or WebP quality step by step to the highest quality that fits, and shrinks the image when quality alone isn't enough. PNG is only shrunk.
   - With any other choice, **Max file size (KB)** is optional: the pixel size stays exactly as set and only JPEG or WebP quality is lowered to stay under it. For example, 150 × 200 with a 50 KB limit.
   - **Format**: **Same as original** (default), **JPEG**, **PNG** or **WebP**. HEIC and other formats that Android can't write become JPEG.
   - **Quality** (JPEG and WebP): 90 by default. In target size mode it's the highest quality the tool will try.
   - **Remove location and camera details**: on by default.
5. Optionally tap **Preview output** to see the real result before saving (see [Output preview](#output-preview)).
6. Tap **Process and save**. Each image then shows **Before** and **After** sizes and resolutions, the saved file name, and a note such as "Lossless clean".
7. **Share all** sends every saved image to any app. **Run again** processes the list again with the current options.

## Width and height

**Aspect ratio** decides how the two fields work together:

- **Keep original** (default): typing a width fills in the height from the first image's shape, and the other way round. Every image keeps its own shape and fits inside the width × height box, so nothing is cropped or padded.
- **Custom size**: type the width and height you need, for example 150 × 200 for an exam or job application photo. The ratio is worked out from what you type (3:4 here), and a matching preset (1:1, 4:5, 4:3, 3:2, 16:9, 9:16) is highlighted. Tapping a preset keeps the side you typed and fills in the other. With neither typed, each image is framed at its own resolution.

Under the fields the tool shows the output size and its ratio for the first image, for example `1080 × 1350 px · ratio 4:5`.

When the output ratio differs from an image's own ratio (custom or free), **When the shape differs** chooses what happens:

- **Crop to fill** (default): the image is scaled to cover the frame and the overflow is cut off.
- **Fit inside**: the whole image is scaled to fit and the rest of the frame is filled with **White**, **Black** or **Transparent**. Transparent only works for PNG and WebP output; JPEG output is filled with white.
- **Stretch**: the image is squashed to exactly the typed size.

For crop and fit inside, a frame of the output shape shows the first image. Drag the picture inside it to choose which part is kept (crop) or where it sits (fit inside), or tap **Left / Center / Right** and **Top / Middle / Bottom**. The position is stored as a fraction from 0 to 1 on each axis (0.5 is centred), so with several images the same relative position is used for each one, whatever its size.

## Output preview

**Preview output** runs the real processing for one image with the current options, without saving anything, and shows the result scaled down to fit the screen with its final pixel size, file size and format. With several images, **Previous** and **Next** step through them. The file size is the exact encoded size, except it says "about" when photo details will still be copied into a JPEG or a rotation flag written back, which add a few bytes. In target size mode the preview runs the same quality search, so it can take a moment.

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

Details are read with `BitmapFactory` (size only) and the platform `android.media.ExifInterface`. Lossless cleaning walks the JPEG's segments: it keeps the start marker, every segment except APP1 (EXIF and XMP) and APP13 (IPTC/Photoshop), keeps ICC colour profiles in APP2, copies the compressed picture data of every scan as it is, and stops at the end marker. When the original EXIF orientation wasn't normal, `ExifInterface` writes only the orientation tag into the output file. Re-encoding uses `ImageDecoder`, which applies the EXIF rotation and decodes straight at the target size, then `Bitmap.compress`. When the output ratio differs, the image is decoded at the scale that covers (crop) or fits (fit inside) the frame, and `ImageMath.placement` turns the alignment fractions into a source rectangle (crop) or destination rectangle (fit inside) that is drawn onto a new bitmap of the frame size with filtering. Target size mode binary-searches the quality between 20 and the chosen quality, then scales the image by the square root of the size ratio and tries again, up to 8 times. Results are written to the app's cache and copied into the gallery through `MediaStore` with `IS_PENDING` set until the copy finishes.

## Code

| File | Purpose |
|---|---|
| `images/ImageMath.kt` | Options, size maths, aspect ratio choice, crop and pad rectangles from alignment, quality search, plan choice, file names (plain Kotlin, unit tested) |
| `images/JpegStrip.kt` | Lossless JPEG metadata removal on a byte array (plain Kotlin, unit tested) |
| `images/ImageTools.kt` | Reading details, decoding, encoding, EXIF copy, orientation write-back, saving and sharing |
| `images/ImageResizeViewModel.kt` | Image list, options, processing progress, results and output preview |
| `images/ImageFraming.kt` | Width and height controls, ratio presets, drag-to-align frame and the output preview dialog |
| `images/ImageResizeScreen.kt` | Tool screen: pick buttons, options, per-image details and before/after |
| `images/ImageControls.kt` | Thumbnail and dropdown composables, also used by Images to PDF |
