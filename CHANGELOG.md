# Changelog

All entries describe this fork. Upstream release notes belong to [jegly/OfflineLLM](https://github.com/jegly/OfflineLLM).

## Unreleased — development branch

### Added

- Multi-file attachments through Android's Storage Access Framework.
- App-private attachment copies with bounded streaming and SHA-256 metadata.
- Room message attachment metadata and JSON backup support.
- Local text, PDF and Open XML Office extraction with parser limits.
- Local chunk indexing and lexical retrieval with source labels.
- Android on-device speech input when an offline recognition service is available.
- Configurable Android TTS rate and pitch.
- Encrypted assistant profiles persisted with new conversations.
- Local generation history and SoC/RAM/Vulkan/thermal diagnostics.
- Experimental .mmproj import and llama.cpp mtmd image/audio input wiring.
- Image resizing and bounded video keyframe extraction.

### Not yet verified

- Complete Android/NDK build of the native multimodal branch.
- Real image/audio inference with compatible text-model/projector pairs.
- Physical-device CPU/Vulkan performance and thermal behaviour.

### Not included in this development snapshot

- Scanned PDF OCR, video audio extraction, bundled ASR/TTS engines, semantic embedding RAG, MLC/MNN runtime adapters, LocalAI/network endpoints, persistent memory and agent/tool execution.


### Added in the latest development work

- Bounded, versioned JSON import/export for assistant profiles using the existing Settings screen. Imported profiles merge with existing entries and receive new IDs.

- Temporary multimodal JPEG assets are cleaned after inference and after failed/preflight-rejected generation; partial video keyframes are removed on extraction failure.

- Startup attachment maintenance now retains files referenced by saved messages, removes only unreferenced UUID folders older than 24 hours and prunes stale lexical-index chunks.

- Opt-in manual local memory notes: encrypted storage, editable/deletable through Settings, disabled by default, bounded to 20 notes and injected only when enabled.
