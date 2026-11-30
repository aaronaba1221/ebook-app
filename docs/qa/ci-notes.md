# CI notes (Gauge, QA) — branches `qa/ci-baseline` (merged as af587cb), `qa/voice-licence-gate`

**2026-11-30 update:** `aaronaba1221/ebook-app` and `aaronaba1221/ocr` are
public (about 3:33 PM America/New_York). An anonymous recursive clone of
ebook-app succeeds, and the `ocr` submodule (url `../ocr.git`) checks out
publicly; Tesseract4Android is vendored in that tree, not a nested
submodule. The `voice-run-5090` `model.ort` asset also fetches
anonymously and matches the pin in `scripts/voice-model-pin.env`. The
F-Droid recipe therefore uses `VOICE_MODEL=required` (see
[FDROID_RECIPE.md](../FDROID_RECIPE.md)). CI, release and reproducible
workflows still hard-require `secrets.OCR_READ_TOKEN` for
`submodules: true` checkout; that requirement was left in place.

**2026-11-29 update:** GitHub Actions checkouts that use `submodules: true` now take
`token: ${{ secrets.OCR_READ_TOKEN }}` (a read-only fine-grained PAT with Contents: Read on
`aaronaba1221/ebook-app` and `aaronaba1221/ocr`). The default `GITHUB_TOKEN` cannot read the
private sibling `ocr` repo, which is why the first push to `main` failed at checkout. The
Gradle wrapper + DCO job is unchanged and does not fetch submodules. See section 3a.

**2026-11-29 update:** re-verified on main 20e501b (ocr afb2d92); see section 2a. New on `qa/voice-licence-gate`: voice
licence gate steps, blocking lint (+ `scripts/check-lint-results.py`), draft `.github/workflows/release.yml`.

Written 2026-11-27 (US Eastern). Every result below was run on the shared box in a separate worktree
(`/workspace/ebook-app/app-qa`, fresh `git submodule update --init --recursive`), with `--no-daemon`. Logs:
`/workspace/ebook-app/qa-runs/` (outside the repo). Nothing was run on a hosted CI runner yet.

## 1. Files

| File | Purpose |
|---|---|
| `.github/workflows/ci.yml` | PR/push gate: wrapper validation + DCO, unit tests (all modules), release builds (both flavours, R8), F-Droid gates 1–3, 16 KB (LOAD + RELRO), licence report, lint (non-blocking for now), detekt (if configured), APK sizes, artifacts. |
| `.github/workflows/reproducible.yml` | Weekly/manual: builds `freeRelease` twice from two absolute paths without the build cache and compares the unsigned APKs. |
| `scripts/licence-report.py` + `scripts/licence-policy.json` | Stdlib-only licence gate from `:app:dependencies` + POMs in the Gradle cache. Fails on deny-listed, unknown, and review-listed (AGPL/EPL/CC) licences; free also fails on Google SDK / io.legere groups. Proprietary Google SDKs pass only for `play` (GPLv3 §7 permission in LICENSE). |
| `scripts/check-l-g01.py` + `scripts/l-g01-map.json` | L-G01: unsigned release APKs' `assets/LICENSE` and `assets/licenses/*` must be byte-identical to the repository sources, and every `licence-report.py` module must appear on the notices screen (non-Maven components are listed as `non_maven`). Self-test runs first. |
| `scripts/check-16kb-relro.py` | GNU_RELRO end-alignment rule from developer.android.com/guide/practices/page-sizes, which `check-16kb.sh` does not check. 64-bit fails, 32-bit reports. |
| `.github/workflows/release.yml` | **DRAFT.** Tag `v*.*.*` / manual, protected `release` environment: tests, blocking lint, classpath gate, decode upload keystore, signed play AAB + APK (+ optional signed free APK), shred keystore, signature + fingerprint check, voice / F-Droid / 16 KB / signing-block / licence gates, SHA256SUMS, artifacts; Play upload step commented out. Needs Jojo's env-only signingConfig patch (`qa/patches/0001-app-upload-signing-from-env.patch`, outside the repo). |
| `scripts/check-lint-results.py` | Fails on any Error/Fatal in `**/build/reports/lint-results-*.xml`. Belt-and-suspenders now that `:app` also sets `lint { abortOnError = true }`. |
| `scripts/check-voice-licences.py` (Echo/Jojo) | Voice-stack licence gate; CI runs `--self-test`, `--tree .`, `--variant play` and `--variant free` on the release APKs. |
| `scripts/check-signing-blocks.py` | Fails if a signed APK carries signing-block IDs that `fdroidserver/scanner.py` rejects (0x504B4453 dependency metadata, Frosting, Meituan). |

