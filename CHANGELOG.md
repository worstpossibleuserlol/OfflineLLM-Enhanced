# Changelog

All entries describe this fork. Upstream release notes belong to [jegly/OfflineLLM](https://github.com/jegly/OfflineLLM). This file records source-level changes; it does not claim physical-device validation or release approval.

## Unreleased — release preparation

### Added or integrated in source

- Multi-file attachments through Android's Storage Access Framework, copied into app-private storage with bounded imports, SHA-256 metadata and cleanup policies.
- Image, video-keyframe and text-file attachment plumbing. Native image/audio understanding remains experimental and depends on a compatible llama.cpp mtmd model/projector pair.
- Bounded extraction for supported text/source files, PDFs and Open XML DOCX/XLSX/PPTX documents.
- Local scanned-PDF OCR and bounded Latin-script OCR for supported raster image attachments using on-device ML Kit. OCR extracts visible text; it is not general image captioning or object recognition.
- Private document chunk indexing, lexical retrieval and optional semantic/hybrid retrieval using user-imported ONNX embedding weights and vocabulary.
- Public Hugging Face GGUF catalogue search and a persistent 20-item download queue with partial-file continuation, ETag/Range validation, GGUF checks and SHA-256 verification when the Hub supplies a digest. Gated/private Hub repositories are not supported.
- Whisper.cpp transcription through Speech Studio and Sherpa-ONNX VITS neural TTS. Model/voice weights are imported by the user and are not bundled in the APK.
- Chat branching and edit/regenerate. Branches copy conversation history but do not duplicate attachment bytes; attachments referenced by a branch must be reattached.
- Grammar-constrained local function calling with a bounded JSON Schema subset, registered local tools and explicit user approval. Unsupported schema constructs fail closed; full JSON Schema draft compliance is not claimed.
- Encrypted assistant profiles and opt-in local memory notes with editing/deletion controls.
- Device diagnostics, bounded benchmark history and CSV export, local crash reports, and additional inference/model lifecycle protections.
- CI checks for debug unit tests and debug/release lint, APK builds, 16 KB native ELF alignment, APK ZIP alignment, package/native-library metadata and SHA-256 artifacts.
- Manual signed-release workflow with signature/metadata/alignment verification and a build manifest; it requires a persistent upload keystore provided through repository Actions secrets.

### Reliability and privacy improvements

- Generation rejects overlapping requests that would share one native inference context.
- Native load/generate/unload operations are serialized; Vulkan load failures can fall back to CPU.
- GGUF import uses staging, validation and safe publication to avoid overwriting an existing model.
- Local file, OCR, retrieval, transcription and synthesis processing does not call a cloud inference service.
- Network access is used only for user-initiated public Hugging Face catalogue searches and model downloads. It is not accurate to describe the entire app as having no Internet access.
- Local crash reports are bounded, are not uploaded automatically and exclude chat and attachment contents.
- Tool audit records outcomes only; they do not store tool prompts, arguments or results.

### Explicit limitations

- llama.cpp is the only integrated inference runtime. MLC-LLM and MNN package inspection is not MLC/MNN inference support; their native runtime adapters are not implemented.
- GGUF remains tied to llama.cpp. There is no supported cross-runtime selector.
- Experimental mtmd media handling has not been validated across physical devices or arbitrary model/projector combinations.
- Raster/PDF OCR is bounded and Latin-script only. It does not guarantee handwriting, poor-scan or non-Latin recognition.
- Semantic retrieval requires user-imported ONNX weights and vocabulary. Lexical retrieval remains available without them.
- Whisper and VITS model weights are user-imported; the APK does not bundle full model weights.
- Function calling supports only the explicitly documented schema subset and only registered, user-approved local functions.
- No published Mali/Adreno performance matrix or general speed-up claim is made without reproducible device/model/backend measurements.
- Full-duplex voice, VAD, video audio-track extraction, general media conversion, arbitrary shell execution and unrestricted agent automation are not implemented.

### Verification still required before release

- A green Android CI run for the exact release candidate commit, including debug and release test variants, lint, APK builds and package/alignment verification.
- A signed APK produced by the release workflow using the repository owner's persistent keystore secrets.
- Physical-device acceptance for install/upgrade, model lifecycle, offline behavior, download resume, documents/OCR, retrieval and imported speech models.
- Dependency/redistribution license review and confirmation that all required upstream and third-party notices ship with the release.
- Low-memory, storage-full, interrupted-download and repeated model-switch tests on physical hardware.

Do not treat source integration or a successful unsigned APK build as proof of release readiness.
