# Test Report

## Automated build result

GitHub Actions run `46182815646` completed successfully for commit `369aa2815857ac80e8ba39e003c374fddd0405b4` on 2026-11-28.

Verified by the workflow:

- Kotlin compilation and native C/C++ compilation completed.
- Debug and release APKs were generated.
- Package names parsed as `com.gikoko.glocal.debug` and `com.gikoko.glocal`.
- Minimum SDK parsed as API 29 and target SDK as API 35.
- Debug APK contains `lib/armeabi-v7a/libglocal_native.so` and `libc++_shared.so`.
- Debug APK contains the adaptive launcher foreground, background, and monochrome resources.
- No `arm64-v8a` library was found by the validation script.
- Debug APK size in that run was 58,649,726 bytes.
- Unsigned release APK size in that run was 3,394,899 bytes. That release used R8 and has not been installed or inference-tested, so it should not be treated as the recommended APK.

## Follow-up validation

The chat hardening branch changes JNI output to an explicit UTF-8 Java String conversion, uses the GGUF model's chat template, carries prior turns into each prompt, and keeps messages in one active conversation. CI compilation is required before merge.

## Not yet verified

- Installation and inference on a physical Redmi 9A
- Actual GGUF loading and token generation on Android hardware
- Myanmar output on a physical device
- Stop/cancellation latency while `llama_decode` is executing
- Sustained thermal behaviour
- Every GGUF architecture and quantization
- Out-of-memory boundaries under MIUI
- Release signing

No physical-device result should be inferred from a successful hosted build.
