# Third-party notices

This repository contains code derived from upstream projects. Modified source files carry a file-level notice where practical. The full license texts and upstream notices must be retained with redistributed source or binaries.

## Code included in this repository

### OfflineLLM Android app base

- Project: [jegly/OfflineLLM](https://github.com/jegly/OfflineLLM)
- License: Apache License 2.0
- Included: selected Android application, Compose UI, Room data layer, Gradle project, and JNI wrapper/native integration sources, modified for this fork's package identity and project references.
- License text: [LICENSE](LICENSE)

### llama.cpp native inference

- Project: [ggml-org/llama.cpp](https://github.com/ggml-org/llama.cpp)
- License: MIT
- Included as the `llama.cpp` Git submodule, pinned to commit `1579b02545274244eb159d204218d8dfab37baf0`.
- Retain the license and notices contained in that submodule when distributing its code or binaries.

## Feature references that are not vendored

The following projects are referenced for architecture and feature design. Their application source trees and native runtime binaries are not copied into this repository:

- [PocketPal AI](https://github.com/a-ghorbani/pocketpal-ai) — model management, assistant profiles, voice and tool workflow ideas.
- [MLC LLM](https://github.com/mlc-ai/mlc-llm) — compiled mobile runtime design reference.
- [MNN](https://github.com/alibaba/MNN) — mobile inference runtime design reference.
- [LocalAI](https://github.com/mudler/LocalAI) — OpenAI-compatible local service design reference.

The TypeScript integration modules in `src/` are original project glue and do not bundle those upstream runtimes.

## Build dependencies and assets

Android and TypeScript dependencies are declared in Gradle and `package.json`. Their license and notice obligations must be reviewed before a public binary release. The upstream font binaries were not imported; the Android theme uses the system font family.

This notice is a concise inventory, not a substitute for the license texts or a complete release-time dependency audit.
