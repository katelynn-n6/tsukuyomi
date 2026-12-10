# 月読 TSUKUYOMI

A dual-screen Japanese sentence-mining video player for the AYN Thor handheld, inspired by [ASBPlayer](https://github.com/asbplayer/asbplayer).

Video plays on the top screen with subtitles. The same line shows up on the bottom screen, split into tappable words with dictionary lookups. Tap a word and playback pauses while the definition shows. The whole mining loop runs on one device.

Named after the Shinto moon deity and inspired by Sailor Moon.

## Installing

Download the APK from the [Releases page](https://github.com/katelynn-n6/tsukuyomi/releases) and open it on the device. Android will ask once for permission to install from an unknown source. The app runs fully offline. If you want to export cards to Anki, you will need to install and set up [AnkiDroid](https://play.google.com/store/apps/details?id=com.ichi2.anki) too.

## Screens

| | Setup | Video playing |
|---|---|---|
| Top screen | ![Setup on the top screen](screenshots/top_setup.png) | ![Video with outlined subtitles](screenshots/top_video.jpg) |
| Bottom screen | ![Setup preview on the bottom screen](screenshots/bottom_setup.png) | ![Tappable words and dictionary card](screenshots/bottom_video.png) |

## How it works

1. **Load your videos and subtitles.**
    - First, pick the video you want to watch as well as the SRT file associated with it. You can optionally add an English SRT file. 
    - Previously watched episodes will appear in a Continue-watching list. You can tap one to jump back in at your saved position, with subtitles and sync already attached. Settings (Anki deck, subtitle size, autoplay) are behind the gear in the corner.
2. **Start the video.**
    - The video player will start with subtitles outlined for readability.
    - A paired English SRT shows its line above the Japanese one. Press X on the gamepad to show or hide it, or toggle EN on the bottom screen.
3. **Mine.**
   - The bottom screen shows the current line as tappable words. Tap any word to pause and get its reading and definitions.
   - Without English subs and on EN mode, the gloss chip builds a word-by-word translation from the dictionary instead.
4. **Export cards to Anki.**
   - Tap ＋Anki and the word lands in AnkiDroid with its reading, meanings, the sentence, a screenshot of the scene, and audio clipped from the video.

Exported words keep a faint gold tint in the subtitle line so you can see what you have already mined.

## Controls

- **D-pad ← →**: jump to the previous or next sentence and pause there. Press again to walk back line by line; A resumes. Hold the stick to scrub at roughly 25x.
- **L1/R1, L2/R2**: seek ±10s
- **D-pad ↑ ↓**: volume
- **A**: play/pause
- **B**: exit to setup
- **X**: toggle the English line
- **Y**: export the selected word to AnkiDroid
- Tap the screen: seek bar and transport controls

Subtitle sync lives on the bottom screen behind the `[=]` mark, the same icon the setup screen uses for subs cards. Open it and you get a JP/EN switch to pick which track you are fixing, a gold flag button that marks the track's first line as starting at the current moment, and half-second nudges on either side, with the live offset beside them. Each track keeps its own offset, remembered per video. English never inherits the Japanese file's timing, so fixing one does not break the other. The gamepad's Y does the same flag action for whichever track the switch is aimed at.

On the home page, click the Settings (gear) icon to bring up a modal where you can configure the Anki deck you want to export to, subtitle sizing, and toggling autoplay on start.

## Under the hood

- Kotlin + Jetpack Compose, Material 3, a moonlit dark theme, M PLUS Rounded 1c for both Latin and Japanese.
- Dual screen via the Presentation API. The Thor's bottom display reports `FLAG_PRESENTATION`, so the dictionary UI is projected onto it natively.
- Media3/ExoPlayer rendered through a `TextureView`. (SurfaceView breaks on this device: audio plays, screen stays black.)
- Kuromoji (ipadic) tokenizes real unspaced Japanese on-device, resolving dictionary base forms so conjugated verbs look up correctly.
- JMdict (219k entries, via [jmdict-simplified](https://github.com/scriptin/jmdict-simplified), preprocessed to a compact 24 MB JSONL) loads and indexes in memory in about a second. Particles prefer kana-only entries, so は is the topic particle, not 羽 (feather).
- AnkiDroid via its ContentProvider API. The note type and deck are created on first export, and the deck name is configurable in settings.
- Card audio is sliced from the video with `MediaExtractor`/`MediaMuxer`, samples copied as-is with no re-encode. AAC only; anything else exports a silent card rather than failing.
- A small JSON store remembers each video's subtitle pairings, sync offsets, and watch position.

## Building

Needs the Android SDK and JDK 17+, or just Android Studio.

```
./gradlew :app:installDebug
```

Install over USB with debugging enabled, or use Android Studio's Run. The dictionary and tokenizer data ship inside the APK (~55 MB debug, ~27 MB release), so everything works offline.

Releases are built by GitHub Actions: pushing a version tag (`v1.2`) builds and signs the release APK and attaches it to a GitHub Release automatically. The signing key lives outside the repo.

## Roadmap

- Optional cloud translation (DeepL) for fluent sentences when no English subs exist

## Dictionary data license

JMdict/EDICT and related dictionary files are the property of the Electronic Dictionary Research and Development Group and are used under their license (CC Attribution-ShareAlike). See [EDRDG](http://www.edrdg.org/jmdict/edict.html).
