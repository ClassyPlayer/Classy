#!/bin/sh
# Builds classy-asr, the speech recogniser of Voice Search, and gets its model.
# Usage: tools/voice_search/build.sh <NDK folder (r27)> [model folder, default ./Voice]
# Needs git, cmake, curl and shasum.
# The program goes into the app (app/src/main/jniLibs/armeabi-v7a/libclassy_asr.so: the APK carries it as a native
# library, so that Android unpacks it ready to start). Copy the model folder to the storage of the player as "Voice".
set -eu

NDK="${1:?Usage: build.sh <NDK folder> [output folder]}"
OUT="${2:-Voice}"
HERE="$(cd "$(dirname "$0")" && pwd)"
PROGRAM="$HERE/../../app/src/main/jniLibs/armeabi-v7a/libclassy_asr.so"
SHERPA_COMMIT=bac966d783e45b7661235bae406a0a38232cb3c4
MODEL=moonshine-tiny-en-2026-02-27
WORK="${TMPDIR:-/tmp}/classy-asr-build"

mkdir -p "$OUT" "$WORK"
OUT="$(cd "$OUT" && pwd)"

if [ ! -d "$WORK/sherpa-onnx/.git" ]; then
  git init -q "$WORK/sherpa-onnx"
  git -C "$WORK/sherpa-onnx" remote add origin https://github.com/k2-fsa/sherpa-onnx
fi
git -C "$WORK/sherpa-onnx" fetch -q --depth 1 origin "$SHERPA_COMMIT"
git -C "$WORK/sherpa-onnx" checkout -q -f FETCH_HEAD

SRC="$WORK/sherpa-onnx/sherpa-onnx/csrc"
cp "$HERE/classy-asr.cc" "$HERE/android_stubs.c" "$SRC/"
# Targets with the names "log" and "android" take the place of the two system libraries that sherpa-onnx links
# and that the NDK has only as shared libraries.
cat >> "$SRC/CMakeLists.txt" <<'CMAKE'

add_library(log STATIC android_stubs.c)
add_library(android STATIC android_stubs.c)
add_executable(classy-asr classy-asr.cc)
target_link_libraries(classy-asr sherpa-onnx-core)
CMAKE

# API 29 and a fully static link: the program has its own C library, so it also starts on Android 4.2 and 4.4.
# (A static program for API 21 does not start there: "TLS segment is underaligned".)
cmake -S "$WORK/sherpa-onnx" -B "$WORK/build" \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=armeabi-v7a -DANDROID_ARM_NEON=ON -DANDROID_PLATFORM=android-29 -DANDROID_STL=c++_static \
  -DCMAKE_BUILD_TYPE=Release -DBUILD_SHARED_LIBS=OFF -DCMAKE_EXE_LINKER_FLAGS=-static \
  -DSHERPA_ONNX_ENABLE_BINARY=ON -DSHERPA_ONNX_ENABLE_JNI=OFF -DSHERPA_ONNX_ENABLE_C_API=OFF \
  -DSHERPA_ONNX_ENABLE_TTS=OFF -DSHERPA_ONNX_ENABLE_SPEAKER_DIARIZATION=OFF -DSHERPA_ONNX_ENABLE_PORTAUDIO=OFF \
  -DSHERPA_ONNX_ENABLE_WEBSOCKET=OFF -DSHERPA_ONNX_ENABLE_PYTHON=OFF -DSHERPA_ONNX_ENABLE_TESTS=OFF \
  -DSHERPA_ONNX_ENABLE_CHECK=OFF
cmake --build "$WORK/build" --target classy-asr -j 4

BIN="$(find "$WORK/build" -type f -name classy-asr | head -n 1)"
STRIP="$(find "$NDK/toolchains/llvm/prebuilt" -name llvm-strip | head -n 1)"
[ -n "$BIN" ] && [ -n "$STRIP" ] || { echo "classy-asr or llvm-strip not found" >&2; exit 1; }
"$STRIP" -o "$PROGRAM" "$BIN"

# The release is immutable, and its files are the ones that the app downloads (VoiceModel.kt)
for file in encoder_model.ort decoder_model_merged.ort tokens.txt SHA256SUMS.txt; do
  if [ ! -f "$WORK/$MODEL/$file" ]; then
    mkdir -p "$WORK/$MODEL"
    # To a temporary name first: a download that stops must not stay as the cached file
    curl -fL -o "$WORK/$MODEL/$file.part" "https://github.com/ClassyPlayer/voice-models/releases/download/$MODEL/$file"
    mv "$WORK/$MODEL/$file.part" "$WORK/$MODEL/$file"
  fi
done
# The LICENSE line is not for a file here
(cd "$WORK/$MODEL" && grep -v ' LICENSE$' SHA256SUMS.txt | shasum -a 256 -c -)
cp "$WORK/$MODEL/encoder_model.ort" "$WORK/$MODEL/decoder_model_merged.ort" "$WORK/$MODEL/tokens.txt" "$OUT/"

echo "Done: $PROGRAM and $OUT"
ls -l "$PROGRAM" "$OUT"
