# Game Suite — Shizuku integration status

## Current implementation

- `GameSuiteApplication` initializes the Shizuku binder listeners once per app process.
- The manager distinguishes Shizuku installation, Binder availability, Game Suite authorization, UserService binding, and UserService readiness.
- The app uses the direct `Shizuku.bindUserService()` flow and the existing `IUserService` AIDL contract.
- `READY` means the `ServiceConnection` delivered a non-null `IUserService` Binder. This legacy flow does **not** perform a second UID/health handshake.
- UserService binding now has a 35-second client-side timeout. Shizuku's server currently allows 30 seconds for a new UserService process to start; the extra margin prevents the app from remaining in `CONNECTING` forever if the Binder is never delivered.
- The UserService identity is version 9. Bump this value when `UserServiceImpl` or `IUserService` changes so Shizuku recreates an older privileged process.
- Timeout and synchronous bind failures become `ERROR`; the existing UI's retry action can perform a clean rebind. There is no automatic retry loop.
- Binder loss clears readiness and stale bind errors; when Shizuku Binder returns, the listener can start a fresh UserService bind. Drag still requires both Shizuku authorization and a connected UserService.

## Expected states

- `NOT_INSTALLED`: Shizuku package is not visible/installed.
- `NOT_RUNNING`: Shizuku Binder is not alive.
- `PERMISSION_REQUIRED`: Shizuku is active but Game Suite is not authorized.
- `CONNECTING`: UserService binding is in progress.
- `READY`: a non-null AIDL Binder was delivered by Shizuku.
- `ERROR`: synchronous bind failure, invalid Binder, disconnection, or 35-second startup timeout.

## Device verification

1. Build and install the updated APK over the existing Game Suite installation.
2. Start Shizuku and confirm Game Suite remains authorized in Shizuku's Authorized applications list.
3. Open Game Suite and wait for `READY`.
4. If the 35-second timeout appears, capture a Shizuku/Game Suite logcat around the attempted bind; the timeout confirms the Binder was not delivered, but the server-side startup exception must be read from device logs.
5. Stop and restart Shizuku while Game Suite is open. Confirm the status leaves `READY`, then returns to `READY` after UserService reconnects.
6. Test Drag only after `READY` is shown.

## Local verification

Run:

```sh
python validate_shizuku_integration.py
python validate_universal_drag.py
```

These are source-level regression checks. They do not replace an Android Gradle build or a real-device Shizuku test.

## Perbaikan "UserService tidak mengirim Binder dalam 35 detik"

- `IUserService.aidl`: `destroy()` sekarang `= 16777114` (id wajib Shizuku), semua method diberi id eksplisit.
  Tanpa ini proses UserService lama tidak pernah mati dan menumpuk.
- `.version(...)` kini otomatis dari `lastUpdateTime` APK, jadi tiap install ulang memaksa proses baru.
- `ensureServiceBound()` dibuat `@Synchronized` agar tidak bind ganda dari Activity dan OverlayService.
- Pesan timeout kini menyertakan versi server Shizuku dan mode (adb/root).
