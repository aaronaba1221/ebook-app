# Wiring the from-source libs into the app's :tts module (read-only look at /workspace/ebook-app/app)

App facts (read, not modified): AGP 9.5.3, compileSdk 37 (+minor 2), minSdk 26, targetSdk 36, NDK pinned in
gradle/libs.versions.toml `ndk = "27.3.13750724"` (r27d), `jniLibs.useLegacyPackaging = false` in :app, :tts has no
sherpa dependency yet ("UNVERIFIED packaging route"). Note: the app repo HEAD is af587cb (Gauge's CI merge), on top of 9e7c106.

Recommended: a small library module (template: integration/sherpa-onnx-native/) — not jniLibs inside :tts directly — so
:tts keeps its engine-neutral API and the native/vendored code is isolated with its Apache-2.0 notices.

1. Add module `:tts:sherpa-native` with integration/sherpa-onnx-native/build.gradle.kts + consumer-rules.pro.
2. Vendor `sherpa-onnx/kotlin-api/Tts.kt` from tag v2.0.3 unchanged into `src/main/kotlin/com/k2fsa/sherpa/onnx/`
   (it is self-contained: OfflineTts*, GenerationConfig incl. `phonemeCodepoints` for our own lexicon front-end,
   GeneratedAudio, `System.loadLibrary("sherpa-onnx-jni")`). Only `Tts.kt` is needed for TTS; JNI binds by symbol name,
   so the unused ASR/VAD natives inside libsherpa-onnx-jni.so are harmless.
3. `./build.sh --abi arm64-v8a --abi x86_64` then copy artifacts/minimal/jniLibs -> module build/sherpa-native/jniLibs
   (in F-Droid this happens in `build:`; locally a Gradle Exec task or a script).
4. :tts `dependencies { implementation(project(":tts:sherpa-native")) }`; OwnerVoiceEngine creates
   `OfflineTts(config = OfflineTtsConfig(model = OfflineTtsModelConfig(vits = OfflineTtsVitsModelConfig(model = "<abs path>/model.ort", tokens = ...))))`.
5. **The voice must ship as an ORT-format model (`.ort`)**: the minimal ORT cannot load `.onnx`. Convert with
   scripts/gen-ops-config.sh (same ORT version), which also regenerates config/required_operators_and_types.config —
   rebuild ORT whenever the set of models changes (new op/type => "kernel not found" at load).
6. NDK: the libs are built with r28c (28.2.13676358). The app pins r27d for Tesseract; the two can differ because each
   .so is self-contained (static libc++), but for F-Droid reproducibility pin ONE full revision everywhere
   (sherpa's android/fdroid-reproducible-builds.md §3). Recommend moving the app to 28.2.13676358.
7. Licences to ship in-app: LICENSE.sherpa-onnx (Apache-2.0), LICENSE.onnxruntime (MIT) + ThirdPartyNotices.onnxruntime.txt
   (copied into artifacts/ by build.sh).
