# OfflineLLM Enhanced — implementation status

This is a development fork of jegly/OfflineLLM. The Kotlin / Jetpack Compose app, original chat interface, Room persistence and llama.cpp native runtime are retained. New functionality is wired into those existing layers rather than replacing the app UI.

## Implemented in this branch

### Existing upstream capabilities retained

- GGUF model import and model metadata, including architecture, tensor count and SHA-256 fingerprint.
- llama.cpp text inference through the existing JNI layer.
- Existing CPU feature selection and optional Vulkan offload with CPU fallback.
- Context and sampling controls, chat history and model benchmarks.
- Theme/font customization, Markdown rendering, encrypted settings, biometric lock and chat backup/export/import.
- Android system Text-to-Speech read-aloud.

### Attachments and local files

- Multiple file selection through Android's Storage Access Framework picker.
- Per-file URI grants; no broad storage permission is requested.
- Files are copied into app-private storage with a 200 MiB per-file import ceiling, SHA-256 digest, MIME type, size and media classification.
- Attachment metadata is persisted on messages through a Room 1 to 2 migration and retained in chat JSON backups.
- Attachment file paths are bound to per-attachment UUID directories and validated before indexing, reading or deleting; deleting a message/chat clears its private files and retrieval chunks. Startup maintenance removes only unreferenced attachment folders older than 24 hours and reconciles the lexical index against saved message metadata.
- Settings chat export serializes the actual conversations and messages instead of an empty list.
- Pending attachment removal also removes local retrieval index entries. Switching chats clears the previous conversation's unsent attachments, and media preprocessing runs on an IO worker rather than the UI thread.
- Image, video, audio, document and generic-file types are distinguished.

### Documents and local retrieval

- Plain text and source files: TXT, Markdown, CSV/TSV, JSON, XML, HTML, Kotlin/Java, Python, JavaScript/TypeScript, C/C++, Rust, Go, YAML, TOML, INI, Gradle, SQL, shell scripts and logs. Text sources are limited to 2 MiB per file.
- Text-based PDF extraction through com.tom-roush:pdfbox-android:2.0.27.0, limited to 40 MiB and 80 pages.
- DOCX, XLSX and PPTX text extraction from bounded Open XML ZIP entries. Archive size, entry count, XML size, sheet/slide count and resulting text are limited to reduce memory and ZIP-bomb risks.
- Legacy binary DOC/XLS/PPT files are not parsed. Scanned/image-only PDF OCR is not implemented.
- Extracted text is split into overlapping local chunks and indexed in an app-private JSON store. The index is capped at 32 MiB / 20,000 chunks, with per-document chunk limits. Lexical relevance scoring selects up to five source-labelled excerpts for a prompt.
- Retrieved excerpts are explicitly treated as untrusted source data, not instructions. This is lexical retrieval, not embedding-based semantic RAG or reranking.

### Image, video and audio inputs

- Images and videos can be imported as attachments. When a matching vision-capable projector is installed, images are decoded and resized to JPEG with a maximum 1280-pixel edge. Temporary JPEG files are deleted after inference or when generation is rejected before it begins.
- Video is sampled locally into up to six timestamp-labelled JPEG keyframes per video, with a maximum of 16 media inputs in one turn. Raw video is not sent directly to llama.cpp. Partial keyframes are deleted if extraction fails.
- WAV, MP3 and FLAC audio files can be passed to the pinned mtmd helper where the selected projector/model supports audio. Other audio types remain stored but are not sent to the model. Video audio-track extraction is not implemented.
- A matching .mmproj GGUF sidecar can be selected in Settings. It is copied into app-private storage, checked for GGUF magic, and its path is kept in encrypted settings.
- The Kotlin inference layer passes media descriptors through JNI. The native C++ layer initializes the pinned experimental mtmd context, tokenizes interleaved text/media input, evaluates multimodal chunks, then continues sampling through the existing completion loop.
- A compatible text model and matching .mmproj sidecar are both required. Model support varies. Without a projector, the app reports that media was not actually supplied to the model.

### Voice

