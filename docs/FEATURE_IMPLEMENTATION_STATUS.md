# OfflineLLM Enhanced — implementation status

This document reports what exists in the Android source tree, what is experimental, and what still needs implementation or device verification. A source file or UI control alone is not evidence of a verified release feature.

## Implemented in source

### Core app and inference
- The upstream Jetpack Compose Android application, Room persistence, conversation history and llama.cpp JNI inference engine are retained.
- GGUF import, metadata inspection, SHA-256 fingerprinting, duplicate detection, model selection and safe model removal are implemented.
- ARM CPU feature dispatch and optional Vulkan offload are present, with CPU fallback on GPU-load failure.
- Sampling/context controls, streaming chat, local generation history, encrypted settings and optional biometric lock remain available.
- Device diagnostics report ABI, CPU/RAM/storage, Vulkan/backend and thermal information.

### Hugging Face catalogue and resumable GGUF downloads
- The app has a public Hugging Face Hub catalogue for GGUF repositories, with repository search, download/like metadata, gated-repository indication and GGUF file listing.
- Public GGUF downloads are explicit and stored in app-private model storage.
- A bounded 20-item queue persists repository/file metadata and resumes after app restart; partial bytes remain in app-private storage.
- Interrupted downloads retain a partial `.part` file and ETag; a later download sends HTTP Range/If-Range requests and checks Content-Range before appending.
- Completed files are checked for GGUF magic and, when supplied by the Hub, SHA-256 before being promoted to the model directory.
- Catalogue requests are not made automatically on screen open; search and download network activity begins only after explicit user action.
- Gated repositories and authenticated/private Hugging Face access are not supported by this catalogue.
- The manifest declares INTERNET only for explicit Hugging Face searches/downloads. Core model inference, OCR, semantic embedding, retrieval and local speech processing do not require a cloud inference service.

### Documents, OCR and retrieval
- Bounded extraction supports plain text/source formats, eligible PDFs and Open XML DOCX/XLSX/PPTX documents.
- Scanned/image-only PDFs receive a local OCR fallback using Android PdfRenderer and the ML Kit Latin text recognizer.
- Raster image attachments (PNG, JPG/JPEG, WebP and GIF) receive a separate on-device ML Kit Latin OCR pass when the source is at most 20 MiB and 100 megapixels; the decoded bitmap is downscaled to a 1440-pixel maximum edge, recognition is limited to 30 seconds, and indexed OCR output is capped at 20,000 characters per image. This extracts visible text only, not scene/object understanding; vision understanding still requires a compatible model and matching .mmproj projector.
- OCR is deliberately bounded: up to 12 scanned pages per PDF, 1440-pixel maximum rendered edge and a 30-second per-page recognizer wait.
- Documents are split into overlapping chunks in an app-private index capped at 32 MiB and 20,000 chunks.
- Local lexical ranking is available even without an embedding model.
- Optional semantic retrieval uses a user-imported ONNX sentence-embedding model and WordPiece vocabulary. The hybrid retriever combines the semantic representation with local lexical features and returns source-labelled excerpts.
- Semantic weights are not downloaded automatically. The ONNX model and vocab must be imported by the user.
- This is a bounded local JSON chunk index, not a separate production vector-database service. Local reranking/evaluation and rich page/slide/cell citations are not complete.
- Image OCR and scanned-PDF OCR are separate bounded paths. Image OCR recognizes visible Latin-script text from supported raster attachments only; it is not general-purpose image captioning and does not replace a vision projector.

### Speech and voice
- The Whisper.cpp native runtime is included through the project's native build/submodule and exposed through Speech Studio.
- Whisper model weights are imported by the user; they are not embedded in the APK.
- Sherpa-ONNX VITS neural TTS is integrated in Speech Studio. The user imports a compatible ONNX voice folder containing model.onnx and tokens.txt, with optional lexicon.txt. Voice weights are not bundled in the APK.
- The chat microphone uses Android's on-device speech recognizer when the device provides one; otherwise the app reports that no offline recognizer is available.
- Full-duplex voice, VAD, video audio-track extraction and broad audio-format conversion are not implemented.

