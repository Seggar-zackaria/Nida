# Third-party components

Nida's own code is under the [MIT License](LICENSE). The project uses these third-party components.

| Component | Where | License |
|---|---|---|
| [Gradle Wrapper](https://docs.gradle.org/8.14.3/userguide/gradle_wrapper.html) 8.14.3 | `gradlew`, `gradlew.bat`, `gradle/wrapper/` | [Apache-2.0](licenses/Apache-2.0.txt) |
| [Material Components for Android](https://github.com/material-components/material-components-android/releases/tag/1.14.0) 1.14.0 and [AndroidX](https://developer.android.com/jetpack/androidx) | Gradle dependencies for the native UI | [Apache-2.0](licenses/Apache-2.0.txt) |
| [Material Design Icons](https://pictogrammers.com/library/mdi/) 7.4.47 by Pictogrammers, as Android vectors | `app/src/main/res/drawable/ic_*.xml` | [Apache-2.0](licenses/Apache-2.0.txt) |
| [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) 2.0.4 (wake-name engine) | `app/libs/*.aar` | [Apache-2.0](licenses/Apache-2.0.txt) |
| [ONNX Runtime](https://github.com/microsoft/onnxruntime), linked inside sherpa-onnx | `app/libs/*.aar` | [MIT](licenses/ONNXRuntime-MIT.txt) |
| [icefall-kws-zipformer-zh-en-3M-2025-12-20](https://www.modelscope.cn/models/pkufool/icefall-kws-zipformer-zh-en-3M-2025-12-20) (wake-name model, files renamed) | `app/src/main/assets/{encoder,decoder,joiner}.onnx`, `tokens.txt` | [Apache-2.0](licenses/Apache-2.0.txt), as declared by its authors |

Downloaded from the sherpa-onnx GitHub releases. SHA-256 of the originals:

```
0a8a733aeec4da28f0a22375606ee1c7d8b9c7125babd707a9a0d4e3a3975087  sherpa-onnx-static-link-onnxruntime-2.0.4.aar
68447f4fbc67e70eee3a93961f36e81e98f47aef73ce7e7ca00885c6cd3616a6  sherpa-onnx-kws-zipformer-zh-en-3M-2025-12-20.tar.bz2
```

Nida talks to the Gemini API and the YouTube Data API, and opens the YouTube app. Whoever builds it uses their own keys, under Google's terms. This project is not affiliated with Google or YouTube.
