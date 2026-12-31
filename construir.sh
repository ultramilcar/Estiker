#!/usr/bin/env bash
# Construye Estiker solo con las herramientas del SDK de Android (sin Gradle).
# Uso: ANDROID_HOME=... TERCEROS=... ./construir.sh "arm64-v8a armeabi-v7a" salida.apk
# Firma: KS (almacén PKCS12), KS_PASS. Sin ellos usa una firma de prueba.
set -euo pipefail
cd "$(dirname "$0")"
ABIS=${1:-"arm64-v8a armeabi-v7a"}
SALIDA=${2:-"$PWD/salida/Estiker.apk"}
SDK=${ANDROID_HOME:?}
BT=$SDK/build-tools/35.0.0
JAR=$SDK/platforms/android-35/android.jar
NDK=${NDK:-$SDK/ndk/27.2.12479018}
O=${OBRA:-$PWD/obra}
M=app/src/main
. <(sed -n 's/^\(codigo\|version\)=\(.*\)$/\1="\2"/p' version.properties)
rm -rf "$O/apk" "$O/gen" "$O/clases" "$O/dex"
mkdir -p "$O/apk/lib" "$O/gen" "$O/clases" "$O/dex" "$(dirname "$SALIDA")"

for abi in $ABIS; do
  cmake -S $M/cpp -B "$O/cpp-$abi" -G Ninja -DCMAKE_BUILD_TYPE=Release \
    -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$abi" -DANDROID_PLATFORM=android-28 -DANDROID_STL=c++_static \
    -DTERCEROS="${TERCEROS:?}" > "$O/cmake-$abi.log" 2>&1 || { tail -30 "$O/cmake-$abi.log"; exit 1; }
  ninja -C "$O/cpp-$abi" estiker > "$O/ninja-$abi.log" 2>&1 || { grep -A5 error "$O/ninja-$abi.log" | head -40; exit 1; }
  mkdir -p "$O/apk/lib/$abi"
  "$NDK"/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip --strip-unneeded \
    -o "$O/apk/lib/$abi/libestiker.so" "$O/cpp-$abi/libestiker.so"
done

"$BT/aapt2" compile --dir $M/res -o "$O/res.zip"
"$BT/aapt2" link -o "$O/base.apk" -I "$JAR" --manifest $M/AndroidManifest.xml -A $M/assets \
  --java "$O/gen" --min-sdk-version 28 --target-sdk-version 34 \
  --version-code "$codigo" --version-name "$version" -0 bin "$O/res.zip"
find $M/java "$O/gen" -name '*.java' > "$O/fuentes.txt"
javac -encoding UTF-8 -source 17 -target 17 -classpath "$JAR" -d "$O/clases" -Xlint:-options -nowarn @"$O/fuentes.txt" 2>&1 | grep -v -E '^Note:|Picked up' || true
test -f "$O/clases/com/bernardofunes/estiker/Principal.class"
"$BT/d8" --release --lib "$JAR" --min-api 28 --output "$O/dex" $(find "$O/clases" -name '*.class') 2>&1 | grep -v 'Picked up' || true
cp "$O/base.apk" "$O/sin.apk"
(cd "$O/dex" && zip -q "$O/sin.apk" classes.dex)
(cd "$O/apk" && zip -q -0 -r "$O/sin.apk" lib)
"$BT/zipalign" -f -P 16 4 "$O/sin.apk" "$O/alineado.apk"
if [ -z "${KS:-}" ]; then
  KS=$O/prueba.p12; KS_PASS=prueba123
  [ -f "$KS" ] || keytool -genkeypair -storetype PKCS12 -keystore "$KS" -storepass $KS_PASS -alias estiker \
    -keyalg RSA -keysize 2048 -validity 10000 -dname CN=Prueba 2>/dev/null
fi
KS_PASS="$KS_PASS" "$BT/apksigner" sign --ks "$KS" --ks-type PKCS12 --ks-pass env:KS_PASS \
  --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true --out "$SALIDA" "$O/alineado.apk"
rm -f "$SALIDA.idsig"
echo "Listo: $SALIDA ($(stat -c%s "$SALIDA") bytes), versión $version ($codigo)"
