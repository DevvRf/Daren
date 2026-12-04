# Space ROG background + legacy Shizuku restore

- Shared Space/ROG background remains in GameSuiteActivity for in-app screens.
- SplashActivity opts out and uses the original GalaxySplashView layout/animation.
- TouchTestActivity (Game Lab) opts out and retains its own UI background.
- ShizukuManager uses the saved legacy binding lifecycle (version 9; direct bindUserService with a 35-second bind timeout;
  READY means bound + non-null IUserService). The newer UID handshake, health monitor,
  notification system, and automatic retry scheduler are not used.
- Existing status-listener APIs are retained for the current access/settings screens.
- UserServiceImpl and AIDL are not rolled back, preserving the current Drag backend API.
