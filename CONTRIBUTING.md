# Contributing

> The GPLv3 section 7 additional permission in `LICENSE` (copied from `ocr/docs/GPL_EXCEPTION.md`) was finalized as is
> by the copyright holder on 2026-11-29, with the risk accepted without counsel review. Attribution review and the
> AI-assisted authorship note remain open. Decision record: 2026-11-27 (America/New_York), engineering decision by Jojo
> (lead dev): **DCO, not a CLA.** This file applies to the whole app repository; the `ocr` submodule has its own,
> equivalent `ocr/CONTRIBUTING.md`.

## Licence of contributions

The project is **GPL-3.0-or-later** with an **additional permission under GPLv3 section 7** that allows linking the Google
ML Kit libraries in the Play build (see `LICENSE`). By contributing you agree that your contribution is licensed under
those same terms. Every source file we own carries an SPDX header:

    // SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception

Build files carry the shorter `// SPDX-License-Identifier: GPL-3.0-or-later`.

## Sign-off (Developer Certificate of Origin 1.1)

Every commit must carry a `Signed-off-by: Your Name <you@example.org>` line (`git commit -s`), using your real name. The
sign-off is your certification of the Developer Certificate of Origin, version 1.1 (https://developercertificate.org/),
reproduced here unchanged:

```
Developer Certificate of Origin
Version 1.1

Copyright (C) 2004, 2006 The Linux Foundation and its contributors.

Everyone is permitted to copy and distribute verbatim copies of this
license document, but changing it is not allowed.


Developer's Certificate of Origin 1.1

By making a contribution to this project, I certify that:

(a) The contribution was created in whole or in part by me and I
    have the right to submit it under the open source license
    indicated in the file; or

(b) The contribution is based upon previous work that, to the best
    of my knowledge, is covered under an appropriate open source
    license and I have the right under that license to submit that
    work with modifications, whether created in whole or in part
    by me, under the same open source license (unless I am
    permitted to submit under a different license), as indicated
    in the file; or

(c) The contribution was provided directly to me by some other
    person who certified (a), (b) or (c) and I have not modified
    it.

(d) I understand and agree that this project and the contribution
    are public and that a record of the contribution (including all
    personal information I submit with it, including my sign-off) is
    maintained indefinitely and may be redistributed consistent with
    this project or the open source license(s) involved.
```

Check a branch before opening a pull request: `scripts/check-dco.sh origin/main..HEAD`.

## Build and checks before a pull request

    git submodule update --init
    ./gradlew assemblePlayDebug assembleFreeDebug testPlayDebugUnitTest testFreeDebugUnitTest checkFreeClasspath
    scripts/check-free-apk.sh && scripts/check-16kb.sh
    scripts/check-dco.sh

On this box, `.gitmodules` still uses `../ocr.git` (correct for GitHub). After cloning, set a
**per-clone** override so `git submodule update --init` can find the local ocr repo:

    git config submodule.ocr.url /workspace/ebook-app/ocr

Do not edit `.gitmodules`. `git submodule sync` resets the override to the unresolved
`../ocr.git` path (`/workspace/ebook-app/ocr.git`); set the override again if you run sync.
Details: `docs/qa/ci-notes.md` §3.

## Rules that protect the licence

1. **No third-party GPL/AGPL/LGPL code in anything the `play` flavor builds.** The ML Kit permission only covers code whose
   copyright we hold; it cannot cover someone else's GPL code (MuPDF, Ghostscript, iText, DjVuLibre, espeak-ng, ...). Such code may be
   proposed for `free` only, behind a flavor source set, with an entry in `ocr/LICENSES.md` section E (or the app ledger once it exists).
   **Recorded exception, data only:** the English pronunciation lexicon *generated* from espeak-ng data
   (`tts/src/main/assets/voice/lexicon/`, treated as GPL-3.0-or-later data) is allowed in both flavors, by the user's decision of
   2026-11-27 (`voice/LICENSE_AUDIT.md` section D; ledger entry in `LICENSES.md`; policy in `scripts/licence-policy.json`). It is
   not covered by the section 7 permission and the user has accepted that risk. The ban stands for the espeak-ng runtime and code
   (`libespeak-ng`, `espeakbridge`, piper-phonemize) and for `espeak-ng-data/` in `play` (and in `free` unless it gets its own
   recorded entry); `scripts/check-voice-licences.py` enforces it on built APKs.
2. Every new dependency needs a `LICENSES.md` row (licence read from the artifact's POM or LICENSE file, checked against what,
   flavor(s)) in the same pull request. Apache-2.0, MIT, BSD, MPL-2.0 are fine; GPL-2.0-only is not (incompatible with Apache-2.0 code we ship).
3. **No Google SDKs in `free`** (no `com.google.mlkit`, `com.google.android.gms`, `com.google.firebase`,
   `com.google.android.play`); `./gradlew checkFreeClasspath`, `scripts/check-free-apk.sh`, ocr's `scripts/check-free-classpath.sh` and the `testFree` suites enforce it.
   **PdfiumAndroid (`io.legere`, PDFium) is `play`-only as well** (decision 2026-11-27); `free` reads PDFs through
   PdfRenderer and falls back to OCR.
4. **No prebuilt binaries in the repository** (F-Droid builds from source): native code comes from a pinned git submodule
   (`third_party/`), libraries from Maven Central / Google Maven.
5. Do not copy code from other projects unless its licence is compatible and recorded; do not paste output of tools whose
   terms forbid it.

## Copyright holders (record, not a guarantee)

As reported by Jojo on 2026-11-27, **the user is currently the sole copyright holder** of the app code, so the section 7
exception is theirs to grant. This was **not independently verified** by the `:ocr` author. The copyright holder finalized
the exception as is and accepted the risk without counsel review on 2026-11-29 (the permission text is in `LICENSE`).
Open points: attribution review, code written with AI assistance (authorship/ownership is unsettled in many jurisdictions),
any code an employer or school might claim, and any third-party files copied into the repository. From the first outside
contribution on, this DCO file governs what contributors agree to.
Changing the exception later (for example to allow another Google SDK) would need the consent of every contributor who
signed off since the first outside contribution.
