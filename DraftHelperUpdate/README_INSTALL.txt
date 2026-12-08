GAME SUITE — DRAFT HELPER + SCREEN CAPTURE UPDATE

This is the installation guide for the Draft Helper source package distributed as GameSuite-DraftHelper-Update.zip.

TERMUX INSTALLATION
Assumptions: the Game Suite repository is at ~/Daren and Android shared storage has already been configured.

1. Put GameSuite-DraftHelper-Update.zip in /sdcard/Download.
2. Install required Termux tools once if needed:
   pkg install unzip python git
3. Extract the package:
   unzip -o /sdcard/Download/GameSuite-DraftHelper-Update.zip -d "$HOME"
4. Run the installer:
   bash "$HOME/DraftHelperUpdate/INSTALL_DRAFT_HELPER_UPDATE.sh" "$HOME/Daren"
5. Validate:
   cd ~/Daren
   git diff --check
   python3 validate_draft_helper.py
   git status --short
   git diff --stat
6. Inspect changes. If validation passes, commit and push:
   git add app/src/main/AndroidManifest.xml app/src/main/java/com/gamespace/app/Draft*.kt app/src/main/java/com/gamespace/app/DraftHelperActivity.kt app/src/main/java/com/gamespace/app/GameListActivity.kt app/src/main/res/layout/activity_game_list.xml .github/workflows/build-apk.yml README.md DRAFT_HELPER_RESEARCH.md CHANGELOG_DRAFT_HELPER.md docs/draft-helper/hero-research.csv validate_draft_helper.py
   git diff --cached --check
   git commit -m "Add MPL-weighted 5v5 Draft Helper"
   git push origin main

The installer makes a timestamped backup and rolls back source files if installation fails. It stops if the Library Draft AI button already exists.

FEATURES
- Draft analysis uses MPL Indonesia 32.5% + MPL Philippines 32.5% (65% total), with ranked meta, patch adjustment, composition fit and counter advantage as supporting signals.
- 5v5 team composition, counter picks, synergies and tactical recommendations.
- Six-axis hero radar: durability, damage, crowd control, mobility, utility and difficulty.
- Screen capture countdown options: 1, 3 or 5 seconds.

LIMITATIONS
- Screenshot capture uses Android MediaProjection consent.
- Hero recognition is not automatic in this package; verify the screenshot and enter ally/enemy heroes manually.
- The package passed source/installer checks, but a full Android APK build and real-device capture test have not yet been verified. Do not treat a successful source install as a successful APK build.
