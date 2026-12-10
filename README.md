# 月読 TSUKUYOMI

A dual-screen Japanese sentence-mining video player for the AYN Thor handheld.

Anime plays on the top screen with subtitles over the video. The same line shows up on the bottom screen, split into tappable words with dictionary lookups. Tap a word, playback pauses, the definition appears. That's the whole mining loop on one device.

Named after the Shinto moon deity and inspired by Sailor Moon.

## How it works

1. **Setup.** Pick a video (映像), an SRT file (字幕), and optionally an English SRT (英語). Episodes you've watched before show up in a Continue-watching list: tap one and you're back in it at your saved position, subtitles and sync included. Settings (Anki deck, subtitle size, autoplay) are behind the gear in the corner.
2. **Watch.** Full-screen video on pure black, subtitles outlined for readability. If you paired an English SRT, its line sits above the Japanese one. Press X on the gamepad to show or hide it.
3. **Mine.** The bottom screen shows the current line as tappable words. Tap any word to pause and get the reading and definitions. No English subs on hand? The gloss chip builds a rough word-by-word translation from the dictionary instead.
4. **Export.** Tap ＋Anki and the word lands in AnkiDroid with its reading, meanings, the sentence, a screenshot of the scene, and audio clipped straight from the video.

Words you've already exported keep a faint gold tint in the subtitle line, so you can see at a glance what you've mined.

## Controls

The gamepad is a first-class citizen here.

- **D-pad ← →**: jump to the previous/next sentence and pause there. A fast line slipped by? Catch it, mine it, press A to resume. Hold the stick to speed-scrub at roughly 25x.
- **L1/R1, L2/R2**: seek ±10s
- **D-pad ↑ ↓**: volume
- **A**: play/pause
- **B**: exit to setup
- **X**: toggle the English line
- **Y**: "starts here" resync (see below)
- Tap the screen: seek bar and transport controls

Subtitle sync lives on the bottom screen behind the `[=]` mark, the same icon the setup screen uses for subs cards. Open it and you get a JP/EN switch to pick which track you're fixing, a gold flag button meaning "this track's first line starts right now", flanked by half-second nudges, with the live offset beside them. Each track keeps its own offset, remembered per video. English never inherits the Japanese file's timing, so you can fix one without breaking the other. The gamepad's Y does the same flag action for whichever track the switch is aimed at.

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

Install over USB with debugging enabled, or use Android Studio's Run. The dictionary and tokenizer data ship inside the APK (~55 MB), so everything works fully offline.

## Roadmap

- Optional cloud translation (DeepL) for fluent sentences when no English subs exist

## Dictionary data license

JMdict/EDICT and related dictionary files are the property of the Electronic Dictionary Research and Development Group and are used under their license (CC Attribution-ShareAlike). See [EDRDG](http://www.edrdg.org/jmdict/edict.html).
