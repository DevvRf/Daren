# Space ROG background + legacy Shizuku restore (historical)

> This file records older project history only. It is not an implementation guide. The current source launches privileged helpers with Shizuku `newProcess()` via Reflection. It does not use Shizuku UserService or AIDL. The former Drag module and its backend have been removed.

- Shared Space/ROG background remains in GameSuiteActivity for in-app screens.
- SplashActivity opts out and uses the original GalaxySplashView layout/animation.
- TouchTestActivity (Game Lab) opts out and retains its own UI background.
- Macro keeps its existing `newProcess()` shell runtime.
- Sensitivity uses a dedicated `app_process` runtime, a tokenized abstract LocalSocket, and peer-UID validation.
