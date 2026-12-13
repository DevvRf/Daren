#!/usr/bin/env python3
"""Offline source/resource validator for the Game Suite Flagship UI + Ambient + Recovery update."""
from pathlib import Path
import re
import struct
import sys
import xml.etree.ElementTree as ET
import wave

ROOT = Path(sys.argv[1]).resolve() if len(sys.argv) > 1 else Path(__file__).resolve().parent
APP = ROOT / "app/src/main"
JAVA = APP / "java/com/gamespace/app"
RES = APP / "res"
checks = []

def check(label, ok, detail=""):
    checks.append((label, bool(ok), detail))

def read(path):
    p = ROOT / path
    return p.read_text(encoding="utf-8") if p.exists() else ""

# --- Floating Panel auto recovery ---
monitor = read("app/src/main/java/com/gamespace/app/GameMonitorService.kt")
recovery_store = read("app/src/main/java/com/gamespace/app/OverlayRecoveryStore.kt")
recovery_policy = read("app/src/main/java/com/gamespace/app/OverlayRecoveryPolicy.kt")
overlay = read("app/src/main/java/com/gamespace/app/OverlayService.kt")
game_session = read("app/src/main/java/com/gamespace/app/GameSessionManager.kt")
bubble = read("app/src/main/java/com/gamespace/app/FloatingControlBubble.kt")
customize = read("app/src/main/java/com/gamespace/app/GameCustomizeActivity.kt")
check("Recovery state is persisted independently from Activity lifecycle", "getSharedPreferences(PREFS" in recovery_store and "edit.apply()" in recovery_store)
check("Recovery policy is isolated and testable", "data class OverlayRecoveryState" in recovery_policy and "fun shouldRecover(profileId: String)" in recovery_policy)
check("New game clears prior dismissal but same game preserves it", "activeGameId == profileId" in recovery_policy and "OverlayRecoveryState(profileId, null)" in recovery_policy)
quick_close_start = bubble.find('quickHeader.addView(headerButton("collapse")')
quick_close_end = bubble.find("deck.addView(quickHeader", quick_close_start)
quick_close_block = bubble[quick_close_start:quick_close_end] if quick_close_start >= 0 and quick_close_end > quick_close_start else ""
check("Chevron hides the panel without dismissing the game or stopping OverlayService",
      'collapsePanel()' in quick_close_block
      and "OverlayRecoveryStore.dismissForCurrentGame(context)" not in quick_close_block
      and "stopService(" not in quick_close_block)
check("Manual preview stop also marks panel dismissed", "OverlayRecoveryStore.dismissForCurrentGame(this)" in customize)
check("Game monitor runs a bounded recovery backoff", "overlayRecoveryBackoffMs" in monitor and "coerceAtMost(18_000L)" in monitor)
check("Recovery waits while overlay permission is absent", "Settings.canDrawOverlays(this)" in monitor and "Recovery deferred" in monitor)
check("Recovery restarts OverlayService as foreground service on Android O+", "startForegroundService(intent)" in monitor and "ACTION_RECOVERY_RESTORE" in monitor)
check("Leaving a game reverts the game profile and clears persisted recovery state",
      "GameSessionManager.revertAll(this)" in monitor and "OverlayRecoveryStore.endGame(this)" in monitor)
check("User-dismissed panel remains dismissed after process recreation", "launchOverlay = panelAllowed" in monitor and "Panel restore suppressed" in monitor)
check("Profile display color still applies when user dismissed panel", "if (!launchOverlay)" in game_session and "ColorFilterManager.apply(context, profile.colorPreset)" in game_session)
check("Color preset resets even if overlay is no longer running", "ColorFilterManager.clear(context)" in game_session)
check("OverlayService recovery action restores profile visuals", "ACTION_RECOVERY_RESTORE" in overlay and "restoreActiveProfileAfterRecovery" in overlay and "crosshairOverlay.show" in overlay)
check("Recovery detects WindowManager detachment even while service remains alive", "panelNeedsRecovery()" in overlay and "recoverDetachedPanel()" in overlay and "needsUnexpectedRecovery()" in bubble)
check("Recovery skips intentional Macro and Nexus editor hiding", all(x in bubble for x in ["macroEditTemporarilyHidden", "nexusEditTemporarilyHidden", "screenshotInProgress", "recoverUnexpectedDetach()"]))
check("Recovery rebuild clears stale detached WindowManager references", "windows.values.any { it.first.isAttachedToWindow }" in bubble and "removeAllWindows()" in bubble)
check("Recovery eligibility is published through a volatile service flag", "onRecoveryEligibilityChanged" in bubble and "panelRecoveryNeeded" in overlay and "notifyRecoveryEligibility()" in bubble)
check("WindowManager recovery is dispatched to the main thread", "service.macroMainHandler.post" in overlay and "recoverDetachedPanel()" in monitor)
check("Macro Shizuku path remains present", "MacroShizukuClient" in overlay)

