# OfflineLLM Enhanced — implementation status

This is a development fork of jegly/OfflineLLM. The Kotlin / Jetpack Compose app, original chat interface, Room persistence and llama.cpp native runtime are retained. New functionality is wired into those existing layers rather than replacing the app UI.

## Implemented in this branch

### Existing upstream capabilities retained
- GGUF model import and model metadata.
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
- Pending attachments can be cleared; clearing also removes their local retrieval index entries.
- Image, video, audio, document and generic-file types are distinguished.

### Documents and local retrieval
- Plain text and source files: TXT, Markdown, CSV/TSV, JSON, XML, HTML, Kotlin/Java, Python, JavaScript/TypeScript, C/C++, Rust, Go, YAML, TOML, INI, Gradle, SQL, shell scripts and logs. Text sources are limited to 2 MiB per file.
- Text-based PDF extraction through com.tom-roush:pdfbox-android:2.0.27.0, limited to 40 MiB and 80 pages.
- DOCX, XLSX and PPTX text extraction from bounded Open XML ZIP entries. Archive size, entry count, XML size, sheet/slide count and resulting text are limited to reduce memory and ZIP-bomb risks.
- Legacy binary DOC/XLS/PPT files are not parsed. Scanned/image-only PDF OCR is not implemented.
- Extracted text is split into overlapping local chunks and indexed in an app-private JSON store. Lexical relevance scoring selects up to five source-labelled excerpts for a prompt.
- Retrieved excerpts are explicitly treated as untrusted source data, not instructions. This is lexical retrieval, not embedding-based semantic RAG or reranking.

### Image, video and audio inputs
- The app can import images and video files as attachments. When a matching vision-capable projector is installed, images are decoded and resized to JPEG with a maximum 1280-pixel edge.
- Video is sampled locally into up to six timestamp-labelled JPEG keyframes per video, with a maximum of 16 media inputs in one turn. Raw video is not sent directly to llama.cpp.
- WAV, MP3 and FLAC audio files can be passed to the pinned mtmd helper where the selected projector/model supports audio. Other audio types remain stored but are not sent to the model. Video audio-track extraction is not implemented.
- A matching .mmproj GGUF sidecar can be selected in Settings. It is copied into app-private storage, checked for GGUF magic, and its path is kept in encrypted settings.
- The Kotlin inference layer passes media descriptors through JNI. The native C++ layer initializes llama.cpp's pinned experimental mtmd context, tokenizes interleaved text/media input, evaluates the multimodal chunks, then continues sampling through the existing completion loop.
- The native CMake build requests the mtmd library from the exact llama.cpp submodule revision already pinned by the upstream project.
- A compatible text model and matching .mmproj sidecar are both required. Model support varies. Without a projector, the app reports that media was not actually supplied to the model; it does not claim to have seen or heard attachments.

### Voice
- Microphone input requests RECORD_AUDIO only when the microphone control is tapped.
- Speech recognition uses Android's on-device SpeechRecognizer on Android 12/API 31 or newer where an on-device recognition service is available. It does not silently fall back to a network recognizer.
- The recognized text is placed into the existing chat composer for review and sending.
- Existing Android system TTS is retained; speech rate and pitch are adjustable in Settings. Installed system voices/languages depend on the device's TTS engine.
- This is not continuous full-duplex voice chat. No bundled Whisper or neural TTS model is included, and audio-file transcription is not implemented.

### Assistant profiles and diagnostics
- Custom assistant profiles store a name and system prompt in the encrypted settings store.
- Profiles can be created, edited, selected and deleted from the existing Settings UI. New conversations retain the selected profile; existing conversations keep their original system-prompt selection.
- Local generation history stores recent observed tokens/second, duration, model identifier, backend and context usage.
- A device diagnostics helper reports SoC, ABI list, RAM, Vulkan availability, registered backend and thermal state. Its Mali recommendation deliberately treats CPU as the baseline until the exact device/backend is benchmarked.
- Settings displays the device report and recent generation measurements.

## Not implemented yet

These items remain future work; they must not be described as finished:
- MLC-LLM and MNN native Android runtime adapters.
- Hugging Face model catalogue/search/download queue and resumable remote downloads.
- LocalAI/OpenAI-compatible endpoint support. The upstream offline-first permission boundary is preserved; no Internet permission or network backend was added.
- Embedding model management, semantic vector retrieval, hybrid search, reranking and retrieval evaluation.
- OCR for scanned PDFs/images, plus broader archive/document formats and image/chart extraction from documents.
- Bundled offline ASR/TTS engines, continuous duplex voice, VAD, audio playback controls and video audio-track extraction.
- Persistent user memory, memory editor, import/export and automated conversation summarization.
- Full tool/function calling, structured JSON-schema decoding, safe tool execution UI and agent workflows.
- Advanced chat editing/branching/compare workflows, richer assistant customization and per-profile generation controls.
- GPU auto-tuning and device-specific Mali/Adreno performance profiles validated on physical phones.
- Regression suites for model compatibility, large-context memory pressure, thermal behaviour and native multimodal accuracy.

## Build and verification status

The code has been committed to the feature branch and source-level integration checks were performed against the pinned llama.cpp API. An Android/NDK build has not been verified. The fork's GitHub Actions API did not expose registered workflow runs in this session, and no physical-device test was run. Treat the multimodal mtmd integration as experimental until an Android build and real model + projector tests pass on CPU and Vulkan devices.

Required native toolchain follows the upstream project: Android SDK, NDK 27.2.12479018, CMake, the llama.cpp submodule and its Vulkan header dependencies. GPU acceleration, audio model support and memory use must be measured on actual hardware before being recommended as defaults.
