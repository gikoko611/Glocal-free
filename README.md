# G LOCAL — Offline AI Studio

Native Android offline GGUF chat for 32-bit `armeabi-v7a` devices, focused on Xiaomi Redmi 9A (Android 10/API 29).

## Current MVP

- Real llama.cpp model loading and token generation through JNI
- Pinned llama.cpp submodule (`b6000` / commit `4762ad7316dcdec20016ab5985fb46a27902204d`)
- GGUF import through Android Storage Access Framework
- GGUF header validation and low-memory warnings
- Local model library
- Room-backed conversations and messages
- Generation controls in native code: temperature, Top-K, Top-P, repeat penalty, context, threads, cancellation and unload
- Neon green/black Compose UI
- Adaptive launcher icon and splash configuration
- English and Myanmar resources
- `armeabi-v7a` only APK

## Build

```bash
git submodule update --init --recursive
./gradlew :app:assembleDebug :app:assembleRelease
```

Release builds in CI are debug-signed only when no release keystore secrets are supplied. Do not distribute that variant as a production-signed release.

## Model guidance

Use small GGUF models, preferably 0.5B to 1B with Q4 quantization. Start with 1024 context and 2–3 threads. A model file larger than about 1.2 GB is risky on a roughly 3.7 GB, 32-bit device. Memory varies by architecture, quantization and context.

## Privacy

No account, telemetry, API key or cloud inference. Imported models and chat data remain in app-private storage.

## Status

This is a working Phase 1 foundation, not the full 50-feature specification. Physical Redmi 9A validation is still required.
