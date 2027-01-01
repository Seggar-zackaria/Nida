<p align="center">
  <img src="docs/nida.svg" width="112" height="112" alt="Nida logo, a ribbon shaped like the letter N with sound waves">
</p>

<h1 align="center">Nida · نداء</h1>

<p align="center"><strong>Listen to YouTube hands-free in Arabic or French.</strong></p>

<p align="center">
  <a href="CHANGELOG.md">Changelog</a> ·
  <a href="#try-it">Voice commands</a> ·
  <a href="#tablet-setup">Tablet setup</a> ·
  <a href="#turn-nida-on-or-off">On and off</a> ·
  <a href="#build-and-keys">Build from source</a>
</p>

Nida helps blind and low-vision listeners open YouTube, search for videos, and resume playback by voice on Android 12 and newer. Resume works when a YouTube session or saved position is available.

Nida means “a call”. There is no built-in wake name: you type one during the first start, and can change it at any time. The examples here use “Zaki”.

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

The chime rings as soon as Nida hears the name, and the request can follow at once. After a second of silence Nida asks. A request in the same breath as the name is recorded without any chime. Nida gives one repair prompt for unclear speech and caps each conversation at four requests. Silence ends the turn. Say the name again for a new request.

## Tablet setup

1. Open YouTube once, finish its welcome and permission screens, and pause a known video. Consider turning off YouTube autoplay. Install Arabic and French text-to-speech voices. Nida uses them when its own voice is not available. Nida starts in Arabic, or French on a French device, then follows the request language.
2. Install the matching APK. Use the universal APK if unsure. Existing installs retain private settings when the package and signing certificate match. The package ID remains `app.zaki`. Nida cannot bypass a secure screen lock.
3. When asked, or later under **Keys** in the panel, enter a personal Gemini key from [Google AI Studio](https://aistudio.google.com/apikey). For searches enable [YouTube Data API v3](https://console.cloud.google.com/apis/library/youtube.googleapis.com) and provide its key. Restrict each key to the needed API. Each key unfolds on that page: the field has a paste button, and the steps to get a key are below it. **Check and save** validates the key with Google before keeping it. A key pasted into the wrong field is saved in the right place. Gemini alone can interpret commands and open YouTube. Account limits and free-tier availability depend on Google.
4. The first start shows three short slides, then asks for the wake name, the permissions and the two keys, and skips whatever is already done. The side panel has three lines, **Keys**, **Permissions** and **Privacy**, and each opens a page inside the app. **Add** or **Allow** means still to do, a tick means done. **Microphone** and **On top of apps** (opens YouTube from the background) are required, **Always on** (battery exemption) is recommended. Nida is ready when the dotted sphere moves and the screen says **Say “Zaki”**. Touching the sphere skips the wake detector.
   If you installed the APK from a file, Android 13 and newer may refuse **On top of apps** or **YouTube control** as a restricted setting. Nida then shows a line that opens its app details: touch ⋮, then **Allow restricted settings**.
5. Enable **YouTube control**, which is Android’s notification access. This is a sensitive permission. Nida uses it to access [Android media sessions](https://developer.android.com/reference/android/media/session/MediaSessionManager) and control local YouTube playback. It does not process notification text. Disable it at any time.

Nida cannot read account watch history. It can resume a paused YouTube session even if the video was opened manually. YouTube does not tell other apps the ID of its video, so a bookmark is saved only for a video that Nida opened, which it recognizes by its title. Position depends on session metadata. With only a previously requested link, Nida asks before reopening from the beginning. With no history it asks for a title. Launch acceptance does not guarantee playback. Missing metadata, ads, dialogs and unavailable videos can prevent confirmation. No global media play events are sent.

## Turn Nida on or off

Opening Nida turns it on. It then keeps listening when its screen is closed, and starts again by itself after the device restarts.

To turn it off, pull down the notifications and press the red **Turn off** button on Nida's card. Nida stops the microphone, says goodbye and closes. It stays off, also after a restart, until someone opens it again: the listener cannot turn it back on by voice. The button needs the **Notification** permission.

## Choose a name

Type any name of at least four sounds, in Latin or Arabic letters. Touch **Say “Zaki”** on the main screen to change it later. Nida learns it on the device, without internet and without recording anyone:

1. `Pronunciation.kt` turns the letters into several likely pronunciations.
2. The tablet's installed Arabic and French voices say the name and some ordinary sentences, silently, to the detector.
3. Nida keeps the pronunciations that it recognizes and that stay quiet on the ordinary sentences.

This takes 10 to 30 seconds on a fast device and longer on a slow one. Some names are easier to recognize than others. If Nida cannot recognize a name reliably, it says so and keeps the previous one. Changing the name never switches the AI provider.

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

- A rolling 1.4-second memory buffer helps preserve commands spoken immediately after the name. After activation this overlap may include nearby sounds. Gemini receives the voice clip with interaction storage disabled. Follow-ups and offered titles may also go to Gemini, and so does the text of what Nida says. Search terms go to YouTube. Review [Gemini data terms](https://ai.google.dev/gemini-api/terms) before use.
- Keys stay in app-private preferences with backup excluded. They go to Google in request headers. Trust only known debugging computers. Keep local configuration, signing files, test recordings and old APKs private. Rotate keys if an older keyed APK was shared.
- `assembleRelease` is unsigned unless `NIDA_KEYSTORE` (absolute path), `NIDA_KEY_ALIAS`, `NIDA_STORE_PASSWORD` and `NIDA_KEY_PASSWORD` are set in a private build environment. Protect the signing key. A new release signer cannot update older debug-signed installations in place.
- Leave `UPDATE_REPO` empty for standalone builds. The optional `sendUpdate` task publishes signed ARM APKs by **force replacing** the `updates` branch of the configured GitHub repository. Use only with an explicit distribution decision and a dedicated branch. Installed copies must use the same release certificate. Review installation and background permissions before store distribution.

## Engineering notes

| Module | Responsibility |
|---|---|
| WelcomeActivity | First start: slides, name, permissions, keys |
| MainActivity, VoiceView | Main screen with the sphere, side panel and its pages |
| NameForm, KeyForm, Permissions, StepRows, NidaPreferences | Name, keys and permissions shared by both screens, and stored settings |
| WakeService | Foreground microphone, conversation, audio focus, notification with **Turn off** |
| Sound, Capture | Offline wake detection, overlap and end-of-speech detection |
| Pronunciation, NameTeacher | Likely sounds of a typed name, tested with the device voices |
| SpeechOutput | Stored sentences, Gemini speech and Android text-to-speech |
| Brain | Gemini [structured interactions](https://ai.google.dev/gemini-api/docs/get-started), YouTube search and sanitized HTTP failures |
| Commands | Local transcript checks, turn limits, resume and confirmation decisions |
| YouTube, Following | Private foreground handoff, playback, bookmarks and connectivity alerts |
| Update | Optional idle-time updates |

The screen uses [Material Components for Android 1.14.0](https://github.com/material-components/material-components-android/releases/tag/1.14.0) with the native Views theme `Theme.Material3Expressive.Light.NoActionBar.FocusRings`. Nida is always white, set in Roboto, with the nine blues of `theme.xml` as its only colours besides the logo. It is flat: no shadows, gradients or cards, and no dialogs. `logo.xml` is the coloured logo for white screens, and `nida.xml` is the one-colour version that Android shows on the home screen and in the notification. The notification is a navy card with one `coral` button. It is drawn by `notification.xml`, because Android's own call style always labels its button “Hang up”. The main screen has one line of state and the sphere of `VoiceView.kt`. A `DrawerLayout` panel holds the logo and three lines, whose pages cover it inside the same activity, so going back returns to the panel. Android itself shows the questions and settings for permissions, and the browser opens only to create a key. The sphere is still until the setup is complete, and otherwise moves with the sound the microphone hears. It is one `drawVertices` call per frame, its trigonometry is computed once, and it stops when animations are disabled in Android. Roboto has no Arabic letters, so Android shows Arabic in its own Arabic font. View binding connects the XML layouts to the activities.

The voice path stays separate from the screen lifecycle. Once every setup step is ticked and Nida is on, leaving the setup screen closes it, which frees its memory while the service goes on listening. The microphone service owns recording and audio focus. The Google client returns structured responses, and local Kotlin code checks the transcript, choice and history before any playback. The YouTube module owns the Android handoff and media sessions. This lets the command and recovery tests run without a device, network or API key.

### Hearing the name over a video

The microphone uses `VOICE_COMMUNICATION`, the source meant for calls, because the device then removes its own speaker sound. In a short test on a Pixel 10 Pro it cut a playing video from about 60 dB to between 20 and 36 dB and kept the voice near 60 dB. With an extra `AcousticEchoCanceler` the detector missed the name more often, so Nida does not attach one. `setPrivacySensitive(false)` keeps the microphone available to other apps. How much sound is removed depends on the device, so check it on each new tablet.

### What makes it fast

- The microphone stays open while the chime rings, so nothing has to wait for anything else.
- Nida's usual sentences are stored on the tablet, so they start at once. See the next section.
- The recording goes to Gemini at the first pause of 0.8 seconds. If he goes on speaking, that answer is thrown away.
- Two Gemini models are asked at once and the first good answer wins. Google overloads one of them for seconds at a time. This uses the free allowance of both.
- The wake model is the `chunk-8` variant of the package, which decides in smaller steps than `chunk-16`.

### The voice

Nida speaks with Achird, a man's voice from Gemini. A new sentence takes about three seconds, so the usual ones are kept in app-private storage and then need no internet. Google counts requests, not sentences: on 1 January 2027 a free account got 10 a day with each of the two voice models, shared by every device that uses the key. Nida therefore asks for seven sentences in one recording and cuts it at the long pauses, so all of them take about six requests. A recording that does not split clearly is refused, so that a sentence is never stored under another one's name. Video titles and the battery level are requested when needed. If Google does not answer, for example because the free allowance is used up, the tablet's own text-to-speech says the sentence, always with a man's voice, and Nida waits ten minutes before asking Google again.

When he does not know what to listen to (« ما على باليش واش نسمع », « je ne sais pas »), Nida picks one of the `topics` in `strings.xml` and offers three videos that it has not suggested before.

To change the voice or its mood, edit `VOICE` and `STYLE` in `Brain.kt`. The sentences are in `values/strings.xml` and `values-fr/strings.xml`. Nida replaces the stored ones by itself after any of these changes.

### Regression checks

`testDebugUnitTest` covers the mixed demo, separate commands, misleading model actions, courtesy phrases, choices, missing history, typed names and capture. For a **disposable emulator** with no keys, install `assembleDebug` and `assembleDebugAndroidTest` outputs and run the following. It also checks the three lines of the panel and the **Turn off** button, and opens YouTube if installed without requesting a video.

```sh
adb -e shell am instrument -w -e smoke true app.zaki.test/app.zaki.WakeTest
```

On real hardware, check TalkBack at large text size, the wake name over a playing video, the combined and split demo, a named video, search followed by selection and a paused session. Repeat with session access disabled. Silence, “thank you so much” and “لا تشغل الفيديو” must not start playback. Check offline and locked-screen behavior, and that **Turn off** says goodbye and lasts after a restart.

## Tuning the wake name

`WakeWord.learn` in `Sound.kt` decides which pronunciations are kept and how strict the detector is. `STRICT`, `GUARDED` and `CURIOUS` hold the two numbers of the detector: a higher first number, or a lower second one, wakes more easily and causes more false alarms. `keywords.txt` holds only a placeholder that the speech library requires and that never wakes Nida.

Measured on 1 January 2027 in an emulator with 27 synthetic recordings of each name that were not used for learning, and about 200 seconds of speech: Zaki 25, زاكي 25, Karim 24, Bilal 26, Sofiane 26, Samir 26, Nida 21, Fatima 17. Real voices and rooms differ, so try the name on the tablet.

Test the detector on an emulator or a test tablet:

```
gradlew installDebug installDebugAndroidTest -PincludeLocalVoiceTests
adb shell am instrument -w app.zaki.test/app.zaki.WakeTest
```

The test learns a typed name, then plays it and ordinary sentences in the device's voices, and counts misses and false alarms. For the best result, record the real person: save 16-bit mono WAV files as `zaki_1.wav`, `zaki_2.wav`… (and `other_1.wav`… for normal talk) in `app/src/androidTest/assets/`. The build excludes these recordings unless you pass that flag. Keep the resulting test APK private. Git ignores the folder.

## License

[MIT](LICENSE). Use it, change it, sell it; just keep the copyright notice. Bundled components keep their own licenses: see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
