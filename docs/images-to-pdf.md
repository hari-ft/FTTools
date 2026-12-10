# Images to PDF

An FTTools tool that combines photos into one PDF, one image per page, with a preview and options to keep the file small.

## Using it

1. Open **Images to PDF** from the FTTools home screen.
2. Tap **Add images** to pick photos with Android's photo picker, or **Browse files** to pick image files from any folder. You can add more at any time; the same image can be added twice.
3. The list shows each page with a thumbnail and its page number. Use the up and down arrows to change the order and the cross to remove a page. **Clear** empties the list.
4. Choose the options:
   - **Page size**: **A4** (default), **Letter**, or **Fit to image** (each page takes the shape of its photo).
   - **Margin**: **None**, **Small** (about 6 mm) or **Normal** (about 13 mm).
   - **Max image resolution** and **Image quality**, plus **Grayscale**: see [Reducing the file size](#reducing-the-file-size).
   - **File name**: starts as `FTTools-<date>-<time>`; `.pdf` is added for you.
5. Under the options, **Estimated size** shows roughly how big the PDF will be. It updates a moment after you change an option or the page list.
6. Tap **Create and preview PDF**. A progress bar shows each page being added; **Cancel** stops it.
7. The preview opens when the PDF is ready. Scroll through the pages; the header shows the page count, the actual file size and the earlier estimate. From there:
   - **Save** copies the PDF to `Documents/FTTools`; the button then becomes **Open**.
   - **Share** sends the PDF to any app, saved or not.
   - The cross closes the preview. The result card on the tool screen keeps **Save**, **Share**, **Preview** and **Make again**.
8. Changing any option, the page order or the page list throws the unsaved preview away; create it again to see the new result.

On A4 and Letter, landscape photos get a landscape page and portrait photos a portrait page, so every photo is as large as possible. Each photo is scaled to fit inside the margins and centred.

## Reducing the file size

Every image is stored in the PDF as a JPEG at the chosen resolution and quality, so the PDF is about the size of those JPEGs added together.

**Max image resolution** is the main lever. Halving the longest side makes an image roughly a quarter of the size.

| Choice | Limit |
|---|---|
| Original | No downscaling (up to 4096 px, to stay within memory) |
| 2400 px longest side | Sharp on screens and fine for print |
| 1600 px longest side (default) | Good for reading on phones and laptops |
| 1200 px longest side | Small files for email and forms |
| 300 DPI · print | Enough pixels for 300 dots per inch at the size the image is drawn on the page |
| 150 DPI · screen | 150 dots per inch at the drawn size |
| 100 DPI · smallest | 100 dots per inch at the drawn size |

DPI choices follow the page: on A4 with no margin a portrait photo is drawn about 21 × 28 cm, so 150 DPI gives about 1240 × 1653 px; bigger margins mean fewer pixels. Smaller images are never enlarged.

**Image quality** sets the JPEG quality: **Best** 92, **High** 85, **Medium** 75 (default), **Low** 60, **Smallest** 45. Lower numbers make smaller files with more visible blur around edges.

**Grayscale** turns every page black and white. It helps most with colourful photos; scanned text pages are already nearly grey.

### How the estimate works

A moment after the last change, the tool encodes up to six pages, spread evenly through the list, at the chosen settings in the background, averages them and multiplies by the page count, plus a little for the PDF structure. With six pages or fewer the estimate uses every page and is usually within a few KB of the real size. Results are remembered per image and setting, so switching back to an earlier setting is instant.

## Where PDFs go

`Documents/FTTools` in the phone's storage, after you tap **Save**. Files apps show it under Documents. An unsaved preview lives in the app's cache and is deleted when you change the options, make a new one or leave the tool.

## Limits

- Only one image is in memory at a time, so long documents are fine; very large photos are limited to 4096 px on their longest side.
- Transparent parts of PNG and WebP images become white.
- Only images are supported; text is not searchable in the PDF.

## Permissions

None. The photo picker and file browser grant access to the chosen images only, saving to Documents needs no permission on Android 10 and newer, and sharing an unsaved PDF goes through the app's file provider.

## How it works

Each image is decoded with `ImageDecoder`, which applies the photo's EXIF rotation, straight at the target size from `PdfLayout.targetPixels` so memory stays bounded. Grayscale and transparent images are drawn onto a white canvas, grayscale through a zero-saturation colour matrix. The bitmap is compressed to JPEG at the chosen quality.

`android.graphics.pdf.PdfDocument` re-compresses bitmaps losslessly, which makes photo PDFs several times bigger than their JPEGs, so the tool writes the PDF itself with `JpegPdfWriter`: each page is an image XObject whose stream is the JPEG bytes unchanged (`/DCTDecode`), a one-line content stream that places it, and a page object sized in points (1/72 inch). Pages are streamed to a file in `cache/shared/pdf/` as they are encoded, then the page tree, catalogue, cross-reference table and trailer are written at the end.

The preview opens that file with `android.graphics.pdf.PdfRenderer` and renders each page to a bitmap as it scrolls into view. **Save** copies the file into `Documents/FTTools` through `MediaStore.Files` with `IS_PENDING` set until the copy finishes. **Share** before saving uses a `FileProvider` URI for the cache file.

## Code

| File | Purpose |
|---|---|
| `pdf/PdfLayout.kt` | Page size, margin, quality and resolution options; page and image placement; target pixel size from DPI or pixel limit; estimate sampling and maths |
| `pdf/JpegPdfWriter.kt` | Minimal PDF writer that embeds JPEG images unchanged |
| `pdf/PdfMaker.kt` | Decoding, downscaling, grayscale, JPEG encoding, draft building, saving to Documents, open and share intents |
| `pdf/PdfPreviewDialog.kt` | Full-screen preview with `PdfRenderer`, size and page count, Save, Share and Open |
| `pdf/ImagesToPdfViewModel.kt` | Page list, options, debounced size estimate, build progress, draft and saved result |
| `pdf/ImagesToPdfScreen.kt` | Tool screen: add buttons, options and estimate, page list with reorder and remove, result card |

Unit tests in `app/src/test/java/com/pdns/switcher/pdf/` cover the layout and size maths and the PDF writer's structure and cross-reference offsets.