Action pins (resolved with `git ls-remote … refs/tags/<tag>` on 2026-11-27): checkout v7.0.1 `3d3c42e5…`, setup-java
v6.3.0 `d1374f8a…`, setup-android v4.0.4 `be39fa83…`, gradle/actions v6.4.1 `8da46b53…`, upload-artifact v7.0.2
`cf430e03…`. Full SHAs are in the workflow header. Validation: `actionlint 1.7.12` (release tarball, sha256 checked) with
`shellcheck 0.10.0` on PATH: exit 0, no findings.

## 2. Gates and their current state (local run, 2026-11-27)

| Step | Command | Result today |
|---|---|---|
| Wrapper | gradle/actions/wrapper-validation | Not run locally. Wrapper jar sha256 `621008af…cdaf8` = services.gradle.org `gradle-9.9.2-wrapper.jar.sha256`. |
| DCO | `scripts/check-dco.sh` | pass (1 commit on main) |
| Unit tests | `./gradlew test` | pass, 228 tests, 0 failures (21 s, build cache off) |
| Release builds | `assemblePlayRelease assembleFreeRelease` | pass, R8 ran (cold, no build cache: 4 m 23 s) |
| F-Droid gate 1 | `./gradlew checkFreeClasspath` | pass; control sees 17 Google SDK modules in playRelease |
| F-Droid gate 2 | `scripts/check-free-apk.sh` | pass on free; positive control on play APK fails as it should (exit 1) |
| 16 KB LOAD/zip | `scripts/check-16kb.sh` | pass for 64-bit; 32-bit `.so` are 0x1000 (reported) |
| 16 KB RELRO | `scripts/check-16kb-relro.py` | pass on all 4 APKs |
| F-Droid gate 3 | Gradle-signed throwaway free APK + `check-signing-blocks.py` | **FAIL**: block 0x504B4453 (dependency metadata, 5232 bytes). Fix: `android { dependenciesInfo { includeInApk = false } }` in `:app`. CI stays red until fixed. |
| Licence | `scripts/licence-report.py` | pass: free 108 modules all Apache-2.0/MIT; play 149 = 138 permissive + 11 proprietary Google (play-only, §7) |
| Lint | `lintPlayRelease lintFreeRelease lintRelease` | **FAIL in `:ocr`** (20 errors: 11 NewApi on PdfRendererPreV / S-ext 13, 9 WrongConstant in TessNative). `:app` has only warnings and `abortOnError = false`. Non-blocking in CI until fixed/baselined. |
| detekt | — | Not configured in the repo. Proposal in section 5. |
| Reproducible | two paths, compare | **Not reproducible**: dex identical, 16 native `.so` differ only in the 20-byte GNU build-id (path-dependent). |

Why the CI step for tests is `./gradlew test`: README's `testPlayDebugUnitTest testFreeDebugUnitTest` only reaches `:app` and
`:ocr` (207 tests); the unflavoured modules (`:core:*`, `:tts`, `:ui:theme`, `:feature:reader`) add 21 more. AGP 9 runs debug
unit tests only.

## 2a. Re-verification 2026-11-29 (main 20e501b, ocr afb2d92; cold, `--no-daemon --no-build-cache`)

