# F-Droid recipe (adapted for fdroiddata; also applied in the local fdroid-dryrun metadata)

The dry-run copy lives outside this repo (fdroid-dryrun/metadata/app.ebook.reader.fdroid.yml).
Free flavour only. Native sources must be fetched in `prebuild:` so `scan_source` (which
runs after prebuild and before `build:`) actually sees ORT, sherpa-onnx and the dep
archives. `build:` only compiles.

```yaml
  - versionName: 0.1.0
    versionCode: 1
    commit: <app commit>
    subdir: app
    submodules: true
    sudo:
      - apt-get update
      # Host protoc needs g++; ORT build.py needs ninja and the Python flatbuffers
      # module (--include_ops_by_config / parse_config). The trixie buildserver
      # image has none of these by default.
      - apt-get install -y g++ make ninja-build python3-flatbuffers
    gradle:
      - free
    ndk: 28.2.13676358
    timeout: 14400
    prebuild:
      - sdkmanager 'cmake;3.31.6'
      # Download + sha-verify sherpa-onnx, the ORT tarball, and all cmake deps.
      # build.sh --fetch-only already exists and is the only networked step.
      - cd .. && ANDROID_SDK=$$SDK$$ third_party/sherpa-android-build/build.sh --fetch-only
    build:
      # fetch-sources.sh is incremental (hashes already match); then compile both ABIs.
      - cd .. && ANDROID_SDK=$$SDK$$ JOBS=2 scripts/ci-build-sherpa-native.sh
    # Unused prebuilts in the extracted ORT tree. The scanner deletes these when it
    # flags them; they are not inputs to the Android compile. Do not scandelete
    # hash-pinned source archives — that would remove the build inputs.
    scandelete:
      - third_party/sherpa-android-build/src/onnxruntime-1.28.0/cmake/external/git.Win32.2.41.03.patch
      - third_party/sherpa-android-build/src/onnxruntime-1.28.0/csharp/testdata
      - third_party/sherpa-android-build/src/onnxruntime-1.28.0/onnxruntime/test
    # Hash-pinned source archives (ORT tarball, ORT cmake deps, sherpa cmake deps).
    # fdroidserver flags every .zip/.tar.gz as a problem; these are verified sources,
    # not binaries we ship. websocketpp's Mach-O test/http/{a,test,perf}.out live
    # only inside the pinned zip; the official scanner does not unpack it, and we
    # cannot strip them without breaking the sha256 pin.
    scanignore:
      - third_party/sherpa-android-build/distfiles
      - third_party/sherpa-android-build/mirror
      - third_party/sherpa-android-build/src/sherpa-onnx/asio-asio-1-24-0.tar.gz
      - third_party/sherpa-android-build/src/sherpa-onnx/eigen-5.0.1.tar.gz
      - third_party/sherpa-android-build/src/sherpa-onnx/hclust-cpp-2026-02-25.tar.gz
      - third_party/sherpa-android-build/src/sherpa-onnx/json-3.12.0.tar.gz
      - third_party/sherpa-android-build/src/sherpa-onnx/kaldi-decoder-0.4.0.tar.gz
      - third_party/sherpa-android-build/src/sherpa-onnx/kaldi-hmm-gmm-1.2.1.tar.gz
      - third_party/sherpa-android-build/src/sherpa-onnx/kaldi-native-fbank-1.23.1.tar.gz
      - third_party/sherpa-android-build/src/sherpa-onnx/kaldi_native_io-1.23.2.tar.gz
      - third_party/sherpa-android-build/src/sherpa-onnx/kaldifst-1.9.0.tar.gz
      - third_party/sherpa-android-build/src/sherpa-onnx/kissfft-febd4caeed32e33ad8b2e0bb5ea77542c40f18ec.zip
      - third_party/sherpa-android-build/src/sherpa-onnx/openfst-1.8.5-2026-07-09.tar.gz
      - third_party/sherpa-android-build/src/sherpa-onnx/simple-sentencepiece-0.7.tar.gz
      - third_party/sherpa-android-build/src/sherpa-onnx/utf8proc-2.12.0.tar.gz
      - third_party/sherpa-android-build/src/sherpa-onnx/websocketpp-b9aeec6eaf3d5610503439b4fae3581d9aff08e8.zip
```

Notes
- `build:` (not `prebuild:`) does the native compile, per
  https://f-droid.org/docs/Build_Metadata_Reference/ ("nothing should be built during
  this prebuild phase"). `build.sh --fetch-only` only downloads and verifies.
- `SHERPA_SRC` / `ORT_SRC` overrides in fetch-sources.sh and common.sh are in place
  if a later recipe wants git srclibs instead of the tarball + clone.
- The compile prefers `unshare -rn` (no network). Hosted GitHub runners and some
  F-Droid builders reject unprivileged user namespaces (`write failed
  /proc/self/uid_map`); `run_without_network` in scripts/common.sh falls back to a
  plain compile. Inputs were already sha-verified.
- ONNX Runtime tarball: github.com/microsoft/onnxruntime is still 404 (re-checked
  2026-11-29). We currently fetch the sha512-pinned Alpine distfile first
  (https://distfiles.alpinelinux.org/distfiles/edge/onnxruntime-1.28.0.tar.gz,
  sha512 31ee13a8…f14c1, matches Alpine aports 5ac1c4ba17ad). Proposed self-hosted
  mirror, not created yet: a GitHub Release on aaronaba1221/ebook-app (preferred over
  aaronaba1221/ocr so the corresponding source sits next to the app that needs it),
  tag e.g. `third-party/onnxruntime-1.28.0`, asset `onnxruntime-1.28.0.tar.gz` with
  that same sha512. Prepend that URL to `ORT_URLS` once the release is approved and
  published. Do not create the release until then.
- Precedents (fdroiddata d60543fe): latentjam (reduced ORT from source, r28c), ente
  photos (ORT 1.31 from source, timeout 21600), anti-vocale (sherpa script, but it
  silently wgets prebuilt ORT — do not copy that part).
