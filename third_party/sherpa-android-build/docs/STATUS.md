# Status (America/New_York times)

| when | milestone |
|---|---|
| 08:34 | Sources fetched + verified offline-ready (scripts/fetch-sources.sh). ORT 1.28.0 tarball sha512 = Alpine aports 5ac1c4ba17ad pin. |
| 08:37 | Ops config generated from 3 models (config/required_operators_and_types.config). |
| 08:39 | Host protoc 21.12 from source: 97 s (-j2). |
| 08:58 | ORT 1.28.0 arm64-v8a minimal build OK offline (unshare -rn): 1032 s wall (-j2, box load 10-14). libonnxruntime.so 3.80 MB unstripped. |
| 09:00 | sherpa arm64 first attempt FAILED offline: needs websocketpp+asio sources (upstream script leaves websocket ON). Fixed in fetch-sources.sh. |
| 09:05-10:39 | Box tool outage (shell could not spawn); no builds ran. |
| 10:40 | Queue restarted (scripts/queue.sh, resumable): sherpa arm64 -> x86_64 ORT+sherpa -> repro check arm64. |
| Nov 27 11:06 | x86_64 ORT (727 s) + sherpa (275 s) built and collected. |
| Nov 27 15:13 | repro-arm64 FAILED: libonnxruntime.so differed (139,401 bytes); libsherpa-onnx-jni.so identical. |
| Nov 29 15:49 | Diagnosed + fixed (below). Rebuild queue scripts/queue2.sh started (sequential, -j2). |
| Nov 29 16:30 | **repro-arm64 OK** after the fix: two clean builds in work/ and work-b/ are byte-identical. |
| Nov 29 17:00 | **repro-x86_64 OK** (A/B byte-identical). |
| Nov 29 17:17 | Host minimal ORT built (972 s) for the RTF comparison. |

## Reproducibility failure: cause and fix
- Section compare (llvm-objcopy --dump-section + sha1): .dynsym/.dynstr/.data.rel.ro/.eh_frame identical; .text/.rodata differ.
  `strings` diff: one line only —
  A: `ORT Build Info: git-branch=HEAD, git-commit-id=, ...`   B: `ORT Build Info: git-branch=master, git-commit-id=e414199, ...`
  (.text differs only because the longer .rodata string shifts addresses.)
- Cause: ORT cmake/CMakeLists.txt:1432-1442 runs `find_package(Git)` + `git log -1` / `git rev-parse --abbrev-ref HEAD`
  in the source dir. Our ORT source is a tarball without .git, so git walked up to THIS repo and embedded its HEAD,
  which changed between build A (before the first commit) and build B. Same leak would hit F-Droid (app checkout).
- Fix: scripts/build-ort.sh passes `CMAKE_DISABLE_FIND_PACKAGE_Git=TRUE` (string becomes `ORT Build Info: build type=Release`)
  and always starts from a clean build dir. Not a flag/prefix-map problem: prefix maps were already effective.

## Results (NDK r28c 28.2.13676358, clang 19.0.1, API 26, ORT 1.28.0 minimal+reduced ops, sherpa-onnx v2.0.3)
| ABI | file | bytes (stripped) | sha256 | LOAD align |
|---|---|---|---|---|
| arm64-v8a | libonnxruntime.so | 3,802,264 | a96c50ab8196b9de8d61a4dbaabc3094be3edce19ed5068b0948bf5a91d8e972 | 0x4000 |
| arm64-v8a | libsherpa-onnx-jni.so | 5,381,968 | 153b2962419fc912197dbd645705486922350ee6e682465bec991099693a6697 | 0x4000 |
| x86_64 | libonnxruntime.so | 3,758,344 | 173aa5e4bcd9e41b6aa122755982309956aa4a190626878bac1e2fb05c59ee1d | 0x4000 |
| x86_64 | libsherpa-onnx-jni.so | 5,860,936 | 9a112dab3544fb9c2cc83d7b893b8379d777713d6ec64961a320da4560851ed2 | 0x4000 |
All four: no .symtab, no .debug_*, no GNU build-id note. Versus prebuilt sherpa-onnx-2.0.3.aar arm64 ORT 22,249,560 B (-83%).

Build wall times (-j2, shared box): ORT arm64 895 s (A) / 848 s (B); sherpa arm64 356 s / 282 s; ORT x86_64 619 s (A) / 701 s (B); sherpa x86_64 227 s / 282 s;
host protoc 97 s. (The failed Nov 27 B run took 13,712 s at -j1 under heavy box load.)

## Host RTF: minimal ORT vs full ORT (bench-host/ortbench, piper hifi_tts_92 medium fp32, 32 held-out sentences x2, ~530 s audio)
Full = Microsoft's prebuilt 1.28.0 linux-x64 lib from Maven Central (measurement only). Minimal = our build, same source/config as Android.
| threads | full + .onnx | full + .ort | minimal + .ort | load ms (full .onnx / min .ort) |
|---|---|---|---|---|
| 1 | 0.0619 | 0.0628 | 0.0892 (+44%) | 614 / 428 |
| 2 | 0.0366 | 0.0369 | 0.0481 (+31%) | 554 / 422 |
Size: host minimal 4.38 MB stripped vs 24.3 MB full. Minimal refuses .onnx ("ONNX format model is not supported in this build").
The .ort conversion itself costs nothing (full+.ort ~= full+.onnx), so the slowdown is in our build, cause NOT yet known
(candidates: different compiler/flags than Microsoft's build; reduced-type kernels). Still far under RTF 1; must be measured on the S22.

## Verdict
Reproducible for both ABIs after the git build-info fix; all shipped .so 16 KB aligned, stripped, no build-id.
