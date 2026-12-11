#!/usr/bin/env python3
"""Regression checks for the compact MMORPG dual-deck Floating Panel."""
from pathlib import Path
ROOT=Path(__file__).resolve().parent
JAVA=ROOT/"app/src/main/java/com/gamespace/app"
B=(JAVA/"FloatingControlBubble.kt").read_text()
S=(JAVA/"OverlayService.kt").read_text()
SESSION=(JAVA/"GameSessionManager.kt").read_text()
M=(JAVA/"ShizukuManager.kt").read_text()
CMAKE=(ROOT/"app/src/main/cpp/CMakeLists.txt").read_text()
PROFILES=(JAVA/"TouchFeatureSettings.kt").read_text()
SENS=(JAVA/"SensitivityAdvancedOverlay.kt").read_text()
NEXUS=(JAVA/"NexusModels.kt").read_text()
NEXUS_ENGINE=(JAVA/"NexusShellEngine.kt").read_text()
MODE=(JAVA/"GameModeProfileController.kt").read_text()
HEX=(JAVA/"GameModeHexagonView.kt").read_text()
SFX=(JAVA/"SingularityActivationSfx.kt").read_text()
WF=(ROOT/".github/workflows/build-apk.yml").read_text()
checks=[]
def check(name,ok): checks.append((name,bool(ok)))
check("HUD B layout contains header, left radar, center content, right toggles and bottom navigation",
      all(x in B for x in ['addWindow("header"','addWindow("left"','addWindow("middle"','addWindow("quick"','addWindow("bottom"']))
check("Center content remains a dedicated middle column and navigation is a horizontal bottom bar",
      'buildMainContentPanel()' in B and 'Triple("crosshair", "AIM", "aim")' in B and 'navigationButtons[key] = item' in B)
check("Three-column geometry adapts to safe display bounds using HUD B proportions",
      all(x in B for x in ["safeDisplayBounds()","0.255f","0.455f","middleW","quickW","bodyH"]))
check("Bottom navigation retains AIM, NET, MODE, TOOLS and INFO with outlined line icons",
      all(x in B for x in ['Triple("crosshair", "AIM", "aim")','Triple("network", "NET", "net")','Triple("controller", "MODE", "mode")','Triple("tools", "TOOLS", "tools")','Triple("information", "INFO", "info")','HudLineIconView(context, iconKind, HUD_MUTED)']))
check("Active bottom tab uses a two-dp cyan underline and preserves the 44-dp touch target",
      'tag = "hud-tab-indicator"' in B and 'LinearLayout.LayoutParams(-1, dp(2))' in B and 'minimumHeight = dp(44)' in B)
check("Crosshair page uses a real-style preview and keeps Live Editor and Monitor entry points",
      all(x in B for x in ["CrosshairPreviewView(context)","hudShortcutCard(\"editor\"","Live Editor","Monitor","openCrosshairEditor()","renderMonitorPanel()"]))
check("Right deck retains seven quick toggles",
      all(x in B for x in ['buildQuickTogglesDeck()','addToggle(content, "Sensitivity"','addToggle(content, "Drag"','addToggle(content, "Stable Aim"','addToggle(content, "Nexus"','addToggle(content, "Macro"','addToggle(content, "Crosshair"','addToggle(content, "Monitor HUD"']))
check("Quick toggles are rendered compactly",
      (B.count("compact = true") >= 7) and 'LIVE QUICK SWITCHES' not in B)
check("Volume and brightness are bottom-anchored in the right Quick Toggle deck",
      all(x in B for x in ["buildQuickTogglesDeck()","buildVolumeControl()","buildBrightnessControl()"]))
check("Header uses the plain GAME SUITE wordmark and local Rajdhani typography",
      all(x in B for x in ['text = "GAME SUITE"','typeface = rajdhaniBold','text = "LIVE"']) and 'SpannableString("GS")' not in B)
check("Quick header keeps 44dp Settings, Minimize and Close actions",
      all(x in B for x in ['text = "QUICK TOGGLE"','headerButton("gear")','headerButton("minimize")','headerButton("close")','LinearLayout.LayoutParams(dp(44), dp(44))']))
check("Six-axis radar is fed from live CPU, RAM, battery, temperature, FPS and refresh-rate readings",
      all(x in B for x in ['HudSixAxisRadarView(context, HUD_CYAN)','refreshSystemRadar(snap)','snapshot.ramUsedMb','BatteryManager.EXTRA_LEVEL','DisplayController.supportedRefreshRates(context)','lastReportedFps']))
check("Compact header leaves body space for the three-column HUD",
      'val headerH = 46' in B and 'val bodyH = min(if (landscape) 372 else 474, available)' in B)
check("Floating panel uses bundled Rajdhani and Inter fonts instead of Android serif fallback",
      all(x in B for x in ['fonts/Rajdhani-Medium.ttf','fonts/Rajdhani-SemiBold.ttf','fonts/Rajdhani-Bold.ttf','fonts/Inter-Variable.ttf']) and 'Typeface.create("serif", style)' not in B)
