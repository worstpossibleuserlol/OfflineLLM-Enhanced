# Contributing

Thanks for helping improve OfflineLLM Enhanced.

This project is a development fork of [jegly/OfflineLLM](https://github.com/jegly/OfflineLLM). Keep the upstream app structure and visual interface intact unless a change specifically improves that interface.

## Before changing code

1. Read the [implementation status](docs/FEATURE_IMPLEMENTATION_STATUS.md) and [roadmap](docs/ROADMAP.md).
2. Inspect the actual module, dependency and native API being changed.
3. Prefer small changes with one clear purpose.
4. Do not claim an integration works until it builds and has been exercised.
5. Preserve offline-first behaviour. Do not add Internet permissions or network clients as incidental dependencies.

## Build environment

- JDK 17
- Android SDK API 37
- Android NDK 27.2.12479018
- CMake 3.22.1 or newer compatible SDK version
- Git submodules initialized recursively
- Khronos Vulkan-Headers and SPIRV-Headers in the project root for Vulkan builds

See the root README for full setup instructions.

## Local verification

Run:

    ./gradlew --no-daemon testDebugUnitTest testReleaseUnitTest lintDebug lintRelease assembleDebug assembleDebugAndroidTest assembleRelease

When a change affects native code, confirm the build actually compiles native targets. When it affects database models, include migration coverage. When it affects document parsing, add malformed and oversized input cases. When it affects inference, test a supported CPU path and the relevant optional backend where possible.

## Signed releases

The manual Release workflow requires these repository Actions secrets: `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and `ANDROID_KEY_PASSWORD`. They must refer to the same persistent upload keystore for all future updates. Never commit the keystore or its passwords. The workflow stops before building if a secret is missing, verifies the resulting APK signature, and attaches the SHA-256 file and build manifest to a draft release.

## Device reports

For performance or compatibility reports, include:

- Device and SoC.
- Android version and security patch where relevant.
- App commit SHA.
- Model name, architecture and quantization.
- Text model and .mmproj pairing for multimodal tests.
- Backend, GPU layer count, context size and thread configuration.
- Thermal state and available memory.
- Exact reproduction steps and relevant logs with personal data removed.

Do not publish private chat content, API keys, account identifiers, model files you do not have redistribution rights to, or other personal information in bug reports.

## Pull requests

A useful pull request includes:

- What problem it solves.
- What files/modules it changes.
- Any schema, dependency, permission or build-system changes.
- Tests run and their actual results.
- Known limitations and unsupported hardware/model combinations.

Do not bundle a large feature with unrelated formatting changes. Keep experimental features labelled experimental.

## Licensing and attribution

Retain all upstream copyright, licence and third-party attribution notices. New contributions should be compatible with the licences covering the files they modify. Do not copy code or assets with incompatible redistribution terms.
