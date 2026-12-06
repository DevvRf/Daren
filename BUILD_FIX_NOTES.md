# Game Suite V2 — Add Game resource-linking fix

## Fixed error

GitHub Actions reported:

`app/src/main/res/layout/activity_add_game.xml:30: error: attribute android:autocorrect not found.`

The unsupported `android:autocorrect="false"` attribute has been removed from the manual-package `EditText`. The existing `android:inputType="textNoSuggestions"` is retained, so the package field continues to request text input without suggestions.

## Scope protection

No changes were made to the Shizuku execution path, `PrivilegedExec`, Drag, Macro, the Android manifest, or Gradle configuration.

## Validation

- All Android XML files under `app/src/main` were parsed successfully.
- The unsupported attribute is absent from `activity_add_game.xml`.
- A full `gradle assembleDebug` was not run in this workspace because this uploaded source archive does not contain a `gradlew` script and no system `gradle` executable is installed.

Run the existing GitHub Actions build again to confirm the resource-linking step proceeds. This fix addresses the exact AAPT error shown in the supplied log; it does not claim that unrelated later build errors have also been tested.
