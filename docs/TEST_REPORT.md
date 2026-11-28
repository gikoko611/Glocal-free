# Test Report

## Automated build results (GitHub-hosted runner)

| Run | Commit | Scope | Result |
|---|---|---|---|
| `46182815646` | `369aa28` | First ARMv7 llama.cpp build | Success |
| `46184603527` | `a32fbc2` | UTF-8 JNI output, chat template, single conversation | Success |
| `46187010744` | `7096cab` | Streaming, tokens/sec, ChatML fallback | Success |

Verified by the workflow on those runs:

- Kotlin compilation and native C/C++ compilation completed.
- Debug and release APKs were generated.
- Package names parsed as `com.gikoko.glocal.debug` and `com.gikoko.glocal`.
- Minimum SDK parsed as API 29 and target SDK as API 35.
- Debug APK contains `lib/armeabi-v7a/libglocal_native.so` and `libc++_shared.so`.
- Debug APK contains the adaptive launcher foreground, background, and monochrome resources.
- No `arm64-v8a` library was found by the validation script.
- Release APK is unsigned and cannot be installed as is.

## Device result reported by the owner

Reported by the repository owner on 2026-11-29, not observed by the developer of these changes:

- Debug APK installed on the owner's phone.
- GGUF import worked.
- Owner's summary: "everything OK".

Not included in that report, so still unknown: which build was installed, which model file was used, whether a full answer was generated, tokens per second, Myanmar text output, and behaviour after several turns.

## Download center branch

Adds resumable GGUF downloads, the GGUF metadata reader, the compatibility analyzer, favorites and the Room 1 to 2 migration. None of it has run on a device. Specific things to check by hand:

- Upgrade from the previous APK keeps already imported models (migration 1 to 2).
- A catalog download completes and the model appears on the Models tab.
- Pause, then Resume, continues from the partial size instead of restarting.
- Turning Wi-Fi off mid-download ends in a Failed or waiting state, and Resume works afterwards.
- The progress notification appears and its Pause action works.
- A wrong SHA-256 is rejected and the file removed.

## Not yet verified

- Stop/cancellation latency while `llama_decode` is executing
- Sustained thermal behaviour
- Every GGUF architecture and quantization
- Out-of-memory boundaries under MIUI
- Accuracy of the memory estimate (it is a heuristic)
- Release signing

No physical-device result should be inferred from a successful hosted build.
