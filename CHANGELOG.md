# Changelog

All notable changes to Nexus AI are in this file. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the project uses
[Semantic Versioning](https://semver.org/).

## [0.3.4] - 2026-12-26

### Changed

- Faster on-device replies on 64-bit ARM phones. The native CPU kernels now build for
  `armv8.2-a+dotprod+fp16`, so ggml uses dot-product and FP16 SIMD instructions instead of the
  plain ARMv8-A baseline. This needs a phone from about 2019 or newer; older ARMv8.0 phones
  should stay on 0.3.3.

## [0.3.3] - 2026-12-26

### Fixed

- On-device chat no longer fails with "Could not read the prompt". The tokenizer rejected the
  size query call (`out == nullptr`), so every prompt tokenized to zero tokens. The query now
  returns the needed token count and prompt tokens are written correctly.

## [0.3.2] - 2026-12-26

### Fixed

- On-device chat no longer fails with "Could not load Qwen2.5 0.5B Instruct". The JNI bridge
  (`nexus_jni.cpp`) was missing from the CMake target, so the native library had no Java entry
  points and every model load failed. The bridge is now compiled into `libnexus_llama.so`, and
  the model load error now includes the text from the llama.cpp log.

## [0.3.1] - 2026-12-25

### Fixed

- On-device chat no longer fails with "No on-device model is selected" after a model is
  downloaded. The first downloaded model becomes the active model when onboarding finishes or
  when the download completes in Models, and chat falls back to any installed model when the
  active model is not set.

## [0.3.0] - 2026-12-25

First release of Nexus AI as an on-device AI chat app for Android.

### Added

- Kotlin + Jetpack Compose app, single module, package `com.nexusai.app`, minSdk 26, target and
  compile SDK 36.
- MVVM architecture with `StateFlow` ViewModels, one per screen: onboarding, chat, history,
  models and settings.
- Room database with `chats` and `messages` tables for chat history.
- DataStore settings: provider, encrypted API key, base URL, model name, system prompt,
  temperature and context length (last N messages, default 20).
- Provider interface with streaming callbacks and two kinds of provider:
  - cloud: OpenAI, Google Gemini, Anthropic, Groq and a custom OpenAI-compatible base URL;
  - on-device: llama.cpp through JNI.
- Onboarding with three pages (welcome, provider setup, model download). It shows only on the
  first launch and can be skipped.
- Chat screen: title and model chip in the top bar, message list, composer with send and stop,
  streaming reply with a blinking mint cursor, copy reply, code blocks in a mono panel with a
  copy button, sample prompt chips on an empty chat. Chats save to Room and reload on open.
- History screen: chats with title, time and message count; open, rename and delete with a
  confirmation dialog.
- Models screen: GGUF model list with name, size and description; download with progress and
  resume, file size verification, delete, set active model, local storage used.
- Settings screen with all settings, masked API key preview and a GitHub link in About.
- Bottom navigation: Chat, History, Models, Settings.
- Native layer: `libnexus_llama.so` built with CMake and NDK 29.0.14206865 for `arm64-v8a` and
  `x86_64` from llama.cpp commit `0a59041a37667478c8dd35f5b37ed264455372ef`. Small C API for
  load model, create context, reset, cancel, tokenize, set prompt, generate next token, format
  chat and free. Kotlin JNI wrapper streams tokens on a background thread, stops safely, reports
  load errors as results and frees native memory.
- Model catalog with Qwen2.5 0.5B Instruct, SmolLM2 360M Instruct, Llama 3.2 1B Instruct and
  Qwen2.5 1.5B Instruct (Q4_K_M) with direct Hugging Face URLs and exact byte sizes.
- Design system: white, mint and ink palette with a soot and pale lime dark theme; Funnel
  Display, Funnel Sans and DM Mono bundled as static TTF files; soft 10/14/20/28 radius scale;
  20dp gutter; hairline dividers; flat surfaces; mono metadata labels; wordmark splash. Dark
  mode follows the system.
- Unit tests for ViewModels, repository, provider parsing, settings, model download logic,
  markdown parsing and the local provider with fakes and fake engines.

### Known limits

- Native inference was compiled but not run on a physical device in the build environment.
- Screens were not visually checked on an emulator because the build machine has no CPU
  virtualization support.