### Structured function calling and local tools
- Function-call decoding uses llama.cpp grammar-constrained output plus JSON parsing/validation.
- The currently supported JSON Schema subset includes bounded objects and arrays, strings, booleans, null, enum and const constraints, plus finite integer-valued numeric ranges constrained to at most 128 literal alternatives. Object property-count limits, typed additional properties in post-generation validation, and unique array items are also checked.
- Grammar constraints and post-generation validation are deliberately separate. Unsupported constructs (including arbitrary patterns, formats, unions/conditionals, fractional or open-ended numeric ranges, and general-purpose JSON Schema features) fail closed rather than silently weakening the grammar. This is not full JSON Schema draft compliance.
- Only registered local functions are available, and the chat flow requires user approval before a function runs. This is not arbitrary shell, code execution or unrestricted agent automation.
- Explicit /calc, /date, /time and /tools commands remain available.

### Chat management
- Chat branching creates a separate conversation containing history through the selected message.
- Edit-and-regenerate removes the edited user turn and all later turns, reloads the conversation context and resubmits the edited text.
- Branches deliberately do not duplicate attachment bytes. A visible note is added where the copied history referenced attachments, and users must reattach those files in the branch.
- Chat export/import, conversation search, assistant profiles and opt-in user-authored local memory are implemented.

### Self-Evaluation-Training (SET)
- Settings includes an enable switch and a configurable Studio with separate question-generator, target and judge GGUF model selectors.
- The target model receives each generated question in a fresh native context before the reference answer is exposed. A separate judge context evaluates the answer against the generated rubric; missed questions show a correction and are retried before progression.
- Topic, difficulty, question format, question count, retry limit (including unlimited), grading strictness, generation temperature and custom instructions are configurable and persisted.
- Session checkpoints preserve the current question, previous attempts and passed-question count. Passed records are stored privately and export to messages-style JSONL for a separate SFT pipeline.
- SET does not fine-tune model weights or run LoRA on Android. Generated answer keys and model-based grading require human review; the judge is not independent if it is configured to the same model as the target.
- SET reuses the existing llama.cpp JNI inference path one model at a time; no second runtime is bundled.

### GPU benchmarks and device diagnostics
- Settings includes an explicit on-device benchmark action. It runs the currently loaded model with a 128-token prompt, 32 generated tokens and two repetitions, then stores manufacturer/device, SoC, Android release/API level, detected Vulkan feature version, enumerated Vulkan physical-device name, vendor/device IDs and raw vendor-specific driverVersion value, GPU label, backend and model metadata.
- The bounded history store keeps up to 40 records in app-private storage. CSV export quotes fields, preserves embedded newlines and neutralizes spreadsheet-formula-leading cells. Mali/Adreno-aware compatibility advice and benchmark-history policies have unit tests.
- This is per-device measurement infrastructure, not a verified cross-device performance database. Raw Vulkan driver identifiers are captured when the Vulkan loader can enumerate physical devices; the numeric driverVersion is not decoded into a human version because its encoding is vendor-specific. No published Mali/Adreno SKU matrix or claims of faster inference are made without measurements on the named device, model, quantization, context and backend.
- Vulkan availability alone is not treated as proof that Vulkan is faster.

### Reliability and tests
- Generation reserves the single native context and rejects overlapping generation requests.
- Native inference load/generate/unload operations are serialized; GPU model-load failure can retry on CPU.
- JNI entry points convert C++ exceptions into Java exceptions before they cross the JNI boundary; native handles are checked, and duplicate/empty model handles are rejected by the Kotlin wrapper.
- MLC package inspection restricts model-library identifiers to bounded plain names; empty MLC/MNN weight files are rejected.
- A bounded local crash report is written before Android's previous uncaught-exception handler is invoked. Reports include app version, Android/device and bounded exception metadata, are not uploaded automatically and exclude chat/attachment bodies.
- Semantic embedding operations now share a lifecycle lock with ONNX session disposal, avoiding teardown of an ONNX native session while an embedding call is in flight.
- Failed ONNX session validation closes the just-created native session before reporting the invalid model.
- ONNX output tensor dimensions are checked as positive bounded values before buffer indexing/allocation.
- Automated tests cover Hugging Face metadata parsing, JSON Schema grammar/validation, ONNX tokenizer/vector behavior, migration contracts, attachment path/cleanup policies, image OCR byte/pixel/sampling policy, benchmark policy/export, atomic file replacement, neural TTS model validation, local hybrid-retrieval stress and model compatibility stress, queue registration/idempotence, tool-audit privacy bounds and MLC/MNN package validation.
- A deterministic interrupted-download/resume regression test verifies Range/If-Range continuation and final integrity checks. The local tool audit stores bounded outcomes only, not prompts, arguments, results, attachment contents or paths.
- Voice output replacement keeps the previous validated WAV until the newly synthesized WAV is complete and atomically published.

