# FuriLens Native Android UI/UX Redesign Plan (`v1 — Sumi Precision`)

**Status:** **DRAFT FOR USER APPROVAL**  
**Target Codebase:** `C:\Users\Adomin\Documents\FuriLens`  
**Design Deliverable:** `UIUX/v1/` (100% offline Android Material 3 design system + interactive prototypes)

---

## 1. Visual & Structural Audit of Current App (`Before`)

Based on inspecting `colors.xml`, `themes.xml`, `activity_main.xml`, `FloatingBubbleView.kt`, `PeekPopupView.kt`, and current phone screenshots:

1. **Material 3 Default Lavender Clashing with Dark Slate:**  
   - `themes.xml` inherits `Theme.Material3.Dark.NoActionBar` without overriding `colorSecondaryContainer` or `Widget.Material3.Chip.Filter`. As a result, selected `Chip`s and the active `BottomNavigationView` pill render in muddy grey-lavender (`#4B4458`) over cool navy-slate cards (`#131A26`).
2. **Rainbow KPI Cards & Heavy Nesting:**  
   - Dashboard shows 4 individual rounded cards (`Words Discovered`, `Unique Kanji`, `Seen Today`, `Total Encounters`) each in a different neon hue (`cyan`, `amber`, `emerald`, `violet`). Grouping these 4 related numbers into a single hairline-divided `2×2` matrix immediately calms visual noise and brings the **7-Day Activity Chart** and **Top Words to Learn Next** higher above the fold.
3. **Too Many Stacked Controls Before Content (`tabVocab` & `tabQuiz`):**  
   - **Word List** currently stacks: Title/Actions row → `Word List / JLPT Chart` toggle → Search field → `All / Learning / Learned` chips → `All Levels / N5..N1 / Other` scroll row → `Clear All` row. On a phone viewport, 45%+ of vertical height goes to filters before showing the first word.
   - **Quiz Setup** currently forces scrolling through 6 separate header + chip sections + switches before seeing `Start Quiz`.
4. **Settings Scroll Wall:**  
   - Currently stacks ~15 switches/sliders across large cards with long descriptive wrapping sentences, mixing system permissions, bubble badges, scan tuning, and quiz rules.
5. **In-Game Floating Bubble Obstructs Game Controls:**  
   - `FloatingBubbleView.kt` renders a `46dp` circle plus 3 vertical badges (`AUTO`, `PEEK`, `EN`), creating a tall `~130dp` column that covers dialogue or right-side UI buttons in portrait games like *Gakuen iDOLM@STER*.
   - **Peek Mode Full-Screen Yellow Frame:** A thick perimeter border around the entire screen reads visually loud while playing.

---

## 2. "Sumi Precision" Native Android Color & Token Mapping

Designed to match Android's OLED dark ergonomics while preserving crisp `1dp` precision structure inspired by `UIUX/v3`:

| Token Name (CSS) | Android Resource (`colors.xml` / `dimens.xml`) | Sumi Dark (Default) | Washi Light (Optional) | Role & Contrast Rule |
|---|---|---|---|---|
| `--bg-canvas` | `@color/bg_dark` | `#0B0B0D` | `#F8FAFC` | Screen window & scroll ground |
| `--surface-primary` | `@color/surface_card` | `#141417` | `#FFFFFF` | Primary cards, bottom nav, sheets |
| `--surface-elevated` | `@color/surface_elevated` | `#1D1D22` | `#F1F5F9` | Active nav pill, track wells, segmented bg |
| `--border-hairline` | `@color/surface_stroke` | `#27272E` | `#E2E8F0` | `1dp` card outlines & row dividers |
| `--border-control` | `@color/control_stroke` | `#3A3A44` | `#CBD5E1` | Interactive chip/input borders |
| `--text-primary` | `@color/text_primary` | `#F4F4F6` | `#090A0F` | Primary copy & KPI figures (`>16:1`) |
| `--text-secondary` | `@color/text_secondary` | `#A1A1AA` | `#475569` | Subtitles, definitions (`>7:1`) |
| `--text-muted` | `@color/text_muted` | `#787882` | `#64748B` | Captions & chart day labels (`>=4.5:1`) |
| `--accent-primary` | `@color/accent_cyan` | `#38BDF8` | `#0284C7` | Primary CTA, active overlay, Words chart |
| `--semantic-learned` | `@color/accent_emerald` | `#34D399` | `#15803D` | Mastery bar, Learned badges, Learned chart |
| `--semantic-peek` | `@color/accent_amber` | `#F59E0B` | `#B45309` | Peek mode status & New Kanji chart |
| `--semantic-danger` | `@color/accent_rose` | `#F43F5E` | `#DC2626` | Stop overlay & destructive confirmation |