| Step | Result |
|---|---|
| Unit tests | pass, **240** tests, 0 failures (app 12, ocr 207, ui/theme 9, tts 3, feature/reader 3, core/model 3, core/text 3) |
| 4 assembles + checkFreeClasspath + lint (one run) | pass, 7 m 01 s wall |
| Voice gate | self-test 10/10 PASS; `--tree .` ok; play APK 409 files ok; free APK 150 files ok |
| F-Droid gate 2 / 16 KB / RELRO | pass (play control fails gate 2 as it should) |
| F-Droid gate 3 | **pass** (v2 + verity padding only); `fdroid scanner` 2.4.6 on the signed APK: no problems |
| Licence | pass: free 108 ok; play 149 = 138 ok + 11 play-only §7 |
| Lint | **0 errors in all 10 reports** (`:ocr` play: 1 UseKtx warning). CI step now blocking. |
| Reproducible | **byte-identical** across two normal clones at different paths (e37c74c). A git *worktree* checkout differs only in `META-INF/version-control-info.textproto` (AGP cannot read a worktree `.git` file: `NO_VALID_GIT_FOUND`). |
| `fdroid build` (local, fdroidserver 2.4.6, not the buildserver VM) | success at e37c74c; output byte-identical to a plain Gradle build from another clone. Source scan needed `rm:` of 3 leptonica fuzzing zips (historical; see the 2026-11-29 note below). |

**Update 2026-11-29 (Jojo).** ocr `b0ecbed` vendors a pruned Tesseract4Android tree (no nested submodule) and
removes the three Leptonica OSS-Fuzz seed-corpus ZIPs that forced the F-Droid `rm:` / scanignore lines. CI checkouts
now use `submodules: true` (the app's `ocr` submodule only). The F-Droid recipe drops those `rm:` lines.

**Update 2026-11-29 (Jojo), ocr `516c8b18`.** Lens restored the force-tracked libpng files that the
`b0ecbed` vendor drop had omitted (`pnglibconf.h`, four vstudio `.vcxproj` files, and `tests/pngstest`),
added `scripts/check-vendor-tesseract4android.sh`, and dropped the unused
`third_party/Tesseract4Android/gradle/wrapper/gradle-wrapper.jar`. The app build drives
`:tesseract4android` with the repo-root Gradle wrapper, not the vendored one. fdroidserver 2.4.6
auto-removes wrapper jars as INFO, but the jar is no longer in the tree.

**Update 2026-11-29 (Jojo), ocr `b2671a24`.** Lens made Tesseract cancel non-blocking
(`giveBack` of a cancelled worker no longer `awaitTermination` of the FindLines prefix;
late results are discarded), rebuilds `ocr-device-run.json` atomically from the
append-only ndjson after every event, and added `-Pocr.androidTestAbis` so the play
androidTest APK can ship arm64-v8a only.

**Update 2026-11-29 (Jojo), sherpa-onnx from source.** Play and free APKs ship
`libsherpa-onnx-jni.so` and `libonnxruntime.so` for arm64-v8a and x86_64, built
from source by `third_party/sherpa-android-build` (Echo 1d802ad; ORT 1.28.0
minimal, sherpa-onnx v2.0.3). The `.so` files are not committed; CI and the
F-Droid recipe run `build.sh` and check `tts/sherpa-native/expected-shas.txt`.
NDK pin is r28c (`28.2.13676358`) everywhere; `:tesseract4android` is pointed at
the same revision via `ocr.ndk.version` (the ocr repo is not edited). The CI
verify job timeout is 180 minutes to cover the from-source native build.


## 3. Things CI needs that the box hides

- SDK packages: `platforms;android-36`, `android-37.0` (`:ocr` uses the Int API), `android-37.2` (app modules), `build-tools;36.0.0`,
  `ndk;28.2.13676358` (r28c), `cmake;3.31.6`. All present as stable (channel-0) packages in https://dl.google.com/android/repository/repository2-3.xml (read 2026-11-27).
- JDK 21 (Temurin in CI; the box used Debian OpenJDK 21.0.13.1).
- Memory: the box ran these builds with ~1 GB free RAM and needed swap. Hosted runners (16 GB) are fine; keep
  `org.gradle.workers.max=2` only if the box is the CI host.
- The `ocr` submodule URL in `.gitmodules` is relative (`../ocr.git`). Leave that value as-is: on GitHub/Codeberg it
  resolves next to the app repo, so the `ocr` repo must be published at the same host/org, named `ocr`, before CI or
  F-Droid can clone it. On this box `/workspace/ebook-app/ocr.git` does not exist; the working clone is
  `/workspace/ebook-app/ocr`. Every fresh local clone (and every local fdroid `submodules: true` checkout) needs a
  **per-clone** override, not a change to `.gitmodules`:

      git config submodule.ocr.url /workspace/ebook-app/ocr

  `git submodule sync` rewrites that config from `.gitmodules` to the unresolved `../ocr.git` path
  (`/workspace/ebook-app/ocr.git`) and must be followed by setting the override again. For a one-shot command without
  writing the clone's config, use env-only git config (for example `GIT_CONFIG_COUNT=2` with
  `protocol.file.allow=always` and `submodule.ocr.url=/workspace/ebook-app/ocr`).

