#!/usr/bin/env python3
"""Regression checks for the full-height Core Engine three-column Floating Panel."""
from pathlib import Path

ROOT = Path(__file__).resolve().parent
JAVA = ROOT / "app/src/main/java/com/gamespace/app"
B = (JAVA / "FloatingControlBubble.kt").read_text()
S = (JAVA / "OverlayService.kt").read_text()
THEME = (JAVA / "GameSuiteTheme.kt").read_text()
HUD = (JAVA / "HudBComponents.kt").read_text()
HEX = (JAVA / "GameModeHexagonView.kt").read_text()
MODE_OVERLAY = (JAVA / "GameModeOverlay.kt").read_text()
PANEL_ICONS = (JAVA / "FloatingPanelIconView.kt").read_text()
GAUGE = (JAVA / "HudCpuGaugeView.kt").read_text()
SESSION = (JAVA / "GameSessionManager.kt").read_text()
MODE = (JAVA / "GameModeProfileController.kt").read_text()
SFX = (JAVA / "SingularityActivationSfx.kt").read_text()
WF = (ROOT / ".github/workflows/build-apk.yml").read_text()
DISPLAY = (JAVA / "DisplayController.kt").read_text()
PROFILES = (JAVA / "TouchFeatureSettings.kt").read_text()
SENS = (JAVA / "SensitivityAdvancedOverlay.kt").read_text()
NEXUS = (JAVA / "NexusModels.kt").read_text()
NEXUS_ENGINE = (JAVA / "NexusShellEngine.kt").read_text()
CMAKE = (ROOT / "app/src/main/cpp/CMakeLists.txt").read_text()

checks = []
def check(name, ok):
    checks.append((name, bool(ok)))

check("Four primary windows attach: Core Engine, Crosshair System, Quick Toggle and bottom dock",
      all(x in B for x in ['addWindow("left", leftDeck, leftLp)', 'addWindow("middle", middleDeck, middleLp)',
                           'addWindow("quick", quickDeck, quickLp)', 'addWindow("bottom", dock, dockLp)'])
      and 'addWindow("header"' not in B)
check("Three-column layout uses safe display bounds and fills available screen height",
      all(x in B for x in ["safeDisplayBounds()", "0.255f", "0.455f", "height - 5 - 7 - dockH - 6"]))
check("Core Engine replaces System Radar and the old CPU text label",
      'text = "CORE ENGINE"' in B and 'SYSTEM RADAR' not in B and 'CPU  N/A' not in B
      and 'HudSixAxisRadarView(context' not in B and 'systemRadarView' not in B)
check("Core Engine CPU dial is driven by actual system CPU metrics",
      'HudCpuGaugeView(context)' in B and 'coreEngineGaugeView?.setUsage(snap.cpuUsagePercent)' in B
      and 'CPU CORE LOAD' in GAUGE and 'ENERGY TELEMETRY  /  LIVE' in GAUGE and 'cometAngle' in GAUGE and 'usagePercent' in GAUGE)
check("Reference stat row retains temperature, FPS and session without BAT/CPU source prefix",
      all(x in B for x in ['stat("SUHU"', 'stat("FPS"', 'stat("SESI"'])
      and '"BAT " + ' not in B and '"CPU " + ' not in B)
check("Singularity, Balanced and Saver profiles live on the Core Engine deck",
      all(x in B for x in ['"SINGULARITY"', '"BALANCED"', '"SAVER"', 'applyInlineGameMode(mode)'])
      and 'Triple("controller", "MODE", "mode")' not in B)
check("Original animated hexagon and profile transitions remain connected to Core Engine",
      'GameModeHexagonView(context, active)' in B and 'modeHexagonView?.setMode(mode, animate = true)' in B
      and 'modeHexagonView?.playSingularityActivation()' in B)
mode_start = B.index("val orderedModes = listOf(")
mode_end = B.index("orderedModes.forEach", mode_start)
mode_order = B[mode_start:mode_end]
check("Mode activation buttons are ordered Singularity left, Balanced center and Saver right",
      mode_order.index("Mode.PERFORMANCE") < mode_order.index("Mode.BALANCED") < mode_order.index("Mode.BATTERY_SAVER"))
check("Singularity uses a short activation pulse, restrained orbital motion and lightweight geometry",
      'duration = 850L' in HEX and 'duration = if (singularity) 18_000L else 5_200L' in HEX
      and 'if (singularity) {' in HEX and 'drawHex(canvas, cx, cy, radius * 1.015f, paint)' in HEX
      and 'drawFourDimensionalPlasma' not in HEX and 'drawPlasmaOrbit' not in HEX)