# --- Ambient background, concurrent events, and audio ---
ambient_activity = read("app/src/main/java/com/gamespace/app/AmbientSpaceActivity.kt")
scene = read("app/src/main/java/com/gamespace/app/AmbientSceneView.kt")
backdrop = read("app/src/main/java/com/gamespace/app/AmbientBackdropView.kt")
scheduler = read("app/src/main/java/com/gamespace/app/AmbientEventScheduler.kt")
effects = read("app/src/main/java/com/gamespace/app/AmbientEventAudio.kt")
ambient_layout = read("app/src/main/res/layout/activity_ambient_space.xml")
shared_bg = read("app/src/main/java/com/gamespace/app/SpaceshipBackgroundView.kt")
check("Ambient Space continues using shared animated background Activity", "class AmbientSpaceActivity : GameSuiteActivity()" in ambient_activity)
check("New atmospheric background overlay is scoped to Ambient layout", "AmbientBackdropView" in ambient_layout and "AmbientBackdropView" not in read("app/src/main/res/layout/activity_game_list.xml"))
check("Shared SpaceshipBackgroundView is not replaced by Ambient backdrop", "class SpaceshipBackgroundView" in shared_bg)
check("Ambient backdrop is lifecycle-bound", "resumeBackdrop()" in ambient_activity and "pauseBackdrop()" in ambient_activity and "onDetachedFromWindow()" in backdrop)
check("Ambient event renderer permits at most three simultaneous events", "MAX_OVERLAPPING_EVENTS = 3" in scheduler and "activeEvents.size < AmbientEventScheduler.MAX_OVERLAPPING_EVENTS" in scene)
check("Scene batches multiple events and renders all active runs", "nextEvents(now, slots)" in scene and "activeEvents.sortedBy" in scene)
check("Scheduler randomizes 1-3 event batches", "slots == 2" in scheduler and "slots <= 1" in scheduler and "else -> 3" in scheduler)
check("Three common event types have 40-130 second cooldowns", "random.nextLong(40_000L, 130_001L)" in scheduler)
check("Six rare event types have 2-10 minute cooldowns", "random.nextLong(120_000L, 600_001L)" in scheduler and all(n in scheduler for n in ["COSMIC_DOGFIGHT", "PLANET_AMBUSH", "WORMHOLE_OPENING", "ALIEN_FLEET", "ASTEROID_COLLAPSE", "COSMIC_ENTITY"]))
check("UFO event minimum interval is 30 seconds", "listOf(30_000L, 60_000L, 120_000L)" in scheduler)
check("Event paths and variants are randomized", "Random(random.nextInt())" in scene and "variant = r.nextInt(4)" in scene)
check("Event schedules pause without firing overdue bursts", "scheduler?.shiftForPause(shift)" in scene and "fun shiftForPause" in scheduler)
check("Per-event SoundPool mixing permits multiple concurrent SFX", "MAX_STREAMS = 4" in effects and "setMaxStreams(MAX_STREAMS)" in effects)
check("SFX have smooth independent fade-in and fade-out envelopes", "FADE_IN_MS = 820L" in effects and "FADE_OUT_MS = 1_450L" in effects and "FORCED_FADE_MS = 720L" in effects and "fun volumeAt(" in effects)
check("SFX gain varies by event type", all(f"AmbientEventType.{name} ->" in effects for name in ["UFO_ABDUCTION", "DEEP_SPACE_FLYBY", "METEOR_DRIFT", "LOST_SATELLITE", "COSMIC_DOGFIGHT", "PLANET_AMBUSH", "WORMHOLE_OPENING", "ALIEN_FLEET", "ASTEROID_COLLAPSE", "COSMIC_ENTITY"]))
check("Event SFX streams and callbacks stop on page pause/exit", "eventAudio?.pause()" in ambient_activity and "eventAudio?.release()" in ambient_activity and "handler.removeCallbacksAndMessages(null)" in effects)
check("Ten calm ambience tracks remain in shuffled playback", all(f"R.raw.{n}" in ambient_activity for n in ["ambient_black_hole", "ambient_space_ship", "ambient_quiet_star_signals", "ambient_nebula_drift", "ambient_starlight_reverie", "ambient_solar_wind", "ambient_orbital_rain", "ambient_aurora_engines", "ambient_moonlit_signals", "ambient_cosmic_tides"]))
check("Ambient page only shows Back to Library control", ambient_layout.count('android:clickable="true"') == 1 and "btnAmbientBack" in ambient_layout and all(x not in ambient_layout for x in ["seekAmbientVolume", "btnAmbientNext", "btnAmbientPlayPause"]))

# --- Library carousel, selector, and Add Game flagship screen ---
game_list_layout = read("app/src/main/res/layout/activity_game_list.xml")
home_activity = read("app/src/main/java/com/gamespace/app/HomeActivity.kt")
splash_activity = read("app/src/main/java/com/gamespace/app/SplashActivity.kt")
game_list = read("app/src/main/java/com/gamespace/app/GameListActivity.kt")
game_adapter = read("app/src/main/java/com/gamespace/app/GameListAdapter.kt")
add_activity = read("app/src/main/java/com/gamespace/app/AddGameActivity.kt")
add_adapter = read("app/src/main/java/com/gamespace/app/InstalledGameAdapter.kt")
manifest = read("app/src/main/AndroidManifest.xml")
check("Left-side Game Lab and upper-right permission/settings buttons removed", "navGameLab" not in game_list_layout and "btnOpenSettings" not in game_list_layout)
check("Only requested top-right Game Lab entry remains", game_list_layout.count('android:id="@+id/btnGameLab"') == 1 and "R.id.btnGameLab" in game_list)
check("Library contains Ambient Space entry", 'android:id="@+id/navAmbientSpace"' in game_list_layout and "R.id.navAmbientSpace" in game_list)
check("Game carousel scrolls horizontally with snap-to-center", "RecyclerView.HORIZONTAL" in game_list and "LinearSnapHelper" in game_list)
check("Library title clutter and static center arrow are removed so the game card moves upward", 'SELECT A TITLE  ·  OPEN ITS GAME PROFILE' not in game_list_layout and 'android:text="⌄"' not in game_list_layout)
check("Game card fills the available Library viewport instead of being clipped", 'android:layout_height="match_parent"' in read("app/src/main/res/layout/item_game.xml"))
transition = read("app/src/main/java/com/gamespace/app/GalaxyTransitionView.kt")
customize = read("app/src/main/java/com/gamespace/app/GameCustomizeActivity.kt")
floating = read("app/src/main/java/com/gamespace/app/FloatingControlBubble.kt")
transition_canvas = read("app/src/main/java/com/gamespace/app/GameDeployTransitionView.kt")
check("Game-card handoff uses a four-second full-screen CubeReactor AI scan",
      'CubeReactorScanView(this, profile.displayName, "GAME PROFILE ACTIVATION")' in game_list
      and "CubeReactorSfx.playCardSelect(this)" in game_list
      and "DURATION_MS = 4_000L" in read("app/src/main/java/com/gamespace/app/CubeReactorScanView.kt")
      and "GalaxyTransitionView(this, profile.displayName)" not in game_list
      and "R.raw.blackhole_transition" not in game_list)
