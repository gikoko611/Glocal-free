#!/usr/bin/env bash
# G LOCAL CI build script. Runs on GitHub-hosted ubuntu-latest.
# Every command is echoed so the failing line is visible in build.log.
set -euxo pipefail

: "${LLAMA_CPP_COMMIT:?}"
: "${ANDROID_NDK_VERSION:?}"
: "${ANDROID_BUILD_TOOLS:?}"
: "${ANDROID_PLATFORM:?}"
: "${ANDROID_CMAKE:?}"

echo "=== Environment ==="
uname -a
java -version 2>&1
gradle --version

echo "=== Fetch pinned llama.cpp (b6000) ==="
rm -rf llama.cpp
git init -q llama.cpp
(
  cd llama.cpp
  git remote add origin https://github.com/ggml-org/llama.cpp.git
  git fetch --depth=1 origin "$LLAMA_CPP_COMMIT"
  git checkout -q FETCH_HEAD
  test "$(git rev-parse HEAD)" = "$LLAMA_CPP_COMMIT"
)

echo "=== Android SDK ==="
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-/usr/local/lib/android/sdk}}"
ls "$SDK"
SDKMANAGER="$SDK/cmdline-tools/latest/bin/sdkmanager"
test -x "$SDKMANAGER"
export ANDROID_HOME="$SDK"
export ANDROID_SDK_ROOT="$SDK"
set +o pipefail
yes 2>/dev/null | "$SDKMANAGER" --licenses >/dev/null 2>&1 || true
set -o pipefail
"$SDKMANAGER" --install \
  "platforms;$ANDROID_PLATFORM" \
  "build-tools;$ANDROID_BUILD_TOOLS" \
  "ndk;$ANDROID_NDK_VERSION" \
  "cmake;$ANDROID_CMAKE" | tail -n 5
ls "$SDK/ndk"
ls "$SDK/cmake"
test -d "$SDK/ndk/$ANDROID_NDK_VERSION"
AAPT="$SDK/build-tools/$ANDROID_BUILD_TOOLS/aapt"
test -x "$AAPT"

echo "=== Gradle: Kotlin compile + unit tests ==="
gradle --no-daemon --console=plain :app:testDebugUnitTest

echo "=== Gradle: assemble debug + release (armeabi-v7a) ==="
gradle --no-daemon --console=plain :app:assembleDebug :app:assembleRelease

echo "=== Rename APKs ==="
ls -R app/build/outputs/apk
DEBUG_APK=app/build/outputs/apk/debug/app-debug.apk
RELEASE_APK=$(ls app/build/outputs/apk/release/*.apk | head -n 1)
test -f "$DEBUG_APK"
test -f "$RELEASE_APK"
cp "$DEBUG_APK" app/build/outputs/apk/G-LOCAL-DEBUG.apk
cp "$RELEASE_APK" app/build/outputs/apk/G-LOCAL-ARMV7.apk
ls -la app/build/outputs/apk/*.apk

echo "=== Validate debug APK ==="
APK=app/build/outputs/apk/G-LOCAL-DEBUG.apk
"$AAPT" dump badging "$APK" | tee apk-badging.txt
grep -q "package: name='com.gikoko.glocal.debug'" apk-badging.txt
grep -q "sdkVersion:'29'" apk-badging.txt
grep -q "application-icon" apk-badging.txt
unzip -l "$APK" | tee apk-contents.txt
grep -q "lib/armeabi-v7a/libglocal_native.so" apk-contents.txt
grep -q "lib/armeabi-v7a/libc++_shared.so" apk-contents.txt
if grep -q "lib/arm64-v8a/" apk-contents.txt; then
  echo "Unexpected arm64-v8a native library in APK"
  exit 1
fi

echo "=== Validate release APK (unsigned unless signing is configured) ==="
"$AAPT" dump badging app/build/outputs/apk/G-LOCAL-ARMV7.apk | head -n 10

echo "=== BUILD OK ==="
