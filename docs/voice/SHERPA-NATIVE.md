# From-source sherpa-onnx + ONNX Runtime (minimal)

The play and free APKs ship `libsherpa-onnx-jni.so` and `libonnxruntime.so` for
`arm64-v8a` and `x86_64`. They are **built from source**, not taken from the
sherpa-onnx Maven/AAR (that AAR's arm64 ORT is ~22 MB and is a prebuilt).

## Why not commit the `.so` files

F-Droid's source scanner rejects prebuilt native libraries in the git tree and
expects those libraries to be produced in the recipe's `build:` phase (see
Echo's `third_party/sherpa-android-build/docs/FDROID_RECIPE.md` and the
latentjam / ente photos precedents). This repo therefore:

- vendors only the reproducible build system under `third_party/sherpa-android-build/`
  (scripts, config, patches, docs — no binaries, no unpacked sources, no distfiles);
- records the expected stripped sha256 of each `.so` in `tts/sherpa-native/expected-shas.txt`;
- has CI and the F-Droid recipe run `build.sh`, verify those shas, and copy the
  libraries into `:tts:sherpa-native` just before packaging.

Locally, after a successful `./build.sh`, `scripts/sync-sherpa-native.sh` (or the
`:tts:sherpa-native:syncSherpaNativeJni` Gradle task) copies and verifies the same
files. The Gradle task also looks at `sherpa.native.artifactsDir`,
`$SHERPA_ANDROID_BUILD/artifacts/minimal`, and (on this box) Echo's already-built
tree under `/workspace/voice-training/echo/sherpa-android-build/artifacts/minimal`.

## Build

NDK r28c (`28.2.13676358`), CMake 3.31.6, API 26, `-j2` on the shared box. No
network during the compile (fetch-sources is the only network step, and is
hash-checked).

```sh
ANDROID_SDK=/workspace/android-sdk JOBS=2 \
  third_party/sherpa-android-build/build.sh --abi arm64-v8a --abi x86_64
# or, from Echo's tree: unshare -rn env ANDROID_SDK=... JOBS=2 ./build.sh --abi arm64-v8a --abi x86_64
```

Inputs (see `docs/SOURCES.md` in the vendored tree): sherpa-onnx v2.0.3
(`38016c6e0622e90bf417c35e8b47e0eb805af417`) and ONNX Runtime 1.28.0 (Alpine
distfile, sha512 pinned). The output must be an **ORT-format** (`.ort`) voice
model; the minimal ORT build cannot load `.onnx`.

## Module

`:tts:sherpa-native` vendors `Tts.kt` from sherpa-onnx v2.0.3 unchanged, in
package `com.k2fsa.sherpa.onnx`, and ships `consumer-rules.pro` with
`-keep class com.k2fsa.sherpa.onnx.** { *; }`. `:tts` depends on it.
Licence texts (`LICENSE.sherpa-onnx`, `LICENSE.onnxruntime`,
`ThirdPartyNotices.onnxruntime.txt`) live in that module's
`src/main/assets/licenses/` and are also packaged/shown by the app notices
screen.

## NDK

The app pin is r28c everywhere (catalog, `ocr.ndk.version` override for Lens's
`:tesseract4android` which still defaults to r27d, CI, F-Droid recipe). One full
revision is required for F-Droid reproducibility.
