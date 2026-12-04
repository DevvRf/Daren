# Game Suite — Shizuku integration update

## What changed

- `GameSuiteApplication` starts one process-wide Shizuku monitor.
- The manager distinguishes Shizuku package installation, Shizuku Binder availability, Game Suite permission, UserService binding, and verified UserService readiness.
- Shizuku Binder receive/death listeners handle service start and restart.
- Each bind attempt has its own `ServiceConnection`; callbacks from an obsolete binding are ignored.
- `READY` is published only after `IUserService.getServiceStatus()` answers over AIDL and its UID is verified as shell (`2000`) or root (`0`).
- A bind/handshake timeout and periodic AIDL health-check detect a service that never connects or stops responding. Failed bindings are cleaned up and retried.
- Status warnings are posted for missing Shizuku, stopped Shizuku, missing permission, or connection failure. Android 13+ notification permission is requested by the app.
- The permissions screen, Access Manager, startup gate, and Drag activation use verified readiness rather than permission-only checks.
- Drag is switched OFF and its bubble is hidden when a previously ready Shizuku connection is lost. A saved Drag state is not restored when permission/readiness is unavailable.

## Expected states

- `NOT_INSTALLED`: the Shizuku app package cannot be found.
- `NOT_RUNNING`: package exists, but Shizuku Binder is not alive.
- `PERMISSION_REQUIRED`: Shizuku Binder is alive, but Game Suite has not been authorized.
- `CONNECTING`: permission exists and UserService is binding or completing the handshake.
- `READY`: both Binder layers are alive, permission remains granted, and AIDL reports a verified shell/root UID.
- `ERROR`: bind, handshake, or health-check failed; automatic retry is scheduled.

The word `READY` is intentionally stricter than “permission granted”.

## Device verification steps

1. Install the updated Game Suite APK.
2. Start Shizuku using the device's supported method (Wireless debugging/ADB or root).
3. Open Game Suite and grant its permission in Shizuku when prompted.
4. Open **Izin** or **Access Manager** and wait for `READY` with UID `2000` or `0`. A permission grant by itself is not the success condition.
5. Stop Shizuku while Game Suite remains open. The status should move to `NOT_RUNNING`, a warning notification should appear (provided notifications are enabled), and Drag should turn OFF.
6. Start Shizuku again and return to Game Suite. The Binder listener should detect it, UserService should bind again, and status should return to `READY` only after a fresh handshake.
7. Test Drag only after `READY` is shown.

On Android 13+, allow Game Suite's notification permission. Also ensure app notifications are enabled in Android Settings.

## Verification performed in this workspace

- `python validate_shizuku_integration.py`: **39** source-level Shizuku wiring and state checks passed.
- `python validate_universal_drag.py`: **384** existing Drag regression checks passed.
- Android manifest and touched XML layouts parse successfully.
- `ShizukuManager.kt` compiles against a local Android/Shizuku API-signature stub harness.
- A mocked runtime lifecycle test passed: `NOT_RUNNING` → `PERMISSION_REQUIRED` → permission grant → verified `READY`; Binder-death detection; rejection of an unprivileged UID (`1000`). This is a simulation, not a real Shizuku session.

**Not verified here:** a full Android Gradle build or a real-device Shizuku session. The supplied archive does not include `gradlew`/`gradle-wrapper.jar`, and this workspace has no installed Gradle or Android SDK. Do not treat the source checks as a substitute for building and testing the APK on the target phone.

## Runtime limitation

The monitor runs inside the Game Suite app process. It detects Binder loss and can notify while that process is alive (including while the overlay foreground service is running). Android may kill a background process; this update does not add a permanent always-on foreground watcher solely to monitor Shizuku. If Game Suite is fully stopped by Android, it cannot deliver a new process-local notification until it starts again.
