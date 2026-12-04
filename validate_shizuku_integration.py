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
check("UserService AIDL matches the legacy method contract", "String exec(String command) = 1;" in aidl and "getServiceStatus" not in aidl)
check("UserService keeps its per-Drag privileged UID guard", "Process.myUid() == 2000 || Process.myUid() == 0" in service)
check("manager registers sticky Binder-received listener", "Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)" in manager)
check("manager registers Binder-dead listener", "Shizuku.addBinderDeadListener(binderDeadListener)" in manager)
check("restarted Shizuku Binder clears stale error before auto-bind", "bindError = null\n        appContext?.let { refreshStatus(it, autoBind = true) }" in manager)
check("manager derives UserService version from install time", ".version(installVersion(context))" in manager and "BuildConfigPackage.PACKAGE_NAME" in manager)
check("aidl destroy uses Shizuku transaction id", "destroy() = 16777114" in open("app/src/main/aidl/com/gamespace/app/IUserService.aidl").read())
check("manager bounds asynchronous UserService startup", "USER_SERVICE_BIND_TIMEOUT_MS = 35_000L" in manager and "scheduleBindTimeout()" in manager and "cancelBindTimeout()" in manager)
check("startup timeout reports ERROR instead of leaving CONNECTING forever", "UserService tidak mengirim Binder dalam 35 detik." in manager and "publishStatus(ConnectionState.ERROR, message)" in manager)
check("manager binds through the original ServiceConnection", "Shizuku.bindUserService(userServiceArgs(context), connection)" in manager)
check("legacy readiness means bound plus a non-null AIDL service", "fun isServiceReady(): Boolean = bound && userService != null" in manager)
check("binding guard prevents duplicate concurrent requests", "isServiceReady() || binding || !hasPermission()" in manager)
check("permission grant and status listeners remain wired", "addPermissionResultListener" in manager and "addStatusListener" in manager)
check("manual rebind unbinds the previous legacy connection", "Shizuku.unbindUserService(userServiceArgs(), connection, true)" in manager)
check("new health-check and UID handshake loop are absent", all(token not in manager for token in ["verifyUserService(", "HEALTH_CHECK_INTERVAL_MS", "scheduleRebind(", "linkToDeath(", "NotificationCompat.Builder"]))
check("manager reports distinct Shizuku states", all(f"{state}," in manager for state in ["NOT_INSTALLED", "NOT_RUNNING", "PERMISSION_REQUIRED", "CONNECTING", "READY"]))
check("status listeners are only notified when state changes", "val changed = currentStatus != next" in manager and "if (!changed) return" in manager)
check("UserService still rejects non-shell/non-root Drag callers", "isPrivilegedUid()" in service and "private fun isPrivilegedUid(): Boolean = Process.myUid() == 2000 || Process.myUid() == 0" in service)

app_init = (ROOT / "app/src/main/java/com/gamespace/app/GameSuiteApplication.kt").read_text()
check("manager initialized at application startup", "ShizukuManager.initialize(this)" in app_init)
notification_helper = (ROOT / "app/src/main/java/com/gamespace/app/NotificationPermissionHelper.kt").read_text()
splash = (ROOT / "app/src/main/java/com/gamespace/app/SplashActivity.kt").read_text()
check("Android 13+ notification permission requested", "POST_NOTIFICATIONS" in notification_helper and "requestPermissions" in notification_helper)
check("startup gate waits for the legacy bound UserService", "ShizukuManager.isServiceReady()" in splash)

gate = (ROOT / "app/src/main/java/com/gamespace/app/PermissionGateActivity.kt").read_text()
check("permission gate requires a connected legacy UserService for continue", "val shizukuOk = ShizukuManager.isServiceReady()" in gate and "overlayOk && shizukuOk" in gate)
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
check("Drag activation requires legacy bound UserService", "!ShizukuManager.hasPermission() || !ShizukuManager.isServiceReady()" in overlay)

print(f"PASS: {len(checks)} Shizuku integration source checks")
for item in checks:
    print(f"  ✓ {item}")
print("NOTE: Android Gradle build and physical-device Shizuku runtime test are still required.")
