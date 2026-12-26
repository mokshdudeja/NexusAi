# Nexus AI Inference Engine (NAIE)

Status: Phase 1 audit done. Phase 2 (Device Intelligence Engine) implemented.
Date: 2026-12-26. App version at audit: 0.3.4 (versionCode 7).

### Phase 2 implementation notes

- Package `com.nexusai.app.engine.device`.
- `DeviceModels.kt`: `DeviceProfile` with memory, CPU, GPU, storage, OS, battery, thermal status,
  missing sections and capture time. `DeviceValues` holds pure parsing helpers.
- `DeviceReaders.kt`: one small reader interface per data source plus `DeviceChangeSource`.
- `AndroidDeviceReaders.kt`: Android implementations. No permission is needed. Unavailable values
  return null or a partial snapshot. CPU big-core count comes from cpufreq sysfs when readable.
  GPU support is only the OpenGL ES version and the Vulkan hardware-level feature flag.
- `AndroidDeviceChangeSource.kt`: battery broadcast receiver and thermal listener (Android 10+),
  registered only while a collector runs and removed on cancel.
- `DeviceIntelligence.kt`: `DeviceProfileBuilder` plus `DeviceIntelligence` with
  `profile: StateFlow<DeviceProfile>`, `refresh()` and `observeChanges()`.
- Wired in `AppContainer.deviceIntelligence`. No UI or inference change in Phase 2.
- Tests: `DeviceIntelligenceTest.kt`.

## 1. Audit method

I read the full `app/src/main` source tree, the native C/C++ layer, the Gradle files, the
manifest, and the unit tests. I checked the pinned llama.cpp commit
`0a59041a37667478c8dd35f5b37ed264455372ef` for the context and vocabulary APIs used by the
app. I did not run anything on a phone: this PC has no phone and no working emulator. All
device performance numbers are therefore unknown until the benchmark runs on a phone.

## 2. Existing architecture

Preserved as-is. No technology needs to be replaced.

| Area | Current code | Notes |
| --- | --- | --- |
| UI | Jetpack Compose, Material 3, one module `app` | Screens: Chat, History, Models, Settings, Onboarding. Design tokens in `ui/theme`, `docs/DESIGN.md`. |
| State | MVVM, one ViewModel per screen, `StateFlow` | `ChatViewModel`, `HistoryViewModel`, `ModelsViewModel`, `SettingsViewModel`, `OnboardingViewModel`. |
| Data | Room (`chats`, `messages`), DataStore settings, Keystore AES-GCM for API key | Plain `ChatRepository`. `AppDatabase` uses `fallbackToDestructiveMigration(dropAllTables = true)`. |
| Models | Hardcoded `ModelCatalog` (4 GGUF models), `ModelStore`, resumable `ModelDownloadManager` | Size is checked exactly against the catalog after download. No checksum. |
| Providers | `AiProvider` + `ProviderFactory` + `ProviderResolver` | On-device and 5 cloud providers. Local path uses `LocalProvider`. |
| Inference (Kotlin) | `LocalEngine` seam, `LlamaNativeEngine` | Loads model + context once, keeps them, streams tokens with a `Utf8StreamDecoder`, `synchronized` lock around load and generate, `stop()` cancels via native callback. |
| Inference (native) | `nexus_llama.h/.cpp` C API, `nexus_jni.cpp` JNI, `CMakeLists.txt` | llama.cpp `llama` target statically linked into `libnexus_llama.so`; CPU only; arm64 built with `armv8.2-a+dotprod+fp16`. |
| Tests | 178 JVM unit tests with fakes | Cover ViewModels, repository, download logic, providers, settings, markdown, prompt builder. No native or device tests. |

The architecture is sound for an MVP. NAIE should add a new package
`com.nexusai.app.engine` and plug into the existing seams (`LocalEngine`, `AppContainer`,
`ModelsViewModel`, `SettingsViewModel`). It should not rewrite the UI or data layer.

## 3. Current inference path, step by step

1. `ChatViewModel.send()` picks the active model or falls back to any installed model.
2. `LlamaNativeEngine.load(path, 2048)` loads the GGUF and creates one context:
   `n_ctx=2048`, `n_batch=512`, `n_ubatch=512`, `n_threads=min(cores,4)` (2..4 clamp),
   `n_gpu_layers=0`, mmap default on, KV cache F16, flash attention default `AUTO`.
3. `ChatViewModel` builds history from Room (last N messages, default 20) and
   `ProviderFactory` adds the system prompt.
4. `LocalProvider` runs `LlamaNativeEngine.generate()` on a cached thread pool.
5. `generate()` formats the prompt with the model chat template, tokenizes with
   `add_special=true`, resets the context (`nexus_set_prompt` calls `nexus_reset`, which clears
   the KV cache), evaluates the prompt in chunks of up to 512 tokens, then samples one token at
   a time (top-k 40, top-p 0.95, temperature from Settings, random seed), decodes bytes and
   calls `onDelta` per token piece.