## Not implemented or still requiring validation

- **On-device model fine-tuning:** not implemented. SET produces reviewed JSONL training examples only; it does not modify GGUF weights or run LoRA/QLoRA.
- **MLC-LLM runtime integration:** not implemented. MLC package layouts can be recognized/validated, but the app cannot load them; the Android runtime and model-specific compiled libraries are absent.
- **MNN runtime integration:** not implemented. MNN package layouts can be recognized/validated, but the native runtime and JNI adapter are absent.
- **Complete JSON Schema compliance:** not implemented; see the bounded supported subset above.
- **Physical-device Mali/Adreno benchmark matrix:** not collected. Device telemetry and benchmark history infrastructure do not constitute measured results.
- **Runtime switching across llama.cpp, MLC-LLM and MNN:** not implemented.
- Whisper and neural TTS model weights are user-imported, not preloaded into the APK. A successful Android build does not prove every model/voice works on every phone.
- Room migration contract tests and bounded stress tests exist, but no exhaustive Android-version/device migration sweep, parser fuzzing campaign, native race detector, or physical-device thermal/low-memory stress campaign has been completed.
- The experimental llama.cpp mtmd image/audio path still requires matching model/projector testing on physical devices.
- OCR quality is not claimed for handwriting, non-Latin scripts, poor scans or PDFs beyond the page/render limits.
- CI runs debug and release JVM unit tests plus Android lint, builds debug, Android-test and unsigned/minified release APKs, checks 16 KB ELF LOAD alignment for every packaged arm64 shared library, verifies APK ZIP alignment, package metadata and required native libraries, and uploads APKs plus SHA-256 checksums. The manual Release workflow also runs release tests/lint and verifies the signed APK signature, package metadata, ZIP/ELF page alignment and required runtime libraries before creating a draft with a SHA-256 file and build manifest. It requires a persistent signing keystore from four GitHub Actions secrets; the repository owner must configure those secrets before a signed draft can be produced. CI's unsigned release build does not replace instrumented tests on arm64 hardware or real-model inference tests.

## Current crash/build work

The branch previously failed CI for two concrete reasons:
1. Nullable ONNX output dimensions were passed into APIs expecting validated non-null integers.
2. Sherpa-ONNX and the ONNX Runtime Android dependency contributed duplicate `libonnxruntime.so` paths during APK merge.

The branch now validates output dimensions, closes partially initialized ONNX sessions on validation failure, serializes semantic embedding against session close, selects one packaged ONNX Runtime native library, and uses the published ONNX Runtime Android 1.28.0 Maven binding (the 1.28.2 coordinate was not published to the configured Maven repositories).

See the live CI workflow for the latest pass/fail result:
- [Android CI](https://github.com/worstpossibleuserlol/OfflineLLM-Enhanced/actions/workflows/android-ci.yml?query=branch%3Afeature%2Foffline-multimodal-voice-rag)
- [Latest reliability commit 13b5d20](https://github.com/worstpossibleuserlol/OfflineLLM-Enhanced/commit/13b5d206bf378381ef24fc2bafd97a7c3d66ccca)

## Recent reliability additions

- Shared RAG-index mutations are serialized across Chat and Settings instances.
- RAG snapshots are staged beside the destination and published atomically instead of truncating the live index on fallback.
- Neural TTS stages a complete WAV before replacing an older output.
- Benchmark history supports CSV export and backwards-compatible metadata fields.
- Local tool execution has a bounded audit of approved, denied and failed/successful outcomes; it excludes tool arguments and returned data.

## Engineering rule

A feature is not marked complete because a screen or interface exists. Source integration, automated CI, real-device validation and release readiness are different evidence levels. Performance and compatibility claims must name the hardware, driver, model, quantization, context and backend that were actually tested.