## 3a. Private `ocr` submodule on GitHub Actions (`OCR_READ_TOKEN`)

The default `GITHUB_TOKEN` for `aaronaba1221/ebook-app` cannot clone the private sibling
`aaronaba1221/ocr` (`../ocr.git` on GitHub). Workflows that check out with `submodules: true`
(`.github/workflows/ci.yml` verify job, `release.yml`, and both trees in `reproducible.yml`)
therefore pass `token: ${{ secrets.OCR_READ_TOKEN }}` to `actions/checkout`. That secret is a
fine-grained PAT with **Contents: Read** on both `ebook-app` and `ocr`.

`persist-credentials` stays **false**. Checkout uses the `token` input for the parent fetch
and for `git submodule update` during the step, then removes the credentials when the step
ends, so later build steps do not find the PAT in `.git/config`.

A job that needs the submodule first runs a "Require OCR_READ_TOKEN" step. If the secret is
missing or empty, that step fails with an explicit error instead of the misleading
`fatal: repository 'https://github.com/aaronaba1221/ocr.git/' not found`.

**Forks.** GitHub does not pass repository secrets to workflows from a fork pull request.
Those runs fail at the require step. That is expected: a fork CI job cannot read the private
`ocr` repo with this secret. Maintainers can run CI on a branch in this repository, or the
contributor can build locally with their own clone of `ocr`.

**F-Droid.** The F-Droid buildserver never sees GitHub Actions secrets. It honours
`submodules: true` in the recipe and clones `../ocr.git` itself. At submission time `ocr`
must be **public** (or otherwise fetchable without a PAT) so the official build can run.
Until then, a local `fdroid-dryrun` continues to use the per-clone `submodule.ocr.url`
override against the local `ocr` checkout.

## 4. Dependency verification

