# Sources for every version / flag claim (checked 2026-11-27)

## sherpa-onnx
- Tag v2.0.3 = commit 38016c6e0622e90bf417c35e8b47e0eb805af417 (committed 2026-11-22T18:36:20+08:00), `git clone --branch v2.0.3 https://github.com/k2-fsa/sherpa-onnx`.
- ORT version it expects: `cmake/onnxruntime-android-aarch64.cmake` / `-x86_64.cmake` pin
  `https://github.com/csukuangfj/onnxruntime-libs/releases/download/v1.28.2/onnxruntime-android-1.28.2.zip`
  (SHA256 01518867f78241138b6aa25925802e843a4fa9085af8d303d49e35bbb52aff4d); `build-android-arm64-v8a.sh`: `onnxruntime_version=${SHERPA_ONNX_ONNXRUNTIME_VERSION:-1.28.2}`.
- How it picks ORT: `cmake/onnxruntime.cmake` — option `SHERPA_ONNX_USE_PRE_INSTALLED_ONNXRUNTIME_IF_AVAILABLE` (default ON)
  + env `SHERPA_ONNXRUNTIME_INCLUDE_DIR` and `SHERPA_ONNXRUNTIME_LIB_DIR` (looks for `libonnxruntime.so`, then `.a`).
  `build-android-*.sh` honours the same two env vars ("Using externally provided ONNX Runtime") and otherwise
  `wget`s the prebuilt zip (or `SHERPA_ONNX_ONNXRUNTIME_ROOT`). No patch to sherpa's CMake needed.
- Other sherpa deps: source tarballs pinned by SHA256 in `cmake/<dep>.cmake`; each looks first in
  `${CMAKE_SOURCE_DIR}/<name>.tar.gz` (we pre-place verified copies). websocketpp+asio are fetched by the arm64 script
  (websocket defaults ON there; the x86_64 script passes `-DSHERPA_ONNX_ENABLE_WEBSOCKET=OFF`).
- Upstream F-Droid notes: `android/fdroid-reproducible-builds.md` in the tag (JNI ON / C API OFF, pin full NDK revision,
  disable ArtProfile tasks, zipalign `--page-size 16`).
- espeak-ng: removed from sherpa in v2.0.0 (issue #3731, noted in earlier engine comparison); nothing GPL is linked.

## ONNX Runtime
- github.com/microsoft/onnxruntime returns HTTP 404 (curl from the box, 2026-11-27 08:32 EST). Reports: Zeniteq 2026-11-18
  (https://www.zeniteq.com/news/onnx-runtime-github-outage-cause-unconfirmed-wt6h33: 404s from ~23:18 UTC 2026-11-17, cause
  unconfirmed), Publicasta (updated 2026-11-27: "accessible again in later checks" — NOT true from this box today),
  timoncool/speech-studio release "ONNX Runtime mirror" (404 since 2026-11-17/18).
- 1.28.2 source could not be obtained: no Microsoft tag reachable; PyPI has 1.28.0 then 1.29.0 (no 1.28.2); Maven Central
  onnxruntime-android has 1.28.0 / 1.29.0 (no 1.28.2). => we build **v1.28.0** (same ORT_API_VERSION 28 as the headers
  sherpa 2.0.3 targets: `include/onnxruntime/core/session/onnxruntime_c_api.h:43`).
- Source: Alpine distfile https://distfiles.alpinelinux.org/distfiles/edge/onnxruntime-1.28.0.tar.gz — sha512
  31ee13a8…f14c1 equals the pin in Alpine aports commit 5ac1c4ba17ad (`community/onnxruntime: upgrade to 1.28.0`,
  2026-07-26), whose `source=` is the GitHub archive `refs/tags/v1.28.0.tar.gz`. sha256 9616cbdb…2f6b83.
- ORT deps: `cmake/deps.txt` (URL;SHA1). Local mirror via build.py `--cmake_deps_mirror_dir`
  (cmake/CMakeLists.txt:316 `onnxruntime_CMAKE_DEPS_MIRROR_DIR`, external deps rewrite `https://` to the mirror path).
- Cross-compiling downloads a prebuilt protoc unless `ONNX_CUSTOM_PROTOC_EXECUTABLE` is set
  (`cmake/external/onnxruntime_external_deps.cmake` "Download a protoc binary from Internet if needed"); we pass
  `--path_to_protoc_exe` with protoc 21.12 built from the protobuf source zip in deps.txt.
- Build flags (tools/ci_build/build_args.py): `--minimal_build` (RTTI disabled automatically), `--include_ops_by_config`,
  `--enable_reduced_operator_type_support`, `--disable_ml_ops`, `--disable_exceptions` (requires --minimal_build),
  `--use_xnnpack`, `--use_nnapi`, `--android_cpp_shared`, `--skip_submodule_sync`, `--allow_running_as_root`.
  Docs: https://onnxruntime.ai/docs/build/custom.html (basic minimal = ORT-format models only, no runtime optimizations;
  `MinSizeRel` smallest; type reduction needs ORT-format-derived config).
