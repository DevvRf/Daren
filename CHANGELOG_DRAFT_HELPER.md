# Draft Helper update

- Adds a new Draft Helper entry to the Game Library.
- Adds an offline 5v5 draft analyzer with all 133 currently released heroes.
- Gives every hero an individual six-axis radar profile.
- Keeps MPL ID S18 and MPL PH S18 statistics separate and applies exactly 32.5% + 32.5% (65% total).
- Adds Moonton ranked snapshot (10%), confirmed live patch deltas (10%), team fit (10%) and direct counter advantage (5%) as the remaining 35%.
- Adds pick/win sample shrinkage and pro-data coverage confidence.
- Corrects Marcel to Support/Roam and Hirara to Assassin/Jungle.
- Includes data-source and telemetry limitations in the in-app UI and research documentation.
- Replaces MediaProjection with read-only `screencap -p` through reflected Shizuku `newProcess()`, with selectable 1 / 3 / 5-second countdown and a short-lived foreground service.
- Stores the PNG only in the app-private cache and deletes it after preview decoding; no Accessibility, root, game-memory access, or input automation is used.
- Adds MLBB Hero Vision ONNX INT8 inference with model labels, 1,725-vector retrieval index, metadata and five confidence/OOD gates.
- Scans five portrait slots on each landscape team rail, rejects unknown/low-confidence crops, and shows detected heroes with portrait, role/lane profile and six-axis tactical attributes for BLUE/RED confirmation.
- Adds a local 133-hero profile manifest and Moonton GMS portrait lookup with private caching; model weights are downloaded once and inference runs locally.
- Keeps the MPL ID/PH 65% scoring pipeline unchanged.
