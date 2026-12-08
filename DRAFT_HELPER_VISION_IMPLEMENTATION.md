# Draft Helper — MLBB Hero Vision implementation

## What changed

- Replaced OCR/name-label matching and raw pixel-template matching with the MLBB Hero Vision ONNX classifier.
- Uses the UINT8 dynamic model variant (`hero_student_uint8.onnx`) and its exact labels, visual retrieval vectors, and retrieval metadata.
- Downloads model assets on first use into `filesDir/draft-vision-v1.1`; screenshots remain app-private and are deleted after preview decode.
- Runs inference locally on CPU through ONNX Runtime. No screenshot upload, MediaProjection, Accessibility, root, game-memory read, or game-input injection is used.
- Scans ten normalized side-rail player slots (five blue/ally and five red/enemy) from the landscape draft frame.
- Applies the model's confidence, top-two margin, prototype, nearest-visual-retrieval, entropy, and current-roster gates. Low-confidence or unknown results are rejected instead of guessed.
- Shows accepted results as hero portrait/profile cards (name, title, role, eligible lanes, specialties, damage/attack type, region, and six-axis tactical radar values). Tapping a selected hero opens the complete draft profile with teamfight dimensions and MPL ID/PH S18 pick/ban evidence. User confirms whether each visual result belongs to BLUE or RED before adding it to the 5v5 analyzer.
- Portraits are loaded from Moonton's public GMS hero catalog and cached in the app-private files directory. The 133-row profile manifest remains local in `app/src/main/assets/draft_hero_profiles.tsv`.

## Preserved scoring

`DraftAnalyzer` and `DraftHeroDatabase` scoring data were not changed. The existing final weighting remains 32.5% MPL ID S18 + 32.5% MPL PH S18 + 10% ranked + 10% live patch + 10% team fit + 5% direct counter.

## Model footprint and first-run behavior

The UINT8 dynamic model is approximately 46.73 MB (as listed by the upstream model repository). The companion label file, retrieval index, and metadata are downloaded once. Internet is required only for first-time model acquisition and portrait fetching; inference itself is offline. If the model cannot be downloaded or a crop fails a confidence gate, manual draft entry remains available.

## Detection boundary

The initial slot locator uses the two outer team rails in landscape MLBB draft-pick screens. It classifies five candidate player portraits per side. The exact normalized crop positions must still be validated against a real screenshot from the target live client and Redmi 10 (including its wide 20:9-class landscape capture; accepted aspect ratio is 1.45–2.35). This is a slot-based detector, not an unrestricted whole-screen object detector; ban slots and alternate/custom UI layouts are not yet claimed as supported. Model thresholds and published evaluation results are from the upstream model author and have not yet been independently benchmarked on the Redmi 10.

## Hero profile catalogue

- `app/src/main/assets/draft_hero_profiles.tsv` contains exactly 133 unique live-roster profiles and is checked against `DraftHeroDatabase` before use.
- Each record includes the hero ID/name/title, roles, eligible lanes, specialties, damage type, attack type, and lore region.
- Lane eligibility is reconciled at runtime to the existing `DraftHeroDatabase` roster so the profile card cannot claim a lane that the draft validator rejects.
- Every profile also exposes the existing six-axis hero scores, teamfight dimensions, and two separate MPL S18 evidence rows; no absent skill description or gameplay statistic is invented.
- Portraits are requested from Moonton's public GMS hero catalog and cached privately; the app does not bundle raw game art.
- Hero autocomplete suggestions show the portrait beside the name and profile details.

## Model source and license

- Model card / usage / preprocessing / confidence thresholds: https://huggingface.co/sansaks/mlbb-hero-vision
- Inference implementation reference: https://github.com/sansaks-jpg/mlbb-hero-vision
- License: MIT (notice reproduced in `THIRD_PARTY_NOTICES.md`)
