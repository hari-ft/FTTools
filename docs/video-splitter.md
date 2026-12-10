# Video splitter

An FTTools tool that cuts one video into pieces short enough to post as a WhatsApp status or an Instagram story, so you can upload them one after another. It can also separate a video into a silent video and a sound-only audio file.

## Using it

1. Open **Video splitter** from the FTTools home screen.
2. Tap **Select video** to pick from the gallery, or **Browse files** for videos in other folders. You can also share a video to **FTTools** from the gallery; it opens straight in the splitter.
3. Choose the longest piece:
   - **WhatsApp status 90 s**
   - **Instagram story 60 s**
   - **Custom**, from 5 to 600 seconds
4. Check the plan. It shows how many pieces you'll get and how long each one is.
5. Tap **Split**, or **Separate audio and video** (see [Separating audio and video](#separating-audio-and-video)). A progress bar shows each step; **Cancel** stops and removes the files made so far.
6. When it's done, the parts are listed with their length and size. For each part:
   - **Play** (▶) plays it in FTTools, so you can check the picture and sound.
   - **Share** sends just that part. In WhatsApp, choose **My status**.
   - **Save** (download icon) copies it to the gallery under `Movies/FTTools/<video name>/`; saved parts show "saved".

   **Share all** sends every part in order, and **Save all** saves every part not saved yet.

## Separating audio and video

**Separate audio and video** sits next to **Split**. It makes two files from the selected video:

- **Video only, no sound**: an MP4 with just the picture, the right way up.
- **Audio only**: the sound as an M4A file.

Both are shown with **Play**, **Share** and **Save**, like split parts; **Share both** and **Save both** handle the pair. Save puts the video in `Movies/FTTools/<video name>/` and the audio in `Music/FTTools/<video name>/`, where music players find it. The player plays the audio file with its controls always showing.

- **Original quality.** H.264, H.265, MPEG-4 or H.263 video and AAC sound are copied as they are, with no re-encoding, so it takes seconds.
- **Converted when needed.** Sound in another codec (for example Opus, AMR or AC-3) is converted to AAC; video in a codec that can't go into MP4 (for example VP9) is re-encoded to H.264. A note under the buttons says which part will be converted. Converting takes about as long as the video plays.
- **No sound.** If the video has no sound track, the button is greyed out and the screen says there's nothing to separate.

## History

Every split and separation is kept in FTTools, so you can come back to it later; nothing goes to the gallery or Music until you tap Save.

- The **History** list under the splitter shows the last results, newest first, with date, number of parts (or "Video and audio") and size. Tap one to open its files, with the same Play, Share and Save buttons.
- The bin icon removes a result from history. **Clear** removes them all. Copies already saved stay.
- **Keep** sets how many results are kept: the last 1, 3, 5 (default) or 10. Older ones are deleted automatically.

### Turning history off

The **Keep history** switch in the History section turns history off.

- A finished split or separation is still shown with Play, Share and Save, but it isn't kept. Its files are deleted when you pick another video, start a new split or separation, or leave the splitter. Save the files you want first.
- With history off, the History section shows only the switch.
- Turning it off asks whether to delete the results already in history (**Delete them**) or keep them (**Keep them**); kept ones come back when you turn history on again. **Cancel** leaves history on.
- Files left behind by a result that wasn't kept, for example if the phone closed FTTools, are deleted the next time you open the splitter.
- Turning history back on keeps the result on screen.

FTTools keeps one window open however many times you share videos to it.

## Quality and piece length

- **Original quality.** Most phone videos (MP4, MOV, 3GP, and MKV with H.264/H.265 video and AAC audio) are cut without re-encoding. Every piece is an exact copy of that part of the video, and splitting takes seconds.
- **Never over the limit.** A video can only be cut without re-encoding at a keyframe, which phones record every 1 to 5 seconds. Each piece ends at the last keyframe before the limit, so pieces can be a few seconds shorter than the limit but never longer. The pieces follow on from each other with nothing lost in between.
- **Re-encoding, only when needed.** These videos are converted to MP4 (H.264 video, AAC audio) instead:
  - formats Android can't cut directly, such as AVI, and codecs that can't go into MP4 directly, such as VP9 video or AC-3 audio. The plan says why.
  - videos whose keyframes are further apart than the limit, as some screen recorders make them. These are re-encoded automatically without a note.

  Re-encoding uses the original video's bitrate to stay close to its quality, splits into equal pieces just under the limit, and takes roughly as long as the video plays.
- If the phone has no decoder for a video's codec, re-encoding isn't possible and the tool shows an error.

## Permissions

None. The video is picked with Android's picker, results are kept in FTTools' own storage, and saving to the gallery or Music needs no permission on Android 10 and newer. FTTools has no internet access.

## How it works

Lossless cuts use Android's `MediaExtractor` and `MediaMuxer`: the tool lists the keyframes, plans cut points no further apart than the limit, and copies the video and audio samples between them into a new MP4, keeping the rotation. Re-encoding uses Media3 Transformer with clipping. Audio that starts a moment before the video (AAC lead-in, common in WhatsApp and phone videos) is handled, so every part keeps its sound.

Separating copies one track at a time with `MediaExtractor` and `MediaMuxer`: the video track into an MP4 with the rotation set by `setOrientationHint`, and the AAC track into an MPEG-4 audio file (`.m4a`), with timestamps shifted so audio that starts before zero is kept. If a track's codec can't go into MP4, or copying fails, Media3 Transformer makes that file instead, with `setRemoveAudio(true)` for the video (H.264) or `setRemoveVideo(true)` for the sound (AAC).

Finished results are kept in FTTools' private `splits/` folder with a small `meta.json` record each (kind `split` or `separate`, each file typed `video` or `audio`, and whether it is kept in history). **Save** copies a video into `MediaStore.Video` under `Movies/FTTools` and an audio file into `MediaStore.Audio` (`audio/mp4`) under `Music/FTTools`. Results are left out of Google backup, which allows only 25 MB per app; save the files you want to keep.

## Code

| File | Purpose |
|---|---|
| `VideoSplitter.kt` | Reads the video, plans the pieces, cuts or re-encodes them, separates audio and video, saves to the gallery or Music, remembers the chosen length |
| `SplitHistory.kt` | History of splits and separations: stored files, play (video and audio), share, save, keep last N, history on or off, remove and clear |
| `VideoSplitterScreen.kt` | Tool screen: video picker, piece length, plan, split and separate buttons, progress and results |
