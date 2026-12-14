# OfflineLLM Enhanced — detailed roadmap

This roadmap separates source-integrated work from work that still needs native implementation, automated verification or physical-device testing.

## Status vocabulary

- **Inherited** — retained from upstream.
- **Implemented in source** — implementation exists in this fork.
- **Experimental** — implementation exists, but runtime/device compatibility is not fully verified.
- **Validation needed** — source exists; CI or real-device evidence is still required.
- **Planned** — not implemented.

## 1. App foundation and reliability

- [x] Preserve the upstream Jetpack Compose chat and settings UI.
- [x] Retain Room persistence, conversation history and llama.cpp JNI inference.
- [x] Keep encrypted settings and optional biometric lock.
- [x] Record bounded local crash diagnostics before delegating to Android's previous fatal handler.
- [x] Reject overlapping generation requests on the single native inference context.
- [x] Serialize native inference load, generation and unload lifecycle operations.
- [x] Serialize ONNX embedding calls against native session disposal.
- [x] Close an ONNX session when its imported model fails post-creation validation.
- [x] Catch C++ exceptions at JNI boundaries, reject invalid native handles and serialize native load/generate/unload operations.
- [x] Add bounded repeated-read stress coverage for model compatibility and hybrid retrieval.
- [ ] Add native lifecycle stress tests for rapid load/unload, cancellation and memory pressure.
- [ ] Add parser fuzzing, JNI boundary tests and Android instrumentation coverage.
- [ ] Add dependency/license scanning and reproducible signed-release provenance.

**Acceptance:** no overlapping use/free of native model/session state; crash reports remain local and bounded.

## 2. Model catalogue and GGUF management

- [x] Local GGUF import, model metadata, SHA-256 fingerprints and duplicate detection.
- [x] Public Hugging Face GGUF catalogue and repository/file listing.
- [x] Explicit public GGUF downloads with pause/resume partial files, ETag/Range continuation and integrity checks.
- [x] Gated repositories are clearly marked and not presented as anonymously downloadable.
- [ ] Hugging Face authentication for private/gated repositories, with secure token storage and explicit scope review.
- [ ] Model tags, favourites, collections and sidecar association.
- [ ] Model profiles for context, threads, GPU layers and KV cache.
- [x] Bounded persistent 20-item download queue with restart-safe partial-download resumption and idempotent model registration.
- [x] Serialize downloads through one active queue worker; pause and resume preserve queued metadata and partial bytes.
- [ ] User-visible storage budget management and optional safe parallel downloads.
- [ ] Expanded GGUF parser validation and model-format compatibility fixtures.

**Acceptance:** an interrupted download cannot be registered as a valid model; only verified complete files are promoted.

## 3. Runtime architecture and acceleration

- [x] Preserve ARM CPU feature dispatch and optional Vulkan llama.cpp backend.
- [x] Retry model loading on CPU after GPU-load failure.
- [x] Record backend and device metadata with generation/benchmark history.
- [x] Record Android release/API level and detected Vulkan feature version in on-device benchmark history.
- [x] Capture Vulkan physical-device name, vendor/device IDs and raw driverVersion metadata in benchmark history.
- [ ] Publish a reproducible Mali/Adreno device matrix with measured performance and decoded vendor driver versions.
- [ ] Integrate MLC-LLM as a real Android inference backend with a supported model import/convert path.
- [ ] Integrate MNN as a real Android inference backend with operator/model-format compatibility reporting.
- [ ] Introduce a runtime adapter contract only alongside working load/generate/cancel/unload implementations.
- [ ] Implement runtime selection, model-to-runtime compatibility checks and migration of runtime-specific settings.
- [ ] Add per-backend parity tests for streaming, sampling, cancellation and structured output.
- [ ] Add backend failure classification and safe fallback without reusing a failed native context.

**Acceptance:** a backend is offered only when its native library builds, the model is supported, and smoke tests demonstrate load, inference, cancellation and cleanup.

## 4. Mali/Adreno profiling and benchmarks

- [x] Collect device ABI, CPU, memory, Vulkan/backend and thermal metadata.
- [x] Store bounded benchmark history.
- [x] Provide conservative model-fit and context/thread guidance.
- [ ] Collect reproducible Mali and Adreno per-device benchmark results.
- [ ] Record GPU driver version, measured memory and detailed thermal samples alongside the now-recorded Android/API, Vulkan, SoC, model, context and backend metadata.
- [ ] Add cold/warm load, prompt processing, generation and sustained thermal test profiles.
- [ ] Add benchmark comparison/export and regression detection.
- [ ] Add Mali/Adreno CPU-vs-Vulkan parity and crash regression coverage.

**Acceptance:** no performance ranking or compatibility label without measurements from the identified device and settings.

## 5. Attachments, documents, OCR and RAG

