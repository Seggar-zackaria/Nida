<p align="center">
  <img src="docs/nida.svg" width="112" height="112" alt="Nida logo, a voice waveform forming a play symbol">
</p>

<h1 align="center">Nida · نداء</h1>

<p align="center"><strong>Listen to YouTube hands-free in Arabic or French.</strong></p>

<p align="center">
  <a href="CHANGELOG.md">Changelog</a> ·
  <a href="#try-it">Voice commands</a> ·
  <a href="#tablet-setup">Tablet setup</a> ·
  <a href="#build-and-keys">Build from source</a>
</p>

Nida helps blind and low-vision listeners open YouTube, search for videos, and resume playback by voice on Android 12 and newer. Resume works when a YouTube session or saved position is available.

Nida means “a call”. The default wake name is **Zaki**. You can change it without changing the speech provider.

## Try it

Say **“Hi, Zaki. افتح لي يوتوب. العب فيديو الأخير الذي قمت بتشغيله.”** in one breath. Or say “Zaki”, wait for the question, say “افتح لي يوتيوب”, then ask for the last video after the next question. Skip the name during follow-ups.

| Request | Expected behavior |
|---|---|
| افتح لي يوتوب | Open YouTube and ask what to hear. No search or Play command. |
| شغّل لي سورة الكهف بصوت الحصري | Search, read the first title and request that video. |
| ابحث عن دروس اللغة العربية | Offer up to three titles. Say “الثاني” to select the second. |
| كمّل آخر فيديو شاهدته | Try the current YouTube session, then a confirmed bookmark. |
| Remets la dernière vidéo depuis le début | Request a restart when supported. |
| زيد في الصوت / baisse le son | Adjust media volume. |
| توقف | Request pause. Without session access Nida can only interrupt audio focus. |

A wake-only utterance gets a chime and a question. A continuous request is recorded before any chime. Nida gives one repair prompt for unclear speech and caps each conversation at four requests. Silence ends the turn. Say the name again for a new request.

## Tablet setup

