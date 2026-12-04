#!/usr/bin/env python3
"""Source-level regression checks for Game Suite's Shizuku integration.

This verifies wiring and invariants in the Android source. It does not replace
Gradle compilation or tests on a physical Android device with Shizuku running.
"""
from pathlib import Path
import re
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parent
checks = []

def check(name: str, condition: bool) -> None:
    if not condition:
        raise AssertionError(f"FAIL: {name}")
    checks.append(name)

manifest_path = ROOT / "app/src/main/AndroidManifest.xml"
manifest = ET.parse(manifest_path).getroot()
android = "{http://schemas.android.com/apk/res/android}"
app = manifest.find("application")
queries = manifest.find("queries")
check("manifest parses", app is not None)
check("GameSuiteApplication registered", app.get(android + "name") == ".GameSuiteApplication")
check("Shizuku package visible on Android 11+", any(
    node.get(android + "name") == "moe.shizuku.privileged.api"
    for node in (list(queries) if queries is not None else [])
))
check("Shizuku provider exported with expected authority", any(
    node.tag == "provider"
    and node.get(android + "name") == "rikka.shizuku.ShizukuProvider"
    and node.get(android + "authorities") == "${applicationId}.shizuku"
    and node.get(android + "exported") == "true"
    for node in app
))
check("POST_NOTIFICATIONS declared", any(
    node.tag == "uses-permission"
    and node.get(android + "name") == "android.permission.POST_NOTIFICATIONS"
    for node in manifest
))

build = (ROOT / "app/build.gradle.kts").read_text()
check("Shizuku API dependency present", 'dev.rikka.shizuku:api:13.1.5' in build)
check("Shizuku provider dependency present", 'dev.rikka.shizuku:provider:13.1.5' in build)

aidl = (ROOT / "app/src/main/aidl/com/gamespace/app/IUserService.aidl").read_text()
service = (ROOT / "app/src/main/java/com/gamespace/app/UserServiceImpl.kt").read_text()
manager = (ROOT / "app/src/main/java/com/gamespace/app/ShizukuManager.kt").read_text()
check("AIDL exposes explicit handshake", re.search(r"String\s+getServiceStatus\s*\(\s*\)\s*;", aidl) is not None)
check("UserService responds with READY, UID and PID", '"READY:${Process.myUid()}:${Process.myPid()}"' in service)
check("UserService implements AIDL handshake", "override fun getServiceStatus()" in service)
check("UserService privileged UID guard", "Process.myUid() == 2000 || Process.myUid() == 0" in service)
check("manager registers sticky Binder-received listener", "Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)" in manager)
check("manager registers Binder-dead listener", "Shizuku.addBinderDeadListener(binderDeadListener)" in manager)
check("manager has per-bind ServiceConnection generation", "createServiceConnection(): ServiceConnection" in manager and "activeConnection === this" in manager)
check("manager ignores stale UserService death callbacks", "deadBinder !== serviceBinder" in manager)
check("manager verifies UID 2000 or 0 before READY", "uid != 2000 && uid != 0" in manager)
check("READY is assigned only after AIDL response is validated", manager.index("val uid = verifyStatusReply(candidate.getServiceStatus())") < manager.index("serviceReady = true"))
check("manager monitors health with AIDL polling", "HEALTH_CHECK_INTERVAL_MS" in manager and "expectedService.getServiceStatus()" in manager)
check("manager detects bind/handshake timeout", "BIND_TIMEOUT_MS" in manager and "bindTimedOut" in manager)
check("manager times out a hung health-check", "HEALTH_CHECK_TIMEOUT_MS" in manager and "healthTimedOut" in manager)
check("new Shizuku Binder clears stale not-running error", "bindError = null" in manager and "binderReceivedListener" in manager)
check("permission grant clears stale permission-required blocker", "currentStatus.state == ConnectionState.PERMISSION_REQUIRED" in manager and "permissionGranted" in manager)
check("in-flight UserService bind is unbound on cancellation", "shouldUnbind = unbindRemote && connectionToUnbind != null" in manager)
check("manager schedules reconnection", "private fun scheduleRebind" in manager and "rebindUserService(context)" in manager)
check("manager checks Binder and permission in readiness gate", "serviceReady && binder != null && binder.isBinderAlive && hasBinder() && hasPermission()" in manager)
check("manager reports distinct Shizuku states", all(f"{state}," in manager for state in ["NOT_INSTALLED", "NOT_RUNNING", "PERMISSION_REQUIRED", "CONNECTING", "READY"]))
check("manager creates warning notifications", "NotificationCompat.Builder(context, NOTIFICATION_CHANNEL_ID)" in manager)
check("manager clears stale warning during reconnect", "status.state == ConnectionState.READY || status.state == ConnectionState.CONNECTING" in manager)
check("AIDL service version bumped after protocol change", ".version(10)" in manager)
check("UserService uses stable service tag", '.tag("gamesuite-shizuku-user-service")' in manager)

app_init = (ROOT / "app/src/main/java/com/gamespace/app/GameSuiteApplication.kt").read_text()
check("manager initialized at application startup", "ShizukuManager.initialize(this)" in app_init)
notification_helper = (ROOT / "app/src/main/java/com/gamespace/app/NotificationPermissionHelper.kt").read_text()
splash = (ROOT / "app/src/main/java/com/gamespace/app/SplashActivity.kt").read_text()
check("Android 13+ notification permission requested", "POST_NOTIFICATIONS" in notification_helper and "requestPermissions" in notification_helper)
check("startup gate requires verified UserService", "ShizukuManager.isServiceReady()" in splash)

gate = (ROOT / "app/src/main/java/com/gamespace/app/PermissionGateActivity.kt").read_text()
check("permission gate requires verified Shizuku for continue", "val shizukuOk = ShizukuManager.isServiceReady()" in gate and "overlayOk && shizukuOk" in gate)
access = (ROOT / "app/src/main/java/com/gamespace/app/AccessManager.kt").read_text()
check("Access Manager uses truthful Shizuku states", "ShizukuManager.refreshStatus" in access and "ConnectionState.PERMISSION_REQUIRED" in access)
main_xml = ET.parse(ROOT / "app/src/main/res/layout/activity_main.xml").getroot()
check("main status text can wrap across screen", any(
    node.get(android + "id") == "@+id/txtPrivilegeStatus"
    and node.get(android + "layout_width") == "match_parent"
    for node in main_xml.iter()
))
overlay = (ROOT / "app/src/main/java/com/gamespace/app/OverlayService.kt").read_text()
check("Drag shuts off when Shizuku leaves READY", "if (shizukuWasReady && !readyNow)" in overlay and "UniversalDragSettingsStore.setEnabled(this, false)" in overlay)
check("saved Drag does not restore without Shizuku permission", "else if (savedDrag.enabled)" in overlay and "UniversalDragSettingsStore.setEnabled(this, false)" in overlay)
check("Drag activation requires verified UserService", "!ShizukuManager.hasPermission() || !ShizukuManager.isServiceReady()" in overlay)

print(f"PASS: {len(checks)} Shizuku integration source checks")
for item in checks:
    print(f"  ✓ {item}")
print("NOTE: Android Gradle build and physical-device Shizuku runtime test are still required.")
