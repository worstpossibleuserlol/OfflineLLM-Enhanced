<div align="center">

<img src="Screenshots/offlinellm-banner-cobalt.png" alt="OfflineLLM banner" width="760" />

# OfflineLLM Enhanced

### Private, on-device AI for Android — GGUF chat, local files and RAG, voice, safe local tools and experimental multimodal input.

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
> **Verification status (14 December 2026):** The feature branch contains expanded JVM regression coverage, bounded on-device image OCR, benchmark CSV export, transactional TTS output, persistent download queuing, Vulkan physical-device/driver metadata, and CI checks for debug/release tests and lint, debug/Android-test/minified unsigned release APK builds, 16 KB ELF/APK alignment, package/native-library verification and SHA-256 artifacts. Check the live [Android CI workflow](https://github.com/worstpossibleuserlol/OfflineLLM-Enhanced/actions/workflows/android-ci.yml) for the latest commit result; a queued or running check is not a pass. Signed-release automation runs release tests/lint and verifies the signed APK, but requires a persistent upload keystore configured as GitHub Actions secrets before it can produce a signed draft. No physical-device Mali/Adreno compatibility matrix is claimed. The llama.cpp mtmd image/audio path remains experimental, and MLC-LLM/MNN inference backends are not yet integrated.

## ✦ Project overview

OfflineLLM Enhanced aims to make an on-device Android LLM workspace more useful without abandoning its privacy-first foundation.

The upstream app already provides local GGUF model import, llama.cpp inference, streaming chat, conversation history, optional Vulkan offload, ARM CPU kernel selection, sampling controls, themes, encrypted settings and Android text-to-speech.

This fork adds or develops:

- A public Hugging Face GGUF catalogue with a persistent 20-item download queue, explicit downloads, resumable partial files, ETag/Range continuation and integrity checks.
- Multi-file attachment handling with private app storage, integrity metadata and bounded extraction.
- Scanned-PDF OCR, optional ONNX sentence embeddings, local semantic/lexical hybrid retrieval and source-labelled excerpts.
- Whisper.cpp transcription and Sherpa-ONNX VITS neural TTS workflows; model weights are imported separately by the user.
- Bounded schema-constrained function calling with registered local tools and explicit approval.
- Chat branching and edit/regenerate workflows.
- Device/runtime diagnostics, benchmark history and crash reporting.
- An experimental native image/audio pipeline using the pinned llama.cpp mtmd API, with video represented by sampled keyframes.

MLC-LLM and MNN are **not yet integrated**. llama.cpp remains the only wired inference backend.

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
| Attachments | Multi-file Storage Access Framework picker, per-file grants and private app storage |
| File integrity | Bounded imports, MIME classification, SHA-256, UUID-bound paths, orphan cleanup and safe deletion |
| Model library | GGUF architecture/tensor metadata, fingerprinting, duplicate SHA-256 rejection and safe deletion |
| Model preflight | Conservative weight/RAM fit estimate, suggested context and CPU threads, GPU and thermal warnings |
| Documents | Bounded text, source, text-PDF, DOCX, XLSX and PPTX extraction |
| Model catalogue | Public Hugging Face GGUF search, file listing, pause/resume downloads, ETag/Range continuation and GGUF/SHA-256 verification |
| Retrieval | Bounded private chunk index; optional imported ONNX sentence embeddings; hybrid semantic + lexical retrieval |
| OCR | Bounded local ML Kit Latin OCR for scanned PDFs and raster image attachments; image OCR is text extraction only, not general scene understanding |
| Voice | Whisper.cpp local transcription and Sherpa-ONNX VITS neural TTS in Speech Studio; model weights are user-imported |
| Self-evaluation | Configurable SET Studio: separate question-generator, target and judge models; topic/difficulty/format controls, retry-until-correct loop, checkpointed progress, attempt history and passed-example JSONL export. It evaluates and prepares data; it does not fine-tune GGUF weights on-device |
| Structured tools | Grammar-constrained JSON function calls, registered tools, runtime validation and explicit user approval |
| Chat editing | Branch from a message and edit/regenerate a user turn; branch attachment bytes must be reattached |
| Device benchmark | Settings runs a 128-token prompt / 32-token generation / 2-repetition benchmark and stores device, SoC, Vulkan physical-device vendor/device IDs and raw driverVersion, GPU, backend, model hash/size and context metadata; history exports to CSV |
| Assistants | Encrypted named profiles with bounded JSON import/export |
| Memory | Opt-in user-authored notes in encrypted settings; edit/delete controls and a strict total prompt budget |
| Diagnostics | Copyable device/model report plus a bounded local last-crash report; no automatic uploads or chat contents |
| Live generation | Streaming response, live tokens/s metric, context-usage display and keep-screen-on only while generating |
| Local tools | Explicit slash commands, user-approved function calls and a bounded audit history that excludes arguments/results; no shell or model-generated code execution |
| Multimodal | Experimental mmproj/mtmd image and supported audio path; videos sampled into JPEG keyframes |
| UI and identity | Retained upstream Jetpack Compose app UI with a refreshed OfflineLLM Enhanced launcher icon |

### Self-Evaluation-Training (SET)

SET is an offline model-evaluation and dataset-preparation workflow that reuses the app's existing llama.cpp inference path. In Settings, enable **Self-Evaluation-Training** and open the Studio. Choose a question-generator model, the target model being evaluated, and a judge model; then configure topic, difficulty, question format, session size, retry limit, grading strictness, temperature and additional instructions.

For each item, the question generator creates a question plus a hidden reference answer and rubric. The target is loaded into a fresh native context and answers before the answer key is shown. The judge model is then loaded separately to grade that answer. A failed attempt displays feedback and the correction, then asks the target the same question again. The next question is not generated until the current one passes. Sessions can be stopped and resumed; attempt history and checkpoints are stored in app-private storage. Passed question/answer pairs can be exported as messages-style JSONL.

**Training boundary:** SET does not update model weights, perform LoRA/QLoRA, or fine-tune GGUF files on the phone. It evaluates models and prepares data for a separate supervised fine-tuning workflow. Generated answer keys and judge decisions can be wrong; use a different judge model where possible and review exported examples before training. The three roles are loaded one at a time because the app currently owns a single native llama.cpp inference context.

The native inference layer is the existing [llama.cpp GitHub project](https://github.com/ggml-org/llama.cpp); SET does not add a second runtime or copy a Python-only evaluation harness into the Android APK.

### Offline local tools

The chat accepts these explicit, deterministic commands:

| Command | Action |
|---|---|
| /tools | Show the available local commands |
| /calc (2 + 3) * 4 | Evaluate bounded arithmetic locally |
| /date | Show the device's local date |
| /time | Show the device's local time |

The calculator is a small arithmetic parser—not Kotlin/JavaScript evaluation, a shell, or an agent runtime. Commands are user-entered; model output cannot invoke them. They work without loading a model and never access the network.

### Model and device reliability

Before loading a model, Settings can show an advisory fit estimate and applyable context/thread suggestions using available RAM, model-file size, CPU core count, ABI, Vulkan/backend detection and thermal state. This is not a compatibility guarantee: mmap residency, KV-cache size, architecture, driver allocations and background apps affect actual memory use.

The generation engine rejects overlapping requests instead of starting two completion loops on the same native model instance. Model import rejects a duplicate valid SHA-256 fingerprint. These measures reduce avoidable failures; they do not eliminate native crashes or device-specific driver bugs.

<details>
<summary><strong>Document processing boundaries</strong></summary>

- Plain-text and source files have a 2 MiB extraction limit per file.
- PDF text extraction is limited to 40 MiB and 80 pages.
- DOCX, XLSX and PPTX parsing uses bounded ZIP/XML entries, sheet/slide limits and output limits.
- Legacy binary DOC/XLS/PPT is not parsed.
- Scanned-only PDFs use a bounded OCR fallback: up to 12 pages, a 1440-pixel maximum rendered edge and a 30-second recognizer wait per page. The bundled recognizer path is Latin-script; handwriting and poor scans are not guaranteed.
- Semantic retrieval requires the user to import a compatible ONNX model and WordPiece vocab. Without that model, lexical retrieval remains available.
- The index is a bounded JSON chunk index, not a standalone vector-database service. Local reranking and formal retrieval evaluation are not complete.
- OCR is implemented for scanned PDF pages; do not assume every standalone image or scanned office format is OCR-indexed.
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

The launcher icon is a native adaptive vector asset, and the display name is **OfflineLLM Enhanced**.

## 🔒 Privacy

The app keeps inference and document processing local, while the public Hugging Face catalogue is an explicit network feature.

- The manifest declares INTERNET for user-initiated Hugging Face model search and downloads. No ACCESS_NETWORK_STATE or ACCESS_WIFI_STATE permission is declared.
- Hugging Face requests contact the public Hub for model search/metadata and explicit GGUF downloads. This feature is not available without a network connection.
- Imported files, retrieval data and generation history use app-private storage.
- The Android file picker grants access to selected files rather than unrestricted device storage.
- Microphone permission is requested only when the user taps the microphone control.
- Speech input uses Android's on-device recognition service where available. If none is available, the app reports that limitation instead of silently selecting a cloud recognizer.
- There is no remote inference endpoint or automatic telemetry/crash uploader.
- Imported models, embeddings, OCR, RAG, Whisper transcription and neural TTS processing run locally once their required model files are present.
- Public Hugging Face requests are limited to the user's explicit catalogue/download actions; gated/private repository authentication is not supported.

Whisper and VITS native runtime code is integrated, but model weights are imported separately. The regular chat microphone also uses Android's on-device recognition service where available.

## ⚙️ Hardware notes

Model size, quantization, context length, RAM, CPU features, GPU driver, thermal state and memory bandwidth all affect local inference.

**Mali and Adreno are not interchangeable performance targets.** Vulkan detection does not prove that Vulkan is faster. Compare CPU and Vulkan using the same model and settings on the target device. The fork's diagnostics deliberately keep CPU as the baseline until the specific device/backend combination is measured.

## 🚧 Roadmap

| Milestone | Scope | State |
|---|---|---|
| 01 · Foundation | Preserve upstream app, database, chat and runtime | Inherited |
| 02 · File platform | Attachments, private storage, checksums and message metadata | Source-integrated; CI pending |
| 03 · Documents | PDF/Open XML extraction, scanned-PDF OCR, chunking and hybrid retrieval | Source-integrated; OCR/model limits apply |
| 04 · Voice | Whisper.cpp transcription and Sherpa-ONNX VITS neural TTS | Source-integrated; weights imported separately |
| 05 · Assistants | Encrypted named profiles bound to new chats | Source-integrated |
| 06 · Multimodal | mtmd, .mmproj, images, audio and video keyframes | Experimental; validation pending |
| 07 · Hardware | Model-fit estimates, context/thread suggestions, backend and thermal guidance | Source-integrated; physical-device validation pending |
| 08 · Advanced RAG | ONNX embeddings and hybrid lexical/semantic retrieval; reranking and evaluation | Source-integrated; model import and validation needed |
| 09 · AI tools | Schema-constrained function calls, registered local tools and approval | Source-integrated; bounded JSON Schema subset only |
| 10 · Release hardening | Tests, lint, minified release APK verification, signed draft workflow, checksums and build manifest | Source-integrated; signing secrets and physical-device checks remain |

The detailed backlog contains model management, runtime adapters, hardware, multimodal, retrieval, voice, assistants, customization, security and release engineering: **[docs/ROADMAP.md](docs/ROADMAP.md)**.

## 🧱 Architecture

    Compose UI
       |--------------------------|
    Chat / Settings       Model Catalogue / Speech Studio
       |                          |
    Room + ChatRepository     Hugging Face / Whisper / VITS
       |                          |
    Local Attachment Store   Resumable GGUF downloads
       |
    Text extraction + scanned-PDF OCR
       |
    Local chunk index
       |-------------------------------|
    Lexical retrieval          ONNX sentence embeddings
       |-------------------------------|
                   Hybrid RAG

    ChatViewModel -> ModelManager -> InferenceEngine
                                      |
                                 SmolLM Kotlin
                                      |
                                     JNI
                                    /   \
                              llama.cpp  mtmd

    MLC-LLM and MNN adapters are not wired into this runtime path yet.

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

    ./gradlew --no-daemon testDebugUnitTest lintDebug lintRelease assembleDebug assembleDebugAndroidTest assembleRelease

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

**Latest code changes:** inspect the branch and its current [commit history](https://github.com/worstpossibleuserlol/OfflineLLM-Enhanced/commits/feature/offline-multimodal-voice-rag). Check the [live CI workflow](https://github.com/worstpossibleuserlol/OfflineLLM-Enhanced/actions/workflows/android-ci.yml) for the actual result on the latest commit. No physical-device validation or GPU/model performance benchmark is claimed. APKs published by upstream are not fork builds.

See **[docs/FEATURE_IMPLEMENTATION_STATUS.md](docs/FEATURE_IMPLEMENTATION_STATUS.md)**.

## 🤝 Contributing

Useful contributions include bug fixes, Android build fixes, tests, parser hardening, device compatibility reports and local performance improvements.

Before opening a pull request:

1. Explain the user-facing benefit and affected module.
2. Keep inference and document processing local; network access is limited to explicit public Hugging Face catalogue/download actions.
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