- Model conversion: `python -m onnxruntime.tools.convert_onnx_models_to_ort --optimization_style Fixed
  --enable_type_reduction --target_platform arm` with PyPI onnxruntime==1.28.0 (dev-time tool only).
- Reference sizes (prebuilt, measurement only, not shipped): Maven onnxruntime-android 1.28.0 AAR arm64
  libonnxruntime.so 28,637,280 B, x86_64 34,640,104 B; sherpa-onnx-2.0.3.aar arm64 libonnxruntime.so 22,249,560 B,
  libsherpa-onnx-jni.so 5,386,920 B; x86_64 25,581,120 / 5,913,864 B.

## NDK
- SDK repository https://dl.google.com/android/repository/repository2-3.xml (fetched 2026-11-27): r27d=27.3.13750724,
  r28=28.0.13004108, r28b=28.1.13356709, **r28c=28.2.13676358** (sha1 a7b54a5de87fecd125a17d54f73c446199e72a64, 722,261,334 B),
  r29=29.0.14206865, r30=30.0.16248370.
- https://developer.android.com/ndk/downloads lists r30 (30.0.16248370) as "Latest LTS" and publishes **SHA1 only**
  (r30 linux 5107f898313790e449e87eee2183d9a20602dee9). No sha256 is published there; we computed
  sha256(android-ndk-r28c-linux.zip) = dfb20d396df28ca02a8c708314b814a4d961dc9074f9a161932746f815aa552f after the sha1 matched.
- r28 changelog (https://github.com/android/ndk/wiki/Changelog-r28): "The 16 KiB page size compatibility option that was
  added in r27 is now on by default." r28c: "Updated LLVM to clang-r530567e" (clang 19.0.1 on the box).
- Installed: /workspace/android-sdk/ndk/28.2.13676358 (source.properties Pkg.Revision = 28.2.13676358, r28c).
- Clang 19 prefix maps: longest matching prefix wins regardless of order (tested on the box).

## F-Droid (fdroiddata commit d60543fe858a3344cb52903e26eebba9e6b632fe, 2026-11-27T13:24:09Z)
- srclibs/onnxruntime.yml (Repo github.com/microsoft/onnxruntime.git — now 404), srclibs/sherpa_onnx.yml,
  srclibs/ente-onnxruntime.yml (github.com/ente/onnxruntime-source), srclibs/onnxruntime-latentjam.yml (github.com/Nikita-sud/onnxruntime).
- metadata/io.github.nikitasud.latentjam.kmp.yml 0.9.6: srclib onnxruntime-latentjam@v1.26.0, `ndk: r28c`, prebuild
  `tools/release/build.sh fdroid-prebuild arm64-v8a $$onnxruntime-latentjam$$ $$NDK$$ $$SDK$$`; its
  tools/runtime/ort_source_build.sh: host protoc from protobuf source, build.py `--android --build_shared_lib --enable_lto
  --disable_ml_ops --include_ops_by_config … --skip_tests --skip_submodule_sync --skip_pip_install --cmake_deps_mirror_dir
  … --path_to_protoc_exe …`, `llvm-strip --strip-unneeded`; pins ORT commit 8c546c37… "the commit is what is trusted, not the address".
- metadata/io.ente.photos.fdroid.yml: srclibs ort-packaging + ente-onnxruntime@402979ac…, ORT 1.31.0 built from source
  into an AAR, `ndk;28.0.13004108`, `timeout: 21600`.
- metadata/com.antivocale.app.yml: srclib sherpa_onnx@3dc7c569…, runs `./build-android-arm64-v8a.sh` with
  JNI=ON C_API=OFF, `ndk: r28c`, postbuild reproducible-apk-tools zipalign `--page-size 16`. It does NOT set
  SHERPA_ONNXRUNTIME_LIB_DIR, so per the v2.0.3 script logic the prebuilt csukuangfj ORT zip is wget'd at build time.
- metadata/com.github.xiaoshihou.jiyi.yml: srclib sherpa_onnx@v1.12.28, same script, C API, `ndk: r28c` (same caveat).
- metadata/org.woheller69.ttsengine.yml (SherpaTTS 3.4): app uses JitPack `com.github.k2-fsa:sherpa-onnx:v1.13.0`
  (app/build.gradle.kts at 36de213e); recipe only scanignores app/src/main/assets.
- metadata/app.marmalade.stt.yml: `submodules: true`, `scandelete: third_party/sherpa-onnx`, `ndk: r26d` (how its natives are
  produced not verified).
- Field semantics: https://f-droid.org/docs/Build_Metadata_Reference/ (`ndk:` accepts r-string or full revision;
  `build:` is for actual building; scanignore/scandelete).