1. Open YouTube once, finish its welcome and permission screens, and pause a known video. Consider turning off YouTube autoplay. Install Arabic and French text-to-speech voices. Nida starts in Arabic, or French on a French device, then follows the request language.
2. Install the matching APK. Use the universal APK if unsure. Existing installs retain private settings when the package and signing certificate match. The package ID remains `app.zaki`. Nida cannot bypass a secure screen lock.
3. Touch **Gemini key** or **YouTube key** and enter a personal Gemini key from [Google AI Studio](https://aistudio.google.com/apikey). For searches enable [YouTube Data API v3](https://console.cloud.google.com/apis/library/youtube.googleapis.com) and provide its key. Restrict each key to the needed API. The ⓘ button shows the steps. **Check and save** validates each key with Google and keeps every good one. Blank fields keep saved values, and two swapped keys are put right. Gemini alone can interpret commands and open YouTube. Account limits and free-tier availability depend on Google.
4. Follow the big button until every tile under **Setup** has a check. An outlined tile is still to do. **Microphone** and **On top of apps** (opens YouTube from the background) are required, **Always on** (battery exemption) is recommended. Nida is ready when it shows an ear and **Say “Zaki”**. **Speak now** skips the wake detector. **Turn off** persists until re-enabled.
5. Optionally enable **YouTube control**, which is Android’s notification access. This is a sensitive permission. Nida uses it to access [Android media sessions](https://developer.android.com/reference/android/media/session/MediaSessionManager) and control local YouTube playback. It does not process notification text. Disable it at any time.

Nida cannot read account watch history. It can resume a paused YouTube session even if the video was opened manually. Saving a bookmark requires YouTube to expose a valid video ID while playing. Position depends on session metadata. With only a previously requested link, Nida asks before reopening from the beginning. With no history it asks for a title. Launch acceptance does not guarantee playback. Missing metadata, ads, dialogs and unavailable videos can prevent confirmation. No global media play events are sent.

## Choose another name

The button with the pencil changes the offline detector on the next listening cycle. Choose **Zaki**, **Gemini**, **GPT**, or **Teach a name by voice**. Pronunciation and noise affect accuracy. Speak a custom name three times in a quiet room and repeat when prompted. Local speech synthesis supplies comparison samples. If validation fails the previous name remains. Changing the name never switches the AI provider.

## Build and keys

Use Android SDK platform 36 and the supplied Gradle wrapper. The Gradle daemon is configured for Adoptium JDK 21. On Windows substitute `.\gradlew.bat` for `./gradlew`.

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug
```

Find `app-universal-debug.apk` and smaller ABI-specific APKs under `app/build/outputs/apk/debug/`. Debug builds are for testing. Use a signed release for public distribution.

`local.properties` stays outside version control. No build variant embeds API keys. To provision a personal test tablet, keep the following settings locally, install this trusted debug build on exactly one USB device, run `./gradlew seedDebugKeys`, then close and reopen Nida. This explicit task uses ADB standard input and private `run-as` storage. Only missing keys are imported on fresh activity creation. Use the in-app form for replacements or release installs.

```properties
sdk.dir=C\:/Users/you/AppData/Local/Android/Sdk
GEMINI_API_KEY=
YOUTUBE_API_KEY=
UPDATE_REPO=
```

## Privacy and distribution

- A rolling 1.4-second memory buffer helps preserve commands spoken immediately after the name. After activation this overlap may include nearby sounds. Gemini receives the voice clip with interaction storage disabled. Follow-ups and offered titles may also go to Gemini. Search terms go to YouTube. Review [Gemini data terms](https://ai.google.dev/gemini-api/terms) before use.
- Keys stay in app-private preferences with backup excluded. They go to Google in request headers. Trust only known debugging computers. Keep local configuration, signing files, test recordings and old APKs private. Rotate keys if an older keyed APK was shared.
- `assembleRelease` is unsigned unless `NIDA_KEYSTORE` (absolute path), `NIDA_KEY_ALIAS`, `NIDA_STORE_PASSWORD` and `NIDA_KEY_PASSWORD` are set in a private build environment. Protect the signing key. A new release signer cannot update older debug-signed installations in place.
- Leave `UPDATE_REPO` empty for standalone builds. The optional `sendUpdate` task publishes signed ARM APKs by **force replacing** the `updates` branch of the configured GitHub repository. Use only with an explicit distribution decision and a dedicated branch. Installed copies must use the same release certificate. Review installation and background permissions before store distribution.

## Engineering notes

| Module | Responsibility |
|---|---|
| MainActivity, KeysActivity | Accessible setup, validation and preferences |
| WakeService | Foreground microphone, conversation, speech feedback, audio focus |
| Sound, Capture, WakeNames | Offline wake detection, presets, overlap and end-of-speech detection |
| Brain | Gemini [structured interactions](https://ai.google.dev/gemini-api/docs/get-started), YouTube search and sanitized HTTP failures |
| Commands | Local transcript checks, turn limits, resume and confirmation decisions |
| YouTube, Following | Private foreground handoff, playback, bookmarks and connectivity alerts |
| Update | Optional idle-time updates |

Both screens use [Material Components for Android 1.14.0](https://github.com/material-components/material-components-android/releases/tag/1.14.0) with the native Views theme `Theme.Material3Expressive.Light.NoActionBar.FocusRings`. The layouts use Expressive filled, tonal and icon buttons, Material typography, an asymmetric status card whose picture follows the state, checkable setup tiles and outlined password inputs. `values/layout.xml` and its `w600dp` and `w840dp` variants hold the phone, tablet and landscape arrangements. Material dialogs inherit the same theme. View binding connects the XML layouts to the activities.

The voice path stays separate from the screen lifecycle. The microphone service owns recording and audio focus. The Google client returns structured responses, and local Kotlin code checks the transcript, choice and history before any playback. The YouTube module owns the Android handoff and media sessions. This lets the command and recovery tests run without a device, network or API key.

### Regression checks

`testDebugUnitTest` covers the mixed demo, separate commands, misleading model actions, courtesy phrases, choices, missing history, presets and capture. For a **disposable emulator** with no keys, install `assembleDebug` and `assembleDebugAndroidTest` outputs and run the following. It opens YouTube if installed without requesting a video.

```sh
adb -e shell am instrument -w -e smoke true app.zaki.test/app.zaki.WakeTest
```

On real hardware, check TalkBack at large text size, the wake name over a playing video, the combined and split demo, a named video, search followed by selection and a paused session. Repeat with session access disabled. Silence, “thank you so much” and “لا تشغل الفيديو” must not start playback. Check offline and locked-screen behavior.

## Tuning the wake name

If it misses him or wakes up by itself, edit [`keywords.txt`](app/src/main/assets/keywords.txt). Each line is one pronunciation, in the sounds listed in `tokens.txt`:

```
Z EH1 K IY0 :1.5 #0.15 @zaki
```

Lower the number after `#` to make it wake more easily, raise it to make it stricter. This file is only for "Zaki"; for another name, [teach it](#choose-another-name). Avoid `Z AH0 K IY1`: it sounds like "ce qui" and wakes up all the time in French.

Then test it on a connected tablet or emulator:

```
gradlew installDebug installDebugAndroidTest -PincludeLocalVoiceTests
adb shell am instrument -w app.zaki.test/app.zaki.WakeTest
```

The test makes the device's Arabic and French voices say "Zaki" and ordinary sentences, and counts misses and false alarms. For the best result, record the real person: save 16-bit mono WAV files as `zaki_1.wav`, `zaki_2.wav`… (and `other_1.wav`… for normal talk) in `app/src/androidTest/assets/`. The build excludes these recordings unless you pass that flag. Keep the resulting test APK private. Git ignores the folder.

## License

[MIT](LICENSE). Use it, change it, sell it; just keep the copyright notice. Bundled components keep their own licenses: see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
