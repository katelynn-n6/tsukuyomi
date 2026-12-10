# 月読 TSUKUYOMI

A dual-screen Japanese sentence-mining video player, built for the **AYN Thor** handheld.

Tsukuyomi turns the Thor into a dedicated immersion station: anime plays on the top screen with subtitles rendered over the video, while the bottom screen shows the same line broken into tappable words with full dictionary lookups. Tap a word, playback pauses, and the definition appears — the complete sentence-mining loop, no second device, no window juggling.

Named after the Shinto moon deity and inspired by Sailor Moon.

## The loop

1. **Setup** — pick a video (映像), its SRT file (字幕), and optionally an English SRT (英語) from the device's storage. Previously-watched videos appear in a Continue-watching list — tap one and it drops straight back into the episode at your saved position (a `···` popover with a confirmation modal forgets entries). Settings (target deck, subtitle size, autoplay) live behind the gear at the top right.
2. **Watch** — video plays full-screen on pure OLED black, subtitles over it with a thick outline; the paired English line, when present, sits just above. **Gamepad X** toggles it without leaving the video.
3. **Mine** — the current subtitle line appears on the bottom screen, split into words. Tap any word: playback pauses and a dictionary card shows the reading, part of speech, and definitions. With no English subs paired, a **gloss** chip assembles a word-by-word translation from JMdict instead.
4. **Export** — tap ＋Anki and the word lands in AnkiDroid with its reading, meanings, the full sentence, a screenshot of the exact scene, **audio of the line sliced straight from the show**, and the source+timestamp — one tap, gold card done.

## Screens

| Top display | Bottom display |
|---|---|
| Setup: file cards → Start | Setup: subtitle preview (sanity-check the right episode) |
| Video + outlined subtitle, tap for seek bar | Tappable words, dictionary cards, subtitle sync tools |

## Controls

The Thor is a gaming handheld first, so the gamepad is a first-class citizen:

- **D-pad ← →** — previous / next sentence: playback jumps to the line's start and pauses, so fast lines can be caught and mined. Press again to walk back line by line; A resumes. **Hold** the stick and it becomes a ~25x speed scrub.
- **L1 / R1, L2 / R2** — seek ±10s (coarse scrubbing)
- **D-pad ↑ ↓** — volume
- **A** — play / pause
- **B** — exit to setup
- **X** — toggle the English line (when one is paired); tap the screen for the control bar
- **Y** — "starts here" resync: the current track's first line is declared to start at this moment — no matter how far off the SRT was. A JP/EN switch on the bottom screen picks which track gets moved.

Subtitle sync lives on the bottom screen behind the `[=]` mark (the same subs icon as the setup cards). Expanded, one line carries it all: a JP/EN switch that aims the tools, a gold flag button (first line of that track starts at the paused moment), `−`/`+` half-second nudges, and the live offset readout right beside them. Each track keeps its own offset, remembered per video. The English line has its own timing and never inherits the Japanese file's offset.

Subtitle timing can also be nudged in half-second steps, or snapped wholesale with **Subs start here**: pause at the moment the first line is spoken, tap once, done — no matter how far off the file was. The sync and pairing are remembered per video, so you only ever do it once per episode.

Exported words keep a faint gold tint in the subtitle line — you can see at a glance which vocabulary you've already mined.

## Under the hood

- **Kotlin + Jetpack Compose**, Material 3 with a custom moonlit dark theme and M PLUS Rounded 1c (covers both Latin and Japanese).
- **Dual screen** via the Presentation API — the bottom display reports `FLAG_PRESENTATION`, so the app projects its dictionary UI there natively.
- **AndroidX Media3 / ExoPlayer** for playback, rendered through a `TextureView` (the Thor's compositor mishandles SurfaceView's video layers — audio plays, screen stays black).
- **Kuromoji (ipadic)** for tokenization — real unspaced Japanese splits into words on-device, with dictionary-base-form resolution so conjugated verbs and particles look up correctly.
- **JMdict** (219k entries, via [jmdict-simplified](https://github.com/scriptin/jmdict-simplified), preprocessed to a compact 24 MB JSONL) parsed and indexed in memory at startup in about a second. Particle tokens prefer kana-only entries, so は is the topic particle, not 羽 (feather).
- **AnkiDroid** via its ContentProvider API — a Tsukuyomi note type and deck are created automatically on first export (the deck is configurable in settings); the current video frame is attached via `TextureView.getBitmap()` through a FileProvider.
- **Sentence audio** — the current line's audio is sliced from the video with `MediaExtractor`/`MediaMuxer` (samples copied 1:1, no re-encode) and attached to the card. AAC only; other codecs export a silent card rather than fail.
- **Per-video library** — a small JSON store remembers each video's subtitle pairings, sync offset, and watch position.

## Building

Requires Android Studio (or just the SDK + a JDK 17+ and Gradle from the wrapper).

```
./gradlew :app:installDebug
```

Install on the device with USB debugging enabled, or use Android Studio's Run. The JMdict and tokenizer data ship inside the APK (~55 MB) so everything works fully offline.

## Status

- [x] Dual-screen rendering + touch on both displays
- [x] SRT parsing, playback-synced subtitles, tap-to-pause
- [x] Kuromoji tokenization + JMdict lookups
- [x] Media3 video, immersive mode, gamepad controls, subtitle resync
- [x] AnkiDroid export: word + reading + meanings + sentence + screenshot
- [x] Sentence audio for cards
- [x] Settings (target deck, subtitle appearance, autoplay)
- [x] Recent-episodes list on the setup screen
- [x] English subtitle pairing + JMdict gloss fallback
- [ ] Optional cloud translation (DeepL) when a fluent sentence is wanted

## Dictionary data license

This project uses the [JMdict/EDICT](http://www.edrdg.org/jmdict/edict.html) and related dictionary files, which are the property of the Electronic Dictionary Research and Development Group, and are used in conformance with the Group's license (Creative Commons Attribution-ShareA licence).
