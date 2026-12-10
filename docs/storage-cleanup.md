# Storage cleanup

An FTTools tool that finds the largest files and duplicate photos in your phone's storage, lets you review them, and deletes the ones you pick.

## Setting it up (once)

1. Open **Storage cleanup** from the FTTools home screen and tap **Allow access**.
2. Android's **All files access** screen opens for FTTools. Turn on **Allow access to manage all files**, then go back.

The tool needs this to see every file, not only photos and videos. Even with it, Android keeps every app's private `Android/data` and `Android/obb` folders off-limits, so those are never scanned. Nothing is deleted until you review the files and confirm.

The scan starts on its own once access is granted. **Rescan** at the top runs it again; **Cancel** stops a scan in progress. Results stay when you rotate the phone.

## Overview

The **Overview** tab shows how much space your files use in total, split by type (Images, Videos, Audio, Documents, APKs, Archives, Other) and by top-level folder, largest first. WhatsApp's media (under `Android/media/com.whatsapp`) is shown as one **WhatsApp** entry; other folders such as DCIM, Download, Pictures and Movies appear under their own names. Files sitting directly in the storage root are listed as **Main storage**.

## Large files

The **Large files** tab lists files above a size, biggest first.

- **Larger than** picks the size: 10 MB, 50 MB (the default), 100 MB or 500 MB.
- **Type** narrows the list to one kind of file, such as Videos or APKs.
- Each row shows the name, folder, size and date changed (for example `16 Nov 2026`), with a thumbnail for photos and videos.
- Tap a file to open it in another app. **Long-press** or tick the box to select; once something is selected, taps select too. The select-all button picks every file shown; Back clears the selection.

## Duplicate photos

The **Duplicates** tab finds photos (JPG, PNG, WebP, HEIC/HEIF and GIF) that have copies elsewhere, for example the same picture in DCIM, WhatsApp and Download.

### Exact duplicates

Files that are byte-for-byte identical. They're grouped into sets, with how much space removing the extra copies would free. In each set, every copy but one is selected for you; the one kept is marked **Keep**. **Which copy to keep** chooses it:

| Choice | Keeps |
|---|---|
| Keep oldest (default) | The copy with the oldest date |
| Keep newest | The copy with the newest date |
| Keep the one in DCIM/Camera | The copy in the camera folder; if none is there, the oldest |

Tap a photo to select or unselect it; long-press to open it. If every copy of a photo ends up selected, the delete dialog warns you.

### Similar photos

Turn on **Similar photos** to also find near-identical photos that aren't exact copies: burst shots, resized or re-saved copies, a photo forwarded on WhatsApp (which re-compresses it). Nothing is selected in these sets; you pick what to delete. This check reads every photo, so it takes longer than the exact one; it's off until you turn it on.

## Deleting and the 30-day trash

When files are selected, a bar at the bottom shows how many and their total size. **Delete** asks you to confirm, listing the count and size.

- **Photos, videos and audio** go to Android's trash (on Android 11 and newer). Android shows its own dialog to allow it. They stay restorable for 30 days from the gallery app's trash or bin, then Android removes them. They don't show up in later scans.
- **Other files** (documents, APKs, archives and so on) are deleted for good straight away, and galleries are told so they update.
- On Android 10 there's no trash, so everything is deleted for good.

Afterwards the deleted files disappear from the lists and the tool shows what was freed, for example "Freed 1.2 GB (14 files moved to trash, 3 deleted)". If you decline Android's trash dialog, the photos and videos stay and only the other files are deleted.

## Limits

- `Android/data` and `Android/obb` can't be read by any app on Android 11 and newer, so app caches and downloads kept there aren't counted or shown. Clear those from each app's settings (the [App manager](app-manager.md) opens that page).
- Duplicates are found only among photos, not videos, music or documents.
- Similar photos are a best guess; two different photos with the same layout can occasionally land in one set. Check before deleting.
- Hidden thumbnail caches (`.thumbnails` folders) and symbolic links are skipped.
- Only the phone's main shared storage is scanned, not SD cards or USB drives.
- Trashed files still use space until Android empties the trash after 30 days, or you empty it in the gallery.

## Permissions

| Permission | Why |
|---|---|
| All files access (`MANAGE_EXTERNAL_STORAGE`) | To list and delete every file in shared storage, not just media |

Moving photos and videos to the trash uses Android's own confirmation dialog and needs no further permission.

## How it works

The scan walks `Environment.getExternalStorageDirectory()` on a background thread with an explicit stack, reading each entry's attributes once with `Files.readAttributes(..., NOFOLLOW_LINKS)` so it gets type, size, date and symlink status in one call. It skips `Android/data`, `Android/obb`, `.thumbnails` folders, symbolic links and files already in the trash (`.trashed-*`). Totals by type and folder are added up as it goes; only files of 10 MB and up, and photos, are kept in memory. Progress (folders, files, current folder) is reported a few times a second, and the scan stops at the next folder when cancelled.

Exact duplicates: photos are grouped by size first, since only files of the same size can be identical. Within each size group, the first 64 KB of each file is hashed with SHA-256 (four files at a time); only files whose first 64 KB also match are hashed in full. Files of 64 KB or less are already fully covered by the first hash.

Similar photos: each photo is decoded small with `ImageDecoder` (using sampling, so a 12 MP photo is never decoded at full size), scaled to 9×8 pixels and turned to greyscale. The difference hash (dHash) sets one bit for each pixel brighter than its right-hand neighbour, giving a 64-bit fingerprint. Two photos are similar when their fingerprints differ in 6 bits or fewer (Hamming distance). To avoid comparing every pair, the 64 bits are split into 7 bands; two fingerprints within 6 bits must match exactly in at least one band, so only photos sharing a band are compared. Matches are joined into sets with union-find, and sets that are just one exact-duplicate set are left out. Fingerprints are cached, so turning the switch off and on again is quick.

Thumbnails come from `ThumbnailUtils.createImageThumbnail` and `createVideoThumbnail` and are kept in a memory cache. Opening a file looks up its MediaStore entry by path and sends `ACTION_VIEW` with the content URI. Deleting looks up each file in MediaStore: files Android treats as media go through `MediaStore.createTrashRequest`, others are removed with `File.delete()` followed by `MediaScannerConnection.scanFile`. Results live in a ViewModel.

## Code

| File | Purpose |
|---|---|
| `storage/CleanupLogic.kt` | Plain Kotlin: file types, size and date formatting, folder names, dHash, Hamming distance, union-find grouping, which copy to keep, quick-then-full hash grouping |
| `storage/StorageScanner.kt` | Access check, folder walk, SHA-256 and perceptual hashing, thumbnails, MediaStore lookups, deleting |
| `storage/StorageCleanupViewModel.kt` | Scan, duplicate and similar-photo jobs, selection, delete and trash flow |
| `storage/StorageCleanupScreen.kt` | Tool screen: access card, progress, Overview, Large files and Duplicates tabs, delete bar and dialog |
| `test/.../storage/CleanupLogicTest.kt` | Unit tests for `CleanupLogic` |
