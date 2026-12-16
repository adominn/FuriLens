# FuriLens Native Android UI/UX Design Reference (`UIUX/v1`)

Offline interactive design system & mobile screen prototype for **FuriLens** (Android kanji overlay + immersion learning companion), modeled structurally after [`UIUX/v3`](file:///C:/Users/Adomin/Documents/Intern/CODL/MC-ABC%20System%20-%20Antigravity%206/UIUX/v3/README.md) and tailored strictly for **native Android Material 3** (`Theme.Material3.Dark.NoActionBar` + optional Washi Light mode).

- **100% Offline:** Static HTML5 + CSS3 + Vanilla JS. Zero external CDN links or remote webfonts.
- **Design Plan Status:** **DRAFT FOR USER APPROVAL** before modifying the Android XML/Kotlin views.

---

## 1. How to Review

Open [`index.html`](file:///C:/Users/Adomin/Documents/FuriLens/UIUX/v1/index.html) directly in Chrome/Edge:

```powershell
start "C:\Users\Adomin\Documents\FuriLens\UIUX\v1\index.html"
```

---

## 2. Directory Structure

```text
UIUX/v1/
├── index.html                    # Master Design Hub, Token Preview & Screen Inventory
├── README.md                     # Usage guide & structure overview
├── css/
│   ├── tokens.css                # "Sumi Precision" OLED dark & Washi light tokens
│   ├── base.css                  # Native Android Roboto / Noto Sans JP type & grid reset
│   └── components.css            # 390dp phone frame, divided KPIs, bubble & sheet UI
├── js/
│   └── ui.js                     # Offline interactive charts, filters, bubble & peek simulator
├── docs/
│   └── DESIGN_PLAN.md            # Audit, Color Spec, Bubble State Machine & Android Migration Plan
└── screens/
    ├── dashboard.html            # SCR-01: Home (Divided KPI + 3-Mode Chart + Focus Words)
    ├── vocab.html                # SCR-02: Library (Word List + Filter Bottom Sheet + JLPT Chart)
    ├── quiz.html                 # SCR-03: Quiz Hub (Quick-Launch, Active Question, Graduation)
    ├── settings.html             # SCR-04: Structured 5-Group Settings & Live Ruby Preview
    └── overlay-bubble.html       # SCR-05: Magnetic Docked Edge Bubble & Peek Mode Simulator
```

---

## 3. What Improves Over Current FuriLens UI

1. **Neutral "Sumi-Ink" Palette (No M3 Lavender Clash):** Eliminates Material 3's default purple/lavender active chip and bottom-nav indicator tints (`#4B4458`) in favor of true neutral `#0B0B0D` / `#141417` / `#1D1D22` charcoal surfaces with hairline `#27272E` borders.
2. **Data-Driven Color Restraint:** Replaces 4 differently colored KPI numbers (`blue`, `amber`, `green`, `purple`) with one crisp `2×2` hairline-divided KPI matrix using tabular numerals in high-contrast ink, reserving Cyan (`#38BDF8`) for active actions/data, Matcha Jade (`#34D399`) for Learned status, Amber (`#F59E0B`) for Peek/New Kanji, and Coral (`#F43F5E`) only for destructive/stop actions.
3. **Structured Filter & Quiz Flows Above the Fold:** Collapses 4 stacked filter rows on Word List into a `Search + [Filter Sheet]` bar, and turns Quiz Setup's 6 stacked sections into a 1-tap **Quick-Launch card** + collapsible `Customize Filters`.
4. **Magnetic Edge Bubble Over Games:** Replaces the tall `130dp` vertical button stack (`あ` + `AUTO` + `PEEK` + `EN`) with a slim `38×48dp` **Docked Edge Handle** that expands horizontally into `[あ Scan] [Auto ●] [Peek] [EN] [Clear]` on tap and swaps the full-screen yellow Peek frame for a minimal top-center pill (`Peek · Tap kanji [Done]`).
