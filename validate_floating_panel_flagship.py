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
check("Compact layout has header, left deck, right Quick Toggles deck and bottom sliders",
      all(x in B for x in ['addWindow("header"','addWindow("left"','addWindow("quick"','addWindow("bottom"']))
check("Navigation and page content are embedded in the left deck, not separate windows",
      'addWindow("nav"' not in B and 'addWindow("content"' not in B)
check("Two-deck geometry adapts to safe display bounds",
      all(x in B for x in ["safeDisplayBounds()","leftRatio","quickDeckW","bodyH"]))
check("Left navigation retains Crosshair, Network, Joystick, Tools and Information",
      all(x in B for x in ['"crosshair", "⊕"','"network", "⌁"','"controller", "🎮"','"tools", "⚒"','"information", "ⓘ"']))
check("Crosshair page keeps Advanced Settings without redundant ON/OFF toggles",
      'sectionLabel("ADVANCED SETTINGS")' in B and 'addToggle(content,"Crosshair"' not in B and 'addToggle(content,"Monitor HUD"' not in B)
check("Right deck retains seven quick toggles",
      all(x in B for x in ['buildQuickTogglesDeck()','addToggle(content, "Sensitivity"','addToggle(content, "Drag"','addToggle(content, "Stable Aim"','addToggle(content, "Nexus"','addToggle(content, "Macro"','addToggle(content, "Crosshair"','addToggle(content, "Monitor HUD"']))
check("Quick toggles are rendered compactly",
      (B.count("compact = true") >= 7) and 'LIVE QUICK SWITCHES' not in B)
check("Volume and brightness stay together in bottom dock",
      all(x in B for x in ["buildBottomControls()","buildVolumeControl()","buildBrightnessControl()"]))
check("GS monogram sits in a restrained premium identity badge",
      'SpannableString("GS")' in B and 'logoFrame' in B and 'GameSuiteLineDrawable(' in B)
check("Two-tier command deck keeps identity, LIVE state and utility actions",
      all(x in B for x in ['TACTICAL CONTROL DECK','text = "LIVE"','headerButton("⚙")','headerButton("—")','headerButton("×")']))
check("Telemetry is split into four premium metric cards on the lower header row",
      all(x in B for x in ['telemetrySegment("▦", "CPU LOAD"','telemetrySegment("♨", "THERMAL"','telemetrySegment("▮", "FRAME RATE"','telemetrySegment("◷", "SESSION TIME"']))
check("Header geometry reserves vertical room for both tiers",
      'val headerH = 94' in B and 'orientation = LinearLayout.VERTICAL' in B)
check("Every floating panel window applies MMORPG serif typography",
      'applyMmorpgTypeface(view)' in B and 'Typeface.create("serif", style)' in B)
mode_start=B.index('private fun renderSingularityHome')
mode_end=B.index('private fun renderNetworkPanel',mode_start)
mode_page=B[mode_start:mode_end]
check("Joystick opens three inline modes without another page/modal",
      all(x in mode_page for x in ['"SINGULARITY"','"BALANCED"','"BATTERY"','applyInlineGameMode(mode)']) and 'openGameModeSelector()' not in mode_page)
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
