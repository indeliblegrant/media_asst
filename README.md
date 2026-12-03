# Pulpit Scripture

Offline voice-to-scripture for preaching and study. Kotlin + Jetpack Compose, Whisper speech (base.en) via sherpa-onnx,
bundled KJV. No INTERNET permission: nothing is ever downloaded after install.

## Offline files

    app/libs/sherpa-onnx-2.0.3.aar                      <- speech library (the workflow downloads it)
    app/src/main/assets/
    ├── kjv.db                                          <- KJV Bible (SQLite + FTS4), included
    └── whisper-base.en/                                <- Whisper model, 3 files (the workflow downloads them)
        ├── base.en-encoder.int8.onnx
        ├── base.en-decoder.int8.onnx
        └── base.en-tokens.txt

To add them by hand: download
https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-whisper-base.en.tar.bz2,
extract it and copy those 3 files into `assets/whisper-base.en/`; download
https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.3/sherpa-onnx-2.0.3.aar into `app/libs/`.
`python3 tools/build_kjv_db.py` regenerates kjv.db.

## Build the APK in the cloud (no Android Studio)

Push this folder to GitHub, run **Build Pulpit Scripture APK** in the Actions tab, download `PulpitScripture-apk`,
install `app-debug.apk`. Uninstall any older version first (each cloud build is signed with a new test key).

## How listening works

Tap Listen, speak, pause. It records at 16 kHz, boosts the volume automatically, stops after about 1.6 seconds of quiet
(or when you tap), then Whisper turns the clip into text and the app shows the matching scripture references.
The level bar shows whether the phone hears you; the Microphone type buttons (Mic, Voice, Camcorder, Raw) let you
try other phone microphone paths. 64-bit phones only.
