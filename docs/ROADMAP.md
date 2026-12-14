# OfflineLLM Enhanced — detailed roadmap

This is the working backlog for the fork. It is intentionally broader than the current implementation. A planned item is not a completed feature.

## Status vocabulary

- **Inherited** — already present in upstream.
- **Implemented in source** — code exists in this fork, but may still need Android build and device verification.
- **Experimental** — integration exists but compatibility/runtime behaviour is not verified.
- **Planned** — not implemented.
- **Blocked** — depends on native work or a compatibility decision.

## 1. App foundation

- [x] Preserve upstream Jetpack Compose chat and settings.
- [x] Keep the upstream screen layout while applying OfflineLLM Enhanced branding and an adaptive monochrome launcher layer.
- [x] Keep Room database and conversation history.
- [x] Keep llama.cpp JNI inference runtime.
- [x] Keep encrypted settings and optional biometric lock.
- [ ] Room migration tests for every schema version.
- [ ] Conversation export/import round-trip tests.
- [ ] Model load/unload lifecycle tests.
- [x] Reject overlapping generation requests before they share the native completion context.
- [ ] Cancellation and repeated-load stress tests.
- [x] Record a bounded, local-only last-crash report before delegating to Android's default fatal handler.
- [ ] Startup and native-load crash diagnostics.
- [ ] Dependency and licence inventory automation.

**Acceptance:** existing chats migrate safely and baseline text generation remains functional.

## 2. Model library and GGUF management

- [x] Expose GGUF architecture, tensor count and SHA-256 fingerprint in the existing model library.
- [ ] Local model library with architecture, quantization, size and path.
- [ ] Model tags, favourites and collections.
- [x] Reject duplicate imports using validated SHA-256 fingerprints.
- [ ] Resumable import with progress, pause and cancel.
- [x] Free-space checks before large imports.
- [ ] Sidecar association and compatibility metadata.
- [ ] Model profiles for context, threads, GPU layers and KV cache.
- [x] Safe model removal that unloads the active model and restricts deletion to the app's model directory.
- [ ] Storage usage reporting.
- [ ] GGUF malformed-file validation.
- [ ] User-configurable storage budgets.
- [ ] Small known-good model startup fixtures.

**Acceptance:** imports are atomic; incomplete files are never registered as valid models.

## 3. Hardware and runtime optimization

- [x] Preserve ARM CPU kernel dispatch.
- [x] Preserve opt-in Vulkan offload and CPU fallback.
- [x] Add SoC, ABI, RAM, Vulkan and thermal diagnostics.
- [ ] Mali/Adreno driver reporting with confidence levels.
- [ ] Per-model CPU/Vulkan benchmark profiles.
- [x] Conservative model-file/RAM estimate with explicit limits (not an architecture-aware KV-cache estimator).
- [x] Applyable context suggestions from available RAM and model context metadata.
- [ ] Thermal warnings and workload throttling.
- [ ] Battery-aware inference options.
- [ ] CPU/Vulkan/hybrid comparison reports.
- [ ] Performance history graphs and export.
- [ ] Backend failure classification and CPU rollback.
- [ ] Driver-specific regression tracking.
- [x] Show a conservative model-fit estimate and applyable context/thread suggestions in Settings.

**Acceptance:** recommendations come from the exact device/backend measurements. GPU acceleration is never forced by GPU name alone.

## 4. Attachments and local files

- [x] Multi-file Storage Access Framework picker.
- [x] Per-file grants rather than broad storage permission.
- [x] Bounded private copy, MIME classification and SHA-256.
- [x] Message attachment metadata in Room.
- [x] JSON chat backup metadata.
- [ ] Richer previews and processing state.
- [ ] Image thumbnails and video preview frames.
- [ ] Audio metadata and duration.
- [ ] Retry/remove individual attachments.
- [ ] Per-chat attachment manager.
- [ ] Secure deletion and orphan cleanup tests.
- [ ] Large-file import queue.
- [ ] Preflight format and size diagnostics.
- [ ] User-configurable file size limits.

**Acceptance:** unsupported and skipped files are clearly identified, and removal cleans up related index entries.

## 5. Documents and retrieval

- [x] Bounded plain-text and source extraction.
- [x] Text extraction from eligible PDFs.
- [x] DOCX, XLSX and PPTX Open XML extraction.
- [x] Overlapping document chunks.
- [x] Local lexical ranking and source-labelled excerpts.
- [x] Tokenize each indexed chunk once per retrieval request to reduce repeated CPU work.
- [x] Retrieved text treated as untrusted content.
- [ ] Offline OCR for scanned PDFs.
- [ ] Legacy binary Office support, subject to safe parser selection.
- [ ] EPUB, RTF and archive imports with strict limits.
- [ ] Page, slide, sheet and cell citations.
- [ ] Document include/exclude filters.
- [ ] Local embedding model support.
- [ ] Persistent vector search.
- [ ] Hybrid lexical + vector search.
- [ ] Optional local reranking.
- [ ] Index versioning, rebuild and corruption recovery.
- [ ] Knowledge-base backup and restore.
- [ ] Retrieval and citation evaluation fixtures.
- [x] Cap the lexical index size and per-document chunk count to bound local storage and memory.

**Acceptance:** answers cite source files and locations where available; unsupported and scanned-only documents are reported honestly.

## 6. Image, video and audio

