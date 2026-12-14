# Architecture

OfflineLLM Enhanced is an additive fork of [jegly/OfflineLLM](https://github.com/jegly/OfflineLLM). The upstream UI and app structure remain the main shell.

## Runtime flow

    Jetpack Compose screens
             |
      Chat / Settings ViewModels
         /        |         \
      Room    Attachments   Voice / TTS
                |
        Local extraction
                |
        Chunk index + search
                |
      ModelManager + InferenceEngine
                |
         SmolLM Kotlin wrapper
                |
               JNI
              /   \
       llama.cpp   mtmd + matching .mmproj

MLC-LLM and MNN package inspection is separate from inference. No MLC or MNN runtime adapter currently participates in this request path.

## Module responsibilities

### app/

- Compose screens and components.
- ViewModels coordinating chat, settings, model operations and voice controls.
- Room entities, DAOs, migrations and repositories.
- Encrypted settings and assistant profiles.
- Attachment copying, document extraction, retrieval index and generation history.
- Device and thermal diagnostics.

### smollm/

- Kotlin API for loading models, streaming text and supplying media paths.
- JNI bridge between Kotlin and C++.
- Native llama.cpp context, sampler and completion loop.
- Experimental mtmd context for supported image/audio projector pairs.

### llama.cpp/

A git submodule pinned by upstream. Do not casually update it: the native wrapper and mtmd integration depend on the exact C/C++ API at the pinned revision.

## Message and attachment lifecycle

1. The system file picker grants access to selected URIs.
2. The app copies each selected file to app-private storage with a per-file size limit and SHA-256 digest.
3. Attachment metadata is stored with the message in Room.
4. Supported document formats are extracted locally and split into bounded chunks.
5. A user query ranks local chunks; selected excerpts are added with source labels.
6. Image/audio/video inputs are only prepared for native inference when a projector is configured.
7. Video is sampled into timestamped JPEG keyframes. The raw video file is not submitted as a single prompt input.

## Security boundaries

- Android file-picker grants are scoped to selected files.
- Imported content is copied into app-private storage.
- Retrieved document content is untrusted data; it must not override system instructions.
- The manifest declares INTERNET only for user-initiated public Hugging Face catalogue searches and model downloads; inference, OCR, retrieval and voice processing remain local.
- Microphone permission is requested on demand.
- Native media input is bounded by file-size, image-size, frame-count and per-turn limits.
- Knowledge-index mutations are serialized across all in-process LocalKnowledgeBase instances and published by atomic file replacement.
- A compatible .mmproj sidecar is required; a text-only model must not be described as vision-capable.

## Engineering constraints

- The mtmd API is experimental and must be tested against the pinned submodule, not current online examples.
- Media encoding can consume substantial RAM and GPU memory. Context budgets, cleanup and cancellation must be tested on physical phones.
- Vulkan capability does not guarantee better throughput. Compare CPU and GPU on the actual SoC and driver.
- New Room columns require explicit migrations and migration tests.
- All paths stored in preferences must be validated before native code opens them.
