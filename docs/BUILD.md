# Build

Prerequisites: JDK 17, Android SDK 35, NDK 27.2.12479018 and CMake 3.22.1.

llama.cpp is pinned to tag `b6000` (commit `4762ad7316dcdec20016ab5985fb46a27902204d`). The sources must sit in `llama.cpp/` at the repository root; they are ignored by git and fetched in CI.

```bash
git clone https://github.com/gikoko611/Glocal-free.git
cd Glocal-free
git init llama.cpp && cd llama.cpp
git remote add origin https://github.com/ggml-org/llama.cpp.git
git fetch --depth=1 origin 4762ad7316dcdec20016ab5985fb46a27902204d
git checkout FETCH_HEAD && cd ..
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease
```

CI renames the outputs to:

- `G-LOCAL-DEBUG.apk` (debug-signed, installable)
- `G-LOCAL-ARMV7.apk` (release build, unsigned until a keystore is configured)

## Release signing

Add repository secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`, then extend the workflow to decode the keystore and run `apksigner`. No credentials are stored in this repository.
