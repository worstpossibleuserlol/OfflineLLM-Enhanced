# OfflineLLM

OfflineLLM is an Android app for running GGUF language models locally. This repository combines an Android client based on [jegly/OfflineLLM](https://github.com/jegly/OfflineLLM) with a separately testable TypeScript integration core.

**The Android runtime currently supported by the app is llama.cpp with GGUF models.** MLC-LLM and MNN are not installed or selectable runtimes in this build.

## Android app

- Kotlin + Jetpack Compose UI.
- llama.cpp native inference through the `smollm` JNI module.
- GGUF import through Android's system document picker.
- Local conversation storage with Room.
- Streaming responses, configurable sampling, system prompts and chat export/import.
- Optional Vulkan GPU offload with CPU fallback where supported by the runtime.
- Device/backend diagnostics and conservative runtime controls.
- Biometric lock and local settings protection.
- System text-to-speech support.
- No `INTERNET` permission in the Android manifest.

### Device support

| Requirement | Current setting |
|---|---|
| Android | Android 13 / API 33 or newer |
| ABI | `arm64-v8a` |
| Model format | GGUF |
| Inference runtime | llama.cpp |
| GPU | Vulkan when the device and packaged backend support it; otherwise CPU |

The app does not download models itself yet. Import a GGUF file using the in-app model picker. Model size, context size, available RAM and GPU behavior vary by device; a GPU being present does not guarantee that offload will be faster.

## Integration core

The `src/` directory contains platform-neutral TypeScript services. They are validated separately from the Android app and are not all wired into the Compose UI or JNI runtime yet.

Current core modules include:

- Hugging Face GGUF catalogue, repository metadata and resumable download logic. The download engine uses an injected storage adapter; Android's private-file adapter and UI integration are still required.
- Hybrid RAG ranking combining semantic similarity and BM25 lexical retrieval.
- Persistent chat history with immutable branches, edit-as-new-branch and regeneration points.
- JSON Schema Draft 2020-12 validation for proposed tool arguments, with explicit approval before execution.
- Model-library, GGUF compatibility, model-fit and device optimization helpers.
- Assistant profile persistence and a local voice-runtime adapter registry.
- An optional LocalAI HTTP client for supported non-Android hosts.

These TypeScript modules are not a claim that the matching feature is already available inside the Android app.

## Build and validate

### TypeScript core

Requires Node.js 22 or newer.

```bash
npm install
npm run validate
```

### Android APK

The Android CI workflow builds the debug APK and unsigned release APK, runs Android unit tests, verifies the application ID and checks native-library alignment.

The current native build uses:

- JDK 21
- Android NDK `27.2.12479018`
- Android API 37
- CMake 3.31.6
- Vulkan-Headers and SPIRV-Headers
- The pinned `llama.cpp` Git submodule

Clone with submodules:

```bash
git clone --recurse-submodules https://github.com/worstpossibleuserlol/OfflineLLM.git
cd OfflineLLM
```

Prepare the Android SDK/NDK and Khronos header checkouts as done in [Android CI](.github/workflows/android-ci.yml), then run:

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease
```

Outputs:

- Debug: `app/build/outputs/apk/debug/app-debug.apk`
- Unsigned release: `app/build/outputs/apk/release/app-release-unsigned.apk`

The unsigned APK is a build artifact, not a publish-ready signed distribution. A release signer and controlled signing process must be configured before publishing.

## Known gaps before a full release

These are intentionally not advertised as completed Android features:

- MLC-LLM Android runtime and model-specific compiled model packages.
- MNN native runtime and model conversion/adapter.
- Hugging Face downloader connected to Android's private storage and model UI.
- Android-integrated embedding model, persistent hybrid RAG and document indexing UI.
- Scanned-document OCR.
- Bundled offline Whisper model weights and neural TTS model weights. The Android app currently exposes system TTS; the TypeScript voice module is an adapter contract.
- Full schema-constrained local tool execution connected to llama.cpp generation.
- Chat branching/edit/regenerate wired into Room and the Compose chat UI.
- Image, video and arbitrary-file multimodal inference in the Android chat flow.
- Physical-device validation across Mali and Adreno variants, low-memory/thermal soak tests and upgrade/migration testing.
- A signed APK with release provenance and a completed dependency/license audit.

See [release status](docs/RELEASE_STATUS.md) for the current validation checklist and evidence.

## Upstream and licensing

The Android UI and native integration layer are derived from [jegly/OfflineLLM](https://github.com/jegly/OfflineLLM) under Apache License 2.0, with package identity, project references and app-specific behavior modified for this fork. The `llama.cpp` submodule is separately licensed under MIT. See [LICENSE](LICENSE) and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

The upstream third-party font binaries were deliberately not imported; the fork uses the system font family.