- [x] Multi-file Storage Access Framework import into private app storage.
- [x] Bounded text/source, PDF, DOCX, XLSX and PPTX extraction.
- [x] Local scanned-PDF OCR through PdfRenderer and ML Kit Latin recognition (12-page/1440-pixel/30-second bounds).
- [x] Overlapping text chunks and source-labelled retrieval excerpts.
- [x] Bounded local lexical retrieval.
- [x] User-imported ONNX sentence embedding model and vocabulary support.
- [x] Hybrid semantic and lexical retrieval.
- [x] Index rebuild and local semantic embedding lifecycle management.
- [ ] Persistent vector-store migration beyond the bounded JSON chunk index.
- [ ] Local reranking and retrieval/citation quality evaluation.
- [ ] Page, slide, sheet and cell-level citations.
- [ ] EPUB/RTF and legacy binary Office support after parser/security review.
- [x] Bounded Latin-script OCR for PNG/JPG/JPEG/WebP/GIF image attachments with byte, pixel, render-edge, timeout and output limits.
- [ ] Broader multilingual OCR model selection and non-Latin handwriting support.
- [ ] Knowledge-base export/restore and corruption recovery.

**Acceptance:** extraction limits and OCR language limitations are visible; retrieved content remains untrusted input and cites its source.

## 6. Voice and multimodal

- [x] Android on-device microphone recognition where supported.
- [x] Whisper.cpp native runtime integration through Speech Studio.
- [x] Sherpa-ONNX VITS neural TTS integration.
- [x] Bounded WAV recording/import and local transcription/synthesis workflows.
- [ ] Bundle or provision named Whisper/VITS model weights with explicit storage/license review; currently weights are user-imported.
- [ ] Add language/model compatibility discovery and voice management.
- [ ] Add VAD, push-to-talk interruption and full-duplex voice after latency and battery testing.
- [x] Experimental llama.cpp mtmd image/audio path and sampled video keyframes.
- [ ] Validate exact model/projector combinations and native cancellation on physical devices.
- [ ] Video audio-track extraction and robust audio resampling.

**Acceptance:** offline speech features never silently fall back to cloud services; model weights are clearly distinguished from bundled runtime code.

## 7. Chat and structured tools

- [x] Branch a conversation at a selected message.
- [x] Edit a user message and regenerate that turn and subsequent history.
- [x] Require reattachment of original files when branching histories with attachments.
- [x] Grammar-constrained function-call output with JSON parsing and validation.
- [x] Bounded JSON Schema subset with fail-closed handling for unsupported keywords.
- [x] Whitelisted local tools and user approval before execution.
- [x] Add bounded finite numeric ranges, object property-count limits, typed additional-property validation and unique-array validation with regression tests.
- [ ] Broaden schema support beyond the current bounded subset only with matching grammar and validator tests.
- [x] Bounded local audit of tool approvals/outcomes without storing arguments or results.
- [ ] Add visible timeouts, cancellation and recovery.
- [ ] Add response alternatives/compare mode, chat folders, pins and archive.
- [ ] Add per-chat runtime settings and long-chat summaries.

**Acceptance:** model output alone never authorizes side effects; unsupported schemas must fail closed.

## 8. Privacy and release engineering

- [x] Keep local inference and local document/voice processing on-device.
- [x] Declare INTERNET only for explicit public Hugging Face catalogue searches/downloads.
- [x] Store model downloads, attachments, retrieval data and crash reports in app-private storage.
- [x] Avoid automatic crash uploads and telemetry uploads.
- [ ] Add instrumented migration tests across supported Android versions.
- [ ] Add offline-runtime tests with network disabled.
- [ ] Add memory/thermal tests on low-, mid- and high-tier devices.
- [x] Configure CI to run debug/release JVM tests and lint, build debug/Android-test/unsigned minified release APKs, check all arm64 shared-library ELF LOAD alignments for 16 KB pages, verify APK ZIP alignment/package metadata/native ABI libraries, and upload APK artifacts with SHA-256 checksums.
- [x] Add a signed-release workflow that runs release tests/lint, requires a persistent upload keystore, verifies the signed APK signature, package metadata, 16 KB ELF page alignment and APK alignment, and publishes a build manifest and checksum to a draft release.
- [ ] Configure the four required GitHub Actions signing secrets and produce a signed draft release.
- [ ] Add dependency/license scanning and stronger reproducible-build provenance.
- [ ] Publish tested runtime/model/device compatibility tables.

**Acceptance:** network activity is limited to a user-initiated feature; no model inference or document processing is sent to a cloud service.

## Explicitly out of scope without separate review

- Always-on microphone or hidden background recording.
- Silent cloud inference.
- Arbitrary model-generated shell/code execution.
- GPU forcing based only on Mali/Adreno branding.
- Claims about untested models, projectors, devices or drivers.
