# Game Suite Draft Helper — research and scoring specification

Research cut-off: **8 December 2026**. Ranked snapshot: **7 December 2026, 17:41 UTC**.

## Decision: source weighting

The pick engine uses the requested **65% MPL weight**, split evenly across the two leagues:

| Signal | Weight | What it represents |
|---|---:|---|
| MPL Indonesia S18 | 32.5% | Professional pick frequency, ban pressure and pick win rate |
| MPL Philippines S18 | 32.5% | The same evidence, kept separate from Indonesia |
| Moonton ranked snapshot | 10% | Current all-rank win rate, pick share and ban rate |
| Live-server patch adjustment | 10% | Small directional adjustment for confirmed live balance changes |
| Team composition fit | 10% | Lane completion, teamfight role gaps, engage-follow-up, peel, sustain and damage profile |
| Direct counter advantage | 5% | Mechanical counters and enemy composition patterns |

The engine calculates two separate league scores. It does **not** merge Indonesia and Philippines raw counts because their sample sizes differ. Their normalized results only meet at the final 32.5% + 32.5% weighting.

For pro win rate, a 12-pick neutral prior at 50% shrinks low-pick samples toward 50%. A hero with 1–3 picks therefore cannot outrank the meta solely due to a lucky small sample. Pick frequency, ban frequency and win conversion remain separate inputs. Missing exposure is neutral and reduces the visible data-confidence score; it is not treated as zero-strength.

## MPL Season 18 findings

### Indonesia

