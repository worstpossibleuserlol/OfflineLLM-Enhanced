# OfflineLLM Enhanced — implementation status

This is an additive development fork of [jegly/OfflineLLM](https://github.com/jegly/OfflineLLM). It keeps the original Android Kotlin application, Jetpack Compose chat/settings UI, Room persistence, SmolLM JNI bridge and pinned llama.cpp submodule. The goal is to extend the actual Android app—not replace it with a separate prototype.

## Implemented in source

### Upstream app and runtime retained

- GGUF import, model selection, conversation history and streaming text generation through llama.cpp.
- ARM CPU feature dispatch and opt-in Vulkan offload with CPU fallback.
- Sampling controls, context controls, Markdown messages and local generation history.
- Jetpack Compose appearance system, fonts, palettes, encrypted settings and optional biometric lock.
- Android system text-to-speech and chat backup/import/export.

### Model library and hardware guidance

- Model metadata includes architecture, tensor count and SHA-256 fingerprint, with Room schema migration.
- Imports use temporary staging, free-space checks, GGUF header validation, bounded progress and atomic rename behaviour.
- A valid duplicate SHA-256 fingerprint is rejected rather than imported again under a different filename.
- Settings offers an advisory memory-fit estimate, a suggested context size and suggested CPU thread count.
- Fit guidance includes ABI, Vulkan/backend, Mali/Adreno label and thermal warnings. It does not claim that a GPU is fast or that a model is guaranteed to load; estimates are not physical-device benchmarks.
- Safe model deletion restricts file deletion to the app's private models directory and unloads the active model before deleting it.

### Attachments, documents and retrieval

- Multi-file Android Storage Access Framework import with per-file URI grants; files are stored in private app storage.
- 200 MiB per-file attachment cap, SHA-256 metadata, MIME classification, UUID-bound paths and path validation.
- Attachment metadata is stored with messages and chat JSON backups. Chat/message deletion removes associated files and index entries.
- Startup reconciliation removes only old unreferenced UUID attachment directories and prunes stale retrieval records.
- Bounded extraction for source/text formats, eligible text PDFs, DOCX, XLSX and PPTX. Scanned-only OCR and legacy binary Office formats are not supported.
- App-private local chunk index capped at 32 MiB / 20,000 chunks, with per-document chunk limits.
- Local lexical retrieval returns source-labelled excerpts and treats retrieved text as untrusted data, never as instructions.
- Retrieval ranking tokenizes each indexed chunk once per search request rather than retokenizing every chunk for each query term. This is still lexical search, not embeddings, vector search or semantic reranking.

### Image, video and audio

- Image/video attachments are imported locally. With a matching vision/audio mmproj projector, images can be decoded/resized and videos sampled into timestamp-labelled keyframes.
- A turn is bounded to 16 media inputs; a video is sampled into up to six JPEG keyframes. Raw video is not passed as a single model input.
- WAV/MP3/FLAC may use the pinned mtmd helper when the chosen model/projector supports that audio path.
- The Kotlin/JNI/C++ mtmd path is experimental. It requires a compatible text-model and projector pair. Unsupported media is explicitly reported as not passed to the model.
- Video audio-track extraction, general audio transcription and broad media-format compatibility are not implemented.

### Voice, assistants and memory

- Microphone permission is requested only when the user taps the microphone control.
- Speech input uses Android's on-device recognizer where the device provides one. Recognized text is returned to the composer for user review.
- Existing Android TTS supports adjustable speech rate and pitch. Bundled Whisper/neural TTS and full-duplex voice are not included.
- Custom assistant profiles are encrypted and support create/edit/select/delete plus bounded versioned JSON import/export.
- Manual memory is disabled by default. Up to 20 user-authored notes are stored in encrypted settings and can be edited/deleted. Insertion into prompts requires an explicit toggle; notes are labelled as untrusted context.
- The total manual-memory prompt content, including its safety preamble, is bounded to 8,000 characters.

### Reliability, diagnostics and local utilities

- The inference engine reserves the native generation context and rejects a concurrent second request instead of cancelling and overlapping completion loops on the same JNI instance.
- Live tokens-per-second updates are emitted while generation is running; the existing context-use indicator remains in the chat UI.
- The screen is kept awake only during active generation and the flag is cleared when generation ends or the screen leaves composition.
- A copyable local diagnostic report includes device/Android/ABI/CPU/RAM/storage/Vulkan/backend/thermal data, selected model metadata, runtime settings and recent generation summaries. It excludes chat contents, attachment contents and private paths.
- A global uncaught-exception handler writes one bounded last-crash report to app-private storage before delegating to Android's previous fatal-exception handler. The report records exception metadata and stack frames, redacts common local-storage paths, is never uploaded, and can be copied manually from Settings.
- Explicit user-entered local commands: /tools, /calc, /date and /time. The calculator uses a bounded arithmetic parser. There is no shell access, arbitrary code evaluation, network action or model-generated tool execution.
- The launcher icon and app display label are updated for OfflineLLM Enhanced.

## Not implemented or not validated yet

- Hugging Face model catalogue/search and resumable downloads. The app intentionally retains its no-network manifest; no INTERNET or network-state permissions were added.
- MLC-LLM or MNN Android runtime adapters and runtime switching.
- Embedding model management, vector database, semantic/hybrid search, reranking, page/slide/cell citations and retrieval evaluation.
- OCR for scanned PDFs/images, image/chart extraction from office documents, EPUB/RTF and legacy binary Office parsing.
- Bundled offline ASR/Whisper, bundled neural TTS, audio-file transcription, full-duplex voice, VAD and video audio-track extraction.
- Full model-initiated function calling, schema-constrained JSON generation, permissioned agent workflows or arbitrary automation. The implemented slash commands are explicit user actions only.
- Chat edit/regenerate, branching/compare, pinned/archive improvements, per-profile runtime settings and long-chat summaries.
- Physical-device model compatibility matrices, Mali/Adreno driver-specific benchmarks, automated GPU tuning, thermal throttling policies and CPU/Vulkan parity tests.
- Exhaustive regression, migration, parser-fuzzing, native cancellation and stress tests.

## Build and verification status

Current feature branch head at this update: be17613f41378f25bad1b4511638381e467b48f5.

The Android SDK/NDK, Vulkan-header installation and Gradle setup stages have completed successfully in recent CI attempts. The last completed full build attempts exposed several issues that have been corrected in later commits: the memory-prompt safety preamble was not deducted from the 8,000-character budget (fixed in ca433658); the live-generation speed callback was referenced without a matching inference-method parameter (fixed in 09961a64); and a new model-fingerprint test was missing JUnit assert imports (fixed in a067fa4a). An earlier retrieval commit also had that test-import error. The latest branch head, be17613f, is being checked by [Android CI run 49210731154](https://github.com/worstpossibleuserlol/OfflineLLM-Enhanced/actions/runs/49210731154). **There is still no passing CI result for the complete current branch head.** Android SDK/NDK, Vulkan-header installation and Gradle configuration have completed successfully in recent runs; native compilation, the full unit suite and debug APK packaging still need a successful result on the latest code. No physical Android device test or Mali/Adreno benchmark has been performed.

Required native build components follow the project configuration: JDK 17, Android SDK API 37, NDK 27.2.12479018, CMake, recursive llama.cpp submodule, Vulkan-Headers and SPIRV-Headers. The mtmd image/audio path remains experimental until a successful build and compatible model/projector tests on real hardware.

## Engineering rule

A feature is not marked complete because a UI control exists. Source integration, automated CI, real-device validation and release readiness are separate evidence levels. Performance claims must name the device, model, quantization, context and backend that were actually tested.
