GAME SUITE - SHIZUKU PATCH

FILES REPLACED
- app/src/main/java/com/gamespace/app/UserServiceImpl.kt
- app/src/main/java/com/gamespace/app/ShizukuManager.kt

CHANGES
1) UserServiceImpl.exec(): drains stdout/stderr concurrently so waiting for process
   completion cannot be blocked by a full pipe; enforces a real 5-second process
   timeout; terminates timed-out processes; caps captured output at 64 KiB while
   continuing to drain the pipe; handles interruption and closes process streams.
2) ShizukuManager: shell and Drag start/query/prepare operations now require a
   verified READY service and re-check the stored service reference before Binder
   transactions. Drag stop remains best-effort during READY-state transitions when
   the exact stored Binder is still alive, so cleanup/ACTION_UP is not blocked by
   an overly strict READY check.
3) Shizuku status publication now updates the shared status atomically and drops
   stale listener callbacks that arrive after a newer status.

TESTS RUN IN THIS ENVIRONMENT
- Exec method compiled in an isolated Kotlin/JVM harness (Android imports replaced
  only by a standalone wrapper; shell path changed to /bin/sh for this host).
- Normal command: PASS.
- Non-zero exit: PASS (reported as ERROR).
- Output above 64 KiB: PASS (capture capped and truncation marker emitted).
- Hung command: PASS (returned timeout after about 5-6 seconds).

LIMITATION
A full Android Gradle build and on-device Shizuku/Drag test were NOT run here because
this upload contained only the selected source files, not the complete Android
project/SDK environment. Run ./gradlew :app:assembleDebug in the project after
applying the patch, then test Shizuku on the device before treating it as release-ready.
