#!/bin/bash
# Compilo sin Gradle: nativo para las 4 ABI, Java, aapt2 y firmo con
# mi clave, que no va en el repo. La clave se pasa por entorno.
set -e
cd "$(dirname "$0")"
TC="${ANDROID_TOOLCHAIN:-$HOME/workspace/android-toolchain}"
export JAVA_HOME="$TC/jdk"; export PATH="$JAVA_HOME/bin:$PATH"
SDK="$TC/sdk"; NDK="$SDK/ndk/26.3.11579264"; BT="$SDK/build-tools/34.0.0"
AJAR="$SDK/platforms/android-34/android.jar"
STRIP="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip"
export SOURCE_DATE_EPOCH=$(TZ=Europe/Madrid date -d "2026-11-10 00:00:00" +%s)
rm -rf build; mkdir -p build/classes build/apk
for ABI in arm64-v8a armeabi-v7a x86_64 x86; do
  echo "=== $ABI ==="; mkdir -p "build/native-$ABI" "build/apk/lib/$ABI"
  cmake -S app/src/main/cpp -B "build/native-$ABI" \
    -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$ABI" -DANDROID_PLATFORM=android-26 \
    -DCMAKE_BUILD_TYPE=Release -DCMAKE_CXX_FLAGS_RELEASE="-O3 -DNDEBUG" > "build/cmake-$ABI.log"
  cmake --build "build/native-$ABI" -j4
  cp "build/native-$ABI/libm8axcifras.so" "build/apk/lib/$ABI/"
  "$STRIP" --strip-unneeded "build/apk/lib/$ABI/libm8axcifras.so"
done
javac -encoding UTF-8 -source 8 -target 8 -classpath "$AJAR" -d build/classes $(find app/src/main/java -name '*.java')
"$BT/d8" --lib "$AJAR" --min-api 26 --output build/apk $(find build/classes -name '*.class')
"$BT/aapt2" compile --dir app/src/main/res -o build/res.zip
"$BT/aapt2" link -o build/unsigned.apk -I "$AJAR" build/res.zip \
  --manifest app/src/main/AndroidManifest.xml \
  --min-sdk-version 26 --target-sdk-version 34 \
  --version-code 27 --version-name 10.03.77
cd build/apk; touch -d "@$SOURCE_DATE_EPOCH" classes.dex $(find lib -type f)
zip -q -X -r ../unsigned.apk classes.dex lib; cd ../..
python3 - build/unsigned.apk <<'PY'
import zipfile,shutil,sys
src=sys.argv[1]; tmp=src+".tmp"; fecha=(2026,11,10,0,0,0)
with zipfile.ZipFile(src) as zin, zipfile.ZipFile(tmp,"w") as zout:
    for info in zin.infolist():
        ni=zipfile.ZipInfo(info.filename,fecha); ni.compress_type=info.compress_type
        ni.external_attr=info.external_attr; ni.create_system=info.create_system
        zout.writestr(ni,zin.read(info.filename))
shutil.move(tmp,src)
PY
"$BT/zipalign" -f 4 build/unsigned.apk build/aligned.apk
: "${M8AX_KEYSTORE:?}"; : "${M8AX_KS_PASS:?}"
"$BT/apksigner" sign --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true --v4-signing-enabled false --ks "$M8AX_KEYSTORE" --ks-pass "pass:$M8AX_KS_PASS" \
  --key-pass "pass:$M8AX_KS_PASS" --out build/M8AX-Cifras.apk build/aligned.apk
"$BT/apksigner" verify --verbose --print-certs build/M8AX-Cifras.apk
"$BT/aapt2" dump badging build/M8AX-Cifras.apk | head -n 6
mkdir -p "$HOME/workspace/your_files"
cp build/M8AX-Cifras.apk "$HOME/workspace/your_files/M8AX-Cifras.apk"
unzip -l "$HOME/workspace/your_files/M8AX-Cifras.apk"
sha256sum "$HOME/workspace/your_files/M8AX-Cifras.apk"; ls -lh "$HOME/workspace/your_files/M8AX-Cifras.apk"