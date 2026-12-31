# Changelog

Notable changes to Nida are recorded here, following [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

## Unreleased

The first Nida prototype helps blind and low-vision listeners use YouTube by voice on Android 12 and newer.

### Added

- **Hands-free commands in Arabic and French.** Say the wake name and request together, or wait for the spoken prompt. Follow-up requests work without repeating the wake name.
- **On-device wake detection.** Choose Zaki, Gemini or GPT, or teach Nida a name by voice. Changing the name leaves the speech provider unchanged.
- **YouTube search and playback.** Ask for a specific video, or hear up to three search results and choose one by number. Opening YouTube alone leaves the choice of video to the listener.
- **Playback controls.** Ask Nida to pause, adjust volume, resume a YouTube session or restart a video. If only a previously requested link is available, Nida asks before reopening it.
- **Accessible setup.** Large controls, TalkBack labels and visible focus rings help with setup. Use **Speak now** to skip the wake name or **Turn off** to stop listening.

### Fixed

- Kept the start of requests spoken immediately after the wake name, including “Hi Zaki، افتح لي يوتوب”.
- Limited unclear-speech retries to one prompt per conversation. Silence ends the turn, and phrases such as “Thank you so much” do not trigger playback.
- Targeted playback commands at YouTube so they cannot start an unrelated media app.

### Known limitations

- Wake detection and name training run locally. After activation, Nida sends a short voice clip to Gemini, which requires internet access and a personal API key. Search also requires a YouTube Data API key.
- Nida cannot read YouTube account history. Resume depends on an available session or a confirmed bookmark. Android notification access is optional and enables session control.
- A secure screen lock, YouTube setup prompts or missing playback information can interrupt a request. Nida tells the listener when it cannot confirm playback.

See [tablet setup](README.md#tablet-setup) and [example commands](README.md#try-it) to try the prototype.
