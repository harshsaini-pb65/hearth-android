# Hearth AI — Android app

A real native Android app that runs an AI model **entirely on the phone**, with no
internet and no server. Inference is llama.cpp (C++) via JNI, so the model file is
memory-mapped instead of being loaded into RAM — this is why it works on phones
where the browser/WebGPU version runs out of memory and crashes.

- **Language:** Kotlin + Jetpack Compose
- **Inference:** llama.cpp (GGUF models, CPU, arm64)
- **Models:** downloaded inside the app (Qwen2.5 0.5B ≈ 400 MB, Llama 3.2 1B ≈ 810 MB)
- **Privacy:** nothing leaves the device; no account, no analytics

---

## Features

**Chats**
- Projects, each holding multiple chats; rename and delete either
- Everything saved on the phone and restored when the app reopens
- Markdown rendering: bold, italic, headings, lists, inline code and code blocks
- Copy, Speak and Regenerate on any reply
- Live speed readout in tokens/sec

**Input**
- Voice input via the phone's built-in speech recogniser
- Attach a document — PDF, TXT, MD, CSV, JSON, code — and ask about it
- Prompt presets: Summarize, Explain simply, Fix grammar, Translate, Key points, Reply
- Share text from any other app straight into Hearth

**Output**
- Read replies aloud (text-to-speech), toggled in Settings
- Export or share the whole conversation as text

**Settings**
- Custom system prompt (the AI's personality)
- Temperature, reply length, repeat penalty, how many messages to remember

PDF text is extracted by the app itself rather than a library, which keeps the
build small and dependency-free. Scanned/image-only PDFs contain no text, and the
app says so plainly instead of returning nonsense.

---

## Build the APK in the cloud (no Android Studio needed)

Your PC doesn't need to build anything — GitHub builds it for free.

1. Create a new **GitHub repository** (public or private).
2. Upload this whole folder to it (drag the files into GitHub's web uploader, or
   `git init && git add . && git commit -m "hearth android" && git push`).
3. Open the **Actions** tab → *Build Hearth APK* → **Run workflow**.
   (It also runs automatically on every push.)
4. Wait ~10–20 minutes for the first build — llama.cpp is compiled from source.
5. When it finishes, open the run → **Artifacts** → download `hearth-ai-apk`.
   Inside is **`hearth-ai.apk`**.

### If the build fails
Open the failed step, copy the error text, and we fix it. First builds of native
projects usually need one or two small adjustments (NDK/CMake versions especially).

---

## Put it on your website

1. Rename the file to **`hearth-ai.apk`** (it should already be named that).
2. Upload it to PythonAnywhere → `/home/harshsaini/hearth/`
3. **Web tab → Reload**

The site's **"Download for Android"** button (route `/download-apk`) already serves
this exact filename, so it goes live immediately.

Users then: download → open → allow "install from unknown sources" → install.

---

## Using the app

1. First launch shows the model picker.
2. Pick **Qwen2.5 0.5B** (fastest, safest on older phones) or **Llama 3.2 1B** (smarter).
3. Download once over Wi-Fi. It's saved on the phone.
4. Chat — works fully offline from then on. Aeroplane mode is a good test.

There's also **"Paste a .gguf link"** and **"Import file"** so any GGUF model can be
used, including one copied over USB.

---

## Notes and limits

- **arm64 only.** Every phone from roughly 2016 onward. 32-bit devices aren't included
  (add `armeabi-v7a` to `abiFilters` in `app/build.gradle.kts` if you need them).
- **CPU inference.** Expect a few tokens per second on a mid-range phone; older phones
  will be slower. Sustained chatting makes phones warm and then throttle — that's
  normal for on-device models.
- **RAM.** 0.5B needs roughly 1 GB free; 1B roughly 1.5 GB. If a model fails to load,
  the app suggests the smaller one.
- **Debug signing.** The workflow produces a debug-signed APK, which installs fine by
  sideloading. For the Play Store you'd add a release keystore and build `assembleRelease`.

---

## Project layout

```
app/src/main/
├── cpp/
│   ├── CMakeLists.txt      # fetches + builds llama.cpp, then our JNI lib
│   └── hearth_jni.cpp      # JNI bridge (load model, chat template, streaming generate)
├── java/ai/hearth/app/
│   ├── LlamaBridge.kt      # Kotlin side of the JNI bridge
│   ├── ModelStore.kt       # model catalog, downloader, importer
│   ├── ChatViewModel.kt    # chat + model state
│   └── MainActivity.kt     # Compose UI (model picker + chat)
└── res/                    # icons, theme, strings
```

To pin llama.cpp to a specific release instead of `master`, edit `LLAMA_TAG` in
`app/src/main/cpp/CMakeLists.txt`.
