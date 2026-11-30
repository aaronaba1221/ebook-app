# g2p_en OOV weights

`checkpoint20.npz` (3,342,298 bytes, sha256
`b8af35e4596d8dd5836dfd3fe9b2ba4f97b9c311efe8879544cbcfcbd566d8c6`)
is the official GRU checkpoint from [Kyubyong/g2p](https://github.com/Kyubyong/g2p)
(PyPI `g2p-en` 2.1.0), Apache-2.0.

Only these weights are shipped. NLTK, its CMUdict / POS tagger downloads, and
the Python runtime are not in the APK. The Kotlin port in `:tts` runs the GRU
and maps ARPAbet to this voice's espeak-style IPA (`ArpabetToIpa`).

See `LICENSE` in this directory and the app `NOTICE`.