### Key Native Theme Fixes (`themes.xml` + `styles.xml`)
- Add `ThemeOverlay` / explicit M3 overrides so **no system lavender leaks in**:
  - `colorSecondaryContainer`: `@color/surface_elevated`
  - `colorOnSecondaryContainer`: `@color/accent_cyan`
  - `Widget.FuriLens.FilterChip`: `app:chipBackgroundColor="@color/selector_chip_bg"` (selected `@color/accent_cyan_dim`, unselected `@color/surface_elevated`), `app:chipStrokeColor="@color/selector_chip_stroke"`, `app:chipCornerRadius="10dp"`.
  - `Widget.FuriLens.BottomNav`: `app:itemActiveIndicatorStyle` with `#1D1D22` pill background and `0dp` label-shift distraction.
  - Numerals on all KPI cards & charts use `android:fontFeatureSettings="tnum"` (tabular figures) so numbers align cleanly.

---

## 3. Screen-by-Screen Native Restructure

### SCR-01: Home (Dashboard)
1. **Header Bar:** `FuriLens` wordmark + live `● Persistent` / `○ Standby` status pill (zero redundant banner height unless Accessibility/Overlay permission is genuinely missing).
2. **Compact Overlay Action Card:** Single-row control: `"Overlay Standby · Accessibility Ready"` + primary **`Start`** (cyan) / **`Stop`** (coral outline) pill button.
3. **2×2 Hairline-Divided KPI Matrix + Mastery Strip:** One clean `MaterialCardView` with internal `1dp` dividers (`Words Discovered`, `Unique Kanji`, `Seen Today`, `Total Encounters`) + slim bottom row (`5% mastered · N5 110 · N4 94 · N3 196...`).
4. **7-Day Activity Card:** Neutral 3-tab segmented switch (**Words Seen** | **Learned** | **New Kanji**) + crisp rounded-top bars with today highlighted in the series accent.
5. **Focus Words Card:** Top 3–5 unmastered in-game words with hairline row dividers, `🔊` audio button, and compact `Know` pill + `See all →` shortcut.

### SCR-02: Library (`Word List` + `JLPT Chart`)
1. **Top Row:** `Library` title (`3,258 words · 5% learned`) + top segmented switcher (`Word List` | `JLPT Chart`) + compact menu icon (`⋮`) for `Export CSV` & `Clean OCR Noise`.
2. **Single-Line Search + Filter Sheet Trigger:** `[Search kanji, kana, romaji...]` + `[Filter (1) ▾]`. Tapping `Filter` opens a native Android `BottomSheetDialog` with:
   - Status (`All`, `Learning`, `Learned`)
   - JLPT Level (`All`, `N5`–`N1`, `Other`)
   - Sort Order (`Recent`, `Most Seen`)
   Only **active non-default filters** render as compact dismissible chips below Search — freeing ~140dp of list space above the fold!
3. **Hairline-Divided Word Rows:** Grouped inside one list container (`Word`, reading pill, `JLPT` micro-tag, subtle `On / Kun` line, English gloss, trailing `🔊` + `Learning`/`✓ Learned` button).
4. **JLPT Chart Tab:** Compact horizontal level chips (`N5`..`N1`), thin progress bar, `All / Found / Learned / Locked` chips, 5-column kanji tile grid with long-press multi-select contextual action bar.