check("Singularity rails and chassis are thicker than the baseline radar strokes",
      'paint.strokeWidth = 3.1f * density' in HEX and 'paint.strokeWidth = 3.0f * density' in HEX
      and 'paint.strokeWidth = 2.7f * density' in HEX)
check("Singularity SFX remains wired to a successful Performance apply",
      'SingularityActivationSfx.play(context.applicationContext)' in B
      and 'R.raw.singularity_activation' in SFX and 'MediaPlayer.create(' in SFX)
check("Center Crosshair System keeps preview, Live Editor and Monitor",
      all(x in B for x in ['renderCrosshairHome(content)', 'CrosshairPreviewView(context)',
                            'Live Editor', 'Monitor', 'openCrosshairEditor()', 'renderMonitorPanel()']))
check("Live Editor hides regular panel windows and opens a compact pass-through dock",
      all(x in B for x in ['removeAllWindows()', 'FLAG_NOT_TOUCH_MODAL', 'Gravity.BOTTOM or Gravity.END',
                            'LIVE CROSSHAIR EDITOR', 'DRAG THE RETICLE DIRECTLY IN-GAME'])
      and 'WindowManager.LayoutParams.MATCH_PARENT,\\n                WindowManager.LayoutParams.MATCH_PARENT' not in B)
check("Actual crosshair overlay is draggable and reports movement to the service",
      'attachMoveHandling(drawView, layoutParams, density)' in (JAVA / "CrosshairOverlayView.kt").read_text()
      and 'onCrosshairMovePosition(updated)' in S
      and 'crosshairOverlay.updateStyle(style)' in S)
check("Quick Toggle retains Sensitivity, Nexus, Macro, Crosshair and Monitor HUD",
      all(x in B for x in ['addToggle(content, "Sensitivity"', 'addToggle(content, "Nexus"',
                            'addToggle(content, "Macro"', 'addToggle(content, "Crosshair"',
                            'addToggle(content, "Monitor HUD"'])
      and all(x not in B for x in ['addToggle(content, "Drag"', 'addToggle(content, "Stable Aim"']))

check("Quick Toggle initially presents System and Minecraft with a back control",
      all(x in B for x in ['showQuickToggleSection(null)', 'buildQuickToggleChooser(content)',
                            '"System"', '"Minecraft"', 'headerButton("back")',
                            'quickToggleBackButton?.visibility = if (quickToggleSection == null) View.GONE else View.VISIBLE'])
      and 'headerButton("back") { showQuickToggleSection(null) }' in B
      and '"Shortcut"' not in B
      and "buildShortcutQuickSection" not in B)

MINECRAFT = (JAVA / "MinecraftQuickModule.kt").read_text()
MINECRAFT_ACTIVITY = (JAVA / "MinecraftFeatureActivity.kt").read_text()
SLIME_FINDER = (JAVA / "MinecraftSlimeChunkFinderView.kt").read_text()
check("Minecraft category contains five tools and opens the three wide-screen helpers",
      all(name in MINECRAFT for name in ['Koordinat Mengambang', 'Pengubah Dimensi', 'Daftar Persiapan', 'Asisten Ramuan', 'Slime Chunk Finder'])
      and all(icon in MINECRAFT for icon in ['"minecraft"', '"compass"', '"obsidian"', '"checklist"', '"potion"', '"slime"'])
      and all(call in MINECRAFT for call in ['onOpenImmersiveFeature("potion")', 'onOpenImmersiveFeature("dimension")', 'onOpenImmersiveFeature("slime")'])
      and 'openMinecraftImmersiveFeature(feature)' in B
      and 'onOpenImmersiveFeature = { feature -> openMinecraftImmersiveFeature(feature) }' in B
      and 'MinecraftPixelIconView' in MINECRAFT
      and 'MinecraftPixelIconView(context, "slime")' in SLIME_FINDER)
check("Floating Coordinate keeps per-location XYZ, icon, dimension and independent toggles",
      all(token in MINECRAFT for token in ['coordinate_entries', 'coordinate_master_on',
                                            'landmarkTypes', 'updateWaypoint(waypoint.copy(enabled = enabled))',
                                            'item.optBoolean("enabled", false)']))
check("Coordinate overlay is a separate draggable overlay and survives panel collapse",
      'wm.addView(root, lp)' in MINECRAFT
      and 'MotionEvent.ACTION_MOVE' in MINECRAFT
      and 'wm.updateViewLayout(view, lp)' in MINECRAFT
      and 'minecraftModule?.dispose()' in B)
check("Dimension Converter is full-screen, keyboard-focusable and only supports Nether/Overworld",
      all(token in MINECRAFT_ACTIVITY for token in ['x / 8.0', 'z / 8.0', 'x * 8.0', 'z * 8.0',
                                                     'listOf("Overworld", "Nether")', 'SOFT_INPUT_ADJUST_RESIZE'])
      and "The End" not in MINECRAFT and "The End" not in MINECRAFT_ACTIVITY
      and 'onOpenImmersiveFeature = { feature -> openMinecraftImmersiveFeature(feature) }' in B
      and 'onOpenImmersiveFeature("dimension")' in MINECRAFT)