- Microphone input requests RECORD_AUDIO only when the microphone control is tapped.
- Speech recognition uses Android's on-device SpeechRecognizer on Android 12/API 31 or newer where an on-device recognition service is available. It does not silently fall back to a network recognizer.
- Recognized text is placed into the existing chat composer for review and sending.
- Existing Android system TTS is retained; speech rate and pitch are adjustable in Settings.
- This is not continuous full-duplex voice chat. No bundled Whisper or neural TTS model is included, and audio-file transcription is not implemented.

### Assistant profiles and diagnostics

- Custom assistant profiles store a name and system prompt in the encrypted settings store.
- Assistant profiles can be exported to and imported from a bounded versioned JSON archive. Import merges unique profiles and generates new IDs to avoid replacing profiles referenced by existing chats.
- Profiles can be created, edited, selected and deleted from the existing Settings UI. New conversations retain the selected profile; existing conversations keep their original system-prompt selection.
- Local generation history stores recent observed tokens/second, duration, model identifier, backend and context usage.
- A device diagnostics helper reports SoC, ABI list, RAM, Vulkan availability, registered backend and thermal state. Its Mali recommendation treats CPU as the baseline until the exact device/backend is benchmarked.
- Settings displays the device report and recent generation measurements.

## Not implemented yet

- MLC-LLM and MNN native Android runtime adapters.
- Hugging Face model catalogue/search/download queue and resumable remote downloads.
- LocalAI/OpenAI-compatible endpoint support. The offline-first permission boundary is preserved; no Internet permission or network backend was added.
- Embedding model management, semantic vector retrieval, hybrid search, reranking and retrieval evaluation.
- OCR for scanned PDFs/images, plus broader archive/document formats and image/chart extraction from documents.
- Bundled offline ASR/TTS engines, continuous duplex voice, VAD, audio playback controls and video audio-track extraction.
- Persistent user memory, memory editor, import/export and automated conversation summarization.
- Full tool/function calling, structured JSON-schema decoding, safe tool execution UI and agent workflows.
- Advanced chat editing/branching/compare workflows and per-profile generation controls.
- GPU auto-tuning and device-specific Mali/Adreno performance profiles validated on physical phones.
- Regression suites for model compatibility, large-context memory pressure, thermal behaviour and native multimodal accuracy.

## Build and verification status

The Android SDK/NDK setup and Gradle configuration now complete successfully. CI run 49203429396 passed the unit tests and debug APK build for commit 174f1561d7c8f788ff7f2cf96e020db9ecb98801. That verifies the app and features present at that commit, but does not cover the later attachment-path hardening, its new tests, or assistant-profile archive work.

The current branch head is 955fe0a2d18b56f1fe50a73e2bf9adadadebe05a. Its Android CI run is being used to verify the newer changes. No physical-device test or Mali/Adreno benchmark has been performed. The native mtmd path remains experimental until model/projector tests pass on real devices.

Required native toolchain follows upstream: Android SDK API 37, NDK 27.2.12479018, CMake, the llama.cpp submodule, Vulkan-Headers and SPIRV-Headers. Performance and memory claims must be measured on actual hardware.

## Latest build diagnosis

The Android SDK/toolchain setup now completes and Gradle reaches KSP. The first application build stops in Hilt because its transitive Kotlin metadata reader only accepts metadata through 2.4.0 while the project compiler emits 2.5.0. The KSP configuration now explicitly includes the matching `org.jetbrains.kotlin:kotlin-metadata-jvm:2.5.0` reader, following the Dagger/Hilt compatibility workaround. A fresh CI build is required to confirm the fix and reveal any subsequent Kotlin/native issues.


### Native metadata memory management

- GGUF metadata reads now own and release the native `gguf_context` through `Closeable`/`use`. Both model load and model registration close metadata contexts deterministically rather than leaking one context per read.


### Model library metadata

- The model table stores GGUF architecture, tensor count and SHA-256. Existing databases migrate from schema version 2 to 3 with defaults, preserving installed model records. New imports calculate SHA-256 during the original copy pass and read architecture/tensor metadata through a short-lived native GGUF context.


### User-controlled local memory

- Manual memory is disabled by default and stored in EncryptedSharedPreferences. Users can add, edit and delete up to 20 notes (60-character titles, 1,200-character note bodies and an 8,000-character total prompt context). Notes are inserted only when the explicit Settings toggle is enabled; no automatic extraction or cloud sync is performed. The prompt marks them as user-authored untrusted context rather than instructions.