6. `ChatViewModel` saves the full reply to Room and the UI renders markdown.

### Native API limits today

- One model and one context at a time. Any model switch frees and reloads.
- Thread count ignores big/little cores and is capped at 4.
- Context size, batch size, KV cache type and flash attention are fixed; no per-device choice.
- Every request clears the KV cache and recomputes the whole prompt, including old turns.
- No token budget: if the prompt is longer than `n_ctx`, the oldest tokens are dropped
  silently (`nexus_set_prompt` keeps the newest tokens). This can cut a system or user message.
- No memory or thermal awareness; no foreground service; no `onTrimMemory` handling.
- No benchmark counters (tokens, timings, memory) leave the native layer.
- Generation holds `LlamaNativeEngine.lock` for the whole reply; `load()` and `release()` wait.

## 4. Incomplete or risky items found

| Item | Effect | Plan |
| --- | --- | --- |
| `fallbackToDestructiveMigration(dropAllTables = true)` in `AppDatabase` | Any schema change deletes all chats | Add versioned migrations before NAIE adds tables. |
| Prompt truncation by token count is missing | Long chats can lose the start of the prompt mid-message | Token-budgeted prompt builder using the model vocabulary (Module C). |
| No benchmark code | No measured evidence of speed, memory, load time | Module E benchmark engine + in-app screen. |
| Thermal, battery, memory state not read | No protection from throttling or low-memory kills | Module A + D. |
| `README.md` header still says "Version: 0.3.0" | Docs drift | Fix in the next edit. |
| Model catalog has no context length, RAM estimate, or tokenizer hint per model | Router cannot judge fit | Extend `LocalModel` with metadata (context length, file family). |
| `nexus_jni.cpp` keeps the last error in a `thread_local` | Fine for load (same thread), but load and error read must stay on one thread | Keep, document in code. |
| No checksum for downloads | Only exact size is verified | Optional SHA-256 on next catalog refresh; not required for NAIE phases. |
| `ChatViewModel` updates UI on every token piece | Compose recomposition per token; could matter with very fast models | Throttle streaming UI updates (Module C/D) and measure it. |
| README test count | Now 178 | Keep docs in sync. |

## 5. Bottlenecks (ranked, all need device measurement)

| # | Bottleneck | Why it matters | Confidence | How to verify |
| --- | --- | --- | --- | --- |
| 1 | No prompt cache: full prompt is re-evaluated on every turn | Prompt processing grows with chat length; TTFT rises on later turns | High | Benchmark long multi-turn prompt before/after prefix reuse |
| 2 | Thread count capped at 4 and blind to big/little cores | Little-core threads slow down every matmul; too few cores wastes speed | High | Sweep 2/3/4/6 threads per device |
| 3 | Generic memory layout: fixed 2048 context and F16 KV cache | Wastes RAM on low-memory phones; limits length on bigger ones | High | Measure RAM with `n_ctx` 1024/2048/4096 and KV q8_0/q4_0 |
| 4 | No token budget / smart history trimming | Long prompts slow the first token and can overflow | Medium | Compare TTFT and memory under long histories |
| 5 | No memory pressure or thermal adaptation | Long replies can throttle or be killed by Android | Medium | Track thermal status and `onTrimMemory` during a long generation |
| 6 | Per-token sampler chain creation | Extra allocation per token | Low | Measure tokens/s with sampler reuse |
| 7 | UI recompose per token piece | Jank on fast models, not generation speed | Low | Count recompositions / frame time |
| 8 | Model switch always reloads | Slow switching, but RAM-safe | Low | Measure load time and switch time; keep single resident model on low-RAM phones |

Items 1 and 2 are the first real optimizations. They are safe, portable, and work on all
phones, including older ones. Nothing in the list can be called an improvement until measured.

## 6. Advanced acceleration: research verdict

