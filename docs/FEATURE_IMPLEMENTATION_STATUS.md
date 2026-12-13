# OfflineLLM Enhanced — feature status

This fork retains the original OfflineLLM Kotlin / Jetpack Compose application and llama.cpp runtime. Changes are additive and preserve the upstream app interface.

## Implemented in this change
- Multi-file selection with Android Storage Access Framework per-file URI grants, avoiding broad storage permissions.
- Bounded streaming copy into app-private storage with SHA-256, MIME type, size, display name and media classification.
- Attachment metadata persisted in chat messages through a Room 1→2 migration and included in chat JSON backups.
- Local extraction for TXT, Markdown, CSV/TSV, JSON, XML, HTML, source code, Gradle, YAML, TOML, INI, properties, SQL, shell scripts and logs; text files are capped at 2 MiB. Text-based PDFs are limited to 40 MiB and 80 pages. DOCX, XLSX and PPTX XML packages are parsed with ZIP entry, uncompressed-size, sheet and output limits.
- PDF text extraction uses the Android port of Apache PDFBox (`com.tom-roush:pdfbox-android:2.0.27.0`). Legacy binary DOC/XLS/PPT formats are not parsed.
- Local overlapping document chunks and lexical relevance ranking, with source-labelled excerpts supplied to the model prompt.
- Runtime microphone permission and Android on-device SpeechRecognizer. No network fallback is used when an on-device service is unavailable.
- Existing system TTS retained.
- Local generation history records observed throughput, elapsed time, context usage, model ID and backend report.
- Conservative SoC/ABI/RAM/Vulkan/GPU-backend/thermal diagnostics helper. Mali Vulkan is not assumed to be faster than CPU.
- No network permission is added; model assets, attachments, retrieval and generation remain local.

## Existing upstream features retained
GGUF model import and metadata, llama.cpp native inference, CPU feature-selected backends, optional Vulkan offload with CPU fallback, chat history, sampling controls, context settings, themes and fonts, encrypted settings, biometric lock, tamper detection, Markdown, system TTS and chat backup/export/import.

## Limitations — deliberately not marked complete
- The current JNI API is text-only. Images and videos can be selected and stored, but the model has not inspected pixels, frames or embedded audio. Real vision/video support requires wiring llama.cpp mtmd or another compatible multimodal runtime through CMake, JNI, Kotlin and model capability checks.
- Scanned/image-only PDF OCR is not implemented; PDFs with no text layer produce no extracted text. Legacy binary DOC/XLS/PPT files are not parsed.
- Voice input is available only where Android exposes an on-device speech recognizer. Audio-file transcription, duplex voice chat, VAD and bundled offline ASR/TTS engines are not included.
- MLC-LLM and MNN are not native runtime adapters in this change.
- No online model search/download or LocalAI network client is added; the upstream app deliberately excludes network permissions.
- RAG here is lexical retrieval, not embedding-based semantic search or reranking.
- No APK or device-performance claim is made until Android CI and physical device tests complete.

## Verification
The upstream build compiles llama.cpp and Vulkan shader components and requires Android SDK, NDK 27.2.12479018, CMake, llama.cpp submodule, Vulkan-Headers and SPIRV-Headers. CI is the compile authority; Mali/Adreno comparisons require physical devices.