- [x] .mmproj sidecar import and GGUF magic check.
- [x] Pass sidecar path through model loading.
- [x] Kotlin media-input descriptor.
- [x] Bounded image decode and resize.
- [x] Timestamp-labelled video keyframes.
- [x] Native mtmd context and JNI media entry point in source.
- [x] Per-turn media input limit.
- [ ] Verify Android CMake build of mtmd target.
- [ ] Test supported vision models and matching projectors.
- [ ] Test EXIF, orientation, alpha and extreme aspect ratios.
- [ ] Multi-image comparison tests.
- [ ] Configurable video sampling and scene-change sampling.
- [ ] Subtitle ingestion and timestamp-aware summaries.
- [ ] Video audio-track extraction.
- [ ] Audio format probing and sample-rate conversion.
- [ ] Per-model audio capability tests.
- [ ] Context/token budgeting for high-resolution media.
- [ ] Capability detection before enabling controls.
- [ ] Native cancellation and progress callbacks.
- [ ] CPU/Vulkan multimodal memory and thermal tests.

**Acceptance:** only compatible model/projector pairs enable media inference; text-only chats remain stable; outputs are checked against known fixtures.

## 7. Voice experience

- [x] Microphone permission requested on demand.
- [x] Android on-device speech recognition when available.
- [x] Transcription returned to the composer for review.
- [x] TTS rate and pitch controls.
- [ ] Clear listening, processing and error states.
- [ ] Push-to-talk and interruption.
- [ ] Optional partial transcription.
- [ ] Language selection and recognizer capability checks.
- [ ] Offline voice engine discovery.
- [ ] Evaluate bundled offline ASR cost and compatibility.
- [ ] Evaluate bundled neural TTS and selectable voices.
- [ ] Audio-file transcription.
- [ ] Read-aloud queue, pause, resume and stop.
- [ ] Voice latency, memory and battery benchmarks.
- [ ] Full-duplex voice after capability validation.

**Acceptance:** speech remains opt-in and has no silent online fallback.

## 8. Assistants, chat and personalization

- [x] Encrypted custom assistant profiles.
- [x] Create, edit, select and delete profiles.
- [x] New conversations retain selected profile.
- [ ] Per-profile model and generation settings.
- [x] Versioned JSON profile import/export with bounds and duplicate detection.
- [ ] Profile duplication.
- [ ] Optional assistant avatar and colour.
- [ ] Chat pin/archive improvements.
- [ ] Edit-and-regenerate with clear history semantics.
- [ ] Response branching and compare mode.
- [ ] Prompt templates and reusable snippets.
- [ ] Per-chat temporary system prompt overrides.
- [ ] Per-message token/context usage details.
- [ ] Conversation search filters and export selection.
- [x] User-authored local memory notes with opt-in prompt insertion, encrypted storage, edit/delete and strict context limits.
- [ ] User-controlled long-chat summaries.
- [x] Memory review/edit/delete before persistent memory is introduced.

**Acceptance:** profile and memory changes are inspectable, reversible and correctly scoped.

## 9. Structured outputs, tools and workflows

- [ ] JSON mode with strict parser validation.
- [ ] Schema-constrained decoding where supported.
- [ ] Tool/function-call data structures.
- [ ] Tool registry with schemas and permissions.
- [ ] Explicit user approval before side effects.
- [x] Explicit /calc command using a bounded arithmetic parser.
- [ ] Local file and document lookup tools.
- [x] Explicit /date and /time local utility commands.
- [ ] Tool-call transcript and audit history.
- [ ] Timeouts, cancellation and recovery.
- [ ] Safe multi-step workflow limits.
- [x] Keep initial local tools user-invoked; no model-generated command execution.
- [ ] Optional local HTTP endpoint after security review.
- [ ] Local OpenAI-compatible API as explicit opt-in only.

**Acceptance:** model output alone never authorizes a side effect. Every tool has scope, approval, timeout and visible results.

## 10. Privacy, diagnostics and release engineering

- [x] No INTERNET, ACCESS_NETWORK_STATE or ACCESS_WIFI_STATE permission in app manifest.
- [x] New content stored in app-private directories.
- [x] Local generation diagnostics.
- [x] Copyable diagnostics report excluding chat and attachment content.
- [x] Copy the last fatal-crash report manually from Settings.
- [x] Live generation throughput feedback and keep-screen-on only while generating.
- [x] Implementation status documentation.
- [ ] Room migration tests.
- [ ] Parser fuzzing and ZIP-bomb fixtures.
- [ ] JNI boundary tests.
- [ ] Model/projector compatibility matrix.
- [ ] CPU/Vulkan parity tests.
- [ ] Physical-device thermal, RAM and battery tests.
- [ ] Offline network-denial tests.
- [ ] Dependency and licence scanning.
- [ ] Reproducible release build instructions.
- [ ] APK signature and SHA-256 workflow.
- [ ] Release provenance and build environment details.
- [ ] Upgrade tests across Android API 33+.

**Acceptance:** builds are reproducible, tests are visible and compatibility claims refer to tested devices.

## Explicitly out of scope without separate approval

- Always-on microphones or background recording.
- Silent network access or hidden cloud inference.
- Automatic execution of arbitrary model-generated shell/code.
- GPU forcing based only on Mali/Adreno model names.
- Claims that unsupported formats or untested model/projector pairs are understood.
