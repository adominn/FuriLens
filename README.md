<p align="center">
  <img src="app/src/main/ic_launcher-playstore.png" alt="FuriLens Logo" width="112" />
</p>

# FuriLens — Offline Android Kanji Furigana Overlay

An offline, lightweight Android overlay app built to display context-aware hiragana **furigana** right over kanji while playing Japanese games like **Gakuen Idolmaster (Gakumas)**, reading manga, or following lyrics — without modifying or hooking the game.

## Download & Install (Android)

👉 **[Download Latest APK (GitHub Releases)](https://github.com/adominn/FuriLens/releases/latest)**

1. Open the link above on your Android phone and tap **`FuriLens-v1.4.1.apk`** under **Assets**.
2. Tap the downloaded APK and allow **"Install unknown apps"** if prompted.
3. Open **FuriLens** → follow the Quick Start Guide to allow **Display over other apps** and **Seamless reading** for one-tap start.

*(Local Windows copy is also saved at `FuriLens-latest.apk` after building.)*

## Features Implemented

### Session Kanji Folders (`REC`) & Phase 3 Highlights
- **Session Kanji Folders (`REC`):** Toggleable coral `REC` badge on the floating radial bubble (`Settings → Floating Bubble → Show REC badge` & `Ask folder name when tapping REC`). Capture all kanji detected during a game chapter, song, or reading session into a named folder while still updating all global stats, then browse, filter, rename, delete, or **Quiz →** individual folders from **Library → Folders** (backed up in Backup JSON v2).
- **SRS Review Engine & In-Game Sentence Mining:** 7-stage spaced repetition (`4h → 1d → 3d → 7d → 14d → 30d`), Home **SRS Reviews Due** banner, highlighted context sentences in Library & Quiz, and **Due Reviews** priority quiz mode.
- **4 Overlay Furigana Themes:** Switch between **Cyan Night**, **Sakura**, **Warm Amber**, and **Clean White** with live preview in Settings.
- **1-Tap AnkiDroid Mining & Community Reading Packs:** Export kanji cards directly into AnkiDroid (`+ Anki` with TSV clipboard fallback), install the built-in 45-term **Gakumas Idol Starter Pack**, and export/restore full JSON backups via Android SAF.
- **Offline Kuromoji Sentence Breakdown & Optional BYOK `✨ Explain`:** Clickable token chips (POS, base form, particles, JMdict gloss) completely offline inside Peek, plus optional Gemini (`gemini-3.5-flash-lite`) contextual explanation.
- **Natural Full-English Cover (`EN`):** Left-aligned uniform column layout, background color matching, expanded game UI glossary, and optional BYOK Gemini batch localization.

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