check("Daftar Persiapan stores custom and completed tasks and displays progress",
      all(token in MINECRAFT for token in ['checklist_items', 'TAMBAH LANGKAH',
                                            'saveTasks(loadTasks().map', 'ProgressBar']))
check("Collapsed edge handle uses the layered crimson Blade Energy design",
      'BladeEnergyHandleView(context, side)' in B
      and 'FrameLayout.LayoutParams(dp(28), dp(104), Gravity.CENTER)' in B
      and 'class BladeEnergyHandleView' in (JAVA / "BladeEnergyHandleView.kt").read_text())
check("Edge handle keeps tap, inward swipe, side flip and vertical reposition interactions",
      all(x in B for x in ['openInward = if (side == "right") dx < 0 else dx > 0',
                            'prefs.edit().putString("edge_side"',
                            'prefs.edit().putInt("edge_y_dp"',
                            'expandPanel()']))
check("Top-right chevron collapses only the panel and leaves the edge handle active",
      'headerButton("collapse")' in B
      and 'collapsePanel()' in B
      and 'OverlayRecoveryStore.dismissForCurrentGame(context)' not in B[B.index('headerButton("collapse")'):B.index('deck.addView(quickHeader')]
      and 'context.stopService(Intent(context, OverlayService::class.java))' not in B[B.index('headerButton("collapse")'):B.index('deck.addView(quickHeader')])
check("Collapse chevron points toward the configured edge",
      '"chevron-left"' in B and '"chevron-right"' in B
      and '"chevron-left"' in (JAVA / "HudBComponents.kt").read_text()
      and '"chevron-right"' in (JAVA / "HudBComponents.kt").read_text())

check("Volume and brightness controls remain in the right deck",
      'buildVolumeControl()' in B and 'buildBrightnessControl()' in B)
check("Bottom dock uses four reference destinations and removes the standalone MODE destination",
      all(x in B for x in ['Triple("crosshair", "AIM", "aim")', 'Triple("network", "NET", "net")',
                            'Triple("tools", "TOOLS", "wrench")', 'Triple("information", "INFO", "info")'])
      and 'Triple("controller", "MODE", "mode")' not in B)
check("Dock active state retains the underline and outline icon treatment",
      'tag = "hud-tab-indicator"' in B and 'LinearLayout.LayoutParams(-1, dp(2))' in B
      and 'FloatingPanelIconView(context, iconKind)' in B)
check("Theme Studio recolors panel accents, CPU gauge and icons without changing the mode hexagon",
      'GameSuiteTheme.accents.groupBy { it.family }' in B and 'GridLayout(context)' in B
      and 'coreEngineGaugeView?.setAccent(NEON)' in B
      and 'fun withAccent(accent: Int)' in HUD and 'view is HudCpuGaugeView' in B
      and 'modeHexagonView?.setThemeAccent' not in B and 'view is GameModeHexagonView' not in B
      and 'fun setThemeAccent' not in HEX
      and 'if (view is FloatingPanelIconView)' in B
      and 'view.setThemeAccent(accent)' in B
      and 'is FloatingPanelIconView -> view.setThemeAccent(accent)' in THEME)
check("Mode colors are fixed and independent from Theme Studio",
      all(x in HEX for x in ['GameModeProfileController.Mode.PERFORMANCE -> Color.rgb(239, 244, 252)',
                             'GameModeProfileController.Mode.BALANCED -> Color.rgb(49, 200, 255)',
                             'GameModeProfileController.Mode.BATTERY_SAVER -> Color.rgb(57, 255, 106)']))
check("Singularity runs a restrained continuous orbital loop only in Performance mode",
      all(x in MODE_OVERLAY for x in ['startSingularityLoop()', 'drawSingularityRails(canvas, cx, cy, r)',
                             'repeatCount = ValueAnimator.INFINITE', 'duration = 12_000L', 'singularitySpin',
                             'mode != GameModeProfileController.Mode.PERFORMANCE'])
      and 'drawModePlasma(canvas, cx, cy, r)' in MODE_OVERLAY)
check("Floating Panel removes the system-wide Refresh Rate tool",
      'toolRow("◷", "Refresh Rate"' not in B and "private fun renderRefreshRatePanel" not in B)
check("Floating Panel gates Shizuku-powered controls through the premium core screen",
      all(x in B for x in ['requireReady(context, "Sensitivity")', 'requireReady(context, "Macro Trigger")',
                           'requireReady(context, "Nexus")', 'requireReady(context, "Game Mode")'])
      and "ACTIVATE SHIZUKU" in (JAVA / "ShizukuFeatureGate.kt").read_text())
