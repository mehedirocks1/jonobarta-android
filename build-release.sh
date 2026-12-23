#!/bin/bash
# Jonobarta release build: signed APK (direct install) + signed AAB (Play upload).
# Upload key: release/upload-keystore.jks — BACK IT UP OFFLINE with
# release/keystore-credentials.txt. With Play App Signing this is the UPLOAD
# key only; Google holds the final app signing key, and a lost upload key can
# be reset via Play Console support.
set -e
cd "$(dirname "$0")"
export JAVA_HOME="$PWD/tools/jdk-17.0.21.1+2"
export PATH="$JAVA_HOME/bin:$PATH"
BT="$PWD/tools/bt36/android-16"
AJAR="$PWD/tools/android-36/android-36/android.jar"
BUNDLETOOL="$PWD/tools/bundletool-all-1.18.3.jar"
MIN=24; TARGET=36; VER=25.0
mkdir -p build release

# --- upload keystore (generated once) ---
KS=release/upload-keystore.jks
CRED=release/keystore-credentials.txt
if [ ! -f "$KS" ]; then
  PASS=$(head -c 48 /dev/urandom | base64 | tr -dc 'A-Za-z0-9' | head -c 32)
  keytool -genkeypair -keystore "$KS" -alias jonobarta-upload -keyalg RSA -keysize 4096 \
    -validity 10000 -storepass "$PASS" -keypass "$PASS" \
    -dname "CN=Mehedi Hasan, O=Jonobarta, L=Dhaka, C=BD" >/dev/null 2>&1
  printf 'keystore=upload-keystore.jks\nalias=jonobarta-upload\nstore_password=%s\nkey_password=%s\n' "$PASS" "$PASS" > "$CRED"
  chmod 600 "$KS" "$CRED"
  echo "Generated new upload keystore."
fi
PASS=$(grep '^store_password=' "$CRED" | cut -d= -f2-)

# --- compile ---
rm -rf build/classes build/dex build/module && mkdir -p build/classes build/dex build/module
"$BT/aapt2" compile --dir res -o build/res.zip
javac -encoding UTF-8 -source 17 -target 17 -cp "$AJAR" -d build/classes src/com/jonobarta/app/*.java
"$BT/d8" --lib "$AJAR" --min-api $MIN --output build/dex $(find build/classes -name '*.class')

# --- release APK ---
"$BT/aapt2" link -o build/unsigned.apk -I "$AJAR" --manifest AndroidManifest.xml build/res.zip \
  --min-sdk-version $MIN --target-sdk-version $TARGET
(cd build && zip -q unsigned.apk -j dex/classes.dex)
"$BT/zipalign" -f 4 build/unsigned.apk build/aligned.apk
"$BT/apksigner" sign --ks "$KS" --ks-key-alias jonobarta-upload \
  --ks-pass "pass:$PASS" --key-pass "pass:$PASS" \
  --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true \
  --out jonobarta-$VER-release.apk build/aligned.apk
rm -f jonobarta-$VER-release.apk.idsig

# --- AAB (proto-format module) ---
"$BT/aapt2" link --proto-format -o build/proto.apk -I "$AJAR" --manifest AndroidManifest.xml build/res.zip \
  --min-sdk-version $MIN --target-sdk-version $TARGET
mkdir -p build/module/manifest build/module/dex
(cd build/module && unzip -q -o ../proto.apk)
mv build/module/AndroidManifest.xml build/module/manifest/AndroidManifest.xml
cp build/dex/classes.dex build/module/dex/
rm -f build/base.zip
(cd build/module && zip -q -r ../base.zip manifest dex res resources.pb)
java -jar "$BUNDLETOOL" build-bundle --modules=build/base.zip \
  --output=jonobarta-$VER.aab --overwrite
jarsigner -keystore "$KS" -storepass "$PASS" -keypass "$PASS" \
  -sigalg SHA256withRSA -digestalg SHA-256 jonobarta-$VER.aab jonobarta-upload >/dev/null

# --- verify ---
echo "== APK =="
"$BT/apksigner" verify --verbose --print-certs jonobarta-$VER-release.apk | head -12
"$BT/aapt2" dump badging jonobarta-$VER-release.apk | head -4
echo "== AAB =="
java -jar "$BUNDLETOOL" validate --bundle=jonobarta-$VER.aab && echo "bundletool validate: OK"
jarsigner -verify jonobarta-$VER.aab >/dev/null && echo "AAB signature: OK"
ls -lh jonobarta-$VER-release.apk jonobarta-$VER.aab
