# FuriLens — Offline Android Kanji Furigana Overlay

An offline, lightweight Android overlay app built to display context-aware hiragana **furigana** right over kanji while playing Japanese games like **Gakuen Idolmaster (Gakumas)**, reading manga, or following lyrics — without modifying or hooking the game.

## Features Implemented

### Core Overlay & OCR Engine
- **100% Offline Japanese OCR & Readings:** Bundled **Google ML Kit Japanese Text Recognition v2** + **Kuromoji IPADIC** + **JMdict** (227k+ words) + **JMnedict** (225k+ Japanese surnames/given names) + **KANJIDIC2** (10k+ kanji) + **JLPT N5–N1** level tags.
- **Smart Compound Merging & Cast Pack:** Merges split kanji compounds (`愛嬌` → `あいきょう`, `準備運動` → `じゅんびうんどう`, `手札` → `てふだ`, `学園長` → `がくえんちょう`) and includes official Hatsuboshi Gakuen (Gakumas) character name readings (`月村手毬` → `つきむらてまり`, `紫雲清夏` → `しうんすみか`, etc.).
- **Concise, Zero-Cover Ruby Rendering:** Tight symbol-level inter-line gap measurement, automatic slim outlined ruby (no dark box) in tight 3-line dialogue boxes, horizontal ruby squeeze (`textScaleX`), and both horizontal & vertical Japanese text support.
- **Colored-Header Contrast Boost:** Enhances saturated orange/pink stylized game headers on white backgrounds before OCR.
- **Focus Scan Zone:** Draggable, resizable scan box to restrict OCR to dialogue/card areas for 2× faster scanning and zero HUD clutter.
- **Event-Driven & Timer Auto-Scan:** Choose between **On Screen Change** (`ImageReader.OnImageAvailableListener`) or **Timer** mode, plus manual tap-to-scan (`あ`) and semantic text stability locking.
- **Tap-to-Peek (`PEEK`):** Freeze overlay and tap any kanji on screen for English definition, JLPT badge, 🔊 Japanese TTS audio, `Mark Learned`, and inline **`✎ Fix Reading`** custom overrides.
- **Crash-Proof Rotation:** Android 14–17 compliant single `VirtualDisplay` with dynamic `resize()` + `setSurface()`.

### Dashboard & Word List
- **Learning Dashboard:** Kanji Mastery progress bar, JLPT N5–N1 breakdown, 2×2 stat bento grid (Words Discovered, Unique Kanji, Seen Today, Total Encounters), 7-day reading activity chart, and Top 5 High-Frequency Unmastered Focus Words.
- **Local SQLite Word List:** Automatically logs encountered kanji words in dictionary base form with deduplication, search by **Kanji / Hiragana / Romaji / English**, filter (`All` / `Learning` / `Learned`), sort (`Recent` / `Most Seen`), 🔊 Japanese TTS audio, tap-to-edit custom readings, and one-tap **CSV / Anki export** to `Downloads`.

---

## Building on Another Device

Requirements: **JDK 17** and **Android SDK** (`compileSdk 35`, `build-tools 34.0.0+`).

```bash
# Run all unit tests and build the debug APK
./gradlew testDebugUnitTest assembleDebug

# Install directly to a USB-connected Android phone
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

On Windows PowerShell:
```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
```

Built APK output: `app/build/outputs/apk/debug/app-debug.apk`

---

## Planned Next Steps (Roadmap)
- **Screen-Lock Persistence:** Add optional `AccessibilityService.takeScreenshot()` capture mode so the overlay survives locking/unlocking the phone without re-prompting `MediaProjection`.
- **Phase 2 Learning Loop:**
  1. Auto-hide furigana for words marked `✓ Learned` (and optional N5/N4 filter).
  2. Full-English sentence translation overlay mode (offline ML Kit Translate JP→EN).
  3. In-app Quiz tab built from encountered words with mastery tracking.

---

## Dictionary & Library Attributions
- **JMdict, JMnedict, KANJIDIC2:** Electronic Dictionary Research and Development Group (EDRDG), licensed under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/).
- **Kuromoji IPADIC:** Atilika Inc., licensed under Apache 2.0.
- **JLPT Word Lists:** Compiled from open-source `open-anki-jlpt-decks`.