check("Theme Studio uses crimson when no user accent has been selected",
      'prefs.edit().putString(KEY, "#FF1744").apply()' in THEME
      and 'Color.rgb(255, 23, 68)' in THEME)
check("Network page continues to use live connection telemetry and TCP measurement",
      all(x in B for x in ['networkMonitor.latest()', 'PingMonitor.measure()', 'r.jitterMs',
                            'r.packetLossPercent', 'NET_CAPABILITY_VALIDATED'])
      and 'bukan ICMP ping murni' in B)
check("Refresh-rate changes remain vendor-aware and reversible",
      all(x in DISPLAY for x in ['isXiaomi()', 'user_refresh_rate', 'miui_refresh_rate',
                                  'awaitPhysicalMode(context, target)', 'restoreSetting(context, key, previous)']))
check("Touch runtime stores Sensitivity only",
      'val sensitivity: SensitivitySettings' in PROFILES
      and 'DragSettings' not in PROFILES and 'StableAimSettings' not in PROFILES)
check("Sensitivity editor remains separate from Drag and Stable Aim",
      all(x not in SENS for x in ['GS DRAG', 'GS STABLE AIM', 'dragEnabled', 'stableAimEnabled']))
check("Sensitivity remains connected to the native engine; removed touch tools are absent",
      all(x in S for x in ['onToggleSensitivity', 'onSensitivityChanged', 'SensitivityShizukuClient'])
      and all(x not in S + B + CMAKE for x in ['onToggleDrag', 'onToggleStableAim', 'DragSettings', 'StableAimSettings', 'gscore_touch_engine.cpp'])
      and 'sensitivity_engine_v2.cpp' in CMAKE and 'ACTION_MACRO_REFRESH_TRIGGERS' in SESSION)
check("Nexus and Macro engines remain in independent modules",
      'MacroShizukuClient' in S and 'nexus_independent_store_v1' in NEXUS
      and 'cancelRequested' in NEXUS_ENGINE)
check("Panel keeps its established four-window geometry while the refresh workload is reduced",
      all(x in B for x in ['addWindow("left", leftDeck, leftLp)', 'addWindow("middle", middleDeck, middleLp)',
                      'addWindow("quick", quickDeck, quickLp)', 'addWindow("bottom", dock, dockLp)',
                      'handler.postDelayed(this, 2000L)']))
check("Floating Panel glyphs use purpose-specific artwork with Theme Studio accent colors",
      'HudLineIconView' not in B and 'FloatingPanelIconView' in B
      and all(x in PANEL_ICONS for x in ['"sensitivity", "touch"', '"nexus" ->', '"macro" ->',
          '"crosshair", "aim"', '"net", "network"', '"monitor" ->', '"thermal" ->',
          'fun setThemeAccent(accent: Int)', 'private fun secondaryTone', 'GameSuiteTheme.color(context)'])
      and 'fun setTint' not in PANEL_ICONS
      and 'is FloatingPanelIconView' in B
      and 'if (view is HudLineIconView)' not in B)
check("Icon artwork remains colorful in toggles, utility identities, dock and controls",
      all(x in B for x in ['FloatingPanelIconView(context, iconKind)',
          'FloatingPanelIconView(context, spec.first)', 'FloatingPanelIconView(context, "volume")',
          'FloatingPanelIconView(context, "sun")', 'FloatingPanelIconView(context, kind)'])
      and 'HudLineIconView(' not in B)
check("Legacy icon primitives remain available outside Floating Panel without dynamic Panel tint",
      all(x in HUD for x in ['"sensitivity" ->', '"crosshair" ->', '"nexus" ->', '"macro" ->', '"monitor" ->',
                        'private val iconPath = Path()', 'path.reset()'])
      and '"Sensitivity" -> "sensitivity"' in B and '"Crosshair" -> "crosshair"' in B)
check("CI still runs the Floating Panel validators and builds both edition APKs",
      all(x in WF for x in ['validate_floating_panel_flagship.py', 'validate_floating_panel_layout.py',
                       'validate_game_mode_profiles.py'])
      and ('gradle assembleDebug --no-daemon' in WF
           or ('gradle assemblePublicDebug --no-daemon --max-workers=1' in WF
               and 'gradle assembleDeveloperDebug --no-daemon --max-workers=1' in WF)))

failed = [name for name, ok in checks if not ok]
for name, ok in checks:
    print(("PASS" if ok else "FAIL") + ": " + name)
if failed:
    raise SystemExit(f"{len(failed)} Floating Panel regression checks failed")
print(f"PASS: {len(checks)} Core Engine / Floating Panel regression checks")
