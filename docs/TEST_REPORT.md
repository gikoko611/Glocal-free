# Test Report

## Automated checks

The GitHub workflow compiles Kotlin and C++, runs unit tests, validates APK metadata with `aapt`, checks the package, minimum SDK, launcher icon resources and verifies `lib/armeabi-v7a/libglocal_native.so` exists.

## Not yet verified

- Installation and inference on a physical Redmi 9A
- Sustained thermal behaviour
- Every GGUF architecture and quantization
- Out-of-memory boundaries under MIUI

No physical-device result should be inferred from a successful hosted build.