check("Session Control card uses its shorter synthesized selection cue",
      "CubeReactorSfx.playCardSelect(this)" in game_list
      and "onCardTap = { }" in game_list
      and "R.raw.game_card_retro" not in game_list
      and not (RES / "raw/game_card_retro.wav").exists()
      and "AudioTrack" in read("app/src/main/java/com/gamespace/app/CubeReactorSfx.kt"))
check("Automatic game-launch overlay is a synchronized four-second AI scan with matching SFX",
      "ARRIVAL_DURATION_MS = 4_000L" in read("app/src/main/java/com/gamespace/app/GameLaunchIntroOverlay.kt")
      and "CubeReactorSfx.playScan(context)" in read("app/src/main/java/com/gamespace/app/GameLaunchIntroOverlay.kt")
      and "CubeReactorScanView(context, gameName" in read("app/src/main/java/com/gamespace/app/GameLaunchIntroOverlay.kt")
      and "duration = ARRIVAL_DURATION_MS" in read("app/src/main/java/com/gamespace/app/GameLaunchIntroOverlay.kt")
      and "DURATION_MS = 4_000L" in read("app/src/main/java/com/gamespace/app/CubeReactorSfx.kt"))
check("Game Card click opens the selected game's Swipe to Deploy page", 'Intent(this, RunDashboardActivity::class.java)' in game_list and 'RunDashboardActivity.EXTRA_GAME_ID, profile.id' in game_list and 'RunDashboardActivity.EXTRA_REVEAL_FROM_GALAXY' in game_list)
check("Swipe to Deploy appears immediately after the single MP4 transition", 'finishGameCardTransition(profile)' in game_list and 'startActivityWithoutDefaultTransition(intent)' in game_list and '.setDuration(300L)' not in read("app/src/main/java/com/gamespace/app/RunDashboardActivity.kt"))
check("The destination layout visibly identifies Swipe to Deploy", 'SWIPE TO DEPLOY' in read("app/src/main/res/layout/activity_run_dashboard.xml"))
check("Black-hole transition targets 60 FPS with lightweight 80 percent SurfaceView", 'GLSurfaceView.Renderer' in transition and 'setEGLContextClientVersion(2)' in transition and 'SURFACE_SCALE = 0.80f' in transition and 'FRAME_INTERVAL_MS = 16L' in transition and 'setFrameRate(60f' in transition)
check("Procedural shader contains a rotating accretion disk, lens ring and inward approach", 'ringRadius' in read("app/src/main/res/raw/blackhole_transition.frag") and 'float zoom = 1.0 + approach * 2.25' in read("app/src/main/res/raw/blackhole_transition.frag") and 'fadeOut' in read("app/src/main/res/raw/blackhole_transition.frag"))
check("Restored card transition uses the existing procedural black-hole shader",
      "GLSurfaceView.Renderer" in transition and "R.raw.blackhole_transition" in transition
      and "setEGLContextClientVersion(2)" in transition)
splash_layout = read("app/src/main/res/layout/activity_splash.xml")
splash_mp4 = ROOT / "app/src/main/res/raw/gamesuite_splash_ship.mp4"
deploy_mp4 = ROOT / "app/src/main/res/raw/gamesuite_game_deploy.mp4"
settings_mp4 = ROOT / "app/src/main/res/raw/gamesuite_settings_transition.mp4"
check("Splash is a full-screen CubeReactor plasma activation with its new procedural engine-start cue",
      "ArkCubeBootSequence.reset()" in splash_activity and "CubeReactorSfx.playStartup(this)" in splash_activity
      and "ArkCubePlasmaOverlayView" in splash_layout and "VideoView" not in splash_activity
      and "GameSuiteSfx" not in splash_activity and "NotificationPermissionHelper" not in splash_activity)
check("Home Library uses a separate premium three-second static-cube launch sequence",
      "CubeReactorLibraryLaunchView.DURATION_MS" in read("app/src/main/java/com/gamespace/app/HomeActivity.kt")
      and "DURATION_MS = 3_000L" in read("app/src/main/java/com/gamespace/app/CubeReactorLibraryLaunchView.kt")
      and "CubeReactorLibraryLaunchView(this, profile.displayName)" in read("app/src/main/java/com/gamespace/app/HomeActivity.kt"))
check("Splash is a dedicated full-screen dormant-to-peak charge sequence lasting four seconds",
      'android:layout_width="match_parent"' in splash_layout and 'android:layout_height="match_parent"' in splash_layout
      and "INTRO_DURATION_MS = 4_000L" in splash_activity
      and "DURATION_MS = 4_000L" in read("app/src/main/java/com/gamespace/app/ArkCubePlasmaOverlayView.kt")
      and "CubeReactorSfx.playStartup(this)" in splash_activity)
check("Splash branding identifies CubeReactor and the engine/energy/peak sequence",
      'android:text="CUBEREACTOR"' in splash_layout and 'PLASMA ENERGY SYSTEM' in splash_layout
      and 'ENGINE STARTUP  /  ENERGY CHARGE  /  PEAK OUTPUT' in splash_layout)
