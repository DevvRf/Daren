# Game Suite V2 — Library Big Update (Batch 2)

## Implemented in source

- Replaced the former portrait-like vertical Library screen with a landscape-first three-zone dashboard: left navigation/status rail, central game library, and right live telemetry/visual panel.
- Kept the existing action IDs and click routes for Add Game, Game Lab, permissions/settings, Device Info, Display, RAM, and Compile R so existing navigation is retained.
- Game list remains populated from `GameProfileStore`; no fixed sample-game list was introduced.
- Added a center-focus effect to the vertical RecyclerView: cards scale and fade according to distance from the viewport center, with `LinearSnapHelper` snapping the nearest card into focus.
- Added live TCP connection latency display using the existing `PingTracker` / `PingMonitor`. The UI calls it TCP latency and reports N/A when a probe fails; no random values or packet-loss claims are shown.
- Added battery temperature display using Android's sticky `ACTION_BATTERY_CHANGED` / `BatteryManager.EXTRA_TEMPERATURE`, explicitly labelled Battery Temperature (not CPU temperature).
- Ping polling starts while Library is resumed and stops on pause; battery receiver is unregistered on pause.
- Added INTERNET permission required by the existing TCP socket measurement.

## Preserved behavior

- Game add validation still checks that the package is installed.
- Game selection still opens `RunDashboardActivity` with the selected profile ID.
- Existing Game Lab, permission, Device Info, Display, RAM, and Runtime Compiler routes remain connected.
- Existing GameMonitorService startup remains intact.

## Static validation

- All 40 Android XML resources parse successfully.
- All 15 `R.id` references in `GameListActivity` exist in `activity_game_list.xml`.
- No Android Gradle build or device test was possible in this environment (no Gradle executable/wrapper JAR or Android SDK). Do not treat this as build-verified.

## Remaining work

This is an incremental batch, not completion of the entire 603-line specification. Not yet implemented: real Android thermal-status API/history, latency history graph and details/manual test screen, fully animated radar/X/ambient geometry, animation-quality preferences, dedicated Mode page, and additional library navigation destinations. These need separate integration rather than decorative placeholders.