`gradle/verification-metadata.xml` has 507 components, `verify-metadata=true`, signatures off. README says it "doesn't cover
lint/androidTest yet", but on 2026-11-27 `lintPlayRelease lintFreeRelease lintRelease` and `assemblePlayDebugAndroidTest
assembleFreeDebugAndroidTest` all resolved without a verification error (lint artifacts `com.android.tools.lint:*` are listed).
Not yet exercised: `connectedAndroidTest` (orchestrator/test-services on a device), Robolectric's android-all jars (downloaded at
test runtime, outside Gradle verification unless `robolectric.offline` + a Gradle-resolved configuration is used), Roborazzi,
Macrobenchmark/Baseline Profile plugins. Each new tool needs `--write-verification-metadata sha256` re-run with that task included.
Also add `distributionSha256Sum=971fcd7150ca4ba04852c0b2ca0d2d0ab9468e14b03473eab19528809914c76b` to
`gradle-wrapper.properties` (matches services.gradle.org and F-Droid's gradle-transparency-log for gradle-9.9.2-bin.zip).

## 5. Proposed additions (need Jojo's OK; they touch build files)

- detekt: `io.gitlab.arturbosch.detekt` plugin (Apache-2.0) with `config/detekt/detekt.yml` + a baseline; the CI step runs only
  when that file exists. Version: UNVERIFIED, look up the newest release that supports Kotlin 2.4 before pinning.
- ktlint via detekt's formatting rules or the ktlint Gradle plugin (pick one).
- Kover (Apache-2.0, JetBrains) for coverage on JVM + Android unit tests; thresholds in qa/unit-robolectric-strategy.md.
- ~~`lint { abortOnError = true }` in `:app`~~ done (no baseline needed: 0 errors on 2026-11-29). `check-lint-results.py` stays as a belt-and-suspenders gate for every module.
- ~~`dependenciesInfo`~~ done in 3f9869f. ~~Native build-id~~ fixed via ocr bumps (native `.so` identical 2026-11-29). Was:
- Native reproducibility: `-Wl,--build-id=none` (or a content-only build-id) and `-ffile-prefix-map=${rootDir}=.` for the
  `:tesseract4android` CMake build (F-Droid Reproducible Builds page, "NDK build-id" / "embedded build paths").

## 6. Forgejo / Codeberg (provider-neutral notes)

- Forgejo Actions reads `.forgejo/workflows/` and falls back to `.github/workflows/` (one copy is enough).
- Relative `uses: actions/checkout@<sha>` resolves against the instance's `DEFAULT_ACTIONS_URL` (https://data.forgejo.org by default,
  per https://forgejo.org/docs/latest/user/actions/reference/). The SHAs above are GitHub commits; on Forgejo either use fully
  qualified `uses: https://github.com/actions/checkout@<sha>` (recommended by that page) or re-resolve SHAs on data.forgejo.org's mirrors.
- `runs-on: ubuntu-24.04` must match a label your runner offers (Codeberg's hosted runners use their own labels; set per instance).
- `$GITHUB_STEP_SUMMARY`, `actions/upload-artifact` v7 and `gradle/actions` caching: support on Forgejo is UNVERIFIED for these
  exact versions; if artifacts fail, fall back to the Forgejo-documented artifact action version or drop to `actions/cache`.
- Everything else is plain shell (`./gradlew`, `scripts/*`), so a GitLab CI or Woodpecker port is a copy of the `run:` blocks.

## 7. F-Droid recipe sketch (free flavour; not submitted)

Rationale and the comments that `fdroid rewritemeta` would strip live in
[FDROID_RECIPE.md](../FDROID_RECIPE.md). The metadata YAML itself must stay
in canonical form so `fdroid rewritemeta -l` (run by fdroiddata CI) lists
no files.

```yaml
Builds:
  - versionName: 0.1.0
    versionCode: 1
    commit: <tag>
    subdir: app
    submodules: true
    sudo:
      - sdkmanager 'platforms;android-37.0' 'platforms;android-37.2' 'cmake;3.31.6'
    gradle:
      - free
    ndk: 28.2.13676358
    timeout: 14400
```

`gradle: [free]` builds the free flavour only. `ndk: 28.2.13676358` (r28c) is installed by fdroidserver's `auto_install_ndk` through its
`sdkmanager`; platforms 37.x: AGP can also auto-install them (the buildserver grants Gradle write access to `platforms/`). The
recipe (with `rm:`) was built locally with fdroidserver 2.4.6 on 2026-11-29 (not in the buildserver VM; `sudo:` not exercised); run it in the buildserver image before submitting.
`submodules: true` means fdroidserver clones `ocr` via `../ocr.git` itself; it has no access to
`OCR_READ_TOKEN`. `aaronaba1221/ocr` is public as of 2026-11-30, so that
anonymous clone works (see section 3a).