mode_start=B.index('private fun renderSingularityHome')
mode_end=B.index('private fun renderNetworkPanel',mode_start)
mode_page=B[mode_start:mode_end]
check("Mode page keeps inline Singularity, Balanced and Saver profiles",
      all(x in mode_page for x in ['"SINGULARITY"','"BALANCED"','"SAVER"','applyInlineGameMode(mode)']) and 'openGameModeSelector()' not in mode_page)
check("Six-axis radar has animated profile interpolation",
      all(x in HEX for x in ['floatArrayOf(.94f','.72f','.48f','ValueAnimator.ofFloat(0f, 1f)','drawHex']))
check("Energy core uses a monochrome black/white gradient and rotating arcs",
      all(x in HEX for x in ['RadialGradient(','Color.WHITE','Color.BLACK','canvas.drawArc','rotationAnimator']))
check("Singularity activation SFX uses the generated four-second PCM clip",
      'R.raw.singularity_activation' in SFX and 'MediaPlayer.create(' in SFX and 'write_audio("singularity_activation.wav",4' in (ROOT/"generate_intro_videos.py").read_text())
MODE_OVERLAY=(JAVA/"GameModeOverlay.kt").read_text()
check("Singularity activation cue starts immediately on explicit Performance selection",
      'SingularityActivationSfx.play(context.applicationContext)' in MODE_OVERLAY and 'mode == GameModeProfileController.Mode.PERFORMANCE' in MODE_OVERLAY)
check("New performance apply does not force a fake cool thermal status",
      'clearOwnedThermalStatusOverride(prefs)' in MODE and 'cmd thermalservice override-status 0' not in MODE)
check("Game Mode retains non-root Shizuku shell identity check",
      'uid.output.trim() != "2000"' in MODE and 'RootUtils' not in MODE)
check("Crosshair page keeps live toggle and editor",
      all(x in B for x in ['renderCrosshairHome(content)','addToggle(content, "Crosshair"','openCrosshairEditor()']))
check("Network page uses actual monitor readings and TCP probe",
      all(x in B for x in ['networkMonitor.latest()','PingMonitor.measure()','r.jitterMs','r.packetLossPercent','NET_CAPABILITY_VALIDATED']))
check("Network latency discloses TCP connect-time vs ICMP",
      'bukan ICMP ping murni' in B and 'estimasi bandwidth' in B)
DISPLAY=(JAVA/"DisplayController.kt").read_text()
check("Refresh-rate selection uses Xiaomi HyperOS secure vendor keys when applicable",
      all(x in DISPLAY for x in ['isXiaomi()','user_refresh_rate','miui_refresh_rate','settings put secure']))
check("Refresh-rate success is accepted only after physical display mode verification",
      'awaitPhysicalMode(context, target)' in DISPLAY and 'actualMatchesRequest' in DISPLAY and 'restoreSetting(context, key, previous)' in DISPLAY)
check("Reset Default restores the exact pre-change Xiaomi vendor setting",
      all(x in DISPLAY for x in ['gs_refresh_rate_snapshot','vendor_previous','snapshot.edit().clear().apply()']))
check("Tools retains advanced utilities",
      all(x in B for x in ['renderQuickSystemPanel()','renderMonitorPanel()','renderRefreshRatePanel()','renderDeviceInfoPanel()','renderVoicePreviewPanel()','renderMusicPanel()','Game Notes']))
check("Codex retains chapter index, typewriter, tap-to-skip, Skip Text and local SFX",
      all(x in B for x in ['renderInformationIndex(content)','renderCodexEntry(index:Int)','startCodexTyping(entry.body,body)','skipCodexTyping()','SKIP TEXT','SoundPool.Builder()','R.raw.game_card_retro']))
check("Theme Studio retains expanded accent palette",
      all(x in B for x in ['MAGENTA','CYAN','ORANGE','LIME']))
check("Drag and Stable Aim keep independent settings profiles",
      all(x in PROFILES for x in ['data class DragSettings','object DragSettingsStore','data class StableAimSettings','object StableAimSettingsStore']))
check("Sensitivity editor remains separate from Drag and Stable Aim",
      all(x not in SENS for x in ['GS DRAG','GS STABLE AIM','dragEnabled','stableAimEnabled']))
check("Service callbacks remain wired for sensitivity, drag, stable aim",
      all(x in S for x in ['onToggleSensitivity','onSensitivityChanged','onToggleDrag','onToggleStableAim','refreshTouchRuntime()']))
check("Macro and Nexus runtimes remain in their original modules",
      'MacroShizukuClient' in S and 'ACTION_MACRO_REFRESH_TRIGGERS' in SESSION and 'nexus_independent_store_v1' in NEXUS and 'cancelRequested' in NEXUS_ENGINE)
check("Native Sensitivity engine remains in CMake build",
      CMAKE.count("add_library(")==1 and "gscore_touch" in CMAKE)
check("CI still validates profiles/modules and builds debug APK",
      all(x in WF for x in ["validate_floating_panel_flagship.py","validate_floating_panel_layout.py","validate_game_mode_profiles.py","gradle assembleDebug --no-daemon"]))
failed=[name for name,ok in checks if not ok]
for name,ok in checks: print(("PASS" if ok else "FAIL")+": "+name)
if failed: raise SystemExit(f"{len(failed)} Floating Panel checks failed")
print(f"PASS: {len(checks)} compact MMORPG dual-deck checks")
