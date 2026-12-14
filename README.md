<div align="center">

<img src="Screenshots/offlinellm-banner-cobalt.png" alt="OfflineLLM banner" width="760" />

# OfflineLLM Enhanced

### Private, on-device AI for Android — extended with local files, documents, voice and experimental multimodal input.

[![Android CI](https://github.com/worstpossibleuserlol/OfflineLLM-Enhanced/actions/workflows/android-ci.yml/badge.svg?branch=feature%2Foffline-multimodal-voice-rag)](https://github.com/worstpossibleuserlol/OfflineLLM-Enhanced/actions/workflows/android-ci.yml)
[![Android 13+](https://img.shields.io/badge/Android-13%2B-3DDC84?logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.5.0-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Jetpack Compose](https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?logo=jetpackcompose&logoColor=white)](https://developer.android.com/jetpack/compose)
[![llama.cpp](https://img.shields.io/badge/Runtime-llama.cpp-222222)](https://github.com/ggml-org/llama.cpp)
[![Apache 2.0](https://img.shields.io/badge/License-Apache--2.0-blue)](LICENSE)
[![Development](https://img.shields.io/badge/Status-development-orange)](docs/FEATURE_IMPLEMENTATION_STATUS.md)

**[Upstream source](https://github.com/jegly/OfflineLLM) · [This fork](https://github.com/worstpossibleuserlol/OfflineLLM-Enhanced) · [Feature branch](https://github.com/worstpossibleuserlol/OfflineLLM-Enhanced/tree/feature/offline-multimodal-voice-rag) · [Roadmap](docs/ROADMAP.md) · [Implementation status](docs/FEATURE_IMPLEMENTATION_STATUS.md)**

</div>

---

> **This is a development fork of [jegly/OfflineLLM](https://github.com/jegly/OfflineLLM).** It preserves the upstream Kotlin application, Jetpack Compose interface, Room persistence and llama.cpp runtime. The work here extends that app; it is not a replacement UI or an unrelated codebase.
>
> **Build status:** the latest Android CI attempt failed in Android SDK setup before Gradle or native compilation started. The workflow is being corrected. No verified APK from this feature branch is being claimed. The new native multimodal path remains experimental until an Android/NDK build and real model tests pass.

## ✦ Project overview

OfflineLLM Enhanced aims to make an on-device Android LLM workspace more useful without abandoning its privacy-first foundation.

The upstream app already provides local GGUF model import, llama.cpp inference, streaming chat, conversation history, optional Vulkan offload, ARM CPU kernel selection, sampling controls, themes, encrypted settings and Android text-to-speech.

This fork adds or develops:

- Multi-file attachment handling with private app storage and file integrity metadata.
- Local extraction for text, PDF and common Open XML Office documents.
- A local chunk index and source-labelled document retrieval.
- On-device speech input and configurable Android TTS output.
- Reusable assistant profiles stored in encrypted preferences.
- Device diagnostics and local generation history.
- An experimental native image/audio pipeline using the pinned llama.cpp mtmd API, with video represented by sampled keyframes.

The design rule is: **a feature must perform real work, report its limits and remain local by default.** A file picker does not automatically mean the model understood a file. Vulkan availability does not guarantee higher speed. A planned item is not a shipped feature.

## 📱 Screenshots

These are inherited upstream screenshots. They show the interface this fork keeps; they do not depict every new fork feature.

<div align="center">
  <img src="Screenshots/01_Welcome.png" alt="Welcome screen" width="30%" />
  <img src="Screenshots/03_Chat_Empty.png" alt="Chat screen" width="30%" />
  <img src="Screenshots/04_Settings_Appearance_Themes.png" alt="Appearance settings" width="30%" />
</div>
<div align="center">
  <img src="Screenshots/05_Settings_Performance_GPU.png" alt="GPU settings" width="30%" />
  <img src="Screenshots/06_Settings_Sampling.png" alt="Sampling settings" width="30%" />
  <img src="Screenshots/07_Settings_Security.png" alt="Security settings" width="30%" />
</div>

<details>
<summary><strong>More upstream screenshots</strong></summary>

<div align="center">
  <img src="Screenshots/02_Setup_Model.png" alt="Model setup" width="32%" />
  <img src="Screenshots/08_Help.png" alt="Help" width="32%" />
  <img src="Screenshots/09_About.png" alt="About screen" width="32%" />
</div>
</details>

## ✨ Feature set

### Inherited capabilities

| Area | Capability |
|---|---|
| Inference | GGUF models running locally through llama.cpp |
| CPU | ARM feature-selected kernel variants where available |
| GPU | Optional Vulkan offload with CPU fallback |
| Chat | Streaming responses, conversations, context controls |
| Sampling | Temperature, Top-P, Top-K, Min-P and repetition penalty |
| Personalization | Themes, palettes, fonts and text scaling |
| Privacy | Encrypted settings and optional biometric lock |
| Accessibility | Android system text-to-speech |

### Fork additions

| Area | Current implementation |
|---|---|
| Attachments | Multi-file Storage Access Framework picker and per-file grants |
| File integrity | Bounded private copy, MIME type, size, SHA-256, safe path validation and stale orphan cleanup |
| Chat history | Message attachment metadata persisted through a Room migration |
| Documents | Text/source, text PDF, DOCX, XLSX and PPTX extraction with limits |
| Retrieval | Local chunk index capped at 32 MiB / 20,000 chunks, lexical ranking and source-labelled excerpts |
| Voice input | Android on-device speech recognizer when the device provides one |
| Voice output | Existing Android TTS with speech-rate and pitch controls |
| Assistants | Create, edit, select, delete and bounded JSON import/export for encrypted system-prompt profiles |
| Memory | Opt-in manual notes stored in encrypted settings, editable/deletable by the user; disabled by default |
| Diagnostics | SoC, ABI, RAM, Vulkan availability, backend and thermal report |
| Benchmarks | Local generation throughput, duration, model and context history |
| Multimodal | Experimental .mmproj import and mtmd image/audio path; videos sampled to JPEG keyframes |

<details>
<summary><strong>Document processing boundaries</strong></summary>

- Plain-text and source files have a 2 MiB extraction limit per file.
- PDF text extraction is limited to 40 MiB and 80 pages.
- DOCX, XLSX and PPTX parsing uses bounded ZIP/XML entries, sheet/slide limits and output limits.
- Legacy binary DOC/XLS/PPT is not parsed.
- Scanned or image-only PDF OCR is not implemented.
- Retrieval is currently lexical, not embedding-based semantic search or reranking.
- Retrieved passages are source-labelled and treated as untrusted content rather than instructions.

</details>

<details>
<summary><strong>Experimental media pipeline</strong></summary>

- A compatible vision/audio .mmproj GGUF sidecar must be imported separately from the text model.
- Images are decoded and resized to a maximum 1280-pixel edge.
- Videos are sampled into up to six timestamp-labelled JPEG keyframes per video; raw video is not submitted as one prompt input.
- A turn is limited to 16 prepared media inputs.
- WAV, MP3 and FLAC can be passed to the pinned mtmd helper where the selected model/projector supports audio.
- Video audio-track extraction is not implemented.
- Compatibility depends on the exact text model and projector pair.

The native path uses an experimental API. It is **not yet verified by a successful Android/NDK build or physical-device tests**.

</details>

## 🔒 Privacy

The offline-first boundary from upstream is preserved.

- The app manifest does not declare INTERNET, ACCESS_NETWORK_STATE or ACCESS_WIFI_STATE.
- Imported files, retrieval data and generation history use app-private storage.
- The Android file picker grants access to selected files rather than unrestricted device storage.
- Microphone permission is requested only when the user taps the microphone control.
- Speech input uses Android's on-device recognition service where available. If none is available, the app reports that limitation instead of silently selecting a cloud recognizer.
- No remote model catalogue, network endpoint or telemetry uploader is added by this fork.

The speech recognizer and TTS engine are Android system components; installed engines and language packs depend on the device.

## ⚙️ Hardware notes

Model size, quantization, context length, RAM, CPU features, GPU driver, thermal state and memory bandwidth all affect local inference.

**Mali and Adreno are not interchangeable performance targets.** Vulkan detection does not prove that Vulkan is faster. Compare CPU and Vulkan using the same model and settings on the target device. The fork's diagnostics deliberately keep CPU as the baseline until the specific device/backend combination is measured.

## 🚧 Roadmap

| Milestone | Scope | State |
|---|---|---|
| 01 · Foundation | Preserve upstream app, database, chat and runtime | Inherited |
| 02 · File platform | Attachments, private storage, checksums and message metadata | Source-integrated; build pending |
| 03 · Documents | PDF/Open XML extraction, chunking and lexical retrieval | Source-integrated; parser limits apply |
| 04 · Voice | On-device speech input and configurable Android TTS | Source-integrated; system service required |
| 05 · Assistants | Encrypted named profiles bound to new chats | Source-integrated |
| 06 · Multimodal | mtmd, .mmproj, images, audio and video keyframes | Experimental; validation pending |
| 07 · Hardware | Mali/Adreno profiling, memory budgets and thermal tuning | Partial; device tests pending |
| 08 · Advanced RAG | Embeddings, hybrid search, reranking and evaluation | Planned |
| 09 · AI tools | Structured output, approved tools, memory and workflows | Planned |
| 10 · Release hardening | Tests, compatibility matrix, performance regressions and signed builds | Planned |

The detailed backlog contains model management, runtime adapters, hardware, multimodal, retrieval, voice, assistants, customization, security and release engineering: **[docs/ROADMAP.md](docs/ROADMAP.md)**.

## 🧱 Architecture

    Compose UI
       |
    Chat / Settings ViewModels
       |--------------------|
     Room             Local file store
                          |
                  Extraction + chunk index
                          |
                    Local retrieval

    ChatViewModel -> ModelManager -> InferenceEngine
                                      |
                                 SmolLM Kotlin
                                      |
                                     JNI
                                    /   \
                              llama.cpp  mtmd

The upstream module layout remains:

- **app/** — Android app, Compose screens, ViewModels, Room, settings and local utilities.
- **smollm/** — Kotlin inference wrapper and native C++/JNI integration.
- **llama.cpp/** — pinned upstream runtime submodule.
- **docs/** — implementation status, architecture and roadmap.

See **[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)** for module responsibilities and data flow.

## 🛠️ Build from source

### Requirements

| Tool | Version |
|---|---|
| JDK | 17 |
| Android SDK | API 37 |
| Android NDK | 27.2.12479018 |
| CMake | 3.22.1 or compatible SDK version |
| Host compiler | GCC/G++ for the Vulkan shader generator |
| Git | Recursive submodule checkout |

The configured minimum Android version is Android 13 (API 33). The native build currently targets arm64-v8a.

### 1. Clone

    git clone --recurse-submodules https://github.com/worstpossibleuserlol/OfflineLLM-Enhanced.git
    cd OfflineLLM-Enhanced
    git checkout feature/offline-multimodal-voice-rag

### 2. Install SDK components

    sdkmanager --channel=3 --install \
      "platform-tools" \
      "platforms;android-37.0" \
      "build-tools;37.0.0" \
      "ndk;27.2.12479018" \
      "cmake;3.22.1"

    yes | sdkmanager --licenses

### 3. Install Vulkan headers

The Vulkan backend expects the Khronos headers in the project root. They are not vendored.

    git clone --depth 1 https://github.com/KhronosGroup/Vulkan-Headers.git
    git clone --depth 1 https://github.com/KhronosGroup/SPIRV-Headers.git

    cmake -S SPIRV-Headers -B SPIRV-Headers/build \
      -DCMAKE_INSTALL_PREFIX=SPIRV-Headers/install
    cmake --install SPIRV-Headers/build

For reproducible builds, pin both header repositories to known release tags.

### 4. Build and test

    ./gradlew --no-daemon testDebugUnitTest assembleDebug

The debug APK is normally written under app/build/outputs/apk/debug/. The first native build can take substantially longer because it compiles llama.cpp, CPU variants and Vulkan shader code.

### 5. Load models

Install the debug APK on a compatible arm64 Android device and import a GGUF text model through the existing settings. For experimental image/audio tests, import a compatible .mmproj sidecar and reload the model.

**Do not assume an arbitrary .mmproj matches a text model.** Use a model/projector pair documented as compatible by its publisher.

## 🧪 Verification policy

This repository distinguishes different evidence levels:

- **Source-integrated:** code is present and connected through the inspected source layers.
- **CI-passed:** the relevant automated workflow completed successfully.
- **Device-tested:** the feature was exercised on a physical Android device with the stated model/runtime.
- **Release-ready:** build, tests, privacy review and required device checks passed.

At this update, the new multimodal code has not completed a successful Android/NDK build. There is no verified APK release from this feature branch. APKs published by the upstream repository are not fork builds and are not distributed here as fork releases.

See **[docs/FEATURE_IMPLEMENTATION_STATUS.md](docs/FEATURE_IMPLEMENTATION_STATUS.md)**.

## 🤝 Contributing

Useful contributions include bug fixes, Android build fixes, tests, parser hardening, device compatibility reports and local performance improvements.

Before opening a pull request:

1. Explain the user-facing benefit and affected module.
2. Keep offline behaviour as the default; do not add network permissions without a separate review.
3. Add or update tests where practical.
4. State exactly what was built and tested, including device, Android version, model, quantization and backend for performance claims.
5. Keep experimental features labelled until compatibility is demonstrated.

See **[CONTRIBUTING.md](CONTRIBUTING.md)**.

## 🙏 Credits

This fork builds on **[jegly/OfflineLLM](https://github.com/jegly/OfflineLLM)**. The upstream interface, Kotlin architecture, Room persistence, llama.cpp integration and existing documentation are retained as the foundation.

Key components include [llama.cpp](https://github.com/ggml-org/llama.cpp), [AndroidX / Jetpack Compose](https://developer.android.com/jetpack/compose), [Apache PDFBox Android](https://github.com/TomRoush/PdfBox-Android), [Vulkan-Headers](https://github.com/KhronosGroup/Vulkan-Headers) and [SPIRV-Headers](https://github.com/KhronosGroup/SPIRV-Headers).

Retain upstream copyright, attribution and third-party licence notices. See [LICENSE](LICENSE) and each third-party component's licence.

---

<div align="center">

**Offline first. User-controlled. Measured, not guessed.**

[Issues](https://github.com/worstpossibleuserlol/OfflineLLM-Enhanced/issues) · [Roadmap](docs/ROADMAP.md) · [Implementation status](docs/FEATURE_IMPLEMENTATION_STATUS.md)

</div>
