# Images to PDF

An FTTools tool that combines photos into one PDF, one image per page.

## Using it

1. Open **Images to PDF** from the FTTools home screen.
2. Tap **Add images** to pick photos with Android's photo picker, or **Browse files** to pick image files from any folder. You can add more at any time; the same image can be added twice.
3. The list shows each page with a thumbnail and its page number. Use the up and down arrows to change the order and the cross to remove a page. **Clear** empties the list.
4. Choose the options:
   - **Page size**: **A4** (default), **Letter**, or **Fit to image** (each page takes the shape of its photo).
   - **Margin**: **None**, **Small** (about 6 mm) or **Normal** (about 13 mm).
   - **Quality**: **High**, **Medium** (default) or **Small**. Lower quality makes a smaller file.
   - **File name**: starts as `FTTools-<date>-<time>`; `.pdf` is added for you.
5. Tap **Create PDF**. A progress bar shows each page being added; **Cancel** stops it.
6. When it's done, the card shows the file name, page count and file size. **Open** shows it in your PDF viewer and **Share** sends it to any app.

On A4 and Letter, landscape photos get a landscape page and portrait photos a portrait page, so every photo is as large as possible. Each photo is scaled to fit inside the margins and centred.

## Where PDFs go

`Documents/FTTools` in the phone's storage. Files apps show it under Documents.

## Quality levels

| Quality | Longest edge of each image | JPEG quality |
|---|---|---|
| High | 2400 px | 90 |
| Medium | 1600 px | 75 |
| Small | 1100 px | 55 |

Smaller photos are not enlarged.

## Limits

- Android's PDF writer stores images without its own compression choice, so PDFs are bigger than the same photos as JPEG files. Pick **Small** quality for files you need to email or upload.
- All pages are held in memory until the PDF is written. With many pages, the tool lowers the longest edge (down to 600 px) so the PDF still fits in memory, and says so on the result card.
- Transparent parts of PNG and WebP images become white.
- Only images are supported; text is not searchable in the PDF.

## Permissions

None. The photo picker and file browser grant access to the chosen images only, and saving to Documents needs no permission on Android 10 and newer.

## How it works

Each image is decoded with `ImageDecoder`, which applies the photo's EXIF rotation, straight at the target size so memory stays bounded. The scaled image is compressed to JPEG at the chosen quality and decoded back, then drawn on a page of an `android.graphics.pdf.PdfDocument` whose size is in points (1/72 inch). The page count sets a per-page pixel budget from the phone's total memory (a sixth of it, at most 600 MB). The PDF is written to the app's cache, copied into `Documents/FTTools` through `MediaStore.Files` with `IS_PENDING` set until the copy finishes, and the cache file is deleted.

## Code

| File | Purpose |
|---|---|
| `pdf/PdfLayout.kt` | Page size, margin and quality options; page and image placement; memory-based size limit |
| `pdf/PdfMaker.kt` | Decoding, JPEG round trip, PDF writing, saving to Documents, open and share intents |
| `pdf/ImagesToPdfViewModel.kt` | Page list, options, build progress and result |
| `pdf/ImagesToPdfScreen.kt` | Tool screen: add buttons, options, page list with reorder and remove, result card |