| Technology | State in this llama.cpp pin / Android | Decision |
| --- | --- | --- |
| Vulkan backend | llama.cpp has a CPU-side Vulkan backend; Android needs Vulkan headers, `glslc`, and the `ggml-vulkan` target. Shader compile size and device driver quality vary a lot. Dispatch overhead often hurts small models (0.5B) and helps larger prompt batches. | Phase 7, behind a runtime capability check and a benchmark gate. Never default-on. |
| NNAPI | NNAPI is deprecated for new code on recent Android versions and llama.cpp has no NNAPI backend. | Not used. |
| NPU (vendor SDKs: QNN, LiteRT/Google AI Edge) | llama.cpp has experimental low-bit CPU paths and early NPU work; no stable, open GGUF path for arbitrary phones. | Out of scope; document only. |
| Flash attention | Supported by this pin (`flash_attn_type`, default AUTO). | Benchmark toggle in Module C. |
| KV cache quantization | Supported (`type_k`, `type_v`, e.g. Q8_0/Q4_0). Saves memory, can cost a little speed or quality. | Module C setting; router measures trade-off. |
| Speculative decoding | Needs a small draft model loaded beside the main model (extra RAM, extra load). Only pays off when there are tokens to draft. | Not for low-RAM phones; evaluate in Phase 7 only if a draft GGUF fits. |
| mmap | Already on by default in llama.cpp (`load_mode=AUTO`). | Keep; benchmark mmap vs read for load time only. |
| Prompt caching / KV reuse | Available via prefix reuse inside the context and `llama_state_*` save/load. | Module C: reuse the longest common token prefix across turns; no disk cache in v1. |
| Efficient model switching | Keep one resident model; add explicit unload before load and LRU only on devices with RAM budget. | Module D. |
| CPU affinity | Android allows setting affinity for app threads, but core numbering is opaque and big.LITTLE layouts differ by vendor. | Thread count first; affinity only in a measured experiment. |

## 7. Proposed NAIE architecture

New package `com.nexusai.app.engine`, no new dependencies (only Android framework and existing
Kotlin libs):

```
engine/
  device/
    DeviceProfile.kt        data classes: memory, cpu, gpu, storage, os, battery, thermal
    DeviceIntelligence.kt   reads Android APIs and /proc and /sys; pure inputs for tests
    (Android readers)       ActivityManager, StatFs, Build, BatteryManager, PowerManager
  router/
    ModelRequirements.kt    estimated RAM, context, speed class from model metadata
    ModelRouter.kt          pure scoring + explanation function; no Android imports
  runtime/
    InferenceConfig.kt      nCtx, nBatch, nThreads, kvType, flashAttn, maxTokens
    InferencePolicy.kt      maps DeviceProfile + thermal/battery -> InferenceConfig
    RuntimeMonitor.kt       periodic memory/thermal/battery samples with callbacks
    AdaptiveController.kt   reduces config safely under pressure; single owner of engine.load
  bench/
    BenchmarkEngine.kt      runs fixed prompts, records TTFT, tok/s, prompt tok/s, load time
    BenchmarkModels.kt      result data classes and comparisons
  LlamaEngine.kt            (existing) exposes counters, config, prefix cache API
```

### Module A — Device Intelligence Engine
- Detect total RAM (`ActivityManager.MemoryInfo`), available RAM, low-RAM flag
  (`ActivityManager.isLowRamDevice`).
- CPU: core count, arm64 vs x86_64, big-core count and max frequency from sysfs when readable
  (fallback: core count).
- GPU: `ActivityManager.getDeviceConfigurationInfo()` (`reqGlEsVersion`), Vulkan presence via
  `PackageManager.hasSystemFeature(FEATURE_VULKAN_HARDWARE_LEVEL)`; record only in v1.
- Storage: `StatFs(filesDir)` free/total bytes.
- OS: `Build.VERSION.SDK_INT`, device model. Battery: `BatteryManager` level, charging,
  temperature. Thermal: `PowerManager.getCurrentThermalStatus()` (API 29+; `NONE` on older).
- Output: immutable `DeviceProfile` with a `reasons` list so the UI can explain decisions.
- Tests: pure parsing and classification functions with fake reader inputs.

### Module B — Intelligent Model Router
- Extend `LocalModel` (or a side table) with: context length, parameter count, quant bits,
  file size, minimum free RAM, speed tier.
- Estimate: weights (file size) + KV cache (`n_ctx * layers * kv heads * head dim * bytes`)
  + runtime overhead + app baseline. Never use total RAM alone: use available RAM, low-RAM
  flag, storage space for the download, CPU class for speed, and thermal/battery state.
- Result per model: `Recommended`, `Runnable`, `Tight`, `TooLarge`; plus a short reason
  ("Needs about 0.9 GB; this phone has 1.6 GB free").
- Sorting: fits + fastest that meets a quality floor first; keep the current manual choice.
- Pure Kotlin, fully unit-tested with fake profiles. UI shows tags and reasons on Models.

### Module C — Inference Optimization Engine (implement in this order)
1. Configurable native context params (n_ctx, n_batch, n_threads, type_k/type_v, flash attn)
   passed from Kotlin; engine keeps one model/context and reloads only when config changes.
2. Thread policy from Module A: use big-core count (cap 4 on low-end, 6 on 8-core big.LITTLE).
3. Token-budgeted prompt building: tokenize once, keep system + newest turns that fit, never
   cut mid-message; reuse token IDs for generation.
