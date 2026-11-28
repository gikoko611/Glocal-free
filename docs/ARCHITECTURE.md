# Architecture

## Layers

- Compose UI and `GlocalViewModel`
- Room persistence for models, conversations and messages
- Storage Access Framework importer copying user-selected GGUF files into app-private storage
- Kotlin JNI wrapper
- Native C++ inference engine linked to pinned llama.cpp

## Native lifecycle

One model and context are held by the native engine. Loading first frees the old sampler, context and model. Generation is serialized by a mutex. Cancellation uses an atomic flag. Unload explicitly releases native memory.

## ARMv7 limits

The APK is intentionally limited to `armeabi-v7a`. llama.cpp uses CPU inference and ARMv7-A/NEON compile flags. GPU offload, OpenMP, KleidiAI, repacking and llamafile are disabled to reduce compatibility and memory risk.
