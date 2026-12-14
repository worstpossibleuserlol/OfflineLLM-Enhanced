# Release-readiness checklist

This checklist distinguishes source implementation, successful builds and real-device release validation.

## Current blockers

- [ ] MLC-LLM Android runtime and at least one model-specific compiled library; tested load, stream, cancel and unload adapter.
- [ ] MNN Android native runtime and JNI adapter; tested load, stream, cancel and unload path.
- [ ] Runtime selector offers only installed and validated engines; GGUF remains llama.cpp-only.
- [ ] Physical-device tests for each advertised runtime/model pair, including repeated turns, cancellation and cleanup.
- [ ] Validate exact mtmd text-model/projector pairs on supported arm64 devices.
- [ ] Run native lifecycle and Room migration instrumentation tests on arm64 hardware.
- [ ] Collect reproducible Mali/Adreno results with model hash, quantization, context, SoC, Android, backend, thermal state and driver details.
- [ ] Run long thermal, low-memory, storage-full, interrupted-download, app-restart and rapid model-switch tests.
- [ ] Complete dependency and license review for native runtimes, OCR, ONNX, Sherpa-ONNX and Whisper.cpp.
- [ ] Produce signed release artifacts with controlled signing, checksums and build provenance.

## Automated checks

- [ ] Latest Android CI run for the exact release commit is green.
- [ ] JVM unit tests, debug APK and unsigned release APK all build successfully.
- [ ] APK package ID and expected arm64 JNI libraries are verified.
- [ ] Manifest/network review confirms no activity beyond explicit public Hub search/download.
- [ ] Migration, attachment cleanup, download resume and offline behavior tests pass.

## Manual acceptance

- [ ] Upgrade without losing chats, models or attachments.
- [ ] Import, load, chat, stop, unload and delete GGUF models.
- [ ] Check CPU baseline, Vulkan separately and CPU fallback after a GPU-load failure.
- [ ] Verify download queue persistence and resume across process termination.
- [ ] Verify supported document extraction, scanned-PDF OCR bounds and source labels.
- [ ] Verify imported ONNX semantic embeddings and lexical fallback after model removal.
- [ ] Verify Whisper transcription and VITS synthesis while offline.
- [ ] Verify failed TTS synthesis preserves the previous WAV.
- [ ] Verify schema-constrained tools require user approval and the audit contains no arguments/results.
- [ ] Verify chat branch/edit-regenerate behavior and attachment reattachment rules.
- [ ] Verify crash reports contain no chat text or private file paths.
- [ ] Verify inference, files, OCR, RAG, voice and history work with network disabled.

## Release decision

Do not claim MLC/MNN support until their native libraries and adapters pass real inference tests. A release that intentionally ships only llama.cpp must say so clearly.
