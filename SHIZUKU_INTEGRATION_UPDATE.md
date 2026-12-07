# Shizuku integration update

Game Suite uses the normal Shizuku permission and a reflected `newProcess()`
launcher for privileged helper processes. The initial Gate checks the Macro
and Sensitivity RPC hosts before entering Library.

- Macro and Sensitivity keep separate runtime clients.
- Runtime readiness is retried without asking for the same permission again.
- No UserService, AIDL, or AccessibilityService path is used.
