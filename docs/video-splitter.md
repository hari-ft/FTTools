# Video splitter

An FTTools tool that cuts one video into pieces short enough to post as a WhatsApp status or an Instagram story, so you can upload them one after another.

## Using it

1. Open **Video splitter** from the FTTools home screen.
2. Tap **Select video** to pick from the gallery, or **Browse files** for videos in other folders. You can also share a video to **FTTools** from the gallery; it opens straight in the splitter.
3. Choose the longest piece:
   - **WhatsApp status 90 s**
   - **Instagram story 60 s**
   - **Custom**, from 5 to 600 seconds
4. Check the plan. It shows how many pieces you'll get and how long each one is.
5. Tap **Split**. A progress bar shows each piece; **Cancel** stops and removes the pieces made so far.
6. Tap **Share all** to send every piece in order, or the share icon next to a piece to send just that one. In WhatsApp, choose **My status**.

The pieces are saved in the gallery under `Movies/FTTools/<video name>/` as `part-01.mp4`, `part-02.mp4` and so on. FTTools keeps one window open however many times you share videos to it.

## Quality and piece length

- **Original quality.** Most phone videos (MP4, MOV, 3GP, and MKV with H.264/H.265 video and AAC audio) are cut without re-encoding. Every piece is an exact copy of that part of the video, and splitting takes seconds.
- **Never over the limit.** A video can only be cut without re-encoding at a keyframe, which phones record every 1 to 5 seconds. Each piece ends at the last keyframe before the limit, so pieces can be a few seconds shorter than the limit but never longer. The pieces follow on from each other with nothing lost in between.
- **Re-encoding, only when needed.** These videos are converted to MP4 (H.264 video, AAC audio) instead:
  - formats Android can't cut directly, such as AVI, and codecs that can't go into MP4 directly, such as VP9 video or AC-3 audio. The plan says why.
  - videos whose keyframes are further apart than the limit, as some screen recorders make them. These are re-encoded automatically without a note.

  Re-encoding uses the original video's bitrate to stay close to its quality, splits into equal pieces just under the limit, and takes roughly as long as the video plays.
- If the phone has no decoder for a video's codec, re-encoding isn't possible and the tool shows an error.

## Permissions

None. The video is picked with Android's picker and the pieces are saved to the gallery, neither of which needs a permission on Android 10 and newer. FTTools has no internet access.

## How it works

Lossless cuts use Android's `MediaExtractor` and `MediaMuxer`: the tool lists the keyframes, plans cut points no further apart than the limit, and copies the video and audio samples between them into a new MP4, keeping the rotation. Re-encoding uses Media3 Transformer with clipping. Finished pieces are written to `MediaStore` under `Movies/FTTools`.

## Code

| File | Purpose |
|---|---|
| `VideoSplitter.kt` | Reads the video, plans the pieces, cuts or re-encodes them, saves them to the gallery, remembers the chosen length |
| `VideoSplitterScreen.kt` | Tool screen: video picker, piece length, plan, progress and sharing |
