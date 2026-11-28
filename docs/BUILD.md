# Build

Prerequisites: JDK 17, Android SDK 35, NDK 27.2.12479018 and CMake 3.22.1.

```bash
git clone --recurse-submodules https://github.com/gikoko611/Glocal-free.git
cd Glocal-free
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease
```

Expected renamed CI outputs:

- `G-LOCAL-DEBUG.apk`
- `G-LOCAL-ARMV7.apk`
