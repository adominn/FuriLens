/**
 * FuriLens UIUX v1 — 100% Offline Interactive Controls
 * Zero external dependencies. Vanilla JS only.
 */

(function () {
  "use strict";

  // 1. Global Theme Switcher (Sumi Dark default <-> Washi Light)
  function applyTheme(theme) {
    if (theme === "light") {
      document.documentElement.setAttribute("data-theme", "light");
    } else {
      document.documentElement.removeAttribute("data-theme");
    }
    try {
      localStorage.setItem("furilens_ui_theme", theme);
    } catch (_) {}
    document.querySelectorAll("[data-theme-toggle]").forEach(function (btn) {
      btn.textContent = theme === "light" ? "Theme: Washi Light" : "Theme: Sumi Dark";
    });
  }

  function initThemeToggle() {
    var saved = "dark";
    try {
      saved = localStorage.getItem("furilens_ui_theme") || "dark";
    } catch (_) {}
    applyTheme(saved);

    document.querySelectorAll("[data-theme-toggle]").forEach(function (btn) {
      btn.addEventListener("click", function () {
        var isLight = document.documentElement.getAttribute("data-theme") === "light";
        applyTheme(isLight ? "dark" : "light");
      });
    });
  }

  // 2. Dashboard 7-Day Activity Mode Switcher (Words Seen / Learned / New Kanji)
  function initDashboardChart() {
    var container = document.querySelector("[data-dashboard-chart]");
    if (!container) return;

    var datasets = {
      words: {
        subtitle: "Words encountered per day",
        fill: "var(--accent-primary-bar-muted)",
        todayFill: "var(--accent-primary)",
        values: [
          { day: "Wed", count: 0 },
          { day: "Thu", count: 424 },
          { day: "Fri", count: 418 },
          { day: "Sat", count: 250 },
          { day: "Sun", count: 208 },
          { day: "Mon", count: 1301 },
          { day: "Tue", count: 414, today: true }
        ]
      },
      learned: {
        subtitle: "Distinct kanji marked Learned per day",
        fill: "var(--semantic-learned-muted)",
        todayFill: "var(--semantic-learned)",
        values: [
          { day: "Wed", count: 4 },
          { day: "Thu", count: 12 },
          { day: "Fri", count: 8 },
          { day: "Sat", count: 19 },
          { day: "Sun", count: 15 },
          { day: "Mon", count: 24 },
          { day: "Tue", count: 9, today: true }
        ]
      },
      new_kanji: {
        subtitle: "Kanji discovered for the first time per day",
        fill: "var(--semantic-peek-muted)",
        todayFill: "var(--semantic-peek)",
        values: [
          { day: "Wed", count: 0 },
          { day: "Thu", count: 28 },
          { day: "Fri", count: 17 },
          { day: "Sat", count: 11 },
          { day: "Sun", count: 9 },
          { day: "Mon", count: 42 },
          { day: "Tue", count: 6, today: true }
        ]
      }
    };

    var subtitleEl = container.querySelector("[data-chart-subtitle]");
    var barsHost = container.querySelector("[data-chart-bars]");
    var btns = container.querySelectorAll("[data-chart-mode]");

    function render(mode) {
      var ds = datasets[mode] || datasets.words;
      if (subtitleEl) subtitleEl.textContent = ds.subtitle;
      var maxVal = ds.values.reduce(function (m, v) { return Math.max(m, v.count); }, 1);
      barsHost.innerHTML = "";
      ds.values.forEach(function (d) {
        var col = document.createElement("div");
        col.className = "chart-col" + (d.today ? " today" : "");

        var num = document.createElement("div");
        num.className = "chart-num num";
        num.textContent = String(d.count);

        var track = document.createElement("div");
        track.className = "chart-track";

        var fill = document.createElement("div");
        fill.className = "chart-fill";
        var pct = d.count > 0 ? Math.max(10, Math.round((d.count / maxVal) * 100)) : 0;
        fill.style.height = pct + "%";
        fill.style.background = d.today ? ds.todayFill : ds.fill;

        var day = document.createElement("div");
        day.className = "chart-day";
        day.textContent = d.day;

        track.appendChild(fill);
        col.appendChild(num);
        col.appendChild(track);
        col.appendChild(day);
        barsHost.appendChild(col);
      });
    }

    btns.forEach(function (btn) {
      btn.addEventListener("click", function () {
        btns.forEach(function (b) { b.classList.remove("active"); });
        btn.classList.add("active");
        render(btn.getAttribute("data-chart-mode"));
      });
    });

    render("words");
  }

  // 3. Know Button Toggle on Focus Rows
  function initKnowButtons() {
    document.querySelectorAll(".know-btn[data-know-toggle]").forEach(function (btn) {
      btn.addEventListener("click", function () {
        var learned = btn.classList.toggle("is-learned");
        btn.textContent = learned ? "✓ Learned" : "Mark Learned";
      });
    });
  }

  // 4. Library Page: List / Folders / JLPT Chart Tabs + Filter Bottom Sheet + Multi-Select
  function initLibraryView() {
    var modeBtns = document.querySelectorAll("[data-lib-mode]");
    var listPane = document.querySelector("[data-lib-pane='list']");
    var foldersPane = document.querySelector("[data-lib-pane='folders']");
    var chartPane = document.querySelector("[data-lib-pane='chart']");

    function setLibraryMode(target) {
      modeBtns.forEach(function (x) {
        x.classList.toggle("active", x.getAttribute("data-lib-mode") === target);
      });
      if (listPane) listPane.style.display = target === "list" ? "flex" : "none";
      if (foldersPane) foldersPane.style.display = target === "folders" ? "flex" : "none";
      if (chartPane) chartPane.style.display = target === "chart" ? "flex" : "none";
    }

    if (modeBtns.length && listPane && chartPane) {
      modeBtns.forEach(function (b) {
        b.addEventListener("click", function () {
          setLibraryMode(b.getAttribute("data-lib-mode"));
        });
      });
    }

    // Interactive Session Folders (Open in Word List, Rename, Delete, Create)
    var activeFolderBanner = document.querySelector("[data-active-folder-banner]");
    var activeFolderName = document.querySelector("[data-active-folder-name]");
    var clearFolderBtn = document.querySelector("[data-clear-folder-filter]");
    if (clearFolderBtn && activeFolderBanner) {
      clearFolderBtn.addEventListener("click", function () {
        activeFolderBanner.classList.remove("visible");
      });
    }

    document.querySelectorAll("[data-folder-card]").forEach(function (card) {
      var titleEl = card.querySelector("[data-folder-title]");
      var openFolderBtn = card.querySelector("[data-folder-open]");
      var renameBtn = card.querySelector("[data-folder-rename]");
      var deleteBtn = card.querySelector("[data-folder-delete]");

      if (openFolderBtn && titleEl) {
        openFolderBtn.addEventListener("click", function () {
          if (activeFolderBanner && activeFolderName) {
            activeFolderName.textContent = "Folder: " + titleEl.textContent;
            activeFolderBanner.classList.add("visible");
          }
          setLibraryMode("list");
          showPhoneToast("Filtered to \"" + titleEl.textContent + "\"");
        });
      }
      if (renameBtn && titleEl) {
        renameBtn.addEventListener("click", function () {
          var next = window.prompt("Rename folder:", titleEl.textContent);
          if (next && next.trim()) {
            titleEl.textContent = next.trim();
            showPhoneToast("Renamed folder to \"" + next.trim() + "\"");
          }
        });
      }
      if (deleteBtn && titleEl) {
        deleteBtn.addEventListener("click", function () {
          var name = titleEl.textContent;
          card.remove();
          showPhoneToast("Deleted \"" + name + "\" (words kept in Word List)");
        });
      }
    });

    var newFolderBtn = document.querySelector("[data-new-folder-btn]");
    if (newFolderBtn) {
      newFolderBtn.addEventListener("click", function () {
        var name = window.prompt("New folder name:", "Gakumas Event Ch. 4");
        if (name && name.trim()) {
          showPhoneToast("Created folder \"" + name.trim() + "\"");
        }
      });
    }

    var sheet = document.querySelector("[data-filter-sheet]");
    var openBtn = document.querySelector("[data-open-filters]");
    var closeBtns = document.querySelectorAll("[data-close-filters]");
    if (sheet && openBtn) {
      openBtn.addEventListener("click", function () {
        sheet.classList.add("open");
      });
      closeBtns.forEach(function (btn) {
        btn.addEventListener("click", function () {
          sheet.classList.remove("open");
        });
      });
      sheet.addEventListener("click", function (ev) {
        if (ev.target === sheet) sheet.classList.remove("open");
      });
    }

    // Interactive chip selection inside filter sheet
    document.querySelectorAll("[data-chip-group]").forEach(function (group) {
      var chips = group.querySelectorAll(".m3-chip");
      chips.forEach(function (chip) {
        chip.addEventListener("click", function () {
          chips.forEach(function (c) { c.classList.remove("selected"); });
          chip.classList.add("selected");
        });
      });
    });

    // Multi-select demo on JLPT Chart tiles
    var selectBar = document.querySelector("[data-chart-select-bar]");
    var selectCount = document.querySelector("[data-chart-select-count]");
    var clearSelectBtn = document.querySelector("[data-chart-clear-select]");
    var tiles = document.querySelectorAll(".kanji-tile[data-kanji-tile]");

    function syncSelectionUi() {
      var selected = document.querySelectorAll(".kanji-tile.selected");
      if (selectBar && selectCount) {
        selectBar.style.display = selected.length > 0 ? "flex" : "none";
        selectCount.textContent = selected.length + " kanji selected";
      }
    }

    tiles.forEach(function (tile) {
      tile.addEventListener("click", function () {
        if (tile.classList.contains("locked")) return;
        tile.classList.toggle("selected");
        syncSelectionUi();
      });
    });

    if (clearSelectBtn) {
      clearSelectBtn.addEventListener("click", function () {
        tiles.forEach(function (t) { t.classList.remove("selected"); });
        syncSelectionUi();
      });
    }
  }

  // 5. Quiz Hub Screen Switcher (Setup / Active / Summary)
  function initQuizView() {
    var setupPane = document.querySelector("[data-quiz-pane='setup']");
    var activePane = document.querySelector("[data-quiz-pane='active']");
    var summaryPane = document.querySelector("[data-quiz-pane='summary']");
    if (!setupPane || !activePane || !summaryPane) return;

    function showPane(name) {
      setupPane.style.display = name === "setup" ? "flex" : "none";
      activePane.style.display = name === "active" ? "flex" : "none";
      summaryPane.style.display = name === "summary" ? "flex" : "none";
    }

    document.querySelectorAll("[data-quiz-goto]").forEach(function (btn) {
      btn.addEventListener("click", function () {
        showPane(btn.getAttribute("data-quiz-goto"));
      });
    });

    var filterToggle = document.querySelector("[data-quiz-customize-toggle]");
    var filterDrawer = document.querySelector("[data-quiz-customize-drawer]");
    if (filterToggle && filterDrawer) {
      filterToggle.addEventListener("click", function () {
        var open = filterDrawer.style.display !== "none";
        filterDrawer.style.display = open ? "none" : "flex";
        filterToggle.textContent = open ? "Customize Filters ▾" : "Hide Filters ▴";
      });
    }

    var choiceBtns = document.querySelectorAll("[data-quiz-choice]");
    var feedbackBar = document.querySelector("[data-quiz-feedback]");
    choiceBtns.forEach(function (btn) {
      btn.addEventListener("click", function () {
        var correct = btn.getAttribute("data-quiz-choice") === "correct";
        choiceBtns.forEach(function (c) {
          c.style.borderColor = c.getAttribute("data-quiz-choice") === "correct"
            ? "var(--semantic-learned)"
            : (c === btn && !correct ? "var(--semantic-danger)" : "var(--border-control)");
        });
        if (feedbackBar) feedbackBar.style.display = "flex";
      });
    });
  }

  // 6. Settings Live Ruby Preview, Overlay Theme Swatches, Live Bubble Preview & Packs Sheet
  function initSettingsView() {
    document.querySelectorAll(".android-switch[data-switch]").forEach(function (sw) {
      sw.addEventListener("click", function () {
        sw.classList.toggle("on");
      });
    });

    var sizeRange = document.querySelector("[data-ruby-size]");
    var previewRt = document.querySelector("[data-ruby-preview]");
    var sizeLabel = document.querySelector("[data-ruby-size-label]");
    if (sizeRange && previewRt && sizeLabel) {
      sizeRange.addEventListener("input", function () {
        var val = sizeRange.value;
        sizeLabel.textContent = val + "%";
        previewRt.style.fontSize = Math.round((10 * Number(val)) / 100) + "px";
      });
    }

    var rubyAll = document.querySelectorAll("[data-ruby-swatch-target]");
    document.querySelectorAll("[data-overlay-theme]").forEach(function (swatch) {
      swatch.addEventListener("click", function () {
        document.querySelectorAll("[data-overlay-theme]").forEach(function (s) { s.classList.remove("selected"); });
        swatch.classList.add("selected");
        var theme = swatch.getAttribute("data-overlay-theme");
        var colorMap = {
          cyan: { rt: "#38bdf8", bg: "rgba(12,17,29,0.88)" },
          sakura: { rt: "#f472b6", bg: "rgba(29,16,27,0.88)" },
          amber: { rt: "#fbbf24", bg: "rgba(28,22,12,0.88)" },
          white: { rt: "#ffffff", bg: "transparent" }
        };
        var cfg = colorMap[theme] || colorMap.cyan;
        rubyAll.forEach(function (el) {
          el.style.color = cfg.rt;
          el.style.background = cfg.bg;
        });
      });
    });

    // Live Bubble Size Preview in Settings
    var bubblePreviewStage = document.querySelector("[data-bubble-preview-stage]");
    var bubbleRange = document.querySelector("[data-bubble-size-range]");
    var bubbleLabel = document.querySelector("[data-bubble-size-label]");
    var bubbleShowScanSw = document.querySelector("[data-bubble-scan-toggle]");
    var bubbleShowRecSw = document.querySelector("[data-bubble-rec-toggle]");
    if (bubblePreviewStage && bubbleRange && bubbleLabel) {
      var previewExpanded = true;
      var centerBtn = bubblePreviewStage.querySelector("[data-bp-center]");
      var scanBtn = bubblePreviewStage.querySelector("[data-bp-scan]");
      var sats = Array.prototype.slice.call(bubblePreviewStage.querySelectorAll("[data-bp-sat]"));

      function layoutPreview() {
        var scale = Number(bubbleRange.value) / 100;
        bubbleLabel.textContent = "Bubble size: " + bubbleRange.value + "%";
        var showScan = !bubbleShowScanSw || bubbleShowScanSw.classList.contains("on");
        var showRec = !bubbleShowRecSw || bubbleShowRecSw.classList.contains("on");
        var w = bubblePreviewStage.clientWidth || 320;
        var h = bubblePreviewStage.clientHeight || 152;
        var cx = w * 0.5;
        var cy = h * 0.58;
        var cd = 44 * scale;
        var sw = 46 * scale;
        var sh = 24 * scale;

        if (centerBtn) {
          centerBtn.style.width = Math.round(cd) + "px";
          centerBtn.style.height = Math.round(cd) + "px";
          centerBtn.style.fontSize = Math.round(16 * scale) + "px";
          centerBtn.style.left = Math.round(cx - cd / 2) + "px";
          centerBtn.style.top = Math.round(cy - cd / 2) + "px";
        }
        if (scanBtn) {
          var bsw = 42 * scale;
          var bsh = 18 * scale;
          scanBtn.style.display = showScan ? "flex" : "none";
          scanBtn.style.width = Math.round(bsw) + "px";
          scanBtn.style.height = Math.round(bsh) + "px";
          scanBtn.style.fontSize = Math.max(7.5, Math.round(8.5 * scale)) + "px";
          scanBtn.style.left = Math.round(cx - bsw / 2) + "px";
          scanBtn.style.top = Math.round(cy + cd / 2 + 2.5 * scale) + "px";
        }

        var visibleSats = sats.filter(function (s) {
          return !(s.hasAttribute("data-bp-rec") && !showRec);
        });
        var r = (visibleSats.length >= 4 ? 54 : 47) * scale;
        var angles = visibleSats.length >= 4 ? [-164, -115, -65, -16] : [-150, -90, -30];

        sats.forEach(function (sat) { sat.classList.remove("visible"); });
        visibleSats.forEach(function (sat, idx) {
          if (!previewExpanded) return;
          var deg = angles[idx % angles.length];
          var rad = (deg * Math.PI) / 180;
          var sx = cx + r * Math.cos(rad);
          var sy = cy + r * Math.sin(rad);
          sat.style.width = Math.round(sw) + "px";
          sat.style.height = Math.round(sh) + "px";
          sat.style.fontSize = Math.max(8, Math.round(9.5 * scale)) + "px";
          sat.style.left = Math.round(sx - sw / 2) + "px";
          sat.style.top = Math.round(sy - sh / 2) + "px";
          sat.classList.add("visible");
        });
      }

      if (centerBtn) {
        centerBtn.addEventListener("click", function () {
          previewExpanded = !previewExpanded;
          layoutPreview();
        });
      }
      bubbleRange.addEventListener("input", layoutPreview);
      if (bubbleShowScanSw) bubbleShowScanSw.addEventListener("click", layoutPreview);
      if (bubbleShowRecSw) bubbleShowRecSw.addEventListener("click", layoutPreview);
      layoutPreview();
    }

    // Community Packs / Backup Modal Sheet in Settings or Library
    var packsSheet = document.querySelector("[data-packs-sheet]");
    document.querySelectorAll("[data-open-packs]").forEach(function (btn) {
      btn.addEventListener("click", function () {
        if (packsSheet) packsSheet.classList.add("open");
      });
    });
    document.querySelectorAll("[data-close-packs]").forEach(function (btn) {
      btn.addEventListener("click", function () {
        if (packsSheet) packsSheet.classList.remove("open");
      });
    });
    if (packsSheet) {
      packsSheet.addEventListener("click", function (ev) {
        if (ev.target === packsSheet) packsSheet.classList.remove("open");
      });
    }
  }

  function showPhoneToast(msg) {
    var toast = document.querySelector("[data-phone-toast]");
    if (!toast) return;
    toast.textContent = msg;
    toast.classList.add("visible");
    clearTimeout(toast._tid);
    toast._tid = setTimeout(function () {
      toast.classList.remove("visible");
    }, 2200);
  }

  function initAnkiButtons() {
    document.querySelectorAll("[data-anki-btn]").forEach(function (btn) {
      btn.addEventListener("click", function () {
        btn.classList.add("done");
        btn.textContent = "✓ In Anki";
        showPhoneToast("Exported to AnkiDroid · Deck \"FuriLens\"");
      });
    });
  }

  // 7. In-Game Freely-Floating Radial Bubble + Peek Phase 3 Mode Simulator
  function initOverlaySimulator() {
    var gameCanvas = document.querySelector("[data-game-canvas]");
    if (!gameCanvas) return;

    var bubblePosCycle = document.querySelector("[data-toggle-bubble-pos]");
    var radialCenter = document.querySelector("[data-radial-center]");
    var radialLabel = document.querySelector("[data-radial-label]");
    var bottomScan = document.querySelector("[data-radial-scan]");
    var radialSats = Array.prototype.slice.call(document.querySelectorAll("[data-radial-sat]"));
    var peekPill = document.querySelector("[data-peek-pill]");
    var recPill = document.querySelector("[data-rec-pill]");
    var recLabel = document.querySelector("[data-rec-label]");
    var recStopBtn = document.querySelector("[data-rec-stop]");
    var sessionPopup = document.querySelector("[data-session-popup]");
    var sessionInput = document.querySelector("[data-session-name-input]");
    var sessionStartBtn = document.querySelector("[data-session-start]");
    var sessionCancelBtn = document.querySelector("[data-session-cancel]");
    var peekPopup = document.querySelector("[data-peek-popup]");
    var handleDot = document.querySelector("[data-handle-dot]");

    var autoOn = true;
    var peekOn = false;
    var enOn = false;
    var recOn = false;
    var activeFolderTitle = "Kotone Commu 5";
    var recCapturedCount = 6;
    var expanded = false;
    var pageIdx = 0;
    var posMode = 0; // 0 = Center open area, 1 = Left wall, 2 = Right wall

    var peekPages = [
      { word: "緊張", reading: "きんちょう", jlpt: "N2", otherLabel: "Also ", otherVal: "きんちょー", english: "tension; mental strain; nervousness", meta: "Compound Word · 1 / 3" },
      { word: "緊", reading: "きん", jlpt: "N1", on: "きん", kun: "し.める、し.まる", english: "tense; solid; hard; tighten", meta: "Kanji '緊' · 2 / 3" },
      { word: "張", reading: "ちょう", jlpt: "N2", on: "ちょう", kun: "は.る、-は.り、-ば.り", english: "counter for bows & stringed instruments; stretch; spread", meta: "Kanji '張' · 3 / 3" }
    ];

    var breakdownTokens = [
      { surf: "かなり", pos: "Adv", read: "かなり", mean: "considerably; fairly; quite" },
      { surf: "緊張", pos: "Noun", read: "きんちょう", mean: "tension; nervousness" },
      { surf: "し", pos: "Verb", read: "する", mean: "to do / feel" },
      { surf: "てき", pos: "Aux", read: "てくる", mean: "gradually starting to..." },
      { surf: "ました", pos: "Past", read: "ます", mean: "(polite past ending)" }
    ];

    function positionRadial() {
      if (!radialCenter) return;
      var w = gameCanvas.clientWidth || 390;
      var h = gameCanvas.clientHeight || 720;
      var anchors = [
        { name: "Position: Free Float (Center)", cx: w * 0.54, cy: h * 0.45, angles: [-164, -115, -65, -16] },
        { name: "Position: Near Left Wall", cx: 34, cy: h * 0.45, angles: [-74, -40, -6, 28] },
        { name: "Position: Near Right Wall", cx: w - 34, cy: h * 0.45, angles: [152, 186, 220, 254] }
      ];
      var cfg = anchors[posMode % anchors.length];
      if (bubblePosCycle) bubblePosCycle.textContent = cfg.name + " (Switch)";

      var cd = 44;
      radialCenter.style.left = Math.round(cfg.cx - cd / 2) + "px";
      radialCenter.style.top = Math.round(cfg.cy - cd / 2) + "px";
      if (radialLabel) {
        radialLabel.textContent = enOn ? "EN" : "あ";
      }

      if (bottomScan) {
        bottomScan.style.left = Math.round(cfg.cx - 21) + "px";
        bottomScan.style.top = Math.round(cfg.cy + cd / 2 + 4) + "px";
      }

      var r = radialSats.length >= 4 ? 58 : 52;
      radialSats.forEach(function (sat, idx) {
        if (!expanded) {
          sat.classList.remove("visible");
          return;
        }
        var rad = (cfg.angles[idx % cfg.angles.length] * Math.PI) / 180;
        var sx = cfg.cx + r * Math.cos(rad);
        var sy = cfg.cy + r * Math.sin(rad);
        sat.style.left = Math.round(sx - 23) + "px";
        sat.style.top = Math.round(sy - 12) + "px";
        sat.classList.add("visible");
      });
    }

    function syncStates() {
      var autoBtn = document.querySelector("[data-qb-auto]");
      var peekBtn = document.querySelector("[data-qb-peek]");
      var enBtn = document.querySelector("[data-qb-en]");
      var recBtn = document.querySelector("[data-qb-rec]");

      if (autoBtn) {
        autoBtn.classList.toggle("auto-on", autoOn);
        autoBtn.textContent = autoOn ? "AUTO ●" : "AUTO";
      }
      if (peekBtn) {
        peekBtn.classList.toggle("peek-on", peekOn);
        peekBtn.textContent = peekOn ? "PEEK ●" : "PEEK";
      }
      if (enBtn) {
        enBtn.classList.toggle("en-on", enOn);
        enBtn.textContent = enOn ? "EN ●" : "EN";
      }
      if (recBtn) {
        recBtn.classList.toggle("rec-on", recOn);
        recBtn.textContent = recOn ? "REC ●" : "REC";
      }
      if (handleDot) {
        handleDot.style.background = recOn
          ? "#fb7185"
          : (enOn ? "#a78bfa" : (peekOn ? "var(--semantic-peek)" : (autoOn ? "var(--semantic-learned)" : "var(--text-muted)")));
      }
      gameCanvas.classList.toggle("peek-active", peekOn);
      if (peekPill) peekPill.classList.toggle("visible", peekOn);
      if (recPill) {
        recPill.classList.toggle("visible", recOn && !peekOn);
        if (recLabel) recLabel.textContent = "REC · " + activeFolderTitle + " (" + recCapturedCount + ")";
      }
      if (!peekOn && peekPopup) peekPopup.classList.remove("open");
      positionRadial();
    }

    if (radialCenter) {
      radialCenter.addEventListener("click", function () {
        expanded = !expanded;
        positionRadial();
      });
    }
    if (bottomScan) {
      bottomScan.addEventListener("click", function () {
        if (recOn) {
          recCapturedCount += 3;
          syncStates();
          showPhoneToast("Saved +3 kanji to \"" + activeFolderTitle + "\" (" + recCapturedCount + " total)");
        } else {
          showPhoneToast("Scanned frame · Found 6 kanji words");
        }
      });
    }
    if (bubblePosCycle) {
      bubblePosCycle.addEventListener("click", function () {
        posMode = (posMode + 1) % 3;
        expanded = true;
        positionRadial();
      });
    }

    var autoBtn = document.querySelector("[data-qb-auto]");
    var peekBtn = document.querySelector("[data-qb-peek]");
    var enBtn = document.querySelector("[data-qb-en]");
    var recBtn = document.querySelector("[data-qb-rec]");
    var peekDoneBtn = document.querySelector("[data-peek-done]");

    if (autoBtn) autoBtn.addEventListener("click", function () { autoOn = !autoOn; syncStates(); });
    if (peekBtn) peekBtn.addEventListener("click", function () { peekOn = !peekOn; syncStates(); });
    if (enBtn) enBtn.addEventListener("click", function () { enOn = !enOn; syncStates(); });
    if (peekDoneBtn) peekDoneBtn.addEventListener("click", function () { peekOn = false; syncStates(); });

    function stopRecordingSession() {
      recOn = false;
      syncStates();
      showPhoneToast("Saved " + recCapturedCount + " kanji to \"" + activeFolderTitle + "\"");
    }

    if (recBtn) {
      recBtn.addEventListener("click", function () {
        if (recOn) {
          stopRecordingSession();
        } else if (sessionPopup) {
          sessionPopup.classList.add("open");
        }
      });
    }
    if (recStopBtn) {
      recStopBtn.addEventListener("click", stopRecordingSession);
    }
    if (sessionCancelBtn && sessionPopup) {
      sessionCancelBtn.addEventListener("click", function () {
        sessionPopup.classList.remove("open");
      });
    }
    if (sessionStartBtn && sessionPopup) {
      sessionStartBtn.addEventListener("click", function () {
        var typed = sessionInput ? sessionInput.value.trim() : "";
        activeFolderTitle = typed || "Gakumas · Dec 16 12:30";
        recCapturedCount = 6;
        recOn = true;
        sessionPopup.classList.remove("open");
        syncStates();
        showPhoneToast("Recording kanji into \"" + activeFolderTitle + "\"");
      });
    }
    document.querySelectorAll("[data-session-recent]").forEach(function (chip) {
      chip.addEventListener("click", function () {
        var folder = chip.getAttribute("data-session-recent");
        if (sessionInput && folder) sessionInput.value = folder;
      });
    });

    function renderPeekPage() {
      if (!peekPopup) return;
      var p = peekPages[pageIdx];
      peekPopup.querySelector("[data-pp-word]").textContent = p.word;
      peekPopup.querySelector("[data-pp-reading]").textContent = p.reading;
      peekPopup.querySelector("[data-pp-jlpt]").textContent = p.jlpt;
      peekPopup.querySelector("[data-pp-english]").textContent = p.english;
      peekPopup.querySelector("[data-pp-meta]").textContent = p.meta;
      var altEl = peekPopup.querySelector("[data-pp-alt]");
      if (p.on || p.kun) {
        altEl.innerHTML =
          '<span style="color:var(--accent-primary);font-weight:700">On </span>' + (p.on || "—") +
          (p.kun ? ' &nbsp; <span style="color:var(--semantic-learned);font-weight:700">Kun </span>' + p.kun : "");
      } else {
        altEl.innerHTML = '<span style="color:#94a3b8;font-weight:700">' + p.otherLabel + '</span>' + p.otherVal;
      }
    }

    document.querySelectorAll(".peek-target").forEach(function (el) {
      el.addEventListener("click", function () {
        if (!peekOn) return;
        pageIdx = 0;
        renderPeekPage();
        peekPopup.classList.add("open");
      });
    });

    if (peekPopup) {
      peekPopup.querySelector("[data-pp-prev]").addEventListener("click", function () {
        pageIdx = (pageIdx - 1 + peekPages.length) % peekPages.length;
        renderPeekPage();
      });
      peekPopup.querySelector("[data-pp-next]").addEventListener("click", function () {
        pageIdx = (pageIdx + 1) % peekPages.length;
        renderPeekPage();
      });
      peekPopup.querySelector("[data-pp-close]").addEventListener("click", function () {
        peekPopup.classList.remove("open");
      });

      var btnBreakdown = peekPopup.querySelector("[data-pp-btn-breakdown]");
      var btnExplain = peekPopup.querySelector("[data-pp-btn-explain]");
      var drawerBreakdown = peekPopup.querySelector("[data-pp-breakdown]");
      var drawerExplain = peekPopup.querySelector("[data-pp-explain]");
      var tokenHost = peekPopup.querySelector("[data-pp-tokens]");
      var tokenDetail = peekPopup.querySelector("[data-pp-token-detail]");

      if (tokenHost && tokenDetail) {
        breakdownTokens.forEach(function (tok, i) {
          var chip = document.createElement("button");
          chip.type = "button";
          chip.className = "pp-token-chip" + (i === 1 ? " selected" : "");
          chip.innerHTML = tok.surf + "<span>" + tok.pos + "</span>";
          chip.addEventListener("click", function () {
            tokenHost.querySelectorAll(".pp-token-chip").forEach(function (c) { c.classList.remove("selected"); });
            chip.classList.add("selected");
            tokenDetail.textContent = tok.surf + " (" + tok.read + ") · " + tok.pos + " — " + tok.mean;
          });
          tokenHost.appendChild(chip);
        });
      }

      if (btnBreakdown && drawerBreakdown) {
        btnBreakdown.addEventListener("click", function () {
          var opening = !drawerBreakdown.classList.contains("open");
          drawerBreakdown.classList.toggle("open", opening);
          btnBreakdown.classList.toggle("active", opening);
          if (opening && drawerExplain && btnExplain) {
            drawerExplain.classList.remove("open");
            btnExplain.classList.remove("active");
          }
        });
      }

      if (btnExplain && drawerExplain) {
        btnExplain.addEventListener("click", function () {
          var opening = !drawerExplain.classList.contains("open");
          drawerExplain.classList.toggle("open", opening);
          btnExplain.classList.toggle("active", opening);
          if (opening && drawerBreakdown && btnBreakdown) {
            drawerBreakdown.classList.remove("open");
            btnBreakdown.classList.remove("active");
          }
        });
      }
    }

    syncStates();
  }

  document.addEventListener("DOMContentLoaded", function () {
    initThemeToggle();
    initDashboardChart();
    initKnowButtons();
    initLibraryView();
    initQuizView();
    initSettingsView();
    initAnkiButtons();
    initOverlaySimulator();
  });
})();