### SCR-03: Quiz Hub
1. **Quick-Launch Preset Card (Above the Fold):** Displays saved quiz config cleanly in a summary strip (`Learning · Recent · N5 · Reading · 10 Qs · Skip Answered Right`) + large primary **`Start Quiz (10 of 42 matched)`** CTA immediately reachable with one thumb!
2. **Collapsible `Customize Filters ▾` Panel:** Keeps Status, Priority, JLPT multi-select, Question Type, Quiz Style (`Normal` / `Time Attack`), and `Skip words answered right` cleanly organized without pushing the Start button off-screen.
3. **Distraction-Free Active Session & Summary:** Top slim timer/progress bar, large centered kanji prompt, `Hint` + `🔊` icons, `48dp`-tall crisp choice rows, and post-session graduation checklist.

### SCR-04: Structured Settings
Organized into **5 clean Android grouped preference cards** (short labels, right-aligned switches, current-value sublines, and destructive actions separated at bottom in coral):
1. **Overlay & Appearance:** Live furigana preview sample + Font size slider + Pill background + Hide Learned + Full EN cover.
2. **Floating Bubble & Peek:** Edge auto-dock toggle, Quick-bar auto-collapse (`3.5s`), toggle individual quick-bar actions, bubble resting opacity.
3. **Smart Capture & Filters:** Screen-change detection vs timer interval, Focus Scan Zone editor, Active Apps whitelist.
4. **Quiz & Graduation Rules:** Suggest Mark Learned toggle + streak threshold (`3×`), Skip words answered right, Reset Answered-Right Progress.
5. **Offline Engine & Data:** Accessibility status, Overlay permission, Offline Dictionary `v4` (`On/Kun` ready), JA→EN translation model, `+ Custom Reading`, Export CSV.

---

## 4. Native Android Floating Bubble Redesign (`FloatingBubbleView.kt` + `OverlayService.kt`)

### State Machine (Replaces Tall 130dp Vertical Stack)
1. **IDLE / DOCKED EDGE HANDLE (Default in-game):**
   - When dragged and released near the left/right screen edge (`x < 28%` or `x > 72%`), `WindowManager.LayoutParams` animates smoothly via `ValueAnimator` (`OvershootInterpolator` / `SpringAnimation`) to dock flush against the screen edge as a translucent `38×48dp` semi-pill tab showing `あ` + a `7dp` status dot (`Emerald` = AUTO on, `Amber` = PEEK on, `Grey` = Manual).
   - Shrinks idle obstruction over *Gakumas* dialogue/buttons by **~70%** compared to the old 4-button vertical stack.
2. **EXPANDED QUICK DOCK (1-Tap on Edge Handle):**
   - Expands **inward away from the docked edge** (leftward if docked right, rightward if docked left) into a sleek single-row floating capsule: `[あ Scan]  [Auto ●]  [Peek]  [EN]  [✕]`.
   - Any action (e.g. toggling `AUTO` or tapping `Scan`) executes immediately and auto-collapses back to the edge tab after `3.5s` of inactivity (or tapping the handle again / tapping outside).
   -Respects existing Bubble Appearance settings (if user turns off Peek/EN in Settings, those pills hide cleanly).
3. **NON-BLOCKING PEEK MODE (`Peek Top Pill`):**
   - Replaces the loud yellow full-screen border frame with a slim top-center capsule (`Peek · Tap any kanji  [Done]`) + warm amber underline/highlight strictly on tappable kanji (`PeekPopupView` keeps color-coded `On`/`Kun` + `◀ 1/3 ▶` compound breakdown + `🔊` + `Fix Reading` + `Mark Learned`).
   - Game controls (`SKIP`, `AUTO`, choices) remain 100% interactive as implemented today.
4. **DRAG & DISMISS:**
   - Dragging off the edge pulls the `あ` circle freely under your thumb; dropping on the bottom-center target pill stops `OverlayService` cleanly and notifies `MainActivity`.

---

## 5. Phased Android Implementation Roadmap (Awaiting Approval)

