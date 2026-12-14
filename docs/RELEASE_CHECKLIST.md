# Release-readiness checklist

This checklist defines the initial release as a **llama.cpp-only Android release**. A scope exclusion is not a completed feature: it must remain clearly labelled unsupported or experimental in the app and release notes.

## Initial release scope

- Android 13+ (API 33+) on arm64-v8a devices.
- GGUF text-model inference through llama.cpp, using CPU and optional Vulkan offload with CPU fallback.
- User-imported models and voice weights. Large model weights are not bundled in the APK.
- Explicit public Hugging Face catalogue search/download actions. Inference and local document/voice processing remain on-device.
- Local text/document extraction, bounded Latin-script OCR, local retrieval, Whisper.cpp transcription and Sherpa-ONNX VITS speech synthesis, subject to importing compatible model weights.
- Registered local tools with explicit user approval; only the documented JSON Schema subset is supported.

## Explicitly out of scope for this release

- MLC-LLM runtime execution. Package inspection alone is not runtime support.
- MNN runtime execution. Package inspection alone is not runtime support.
- Switching inference among llama.cpp, MLC-LLM and MNN.
- Experimental mtmd image/audio/video understanding as a guaranteed supported feature. Compatibility depends on an exact text-model/projector pair and physical-device validation.
- Full JSON Schema draft compliance. Unsupported schema features fail closed.
- Cross-device Mali/Adreno speed or compatibility claims without reproducible measurements.
- OCR guarantees for handwriting, non-Latin scripts, poor scans or files beyond the documented processing limits.

Do not advertise any out-of-scope item as a shipped release feature. These exclusions do not block a llama.cpp-only release when the limitations are visible in the README, About/Help content and release notes.

## Hard release blockers

- [ ] Latest Android CI run for the exact candidate commit is green.
- [ ] CI completed the available debug unit tests, debug/release lint, debug APK, Android-test APK and minified unsigned release APK builds.
- [ ] CI passed 16 KB ELF LOAD alignment checks for every packaged arm64 native library.
- [ ] CI passed APK package ID, SDK/ABI, required native library, APK ZIP alignment and integrity checks.
- [ ] APK artifacts and SHA-256 checksums are available from the exact green run.
- [ ] The project owner configured the persistent upload keystore and all four Actions secrets required by the signed-release workflow: `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` and `ANDROID_KEY_PASSWORD`.
- [ ] Signed release workflow completed successfully for the exact candidate commit and verified APK signature, package metadata, ZIP alignment and ELF alignment.
- [ ] Signed APK installed and launched successfully on at least one physical Android 13+ arm64 device.
- [ ] Physical-device smoke test completed for model import, load, generation, stop, unload and deletion; no native crash or data loss.
- [ ] Offline acceptance completed with network disabled for inference, local file processing, retrieval, OCR and imported speech models.
- [ ] Dependency and redistribution license review completed for the shipped app and native/runtime dependencies; required notices are included.

## Automated acceptance

- [ ] The available debug unit-test task passes; debug and release lint both pass.
- [ ] Android lint passes for debug and release.
- [ ] Debug, Android-test and minified release APKs build.
- [ ] Manifest and network behavior match the stated privacy model: network access is limited to explicit public model catalogue/search/download actions.
- [ ] GGUF imports are bounded, reject duplicate/unsafe files and do not overwrite an existing model.
- [ ] Interrupted model downloads resume safely and verify completed model integrity.
- [ ] Room migration, attachment cleanup, OCR limits, RAG index safety, voice output replacement and tool approval tests pass.
- [ ] APK metadata, arm64 native library presence, 16 KB ELF alignment, ZIP alignment and SHA-256 checks pass.

## Physical-device acceptance

- [ ] Upgrade/install and first-run onboarding.
- [ ] Import a valid GGUF model, load it, complete repeated turns, stop generation, unload and delete the model.
- [ ] Test CPU baseline, optional Vulkan separately and CPU fallback after a GPU-load failure.
- [ ] Confirm download queue persistence and resumed download after process termination.
- [ ] Exercise supported PDF/DOCX/XLSX/PPTX/text extraction, scanned-PDF OCR bounds and source labels.
- [ ] Exercise imported ONNX embeddings and lexical-only fallback.
- [ ] Exercise imported Whisper transcription and VITS synthesis while offline.
- [ ] Verify failed TTS synthesis preserves the previous valid output WAV.
- [ ] Verify schema-constrained tools require approval and the audit omits prompts, arguments and results.
- [ ] Verify chat branch/edit-regenerate behavior and clearly indicate that attachments must be reattached to a branch.
- [ ] Verify crash reports omit chat contents and private file paths.
- [ ] Exercise low-memory, storage-full, interrupted-download and repeated model-switch cases.
- [ ] Record device model, SoC, Android release/API level, GPU/backend, model hash, quantization, context and thermal state for any compatibility/performance claim.

## Release decision

**Do not mark the release ready until every hard release blocker above has evidence attached to the exact candidate commit.** A successful unsigned CI build is necessary but not sufficient: it does not create a signed installable update and does not replace physical-device acceptance.

The initial release may ship without MLC-LLM, MNN and experimental mtmd support only when those omissions remain explicit and no compatibility/performance claims are made for them.