check("Only the settings MP4 remains generated; old splash/deploy video assets are removed",
      settings_mp4.exists() and settings_mp4.stat().st_size > 10_000 and settings_mp4.read_bytes()[4:8] == b"ftyp"
      and not splash_mp4.exists() and not deploy_mp4.exists()
      and "gamesuite_splash_ship.mp4" not in read("generate_intro_videos.py")
      and "gamesuite_game_deploy.mp4" not in read("generate_intro_videos.py"))
check("MP4 generator renders the new settings deployment transition at 960x540", "def settings_scene(" in read("generate_intro_videos.py") and 'encode("gamesuite_settings_transition.mp4","settings",2.35)' in read("generate_intro_videos.py") and "OUTPUT_W,OUTPUT_H=960,540" in read("generate_intro_videos.py"))
check("Intro generator retains only the separate settings transition video",
      'encode("gamesuite_settings_transition.mp4"' in read("generate_intro_videos.py")
      and 'encode("gamesuite_splash_ship.mp4"' not in read("generate_intro_videos.py")
      and 'encode("gamesuite_game_deploy.mp4"' not in read("generate_intro_videos.py"))

check("Sensitivity editor reveals only after its overlay window attaches",
      '(sensitivityOverlayActive) && windows[key]?.first === view' in floating
      and '.alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)' in floating
      and 'touchFeatureOverlayActive' not in floating)
check("System Status Thermal and Network captions use compact non-clipping labels", 'ANDROID · UNKNOWN' in game_list_layout and 'WAITING FOR DATA' in game_list_layout and 'TEST UNAVAILABLE' in game_list)
def wav_duration(path):
    try:
        with wave.open(str(ROOT / path), "rb") as audio:
            return audio.getnframes() / audio.getframerate()
    except Exception:
        return -1.0
check("New CubeReactor startup and scan cues are synthesized at runtime without legacy launch SFX",
      not (JAVA / "GameLaunchSfx.kt").exists()
      and not (RES / "raw/game_card_retro.wav").exists()
      and "AudioTrack" in read("app/src/main/java/com/gamespace/app/CubeReactorSfx.kt")
      and "startupSample" in read("app/src/main/java/com/gamespace/app/CubeReactorSfx.kt")
      and "scanSample" in read("app/src/main/java/com/gamespace/app/CubeReactorSfx.kt")
      and "DURATION_MS = 4_000L" in read("app/src/main/java/com/gamespace/app/CubeReactorSfx.kt"))
check("Retired retro game-card PCM sample is removed and Codex keeps its own generated chime",
      not (RES / "raw/game_card_retro.wav").exists()
      and "R.raw.game_card_retro" not in bubble
      and "R.raw.codex_touch" in bubble
      and "write_codex_touch_audio()" in read("generate_intro_videos.py"))
check("Only centered game card is interactive", "holder.itemView.isClickable = selected" in game_adapter and "holder.itemView.setOnClickListener(if (selected)" in game_adapter)
check("Game card selection is locked while carousel is moving", "RecyclerView.SCROLL_STATE_IDLE" in game_list and "adapter.setSelectedPosition(RecyclerView.NO_POSITION)" in game_list)
check("Card swipe selector and center arrows are present", "txtSelectorLeft" in game_adapter and "txtSelectorRight" in game_adapter and "SWIPE TO SELECT" in game_adapter)
check("Game cards use graphite selector surfaces with restrained active/idle accents", "holder.itemView.background = GameSuiteLineDrawable(" in game_adapter and "emphasis = if (selected) 0.92f else 0.20f" in game_adapter and "val targetAlpha = if (selected) 1f else 0.74f" in game_adapter and "val targetScale = if (selected) 1f else 0.94f" in game_adapter)
check("Game card selection uses a single smooth animator without RecyclerView cross-fade conflicts", "holder.itemView.animate().cancel()" in game_adapter and ".setDuration(230L)" in game_adapter and "recycler.itemAnimator = null" in game_list)
check("Swipe to Deploy fades in smoothly after the cinematic MP4", 'ValueAnimator.areAnimatorsEnabled()' in read("app/src/main/java/com/gamespace/app/RunDashboardActivity.kt") and '.setDuration(440L)' in read("app/src/main/java/com/gamespace/app/RunDashboardActivity.kt"))
check("Game-card and detected-game intros use the dedicated CubeReactor AI scan renderer",
      "CubeReactorScanView(context, gameName" in read("app/src/main/java/com/gamespace/app/GameLaunchIntroOverlay.kt")
      and "CubeReactorScanView(this, profile.displayName" in game_list
      and "CubeReactorSfx.playScan(context)" in read("app/src/main/java/com/gamespace/app/GameLaunchIntroOverlay.kt")
      and "CubeReactorSfx.playCardSelect(this)" in game_list)
check("Library telemetry cards and device chips use Theme Studio graphite line surfaces", all(t in game_list for t in [
    'surface(R.id.cardLibraryTelemetry', 'surface(R.id.cardThermal', 'surface(R.id.cardNetwork',
    'setAccentColor(accent)']) and all(t in game_list_layout for t in [
    'android:id="@+id/cardLibraryTelemetry"', 'android:id="@+id/cardThermal"', 'android:id="@+id/cardNetwork"']))
check("Library ping graph follows the selected accent and radar can remain still in OFF mode", all(t in read("app/src/main/java/com/gamespace/app/LibraryVisuals.kt") for t in [
    'fun setAccentColor(color: Int)', 'paint.color=accentColor', 'qualitySetting == LibraryAnimationSettings.Quality.OFF']))

