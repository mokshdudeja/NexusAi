# Nexus AI

Nexus AI is an Android chat app that runs small language models **on the phone** with
[llama.cpp](https://github.com/ggml-org/llama.cpp) and can also talk to cloud providers with
your own API key. It is built with Kotlin and Jetpack Compose in one app module.

- Repository: [github.com/mokshdudeja/NexusAi](https://github.com/mokshdudeja/NexusAi)
- Package: `com.nexusai.app`
- Version: 0.3.4 (see [CHANGELOG.md](CHANGELOG.md))
- Design rules: [docs/DESIGN.md](docs/DESIGN.md)
- Inference engine audit and plan: [docs/NAIE.md](docs/NAIE.md)

## What it does

| Screen | What you can do |
| --- | --- |
| Onboarding (first launch only, skippable) | Welcome, pick a provider (on-device or cloud, with API key), download a small GGUF model. |
| Chat | Top bar with chat title and model chip, message list, composer with send and stop, streaming reply with a blinking mint cursor, copy reply, code blocks in a mono panel with a copy button, sample prompt chips on an empty chat. Every chat is saved to Room and reloaded when opened. |
| History | List chats with title, time and message count. Open, rename or delete a chat. Delete asks for confirmation. |
| Models | List GGUF models with name, size and description. Download with progress and resume, verify the file size, delete, set the active model, and see local storage used. |
| Settings | Provider, API key (stored encrypted and shown masked), base URL, model name, system prompt, temperature, context length, and a link to this GitHub repo in About. |

Bottom navigation: Chat, History, Models, Settings.

### Providers

- **On-device** — llama.cpp through JNI (`libnexus_llama.so`), streaming tokens on a background thread.
- **Cloud** — OpenAI, Google Gemini, Anthropic, Groq and a custom OpenAI-compatible base URL.
  All cloud providers stream with server-sent events.

The last N messages (N from Settings, default 20) are sent as multi-turn context with every request.

### On-device models

Sizes are the exact byte counts on Hugging Face and are checked after each download.

| Model | Params | Quant | Size | Hugging Face URL |
| --- | --- | --- | --- | --- |
| Qwen2.5 0.5B Instruct (recommended first) | 0.5B | Q4_K_M | 491,400,032 B | `https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf` |
| SmolLM2 360M Instruct | 360M | Q4_K_M | 270,590,880 B | `https://huggingface.co/bartowski/SmolLM2-360M-Instruct-GGUF/resolve/main/SmolLM2-360M-Instruct-Q4_K_M.gguf` |
| Llama 3.2 1B Instruct | 1B | Q4_K_M | 807,694,464 B | `https://huggingface.co/bartowski/Llama-3.2-1B-Instruct-GGUF/resolve/main/Llama-3.2-1B-Instruct-Q4_K_M.gguf` |
| Qwen2.5 1.5B Instruct | 1.5B | Q4_K_M | 1,117,320,736 B | `https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf` |

## Build

### Requirements

- JDK 21
- Android SDK with platform 36, build-tools 36.0.0, platform-tools, emulator
- Android NDK `29.0.14206865`
- CMake `3.22.1` (from the Android SDK)
- Git

The project was built with Gradle 8.14.3 (wrapper included), Android Gradle Plugin 8.13.2 and
Kotlin 2.2.21. Source and target Java level is 17; Gradle runs on JDK 21.

### Steps

```bash
# 1. Get llama.cpp at the pinned commit (third_party/llama.cpp is not committed)
bash scripts/fetch_llama.sh

# 2. Point Gradle at your Android SDK
echo "sdk.dir=/absolute/path/to/Android/Sdk" > local.properties

# 3. Build and test
./gradlew --no-daemon assembleDebug testDebugUnitTest
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.
It contains `libnexus_llama.so` for `arm64-v8a` and `x86_64`.

If the Android SDK is not installed, the command-line tools can install everything the build
needs:

```bash
sdkmanager "platform-tools" "platforms;android-36" "build-tools;36.0.0" \
           "ndk;29.0.14206865" "cmake;3.22.1" \
           "emulator" "system-images;android-36;google_apis;x86_64"
```

## How the native layer works

- `third_party/llama.cpp` — pinned source, commit `0a59041a37667478c8dd35f5b37ed264455372ef`.
- `app/src/main/cpp/CMakeLists.txt` — builds `libnexus_llama.so` from llama.cpp's `llama`
  target plus the small C API and JNI bridge.
- `app/src/main/cpp/nexus_llama.h` / `nexus_llama.cpp` — the C API: load model, create context,
  reset, cancel, tokenize, set prompt, generate next token, end-of-generation check, token to
  bytes, format chat with the model's built-in chat template, free.
- `app/src/main/cpp/nexus_jni.cpp` — JNI bridge for `com.nexusai.app.llama.LlamaBridge`.
- `app/src/main/java/com/nexusai/app/llama/LlamaNativeEngine.kt` — Kotlin wrapper. It loads
  from a GGUF path, streams tokens on a background thread with a callback, stops safely, returns
  load errors as results (never crashes on bad paths or missing files), and frees all native
  memory.

Generation runs on the CPU with the model's own chat template, top-k 40, top-p 0.95, and the
temperature from Settings. Token bytes pass through a UTF-8 stream decoder so emoji and other
multi-byte characters are never split in half.

## Project layout

```
app/src/main/java/com/nexusai/app/
  data/        Room entities and DAO, ChatRepository, settings (DataStore + Keystore cipher),
               model catalog, model store and resumable download manager
  domain/      Prompt builder, chat title, markdown parser, UTF-8 stream decoder, formatters
  provider/    AiProvider interface, OpenAI-compatible / Anthropic / Gemini wire code,
               OkHttp transport, local provider, provider factory
  llama/       JNI bridge, LocalEngine interface, LlamaNativeEngine
  ui/          theme, components, onboarding, chat, history, models, settings, root navigation
app/src/main/cpp/     llama.cpp C API and JNI bridge
app/src/test/         JVM unit tests (fakes and fake engines, no device needed)
docs/DESIGN.md        Design tokens and rules
```

## Architecture

- MVVM with `StateFlow` ViewModels, one ViewModel per screen: `OnboardingViewModel`,
  `ChatViewModel`, `HistoryViewModel`, `ModelsViewModel`, `SettingsViewModel`.
- Room holds chat history (`chats` and `messages` tables). DataStore holds settings.
- The API key is encrypted with AES-GCM through an Android Keystore key before it is stored in
  DataStore, and the UI shows it masked.
- Providers implement one `AiProvider` interface with a streaming callback (`StreamListener`).

## Privacy

- Chats and settings stay in app storage on the phone.
- On-device models never send your text anywhere. The app has no analytics.
- Cloud providers receive only the request you send, using your own API key.

## Test on a phone

A debug APK is attached to the [v0.3.4-debug release](https://github.com/mokshdudeja/NexusAi/releases/tag/v0.3.4-debug)
(29 MB, debug-signed, not for store release). Scan `docs/nexus-ai-0.3.4-debug-qr.png` with the
phone camera, or open the APK link in the phone browser, and allow "install unknown apps" when
Android asks. The phone needs arm64-v8a (or x86_64) and Android 8.0 or newer.

For a guided test that installs the APK, walks through each screen and collects screenshots and
logs, connect the phone by USB with USB debugging on and run:

```bash
bash scripts/device_test.sh --fresh
```

The script writes screenshots, `logcat.txt`, `crash.txt` and `summary.txt` into `device-shots/`.

## Status and limits

- 205 JVM unit tests cover the ViewModels, repository, provider parsing, settings, model
  download logic, markdown parsing, the local provider and the device intelligence engine,
  using fakes and an in-memory settings store. Native llama.cpp inference needs an
  arm64 Android phone (or a device that supports the x86_64 build) with a downloaded model; it
  was compiled for both ABIs but was not run on a device in this build environment.
- The chat screen renders a small markdown subset: paragraphs, headings, lists, bold, italic,
  inline code and fenced code blocks.

## License

No license file has been added yet. llama.cpp is MIT licensed; see `third_party/llama.cpp/LICENSE`.
