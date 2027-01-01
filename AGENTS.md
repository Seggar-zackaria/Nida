# Repository Guidelines

## Why Nida exists

Nida (نداء) helps blind and low-vision listeners use YouTube without looking at or touching an Android 12+ tablet. A helper may configure the device, but everyday listening must work by voice. Listeners can open YouTube, search, choose a result by number, request playback, pause, resume, restart and adjust volume.

Support Arabic, Algerian Darija and French, including mixed speech. Keep both a continuous request such as “Hi Zaki، افتح لي يوتوب، العب فيديو الأخير الذي قمت بتشغيله” and the equivalent sequence of short requests working. A greeting in English does not determine the response language. No wake name is built in. The listener’s helper types one, and it changes only the local detector.

## Architecture and request path

The single `:app` module keeps Kotlin in `app/src/main/java/app/zaki/`. Preserve the `app.zaki` application ID, preference names and existing installations.

1. `WelcomeActivity.kt` leads through the first start: slides, name, permissions, keys. `NameForm.kt`, `KeyForm.kt`, `Permissions.kt` and `StepRows.kt` are shared with the pages of the side panel. `MainActivity.kt` handles setup and permissions: a side panel with three lines, each opening a page in the same activity. `VoiceView.kt` draws the state as a moving sphere. `NidaPreferences.kt` centralizes access to settings and wake names. Keep microphone ownership in the foreground `WakeService.kt` across activity transitions. Its notification, `notification.xml`, turns Nida off with one red button, the only use of `coral`. Nida then stays off, also after a restart, and opening the app turns it on again. There is no other switch.
2. `Sound.kt` detects the wake name locally. `Pronunciation.kt` turns a typed name into sounds, and `NameTeacher.kt` tests them with the device voices. `Capture.kt` keeps a short audio overlap, ignores chime echo and detects pauses. Preserve the start of continuous speech. Discard an early interpretation when the listener continues speaking.
3. `Brain.kt` builds structured Gemini requests, parses replies and searches YouTube. The service races interpretation requests across models. Only the final utterance may cause an action.
4. `Commands.kt` checks the transcript, choices, turn limits and fallback plans. Keep this logic independent of Android so JVM tests can cover it. The service coordinates audio focus, follow-ups and cancellation.
5. `YouTube.kt` handles the private launch activity, local media sessions and bookmarks. `Following.kt` tracks connectivity during playback. `SpeechOutput.kt` caches common prompts, requests Gemini speech and falls back to Android text-to-speech. See the [speech generation reference](https://ai.google.dev/gemini-api/docs/speech-generation) for voice settings.
6. `Update.kt` handles optional updates independently of voice requests.

## Playback and accessibility

- Open YouTube without playing anything for an open-only command. Offer search results for explicit selection. Only accept a choice from the most recent list. Silence, thanks, questions, negation and background audio must never initiate playback.
- Target the local YouTube app. Never dispatch a global Play event or treat a launch as proof of playback. Use session evidence when available. Nida cannot read account watch history. Confirm an unverified link before reopening it, or ask for a title when no usable history exists.
- Keep conversations bounded to four turns and one repair prompt. Give brief spoken recovery for missing permissions, network failures or unavailable playback. Avoid feeding TalkBack, chimes or synthesized prompts back into recognition.
- Use native Material 3 Expressive Views and view binding. Keep the screen white only and flat, in Roboto and the blues of `theme.xml`, without shadows, gradients, cards or dialogs. Keep the side panel to three lines (keys, permissions, privacy) and put details on their pages inside the app. `logo.xml` is the coloured logo for white screens, and `nida.xml` is its one-colour version for the launcher and notification. Keep large touch targets, meaningful labels and visible focus. Check TalkBack order, large text, Arabic right-to-left layout and the tablet width variants. Keep user-facing strings in `app/src/main/res/values/` (Arabic), `values-en/` and `values-fr/`.

## Code standards

- Write self-explanatory code. Do not add comments, KDoc, commented-out code or commented sections to first-party source, tests, XML, scripts or configuration. Put rationale in documentation. Preserve license notices, functional directives and generated or third-party files.
- Apply Robert C. Martin’s Clean Code principles and DRY. Name code after its purpose, keep functions small and cohesive, prefer guard clauses and give each rule one owner. Extract shared behavior when it represents the same decision. Avoid speculative abstractions. Remove dead code after checking callers and tests.
- Follow four-space indentation, PascalCase types, camelCase functions and properties, uppercase constants and snake_case resource names. Prefer immutable Kotlin values, null-safe operations and exhaustive `when` expressions for closed sets of states.
- Keep network, inference and blocking audio work off the main thread. Update views on the main thread. Respect Android lifecycles and release microphone, audio focus, native streams, files and speech engines on failure and shutdown.
- Before deleting resources, check manifest and launcher references, layouts, view binding, locale and screen-size variants, runtime lookups, tests, build scripts and documentation. Keep the ONNX models, tokens and keywords in `app/src/main/assets/` together with the compatible native library in `app/libs/`. Review `THIRD_PARTY_NOTICES.md` before replacing assets.

## Build and run

Use Android SDK platform 36 and the Gradle wrapper. The daemon targets Adoptium JDK 21. Run the following PowerShell command from the repository root to run unit tests, check Android Lint and build debug APKs.

```powershell
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug
```

Debug APKs appear in `app/build/outputs/apk/debug/`. Connect only a disposable Android 12+ emulator. These commands install the app and test APK, launch Nida and run the smoke checks.

```powershell
.\gradlew.bat installDebug installDebugAndroidTest
adb -e shell am start -n app.zaki/.MainActivity
adb -e shell am instrument -w -e smoke true app.zaki.test/app.zaki.WakeTest
```

## Testing

JUnit 4 tests live in `app/src/test/java/app/zaki/`. Follow `CommandsTest.kt` with descriptive methods such as `noAutomaticPlayback()`. There is no configured coverage threshold. Add regression cases for changes in behavior, especially mixed-language requests, silence, interruption, ambiguous choices and missing history.

`app/src/androidTest/java/app/zaki/WakeTest.kt` is a custom Android instrumentation runner. Smoke mode can open YouTube. See `README.md` for full wake detection tests. Report which checks ran and distinguish emulator results from real speech and playback tests.

## Privacy and distribution

- Keep API keys in the app or ignored `local.properties`. Keep keys, signing material, personal recordings and generated APKs out of Git. Never log credentials, raw responses, transcripts or voice data.
- Wake detection runs on the device. Activated audio, including the overlap, can go to multiple Gemini models. Gemini speech synthesis receives prompt text and titles. YouTube receives search terms. Keep the privacy guidance accurate when changing these flows.
- Use `seedDebugKeys` only on an explicitly selected trusted debug device. The optional `-PincludeLocalVoiceTests` flag packages recordings from `app/src/androidTest/assets/` into the test APK. Keep that APK private.
- Never run `sendUpdate` as a build check. It publishes signed APKs and replaces the remote updates branch.

## Commits and pull requests

The first two commits use imperative subjects beginning with “Build” and “Document”. Follow that pattern, for example `Fix Arabic resume commands`. For pull requests, summarize listener impact, link relevant issues, list checks run and include screenshots for visual changes.