check("Add Game is exposed from the main Home Library only",
      "AddGameActivity::class.java" in read("app/src/main/java/com/gamespace/app/HomeActivity.kt")
      and "class AddGameActivity : GameSuiteActivity()" in add_activity
      and "AddGameActivity::class.java" not in game_list)
check("Add Game Activity is registered as non-exported", 'android:name=".AddGameActivity"' in manifest and 'android:exported="false"' in manifest)
check("Add Game opens as a portrait-only redesigned plasma hangar",
      'android:name=".AddGameActivity"' in manifest
      and 'android:screenOrientation="portrait"' in manifest[manifest.find('android:name=".AddGameActivity"'):manifest.find('android:name=".MusicLibraryActivity"')]
      and "SCREEN_ORIENTATION_PORTRAIT" in add_activity
      and "bg_add_game_screen" in read("app/src/main/res/layout/activity_add_game.xml")
      and "bg_add_game_hero_shade" in read("app/src/main/res/layout/activity_add_game.xml"))
check("Add Game picker lists launchable apps and excludes Game Suite", "queryIntentActivities" in add_activity and "activityInfo.packageName != packageName" in add_activity)
check("Add Game prevents duplicate package insertion", "sudah ada di Library" in add_activity and "store.loadAll().any { it.packageName == app.packageName }" in add_activity)
check("Add Game selection filters clear hidden selection safely", "filtered.none { it.packageName == selected?.packageName }" in add_activity)
check("Premium app hangar screen and custom spacecraft hero exist", "AddGameHeroView" in read("app/src/main/res/layout/activity_add_game.xml") and "class AddGameHeroView" in read("app/src/main/java/com/gamespace/app/AddGameHeroView.kt"))


# --- First-run Player Codex, audio feedback, and per-game deployment ---
permission_gate = read("app/src/main/java/com/gamespace/app/PermissionGateActivity.kt")
library_about = read("app/src/main/java/com/gamespace/app/LibraryAboutActivity.kt")
game_list = read("app/src/main/java/com/gamespace/app/GameListActivity.kt")
game_customize_layout = read("app/src/main/res/layout/activity_game_customize.xml")
game_customize_activity = read("app/src/main/java/com/gamespace/app/GameCustomizeActivity.kt")
run_dashboard = read("app/src/main/java/com/gamespace/app/RunDashboardActivity.kt")
splash_activity = read("app/src/main/java/com/gamespace/app/SplashActivity.kt")
game_settings = read("app/src/main/java/com/gamespace/app/GameSettingsActivity.kt")
mode_overlay = read("app/src/main/java/com/gamespace/app/GameModeOverlay.kt")
singularity_sfx = read("app/src/main/java/com/gamespace/app/SingularityActivationSfx.kt")
check("Portrait Home is the launcher and app entry no longer blocks on first-run permissions",
      'android:name=".HomeActivity"' in manifest and 'android:screenOrientation="portrait"' in manifest
      and 'startActivity(Intent(this, HomeActivity::class.java))' in splash_activity
      and 'else PermissionGateActivity::class.java' not in splash_activity)
check("Home Library hands off to Session Control after its dedicated three-second cinematic",
      "CubeReactorLibraryLaunchView(this, profile.displayName)" in read("app/src/main/java/com/gamespace/app/HomeActivity.kt")
      and "GameListActivity.EXTRA_PRESELECTED_GAME_ID" in read("app/src/main/java/com/gamespace/app/HomeActivity.kt")
      and "SplashActivity::class.java" not in read("app/src/main/java/com/gamespace/app/HomeActivity.kt"))
check("Home game detail keeps Session Control as a label and Swipe to Launch as the only fresh entry",
      "SESSION CONTROL" in home_activity
      and "OPEN SESSION CONTROL" not in home_activity
      and "beginSession(profile, swipe, detailEnergy)" in home_activity
      and "EnergyCoreStore.beginSession(this, profile.id)" in home_activity)
check("Home's Session Control route opens the actual workspace, not Swipe to Deploy",
      "private fun openSessionControl(profile: GameProfile)" in home_activity
      and "Intent(this, GameListActivity::class.java)" in home_activity
      and "Intent(this, RunDashboardActivity::class.java)" not in home_activity)
check("Session Control rejects missing or expired Energy Core sessions",
      "authorizedProfile == null || !EnergyCoreStore.hasActiveSession(this, authorizedProfile.id)" in game_list)
energy_store = read("app/src/main/java/com/gamespace/app/EnergyCoreStore.kt")
check("Developer Edition still requires the two-hour swipe session but pays no Energy",
      "if (BuildConfig.IS_DEVELOPER_EDITION)" in energy_store
      and "prefs.edit().putLong(key, now + SESSION_DURATION_MS).apply()" in energy_store
      and "if (BuildConfig.IS_DEVELOPER_EDITION) return@synchronized true" not in energy_store)
check("Swipe to Deploy cannot bypass the active Energy Core session gate",
      "if (!EnergyCoreStore.hasActiveSession(this, profile.id))" in run_dashboard
      and "Game belum memiliki sesi Energy Core aktif" in run_dashboard)
check("Swipe to Deploy cannot create or refill a new Energy Core session",
      "EnergyCoreStore.beginSession(this, profile.id)" not in run_dashboard
      and "showEnergyRefillDialog" not in run_dashboard
      and "Sesi Energy Core sudah berakhir" in run_dashboard)
check("Legacy Splash session handoff requires an active Energy Core session",
      "selectedGameId != null && EnergyCoreStore.hasActiveSession(this, selectedGameId)" in splash_activity)
