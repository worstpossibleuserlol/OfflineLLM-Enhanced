<div align="center">

<img src="Screenshots/offlinellm-banner-cobalt.png" alt="OfflineLLM Enhanced banner" width="780" />

# OfflineLLM Enhanced

### Private, on-device AI for Android.

**GGUF chat · local documents · hybrid retrieval · voice · approved local tools · experimental multimodal input**

[![Android CI](https://github.com/worstpossibleuserlol/OfflineLLM-Enhanced/actions/workflows/android-ci.yml/badge.svg?branch=main)](https://github.com/worstpossibleuserlol/OfflineLLM-Enhanced/actions/workflows/android-ci.yml)
[![Android 13+](https://img.shields.io/badge/Android-13%2B-3DDC84?logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.5.0-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Jetpack Compose](https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?logo=jetpackcompose&logoColor=white)](https://developer.android.com/jetpack/compose)
[![arm64-v8a](https://img.shields.io/badge/ABI-arm64--v8a-546E7A)](https://developer.android.com/ndk/guides/abis)
[![llama.cpp](https://img.shields.io/badge/Runtime-llama.cpp-222222)](https://github.com/ggml-org/llama.cpp)
[![Apache 2.0](https://img.shields.io/badge/License-Apache--2.0-blue)](LICENSE)
[![Development](https://img.shields.io/badge/Status-active%20development-orange)](https://github.com/worstpossibleuserlol/OfflineLLM-Enhanced/blob/feature/offline-multimodal-voice-rag/docs/FEATURE_IMPLEMENTATION_STATUS.md)

**[Source project](https://github.com/jegly/OfflineLLM) · [Enhanced development branch](https://github.com/worstpossibleuserlol/OfflineLLM-Enhanced/tree/feature/offline-multimodal-voice-rag) · [Actions](https://github.com/worstpossibleuserlol/OfflineLLM-Enhanced/actions) · [Roadmap](https://github.com/worstpossibleuserlol/OfflineLLM-Enhanced/blob/feature/offline-multimodal-voice-rag/docs/ROADMAP.md) · [Implementation status](https://github.com/worstpossibleuserlol/OfflineLLM-Enhanced/blob/feature/offline-multimodal-voice-rag/docs/FEATURE_IMPLEMENTATION_STATUS.md)**

</div>

---

> **Development notice:** This repository is based on [jegly/OfflineLLM](https://github.com/jegly/OfflineLLM). The default `main` branch preserves the imported upstream baseline. Active OfflineLLM Enhanced development is taking place on **[feature/offline-multimodal-voice-rag](https://github.com/worstpossibleuserlol/OfflineLLM-Enhanced/tree/feature/offline-multimodal-voice-rag)** while its expanded app changes are validated. The current feature branch is not a signed public release.

## ✦ What is OfflineLLM Enhanced?

OfflineLLM Enhanced develops the existing Android app into a more capable private AI workspace while keeping model inference and personal-file processing on-device.

The foundation is Kotlin, Jetpack Compose, Room and [llama.cpp](https://github.com/ggml-org/llama.cpp). The active feature branch extends that foundation with local file workflows, retrieval, speech and controlled tool use.

<div align="center">

| <img src="https://img.shields.io/badge/01-LOCAL%20AI-00A6A6?style=for-the-badge" alt="Local AI" /> | <img src="https://img.shields.io/badge/02-PRIVATE%20FILES-4169E1?style=for-the-badge" alt="Private files" /> | <img src="https://img.shields.io/badge/03-ON--DEVICE%20VOICE-7B61A8?style=for-the-badge" alt="On-device voice" /> |
|:---:|:---:|:---:|
| GGUF models through llama.cpp | Attachments, OCR and local RAG | Whisper transcription and neural TTS |

</div>

## ✨ Feature development

The following work is present in the active feature branch; it should not be assumed to exist in the default `main` branch until integration is complete.

| Area | Development work |
|---|---|
| Model management | Hugging Face GGUF catalogue, resumable downloads, integrity checks and import validation |
| Private files | Multiple attachments, bounded file handling, private storage and SHA-256 metadata |
| Documents and RAG | PDF and office-document extraction, scanned-PDF OCR, local chunking and hybrid retrieval |
| Voice | Whisper.cpp transcription and Sherpa-ONNX VITS speech output; model weights are imported separately |
| Local tools | Bounded structured function calls, registered tools and explicit user approval |
| Chat workflow | Conversation search, edit/regenerate and branching |
| Diagnostics | Device/runtime reports, benchmark history and crash information |
| Multimodal | Experimental llama.cpp mtmd image/audio path and sampled video keyframes |

**Runtime boundaries:** llama.cpp is the only integrated inference backend. MLC-LLM and MNN are not wired in. Semantic retrieval requires compatible imported ONNX weights and vocabulary. Multimodal compatibility is experimental and not yet a device-tested guarantee.

## 📱 Screenshots

<div align="center">
  <img src="Screenshots/01_Welcome.png" alt="Welcome screen" width="31%" />
  <img src="Screenshots/03_Chat_Empty.png" alt="Chat screen" width="31%" />
  <img src="Screenshots/04_Settings_Appearance_Themes.png" alt="Appearance settings" width="31%" />
</div>
<div align="center">
  <img src="Screenshots/05_Settings_Performance_GPU.png" alt="GPU settings" width="31%" />
  <img src="Screenshots/06_Settings_Sampling.png" alt="Sampling settings" width="31%" />
  <img src="Screenshots/07_Settings_Security.png" alt="Security settings" width="31%" />
</div>

<sub>These screenshots are inherited from the upstream app and do not show every enhanced feature.</sub>

## 🔒 Privacy by design

- Inference and local document processing happen on the device.
- Android's file picker grants access to files the user selects; the app does not need unrestricted storage access.
- Hugging Face catalogue search and model downloads are explicit network actions.
- Microphone access is requested only when the user starts voice input.
- Imported model weights, retrieval content and speech model files are stored in app-private storage.
- No cloud inference endpoint or automatic chat-content upload is part of the design.

## ⚙️ Device and build targets

| Setting | Current project target |
|---|---|
| Minimum Android | Android 13 (API 33) |
| Native ABI | arm64-v8a |
| Android SDK | API 37 |
| JDK | 17 |
| Android NDK | 27.2.12479018 |
| Native backend | llama.cpp; Vulkan where supported |

GPU presence is not a performance guarantee. Mali and Adreno devices need real-device testing with the same model and settings before making speed claims.

## 🛠️ Build from source

The active enhanced work is on the feature branch:

```bash
git clone --recurse-submodules https://github.com/worstpossibleuserlol/OfflineLLM-Enhanced.git
cd OfflineLLM-Enhanced
git checkout feature/offline-multimodal-voice-rag
```

Install the Android SDK, NDK and CMake versions listed above, then install the Khronos Vulkan headers required by the native build.

```bash
git clone --depth 1 https://github.com/KhronosGroup/Vulkan-Headers.git
git clone --depth 1 https://github.com/KhronosGroup/SPIRV-Headers.git
cmake -S SPIRV-Headers -B SPIRV-Headers/build \
  -DCMAKE_INSTALL_PREFIX=SPIRV-Headers/install
cmake --install SPIRV-Headers/build

./gradlew --no-daemon testDebugUnitTest lintDebug lintRelease assembleDebug assembleDebugAndroidTest assembleRelease
```

The debug APK is generated under `app/build/outputs/apk/debug/`. The CI artifact is staged as **`OfflineLLM_Enhanced.apk`** and contains only that APK.

## 🧭 Project navigation

| Document | What it covers |
|---|---|
| [Architecture](https://github.com/worstpossibleuserlol/OfflineLLM-Enhanced/blob/feature/offline-multimodal-voice-rag/docs/ARCHITECTURE.md) | Modules, data flow and native runtime |
| [Roadmap](https://github.com/worstpossibleuserlol/OfflineLLM-Enhanced/blob/feature/offline-multimodal-voice-rag/docs/ROADMAP.md) | Planned and in-progress work |
| [Implementation status](https://github.com/worstpossibleuserlol/OfflineLLM-Enhanced/blob/feature/offline-multimodal-voice-rag/docs/FEATURE_IMPLEMENTATION_STATUS.md) | What is present, limited or experimental |
| [Release checklist](https://github.com/worstpossibleuserlol/OfflineLLM-Enhanced/blob/feature/offline-multimodal-voice-rag/docs/RELEASE_CHECKLIST.md) | Evidence required before a public release |
| [Changelog](https://github.com/worstpossibleuserlol/OfflineLLM-Enhanced/blob/feature/offline-multimodal-voice-rag/CHANGELOG.md) | Notable project changes |
| [Contributing](https://github.com/worstpossibleuserlol/OfflineLLM-Enhanced/blob/feature/offline-multimodal-voice-rag/CONTRIBUTING.md) | Development and verification expectations |
| [Security](https://github.com/worstpossibleuserlol/OfflineLLM-Enhanced/blob/feature/offline-multimodal-voice-rag/SECURITY.md) | Reporting security issues |

## 🤝 Credits

This project builds on **[jegly/OfflineLLM](https://github.com/jegly/OfflineLLM)**. The upstream application, architecture and runtime are the foundation of this fork.

Key components include [llama.cpp](https://github.com/ggml-org/llama.cpp), [Jetpack Compose](https://developer.android.com/jetpack/compose), [Apache PDFBox Android](https://github.com/TomRoush/PdfBox-Android), [Vulkan-Headers](https://github.com/KhronosGroup/Vulkan-Headers) and [SPIRV-Headers](https://github.com/KhronosGroup/SPIRV-Headers).

Retain required upstream and third-party notices. See [LICENSE](LICENSE) and the applicable component licences.

---

<div align="center">

**Local by default. Transparent about limitations. Built to be tested.**

[Report a bug](https://github.com/worstpossibleuserlol/OfflineLLM-Enhanced/issues/new) · [Request a feature](https://github.com/worstpossibleuserlol/OfflineLLM-Enhanced/issues/new) · [View the roadmap](https://github.com/worstpossibleuserlol/OfflineLLM-Enhanced/blob/feature/offline-multimodal-voice-rag/docs/ROADMAP.md)

</div>