4. KV prefix reuse across turns: keep the last prompt token sequence in native memory; on the
   next turn, evaluate only tokens after the common prefix. Reset on chat change, model change,
   or context trim.
5. KV cache type choice (`F16` vs `Q8_0`) by device RAM; measured.
6. Sampler reuse and max-token cap from policy.
7. UI stream throttle (e.g. flush every ~50 ms) only if benchmark shows UI overhead.
8. Each change behind a config flag and covered by a benchmark comparison.

### Module D — Adaptive Runtime Controller
- Before load: choose config from profile and free memory. If free RAM is below the model's
  need, do not load; show a clear message and a smaller-model suggestion.
- During generation: sample every N seconds (memory available, thermal status, battery level
  and temperature). Policy:
  - thermal `MODERATE` or battery < 20% and not charging: reduce thread count after the
    current reply, lower max tokens;
  - thermal `SEVERE`/`CRITICAL` or low memory: stop the reply safely (same path as Stop),
    keep partial text, explain why;
  - never change config under a running native call; apply at reply boundaries.
- Unload model on `onTrimMemory(TRIM_MEMORY_RUNNING_LOW)` and release when the app leaves the
  foreground for a long time if a reply is not running.
- Lifecycle: controller owned by `AppContainer`; generation stays in ViewModel scope/IO.

### Module E — Benchmarking Engine
- Repeatable suite per model/config, run from a new "Performance" screen (Settings → Device):
  1. cold load time (free engine first),
  2. short prompt TTFT and tokens/s (fixed prompt, fixed seed, fixed max tokens),
  3. long multi-turn prompt: prompt tokens/s and TTFT,
  4. steady reply: tokens/s over ~200 tokens,
  5. peak memory: `Debug.getPss`/`Runtime.totalMemory` sample + system available RAM,
  6. battery % change and thermal status before/after,
  7. optional comparison of config A vs B (threads, KV type, prefix reuse).
- Every run stores model, config, device profile, duration, tokens and timestamp in memory/Room.
- Results shown in the UI with exact numbers and units. No predictive claims.

## 8. Roadmap and prioritized tasks

Phase 1 — Audit and baseline plan (done here). Device baseline is blocked by hardware: first
deliverable is the benchmark engine so the user can run it on the phone.

Phase 2 — Device Intelligence Engine
- `DeviceProfile`, Android readers, pure classifier. Unit tests with fake inputs.
- Show a compact device summary in Settings (RAM, cores, free storage, thermal).

Phase 3 — Intelligent Model Router
- Extend model metadata; `ModelRouter` scoring + reasons; Models screen compatibility tags.
- Unit tests for low-RAM, mid-range and flagship profiles.

Phase 4 — Inference Optimization Engine
- Native config API additions and C API changes; Kotlin config plumbing.
- Smart threads, token-budgeted prompts, KV prefix reuse, KV cache type option.
- Unit tests for prompt budgeting; native build stays backward compatible (default args).
- Benchmark each step on the phone before keeping it.

Phase 5 — Adaptive Runtime Controller
- Monitor, policy, reply-boundary changes, low-memory/thermal stop, trim-memory unload.
- Unit tests with fake monitor and fake engine.

Phase 6 — Benchmarking and validation
- Benchmark engine + Performance screen + result storage.
- Baseline table from real phone reports; comparisons between configs; fixes for regressions.

Phase 7 — Hardware acceleration
- Vulkan feasibility build behind a flag; NPU notes; only adopt if measured faster and stable
  on real devices. Otherwise keep CPU and document the result.

Priorities within each phase: correctness and low-RAM safety first, then measured speed,
then UI polish.

## 9. Measurement plan (no invented numbers)

Every number in reports will come from a phone run of the in-app benchmark or from a build
log. The report will state device model, Android version, RAM, model, config and run date.
This PC can verify: compile, unit tests, JNI exports, flags, APK contents. It cannot verify
tokens/s, TTFT, memory, battery or thermal. Until the user runs benchmarks, all performance
statements stay "expected, unmeasured".

## 10. Architectural decisions

- Keep Kotlin/Compose/Room/DataStore/llama.cpp. No new dependency is needed for NAIE.
- Add `engine/` as a pure-ish Kotlin layer with small interfaces so unit tests run on the JVM.
- Extend the existing C API with an options struct; keep old calls working.
- One resident model and one context, owned by the engine, reconfigured only at safe points.
- Feature flags and benchmark comparisons gate every optimization; unsafe ideas (NPU, GPU
  default, speculative decoding on low RAM) stay out.

## 11. Non-goals for NAIE v1

NPU/vendor SDK integration, downloading remote models at runtime, multi-model concurrent
inference, speculative decoding on low-RAM phones, cloud features.