check("Permission and Codex onboarding cannot bypass the Home Library energy gate",
      "GameListActivity::class.java" not in permission_gate
      and "HomeActivity.EXTRA_OPEN_LIBRARY" in permission_gate
      and "GameListActivity::class.java" not in library_about
      and "HomeActivity.EXTRA_OPEN_LIBRARY" in library_about)
check("Do Not Disturb policy access is declared for Android settings visibility",
      "android.permission.ACCESS_NOTIFICATION_POLICY" in manifest)
check("Notification permission is requested after splash on the permission gate", "NotificationPermissionHelper.requestOnce(this)" in permission_gate and "NotificationPermissionHelper" not in splash_activity)
check("Completed permissions open the first-run Library codex before Library", "LibraryAboutActivity::class.java" in permission_gate and "EXTRA_ONBOARDING" in permission_gate)
check("Player Codex lets users expand chapters and individual topics", "itemsContainer.visibility = View.GONE" in library_about and "itemHeader.setOnClickListener" in library_about and "chapterHeader.setOnClickListener" in library_about)
check("Player Codex can be skipped or completed and persists first-run completion", "SKIP GUIDE" in library_about and "library_codex_complete" in library_about and "ENTER CubeReactor" in library_about)
check("Player Codex chapter and topic taps play a quiet generated touch chime", "playCodexTouch()" in library_about and "R.raw.codex_touch" in library_about and "codexIntroSoundPlayed" in library_about and "write_codex_touch_audio()" in read("generate_intro_videos.py"))
check("Library, game cards, Floating Panel and Codex share the supplied CubeReactor emblem",
      '@drawable/cube_reactor_profile' in game_list_layout
      and '@drawable/cube_reactor_profile' in read("app/src/main/res/layout/item_game.xml")
      and "R.drawable.cube_reactor_profile" in read("app/src/main/java/com/gamespace/app/LibraryAboutActivity.kt")
      and 'android:text="GS"' not in game_list_layout
      and "setImageResource(R.drawable.cube_reactor_profile)" in bubble
      and "gs_profile_logo" not in game_list_layout
      and "gs_profile_logo" not in read("app/src/main/res/layout/item_game.xml")
      and "gs_profile_logo" not in read("app/src/main/java/com/gamespace/app/LibraryAboutActivity.kt"))
check("Legacy GS and lightning drawable graphics have been replaced by cube marks",
      "M54,17 L83,34 L54,51 L25,34 Z" in read("app/src/main/res/drawable/ic_logo_z.xml")
      and "M12,2 L21,7.2 L12,12.4" in read("app/src/main/res/drawable/ic_lightning.xml")
      and "M140,140m-116" in read("app/src/main/res/drawable/watermark_gs.xml"))

check("Nexus Tap Points and Slide Tracks open independent bubble editors",
      "Nexus Slide Track" in read("app/src/main/java/com/gamespace/app/NexusOverlay.kt")
      and "Nexus Tap Point" in read("app/src/main/java/com/gamespace/app/NexusOverlay.kt")
      and "showBubbleSettings(key)" in read("app/src/main/java/com/gamespace/app/NexusOverlay.kt")
      and 'seekRangeLine("Jarak Slide"' in read("app/src/main/java/com/gamespace/app/NexusOverlay.kt")
      and 'seekLine("Delay Sebelum Aksi"' in read("app/src/main/java/com/gamespace/app/NexusOverlay.kt"))
check("Sensitivity uses the red neon Focus-only workspace with a 2.00x X/Y ceiling",
      "REDLINE  /  FOCUS CORE" in read("app/src/main/java/com/gamespace/app/SensitivityAdvancedOverlay.kt")
      and "max = 150" in read("app/src/main/java/com/gamespace/app/SensitivityAdvancedOverlay.kt")
      and 'mode = "focus"' in read("app/src/main/java/com/gamespace/app/SensitivitySettings.kt"))
check("Library Monitor uses lifecycle-bound live TCP, jitter, loss, history and thermal metrics",
      all(x in read("app/src/main/java/com/gamespace/app/LibraryDetailsActivity.kt") for x in [
          "NetworkMonitor()", "LATENCY HISTORY", "reading.jitterMs", "reading.packetLossPercent",
          "NetworkCapabilities.TRANSPORT_WIFI", "thermalStatus()"])
      and "TCP connect ke 8.8.8.8:53" in read("app/src/main/java/com/gamespace/app/LibraryDetailsActivity.kt"))
check("Shared reactor renders a perspective cube with a recessed front-face core and culls hidden edges",
      all(x in read("app/src/main/java/com/gamespace/app/ArkCubeReactorRenderer.kt") for x in [
          "cubeVertices", "cubeFaceOrder", "cubeProjected", "cubeFaceVisible",
          "canvas.clipPath(cubeFrontPath)", "if (!belongsToVisibleFace) continue"])
      and "drawCorePlasma" not in read("app/src/main/java/com/gamespace/app/ArkCubeReactorRenderer.kt"))
check("Static reactor architecture is cached and redraw is throttled to 30 fps",
      "buildPlatePaths(w, h)" in read("app/src/main/java/com/gamespace/app/ArkCubeReactorRenderer.kt")
      and "platePaths.forEachIndexed" in read("app/src/main/java/com/gamespace/app/ArkCubeReactorRenderer.kt")
      and "FRAME_INTERVAL_MS = 33L" in read("app/src/main/java/com/gamespace/app/ArkCubePlasmaOverlayView.kt"))
check("Standard screens retain the energized shared reactor after the startup ignition",
      "ArkCubeBootSequence.finish()" in splash_activity
      and "ArkCubePlasmaOverlayView(this)" in read("app/src/main/java/com/gamespace/app/GameSuiteActivity.kt"))
