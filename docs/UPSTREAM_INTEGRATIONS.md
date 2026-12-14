# Upstream integrations

This repository separates the Android application/runtime from the TypeScript integration core. Feature references do not imply that an upstream application or native runtime has been copied.

## Android app and runtime

| Project | License | What is included here |
|---|---|---|
| [jegly/OfflineLLM](https://github.com/jegly/OfflineLLM) | Apache-2.0 | Android Compose UI, Room persistence, onboarding/settings/chat screens, app utilities, Gradle configuration and the SmolLM JNI wrapper have been adapted into this repository. Package identity and project-facing metadata are fork-specific. |
| [llama.cpp](https://github.com/ggml-org/llama.cpp) | MIT | Pinned as a Git submodule and used by the Android JNI module for GGUF inference. |
| [Khronos Vulkan-Headers](https://github.com/KhronosGroup/Vulkan-Headers) | Apache-2.0 | Header-only build input for the Vulkan backend; fetched by Android CI. |
| [Khronos SPIRV-Headers](https://github.com/KhronosGroup/SPIRV-Headers) | MIT | Header-only build input for the Vulkan backend; fetched and installed by Android CI. |

The Android app currently supports GGUF through llama.cpp. Vulkan is an optional native backend; CPU inference remains the baseline. Runtime selection must be based on the native backend inventory, not GPU-name inference alone.

## TypeScript integration core

The `src/` directory is platform-neutral TypeScript logic. It is independently type-checked and unit-tested with Node.js 22. These modules are not yet wired into the Android Compose UI or JNI request lifecycle.

| Module | Current core capability | Android status |
|---|---|---|
| `HuggingFaceModelCatalog` | Public model search, GGUF file metadata, ETag/Range resume, GGUF magic and SHA-256 verification; filesystem behavior is injected. | Android private-file/download UI adapter not connected. |
| `KnowledgeBaseStore` / `VectorSearch` | Local chunk storage, embedding-model identity checks, cosine ranking and BM25/semantic hybrid ranking. | Android embedding runtime, Room/storage adapter and document UI not connected. |
| `ChatHistoryStore` | Versioned append-only messages, branching, edit-as-new-branch and regeneration start points. | Not connected to Room or the existing Compose conversation UI. |
| `SafeToolRegistry` | JSON Schema Draft 2020-12 validation, bounded schema complexity, local-only references and explicit execution approval. | Not connected to llama.cpp tool parsing or a user approval screen. |
| `ModelLibrary` | Validates local model metadata and app-private file adapters; optional SHA-256 integrity checks. | Android Room/file integration remains separate. |
| `DeviceOptimizer` | Conservative Mali/Adreno backend selection guidance requiring native backend inventory, free-memory and thermal evidence. | Android-specific measurement/benchmark integration remains incomplete. |
| `VoiceRuntimeRegistry` | Offline ASR/TTS adapter contracts with capability, locale and memory checks. | No Whisper or neural TTS native runtime/weights are bundled by this registry. |
| `AssistantProfileStore` | Validated local assistant profile persistence. | Not connected to the app's current prompt/settings UI. |
| `LocalAIClient` | Optional OpenAI-compatible HTTP client for hosts that intentionally use a configured endpoint. | Android app manifest does not currently request Internet access; this client is not used by the Android app. |

## Referenced projects not vendored

The following projects are architectural references only. Their app code and native runtimes are not included:

- [PocketPal AI](https://github.com/a-ghorbani/pocketpal-ai): assistant/model-management, voice and tool workflow ideas.
- [MLC LLM](https://github.com/mlc-ai/mlc-llm): compiled mobile inference design.
- [MNN](https://github.com/alibaba/MNN): mobile inference and multimodal runtime design.
- [LocalAI](https://github.com/mudler/LocalAI): optional local service/API design.

## Validation

- TypeScript: `npm run validate`.
- Android: `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease` after preparing the Android SDK/NDK and Vulkan/SPIR-V header checkouts described in [Android CI](../.github/workflows/android-ci.yml).

Passing one validation path does not imply the other is complete. Physical-device validation and a signed release are tracked separately in [release status](RELEASE_STATUS.md).