- Full-season game sample used for normalization: **215 games** (regular season and playoffs). Hero pick/ban/win rows come from the official MPL Indonesia statistics table; the season total is cross-checked against the full-season MPL ID game index (MLBBDex / Liquipedia-derived draft records).
- Top picks: **Hirara 103**, **Paquito 102**, **Belerick 75**, **Nolan 74**, **Aulus 69**.
- Top bans: **Freya 149**, **Atlas 133**, **Fanny 131**, **Marcel 114**, **Hirara 88**.
- Selected pick win rates: **Bruno 86%**, **Yve 85%**, **Hilda 80%**, **Zetian 71%**, **Cecilion 67%** (the league page's top-five win-rate list uses a minimum-games threshold).

### Philippines

- Full-season game sample: **172 games**.
- Top picks: **Hirara 127**, **Paquito 71**, **Belerick 68**, **Eudora 64**, **Nolan 63**.
- Top bans: **Freya 148**, **Atlas 133**, **Fanny 96**, **Paquito 81**, **Marcel 75**.
- Selected pick win rates: **Pharsa 80%**, **Freya 75%**, **Clint 71.88%**, **Yve 70%**, **Masha 69.23%**.

This produces useful draft signals, not a universal tier list. Freya and Atlas drew extreme ban pressure in both leagues; Hirara was the most-picked hero in both; Paquito's pick frequency was strong but its conversion differed between the leagues. A high ban count measures draft pressure, not direct 5v5 damage output.

### Data discrepancy handled

An early third-party recap showed a partial Indonesia sample of 173 games and a different Freya ban count. The full-season count used here is **215 games** and the official MPL Indonesia statistics page lists **Freya 149 bans**, **Hirara 103 picks**, and **Paquito 102 picks**. The earlier 173 / 128 figures are not used by the app. The 173-game partial extract is deliberately superseded by the full-season table.

## Current meta and patch handling

- The ranked signal is a snapshot of Moonton's published in-game statistics for all **133 heroes**, copied on 7 December 2026. It is only 10% of the final pick score because solo queue is not professional 5v5.
- The current Original Server version remains **2.2.23**, with an additional balance update dated **2 December 2026**. That update includes changes for Franco, Freya, Joy, Mathilda and Popol and Kupa, plus a Karrie damage-scaling fix. The main 2.2.23 notes also include buffs for Xavier, Lunox, Freya, Aldous, Kaja and Melissa; a Popol and Kupa revamp; nerfs for Gloo, Masha and Atlas; and adjustments for Lukas, Karrie, Kagura and Uranus.
- Patch 2.2.32 content found during research is marked as **Advanced Server** content and is not included in live-patch score adjustments.
- Dori is not included in the 133-hero live roster snapshot because the published December schedule placed its release on 16 December 2026, after this research cut-off.

## 5v5 teamfight model

Every currently listed hero has an individual six-axis radar profile from 0–100:

1. Durability
2. Damage
3. Crowd control
4. Mobility
5. Utility
6. Difficulty (higher means harder to execute)

The 5v5 readout separately estimates frontline, engage, area control, peel, sustain, objective pressure, dive, poke and damage-type mix. Team composition fit contributes 10% and direct counter advantage contributes 5%. The engine also looks for draft patterns: engage plus AoE follow-up, enough frontline to protect a backline, sufficient peel against dive, a response to sustain/tank compositions, and a mixed physical/magic damage profile.

**Important measurement boundary:** official MPL public pages expose tournament hero pick/ban/win tables and team-level statistics such as kills, assists, damage and objectives. They do not expose a complete per-hero 5v5 event telemetry dataset for every fight. The six-axis vectors and tactical 5v5 profiles are therefore explicitly labelled as reasoned hero-kit assessments, not measured damage/impact metrics. The app must never present them as official per-hero match telemetry or as a guaranteed win probability.

## Main sources

- MPL Indonesia official statistics (hero tables and team/player statistics): https://id-mpl.com/id/statistics
- MPL Philippines official data (full hero pick/ban/win table): https://ph-mpl.com/data
- MPL ID S18 complete 215-game record cross-check: https://mlbbdex.com/en/esports/mpl-id-season-18
- MPL PH S18 complete 172-game record cross-check: https://mlbbdex.com/en/esports/mpl-ph-season-18
- Moonton in-game ranked statistics (133-hero snapshot): https://www.mobilelegends.com/rank/newsdetail/1513
- Live-server patch 2.2.23 base notes (11 Nov 2026): https://mlbb.tools/patch-notes/2.2.23
- 2 December 2026 additional balance summary: https://timesaver.gg/blog/mlbb-patch-notes and https://kazukiofficial.com/patch-notes/2026-12-02-original
- Current hero skill/role cross-check: https://lab.mhqsquad.com/id/hero/marcel and https://www.mlbbguides.com/id/heroes/hirara/

The accompanying `docs/draft-helper/hero-research.csv` contains the normalized hero-level values embedded in this update. Zero exposure means the hero was not picked or banned in the corresponding S18 table; it is not a claim that the hero is weak.


## Screen capture implementation boundary

The capture adapter is a user-started, one-shot foreground service that invokes `screencap -p` through reflected `Shizuku.newProcess()` with the already-granted Shizuku shell identity. It reads PNG bytes from remote stdout, applies a 24 MB upper bound and 15-second timeout, then writes the image to the app-private cache only so the Activity can decode a preview. The preview path is removed from preferences and the file is deleted immediately after decode. No MediaProjection consent, Accessibility service, root fallback, game-memory access, persistent shared-storage screenshot, or game input automation is part of this design. Existing ShizukuManager, SensitivityShizukuClient, MacroShizukuClient, and their RPC/prewarm paths remain untouched; Draft Helper owns a separate short-lived `newProcess()` invocation.

## Visual recognition engine (8 December 2026 implementation)

The screenshot is now passed to `DraftVisionEngine`, which uses the `sansaks/mlbb-hero-vision` ConvNeXt-Tiny ONNX student model rather than OCR or pixel-template matching. The app prefers the INT8 `hero_student_int8.onnx` artifact (publisher-reported size 46.73 MB) and downloads its ordered label list, 1,725-vector float16 retrieval index, and retrieval metadata on first use. Companion artifacts use the Hugging Face repository first and the upstream GitHub v1.1.0 release as a fallback, with two bounded attempts per source and strict size checks. Artifacts are stored in the app-private `filesDir/draft-vision-v1.1` directory. Inference uses CPU ONNX Runtime and the model's 224×224 ImageNet-normalized RGB input.

The classifier is evaluated with the model's confidence, top-two margin, prototype-logit, nearest-retrieval similarity, and entropy gates. It also rejects `EMPTY_OR_UNKNOWN`, hero names absent from the app's current 133-hero roster, and classifier/retrieval disagreements. A rejection is preferable to filling a draft slot with a guessed hero. The model's own benchmark figures are publisher-reported; they have not yet been independently reproduced on the Redmi 10.

The first slot locator scans five normalized portrait positions on each outer team rail of the standard landscape draft screen. It does not claim arbitrary full-screen object detection, ban-slot recognition, or support for every custom/alternate UI layout. Real Redmi 10 captures are still required to validate and, if needed, calibrate these crop coordinates. Each accepted match is displayed with a hero portrait and profile; the user confirms BLUE or RED before the hero enters the 5v5 analyzer.

Portraits are resolved from Moonton's public GMS hero catalog (`api.gms.moontontech.com`, source `2669606/2756564`) and cached privately. The 133-row textual profile manifest remains bundled locally. The model and inference reference implementation are MIT-licensed; the required notice is in `THIRD_PARTY_NOTICES.md`. No game screenshot is uploaded by this pipeline. Network access is used only for first-run model assets and optional portrait downloads; recognition itself is local.