check("Session Control card animation remains four seconds and its new cue ends earlier",
      "CubeReactorSfx.playCardSelect(this)" in game_list
      and "duration = CubeReactorScanView.DURATION_MS" in game_list
      and "DURATION_MS = 4_000L" in read("app/src/main/java/com/gamespace/app/CubeReactorScanView.kt")
      and "CARD_SELECT_DURATION_MS = 3_350L" in read("app/src/main/java/com/gamespace/app/CubeReactorSfx.kt"))
check("Singularity cue is played on selection and uses a packaged four-second sound", "SingularityActivationSfx.play(context.applicationContext)" in mode_overlay and "R.raw.singularity_activation" in singularity_sfx and 'write_audio("singularity_activation.wav",4' in read("generate_intro_videos.py"))
check("Per-game additional settings open directly without a cinematic animation", "Intent(this, GameSettingsActivity::class.java)" in run_dashboard and "startActivityWithoutDefaultTransition(intent)" in run_dashboard and "gamesuite_settings_transition" not in run_dashboard and "finishSettingsTransition()" not in run_dashboard)
check("Per-game settings fade and rise smoothly after the MP4", "EXTRA_REVEAL_FROM_DEPLOY" in game_settings and ".translationY(0f)" in game_settings and ".setDuration(560L)" in game_settings)
check("Per-game additional settings have a custom animated hero illustration", "GameSettingsHeroView" in game_customize_layout and "class GameSettingsHeroView" in read("app/src/main/java/com/gamespace/app/GameSettingsHeroView.kt"))
check("Display color presets clearly disclose system-wide scope and no FPS gain", "SYSTEM-WIDE EFFECT" in game_customize_layout and "does not increase FPS" in game_customize_layout and "ColorFilterManager" in read("app/src/main/java/com/gamespace/app/ColorFilterManager.kt"))
check("Codex explains display color preset limits and access requirements", "Display Color Presets" in library_about and "global" in library_about and "WRITE_SECURE_SETTINGS" in library_about)
check("Core Engine temperature prefers the live battery sensor and falls back to CPU temperature without a source prefix",
      'snap.batteryTempC != null -> "%.0f°".format(Locale.US, snap.batteryTempC)' in bubble and
      'snap.cpuTempC != null -> "%.0f°".format(Locale.US, snap.cpuTempC)' in bubble and
      "temperatureValueText?.text = temp" in bubble and '"BAT " + ' not in bubble and '"CPU " + ' not in bubble)
check("Core Engine FPS remains tied to the active game profile and the left stat tile",
      "GameSessionManager.currentProfileId" in bubble and "lastReportedFps = fps?.toFloat()" in bubble and
      "fpsValueText?.text = fps?.toString()" in bubble and "temperatureValueText?.text = temp" in bubble)
check("Core Engine CPU gauge and device statistics fit the redesigned left deck",
      "HudCpuGaugeView(context)" in bubble and "coreEngineGaugeView?.setUsage(snap.cpuUsagePercent)" in bubble and
      "temperatureValueText = temp.second" in bubble and "fpsValueText = fps.second" in bubble and
      "clockValueText = time.second" in bubble and "SYSTEM RADAR" not in bubble and
      "HudSixAxisRadarView(context" not in bubble)

# --- Smooth motion system ---
base_activity = read("app/src/main/java/com/gamespace/app/GameSuiteActivity.kt")
smooth = read("app/src/main/java/com/gamespace/app/SmoothMotionFeedback.kt")
check("Shared Activity shell binds press feedback to clickable views", "SmoothMotionFeedback.bindTree" in base_activity)
check("Press feedback is subtle, non-consuming, and avoids switches/sliders", "PRESS_SCALE = 0.982f" in smooth and "PRESS_IN_MS = 95L" in smooth and "PRESS_OUT_MS = 210L" in smooth and "false" in smooth and "CompoundButton" in smooth and "SeekBar" in smooth)
check("Shared navigation and back transitions use smooth resources", "gs_smooth_enter" in base_activity and "gs_smooth_back_exit" in base_activity)
check("All four smooth transition resources exist", all((RES / "anim" / f"gs_smooth_{n}.xml").exists() for n in ["enter", "exit", "back_enter", "back_exit"]))
check("Dashboard MP4 handoff and permission gate use intentional transitions", "startActivityWithoutDefaultTransition(intent)" in read("app/src/main/java/com/gamespace/app/RunDashboardActivity.kt") and "R.anim.gs_smooth_enter" in read("app/src/main/java/com/gamespace/app/PermissionGateActivity.kt"))
check("Splash shares the immersive edge-to-edge policy with other Game Suite screens",
      "applyImmersiveFullscreen()" in splash_activity
      and "protected fun applyImmersiveFullscreen()" in read("app/src/main/java/com/gamespace/app/GameSuiteActivity.kt")
      and "WindowInsetsControllerCompat" in read("app/src/main/java/com/gamespace/app/GameSuiteActivity.kt"))
check("Registered games opened outside the Library show the arrival sequence and panel",
      "GameLaunchIntroOverlay.showDetectedOnce(" in read("app/src/main/java/com/gamespace/app/GameMonitorService.kt")
      and "this@GameMonitorService" in read("app/src/main/java/com/gamespace/app/GameMonitorService.kt")
      and "startPanelForProfile" in read("app/src/main/java/com/gamespace/app/GameMonitorService.kt")
      and "ACTION_START_GAME_PANEL" in read("app/src/main/java/com/gamespace/app/OverlayService.kt"))
check("The post-launch arrival cue is synthesized and follows the four-second scan intro",
      "AudioTrack" in read("app/src/main/java/com/gamespace/app/CubeReactorSfx.kt")
      and "ARRIVAL_DURATION_MS = 4_000L" in read("app/src/main/java/com/gamespace/app/GameLaunchIntroOverlay.kt")
      and "CubeReactorSfx.playScan(context)" in read("app/src/main/java/com/gamespace/app/GameLaunchIntroOverlay.kt")
      and "DURATION_MS = 4_000L" in read("app/src/main/java/com/gamespace/app/CubeReactorSfx.kt"))
