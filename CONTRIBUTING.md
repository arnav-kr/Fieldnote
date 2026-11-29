# Contributing to Fieldnote

Use JDK 17 and Android SDK 37. The app runs on Android 14 and later.

| Change | Local check |
| --- | --- |
| Android code | `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` |
| Android integration | `./gradlew :app:connectedDebugAndroidTest` on a disposable emulator |
| Gateway | `node --test gateway/server.test.mjs` |
| Interface | Compare the changed screen against [the standards](DESIGN.md) and the matching [prototype](design/onboarding/). Check large text, touch targets, back navigation and empty states. |

Use synthetic observations for fixtures and screenshots. Describe the behavior changed and the checks you ran in the pull request. When changing replay, edit the source files under design/onboarding. Gradle copies the runtime assets into the APK.