- **Phase 1 — Theme & Tokens (`colors.xml`, `themes.xml`, `dimens.xml`, `WeeklyActivityChartView.kt`):**  
  Adopt Sumi Dark tokens, strip all default Material 3 lavender tints, standardize card borders/radii/tabular numerals.
- **Phase 2 — Dashboard & Library (`activity_main.xml`, `item_vocab.xml`, `MainActivity.kt`):**  
  Convert 4 KPI cards into the `2×2` divided matrix, replace 4 stacked Vocab filter rows with `Search + ModalBottomSheet` filters.
- **Phase 3 — Quiz Quick-Launch & Categorized Settings:**  
  Move `Start Quiz` above the fold with saved preset summary + collapsible filter drawer; group Settings into the 5 clean sections.
- **Phase 4 — Magnetic Edge Bubble & Sleek Peek Pill (`FloatingBubbleView.kt`, `FuriganaOverlayView.kt`, `OverlayService.kt`):**  
  Implement edge-snapping handle + inward horizontal capsule expansion + slim top Peek pill, while keeping non-blocking hit targets intact.

---

## 6. Phase 3 Roadmap Architecture & UI Plan (4 Slices)

The Sumi Precision & Washi Light design system (`v1`–`v2`), Radial Freely-Floating Bubble + Bottom `SCAN`, Live Bubble Preview, and Free Online Translation are complete. **Phase 3** layers the 4 free, high-value Japanese study features cleanly onto the existing Android screens without adding visual clutter:

### Slice 1 — Spaced Repetition (SRS) + In-Game Sentence Mining + Overlay Themes + JSON Backup
1. **Database & Scheduler (`VocabDatabase.kt` `DB_VERSION = 6`, `SrsScheduler.kt`):**
   - Safe migration adding `srs_stage INTEGER NOT NULL DEFAULT 0`, `next_review_at INTEGER NOT NULL DEFAULT 0`, and `example_sentence TEXT NOT NULL DEFAULT ''`.
   - `OverlayService` records the enclosing Japanese OCR line (`example_sentence`) the first time a word is captured so learners always see *where* in the game they met a kanji.
   - `SrsScheduler` schedules intervals across stages `0..6` (`4h → 1d → 3d → 7d → 14d (auto-Learned prompt) → 30d`). Incorrect quiz answers drop stage by `1` (`min 1`) and schedule `4h` review.
2. **UI Placement:**
   - **Home (`SCR-01`):** Compact **`SRS Reviews Due`** strip directly below the Overlay Bar (`"14 reviews ready · Est. 2 min"` + **`Review`** pill jumping straight to Quiz `Due Reviews`).
   - **Library (`SCR-02`):** Subtle `SRS Stage` micro-tag beside JLPT (`SRS 3 · 3d`) + 1-line quoted game context sentence (`"スキルカードが手札にある"`) below the English gloss.
   - **Quiz (`SCR-03`):** Adds **`Due Reviews (14)`** priority chip in Quick Launch / Customize Filters; answer bar shows mined sentence + `"Stage 2 → 3 · Next in 3d"`.
3. **4 Overlay Furigana Color Themes (`FuriganaOverlayView.kt`, `OverlayPrefs.kt`, `SCR-04`):**
   - Swatch strip right under the Live Furigana Preview in **Settings → Overlay & Furigana**: **Cyan Night** (`#38BDF8` / `#0C111D`), **Sakura** (`#F472B6` / `#1D101B`), **Warm Amber** (`#FBBF24` / `#1C160C`), and **Minimal White** (`#FFFFFF` transparent outlined text).
4. **Full JSON Backup & Restore (`BackupManager.kt`, `SCR-02` & `SCR-04`):**
   - Uses Android SAF (`ActivityResultContracts.CreateDocument` / `OpenDocument`) to export/import Vocab, SRS stages, streaks, Quiz History, and Custom Readings in a single `.json` file.

