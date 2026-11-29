# F-Droid recipe sketch (UNTESTED on fdroidserver; for Jojo to adapt)

Assumes this build repo is vendored into the app repo as `third_party/sherpa-android-build/` (scripts + config + patches
only, no binaries), with sherpa-onnx and ORT supplied as srclibs.

srclibs (new files in fdroiddata/srclibs/):
```yaml
# srclibs/sherpa_onnx.yml already exists: Repo https://github.com/k2-fsa/sherpa-onnx
# ORT: github.com/microsoft/onnxruntime is 404 (since 2026-11-17/18). Options, in order of preference:
#  a) srclibs/onnxruntime.yml (existing) once Microsoft's repo is back — pin commit of tag v1.28.0
#  b) a mirror repo pinned by COMMIT (precedent: srclibs/onnxruntime-latentjam.yml -> github.com/Nikita-sud/onnxruntime,
#     "the commit is what is trusted, not the address")
#  c) the Alpine distfile tarball, verified by sha512 in our fetch-sources.sh (F-Droid prefers git srclibs; ask reviewers)
```

Build block (one per ABI, distinct versionCode):
```yaml
  - versionName: 0.x
    versionCode: <base*10+2>          # arm64-v8a; x86_64 = +4
    commit: <app commit>
    subdir: app
    submodules: true
    sudo:
      - apt-get update
      - apt-get install -y g++ make ninja-build python3-flatbuffers
    srclibs:
      - sherpa_onnx@v2.0.3                 # 38016c6e0622e90bf417c35e8b47e0eb805af417
      - onnxruntime@v1.28.0                # see options above
    gradle:
      - fdroid
    prebuild:
      - sdkmanager 'cmake;3.31.6'
      # deps.txt sources (abseil, protobuf, onnx, ...) + sherpa dep tarballs, all hash-checked:
      - SHERPA_SRC=$$sherpa_onnx$$ ORT_SRC=$$onnxruntime$$ ../third_party/sherpa-android-build/scripts/fetch-sources.sh
    build:
      - cd ../third_party/sherpa-android-build && ANDROID_NDK=$$NDK$$ ANDROID_SDK=$$SDK$$ JOBS=2 ./build.sh --abi arm64-v8a
      - cp -r artifacts/minimal/jniLibs ../../tts/sherpa-native/build/sherpa-native/
    scandelete:
      - third_party/sherpa-android-build/mirror      # downloaded source zips (not binaries, but zips trip the scanner)
    ndk: r28c                                        # 28.2.13676358, same as build.sh (pin full revision everywhere)
    timeout: 14400
    postbuild:
      - $$reproducible-apk-tools$$/zipalign.py --page-size 16 --pad-like-apksigner --replace unaligned.apk $$OUT$$
```

Notes
- `build:` (not `prebuild:`) does the native build, per https://f-droid.org/docs/Build_Metadata_Reference/ ("nothing should
  be built during this prebuild phase").
- fetch-sources.sh must be taught to take srclib paths (SHERPA_SRC/ORT_SRC overrides) — TODO.
- Our build runs under `unshare -rn` (no network). On the F-Droid buildserver unprivileged user namespaces may be
  unavailable; then drop the unshare and rely on the mirror (no download happens: verified offline here).
- Precedents (fdroiddata d60543fe): latentjam (reduced ORT from source, r28c), ente photos (ORT 1.31 from source,
  timeout 21600), anti-vocale (sherpa script, but it silently wgets prebuilt ORT — do not copy that part).
