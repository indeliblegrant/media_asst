# Pulpit Scripture

Offline voice-to-scripture for preaching and study. Kotlin + Jetpack Compose, Vosk speech, bundled KJV.
No INTERNET permission: nothing is ever downloaded after install.

## Where the offline files go

    app/src/main/assets/
    ├── kjv.db                                  <- KJV Bible (SQLite + FTS4). Already included in this zip.
    └── vosk-model-small-en-us-0.15/            <- Vosk model folder (contains am/, conf/, graph/, ivector/)
        ├── am/final.mdl
        ├── conf/
        ├── graph/
        └── ivector/

* **kjv.db**: regenerate any time with `python3 tools/build_kjv_db.py` (downloads public domain KJV text, writes the DB).
* **Vosk model**: download https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip, unzip it, and put the
  folder (named exactly `vosk-model-small-en-us-0.15`) inside `assets/`. The GitHub workflow does this for you.

First launch copies the model out of the APK once (progress bar shown); later launches reuse it.

## Build the APK in the cloud (no Android Studio)

1. Create a GitHub repo, push this folder (including `.github/workflows/build-apk.yml`).
2. Open the **Actions** tab, run **Build Pulpit Scripture APK** (it also runs on every push to main).
3. When it finishes, download **PulpitScripture-apk** from the run page, unzip, and install `app-debug.apk`
   (allow "install unknown apps" on the phone).

The workflow downloads the Vosk model and builds `kjv.db` if they are missing, so you can push just the source.

## Speech examples it understands

"Look at what is written in John chapter 3 verse 21 to 25", "second Timothy three sixteen",
"arms twenty three" (Psalms), "file lemon verse six" (Philemon), "tight us two", "flip pins four thirteen",
"have a cook two four", "revelations twenty two", or just a quoted phrase like "for God so loved the world".
Saying "John" also offers 1 John, 2 John and 3 John as separate cards (and vice versa).