check("Arrival cue does not use the swipe gesture sound",
      "SwipeLaunchSfx" not in read("app/src/main/java/com/gamespace/app/GameLaunchIntroOverlay.kt")
      and "R.raw.swipe_launch" not in read("app/src/main/java/com/gamespace/app/CubeReactorSfx.kt"))

check("Smooth motion view-tag resource exists", 'name="gs_smooth_motion_bound"' in read("app/src/main/res/values/ids.xml"))

# --- Protected subsystems and resource integrity ---
check("Shizuku manager prewarms only Macro and Sensitivity", (JAVA / "ShizukuManager.kt").exists() and all(x in read("app/src/main/java/com/gamespace/app/ShizukuManager.kt") for x in ["MacroShizukuClient.prewarmNow(context)", "SensitivityShizukuClient.prewarmNow(context)"]))
check("Macro client and engine sources remain present", (JAVA / "MacroShizukuClient.kt").exists() and (JAVA / "MacroShellEngine.kt").exists())
check("Ambient-only drawable and code are not added to shared background source", "AmbientBackdropView" not in shared_bg and "AmbientSceneView" not in shared_bg)

# Every XML in the app source must parse.
xml_paths = list(APP.rglob("*.xml"))
xml_bad = []
for path in xml_paths:
    try:
        ET.parse(path)
    except Exception as exc:
        xml_bad.append(f"{path.relative_to(ROOT)}: {exc}")
check("All Android XML resource and manifest files parse", not xml_bad, "; ".join(xml_bad[:2]))

# Ogg/Vorbis duration inspection without ffprobe/ffmpeg.
def ogg_duration(path):
    data = path.read_bytes()
    if len(data) < 64 or data[:4] != b"OggS": raise ValueError("missing Ogg capture pattern")
    offset = 0; max_granule = -1; sample_rate = None; serial = None; packet = bytearray()
    while offset < len(data):
        if offset + 27 > len(data) or data[offset:offset+4] != b"OggS": raise ValueError(f"bad page {offset}")
        segments = data[offset+26]; lacing_start = offset+27; lacing = data[lacing_start:lacing_start+segments]
        body_start = lacing_start + segments; body_size = sum(lacing); end = body_start + body_size
        if len(lacing) != segments or end > len(data): raise ValueError("truncated Ogg page")
        page_serial = struct.unpack_from("<I", data, offset+14)[0]
        if serial is None: serial = page_serial
        elif serial != page_serial: raise ValueError("unexpected multiplexed stream")
        granule = struct.unpack_from("<q", data, offset+6)[0]
        if granule >= 0: max_granule = max(max_granule, granule)
        cursor = body_start
        for size in lacing:
            packet.extend(data[cursor:cursor+size]); cursor += size
            if size < 255:
                if sample_rate is None and packet.startswith(b"\x01vorbis"):
                    if len(packet) < 30: raise ValueError("short Vorbis identification packet")
                    sample_rate = struct.unpack_from("<I", packet, 12)[0]
                packet.clear()
        offset = end
    if not sample_rate or max_granule < 0: raise ValueError("missing Vorbis duration metadata")
    return max_granule / sample_rate

music = ["ambient_black_hole", "ambient_space_ship", "ambient_quiet_star_signals", "ambient_nebula_drift", "ambient_starlight_reverie", "ambient_solar_wind", "ambient_orbital_rain", "ambient_aurora_engines", "ambient_moonlit_signals", "ambient_cosmic_tides"]
events = ["ufo_abduction", "deep_space_flyby", "meteor_drift", "lost_satellite", "cosmic_dogfight", "planet_ambush", "wormhole_opening", "alien_fleet", "asteroid_collapse", "cosmic_entity"]
all_audio_ok = True; audio_bytes = 0; audio_detail = ""
for name in music:
    path = RES / "raw" / f"{name}.ogg"
    try:
        if not path.exists() or not 20_000 <= path.stat().st_size <= 600_000: raise ValueError("missing/size out of range")
        seconds = ogg_duration(path)
        if not 45 <= seconds <= 60: raise ValueError(f"duration {seconds:.2f}s")
        audio_bytes += path.stat().st_size
    except Exception as exc:
        all_audio_ok = False; audio_detail = f"{name}.ogg: {exc}"; break
for name in events:
    path = RES / "raw" / f"ambient_event_{name}.ogg"
    try:
        if not path.exists() or not 5_000 <= path.stat().st_size <= 100_000: raise ValueError("missing/size out of range")
        seconds = ogg_duration(path)
        if not 8.2 <= seconds <= 8.6: raise ValueError(f"duration {seconds:.2f}s")
        audio_bytes += path.stat().st_size
    except Exception as exc:
        all_audio_ok = False; audio_detail = f"ambient_event_{name}.ogg: {exc}"; break
check("All 20 ambient music/SFX OGG files have valid Vorbis streams and expected duration", all_audio_ok, audio_detail)
check("All local ambient music and event SFX assets combined stay below 4 MB", audio_bytes < 4_000_000, f"{audio_bytes} bytes")

failed = [item for item in checks if not item[1]]
for i, (label, ok, detail) in enumerate(checks, 1):
    print(f"{'PASS' if ok else 'FAIL'} {i:02d}/{len(checks):02d} {label}" + (f" — {detail}" if detail else ""))
print(f"\nRESULT: {len(checks)-len(failed)}/{len(checks)} checks passed")
if failed:
    sys.exit(1)
