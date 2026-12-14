# Release status

This checklist is evidence-based. A passing TypeScript test suite is not an Android build, and an APK build is not a physical-device validation pass.

## Current Android target

- Package: `com.worstpossibleuserlol.offlinellm`
- Minimum API: 33
- ABI: `arm64-v8a`
- Model format: GGUF
- Runtime: llama.cpp
- GPU path: Vulkan where runtime registration and device support are available; CPU fallback is required.

## Automated checks

- [ ] Android CI for the current commit is green.
- [ ] Debug APK and minified unsigned release APK assemble.
- [ ] Android unit tests pass.
- [ ] APK package identity is verified.
- [ ] APK contains no `android.permission.INTERNET`.
- [ ] Every packaged arm64 native library has 16 KB-compatible LOAD segment alignment.
- [ ] APK ZIP alignment passes.
- [ ] Dependency and license audit is complete.
- [ ] A signed APK is generated with a controlled release key and build provenance.

## App integration gaps

- [ ] Connect the Hugging Face catalogue/downloader to Android's app-private model storage and model UI.
- [ ] Add Android persistence and UI for embedding-model management, hybrid RAG and local document chat.
- [ ] Add scanned PDF/document OCR with bounded file, page and image limits.
- [ ] Integrate offline Whisper inference and license-reviewed model weights.
- [ ] Integrate a neural offline TTS runtime and license-reviewed voice weights.
- [ ] Connect schema-constrained tool proposals to llama.cpp generation and an approval UI.
- [ ] Connect the TypeScript chat branch/edit/regenerate design to Room and Compose.
- [ ] Add image/file/video input and verify actual inference support for each advertised model/projector.
- [ ] Add native MLC-LLM Android runtime, compiled model packages, and lifecycle tests.
- [ ] Add native MNN runtime, model conversion, and lifecycle tests.
- [ ] Add installed-runtime discovery and a selector that only offers validated backends.

## Hardware and lifecycle validation

- [ ] Test clean install, upgrade and uninstall/reinstall on supported Android versions.
- [ ] Test model import, duplicate handling, interrupted imports, deletion and re-import.
- [ ] Test inference start/stop, rapid model switching, activity recreation and process restart.
- [ ] Test CPU and Vulkan independently on named devices.
- [ ] Test Mali and Adreno devices with model hash, quantization, context, driver, OS and thermal state recorded.
- [ ] Test low memory, thermal throttling, storage full, background/foreground transitions and long sessions.
- [ ] Verify offline behavior with network disabled.
- [ ] Verify backup/restore and Room migrations on real arm64 devices.

## Release decision

Do not publish this branch as a fully release-ready binary until the automated build, signing, dependency/license review and required real-device tests above are complete. Do not claim MLC/MNN, OCR, bundled speech models, multimodal video, or app-integrated RAG/tool/branch features until their Android integration and acceptance tests pass.