### Slice 2 — 1-Tap AnkiDroid Mining + Shareable Community Reading Packs
1. **`AnkiDroidExporter.kt` (`SCR-02` & `SCR-05`):**
   - Queries `com.ichi2.anki.api` (`ContentProvider`) to insert notes directly into a `"FuriLens"` deck (**Front:** Kanji + highlighted in-game sentence; **Back:** Furigana reading + On/Kun + English + JLPT tag).
   - Graceful fallback to formatted TSV clipboard copy or CSV export toast if AnkiDroid is not installed.
   - Surfaces as a compact **`+ Anki`** pill inside both **Library** rows and **Peek Popup (`SCR-05`)**.
2. **`ReadingPackManager.kt` (`CompoundMerger.kt`, `SCR-04`):**
   - Import/export tiny JSON character & game-jargon override packs (e.g., *Gakumas Pack*, *Uma Musume Pack*, *Blue Archive Pack*) inside a **Custom Readings & Community Packs** `BottomSheetDialog` opened from Settings.

### Slice 3 — Offline Sentence & Grammar Breakdown (`KuromojiSentenceBreakdown.kt`)
1. **Zero-Key Offline Analyzer (`SCR-05`):**
   - Reuses the already-bundled Kuromoji IPADIC tokenizer to split the tapped line's full sentence into interactive **word/particle token chips** (`まだまだ [Adv]` · `実力不足 [Noun]` · `です [Aux]` · `けど [Conj]`), highlighting particles (`は`, `が`, `を`, `に`, `で`, `けど`), verb conjugations, dictionary forms, and offline JMdict English glosses right inside a collapsible drawer at the bottom of **Peek Popup** (`Breakdown` button).

### Slice 4 — Optional BYOK Gemini `✨ Explain` Inside Peek (`AiGrammarClient.kt`)
1. **Builds on existing `KEY_EN_USE_GEMINI` + `KEY_GEMINI_API_KEY` (`SCR-05`):**
   - Adds a **`✨ Explain`** action button in **Peek Popup** next to `Breakdown`.
   - Sends only the single Japanese sentence + tapped word to `gemini-3.5-flash-lite` and renders a 3-line card (*Natural Translation*, *Nuance in this scene*, *Grammar note*). If offline or unkeyed, points cleanly to Settings or falls back to Offline Breakdown.

---

## 7. Session Kanji Folders (`REC`) Plan (`DB_VERSION = 7`)

Allows learners to record all kanji detected during a specific game chapter, commu, or song directly into a named **Session Folder** with zero extra OCR overhead:
1. **Toggleable Bubble Pill (`SCR-05` & `SCR-04`):**
   - Adds an optional **`REC`** satellite pill (`KEY_BUBBLE_SHOW_FOLDER`, default ON, live-previewed in Settings) alongside `AUTO`, `PEEK`, and `EN`, extending `RadialBubbleLayout` to support up to 5 satellites without overlapping `SCAN` or screen edges.
   - Tapping **`REC`** opens a lightweight floating **Start Session Folder** card (pre-filled default like `"Gakumas · Dec 16 12:30"` + 1-tap recent folder chips, or instant auto-start if `"Ask folder name"` is turned off in Settings).
   - While recording, `REC ●` and the collapsed handle dot glow coral/rose (`#FB7185`), and a compact top-center pill (`REC · Kotone Commu 5 (6) [Stop]`) tracks captured words live. Tapping `REC ●` again ends the session cleanly.
2. **Normalized Relational Storage (`VocabDatabase.kt` v7 + `BackupManager.kt`):**
   - Adds `vocab_folders(id, name, created_at, updated_at)` and many-to-many join `vocab_folder_words(folder_id, word, added_at)` inside the existing background scan transaction (~0.1 ms, zero duplicated vocab rows, synced Learned/SRS state everywhere).
3. **Library Folders & Folder Quiz (`SCR-02` & `SCR-03`):**
   - Upgrades Library's top switcher to **3 segments (`Word List` | `Folders` | `JLPT Chart`)**: view folder cards with word count, mastery bar, **Open Words** (filters Word List with a dismissible `"Folder: ... ✕"` banner), **Rename**, **Quiz →** (launches Quiz scoped strictly to that folder), and **Delete** (keeps words safely in the main Word List).
