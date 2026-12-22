#!/bin/bash
set -e
cd "$(dirname "$0")"
export JAVA_HOME="$PWD/tools/jdk-17.0.21.1+2"
export PATH="$JAVA_HOME/bin:$PATH"
BT="$PWD/tools/android-14"
AJAR="$PWD/tools/android-34/android.jar"
rm -rf build/classes build/dex && mkdir -p build/classes build/dex
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -o build/unsigned.apk -I "$AJAR" --manifest AndroidManifest.xml build/res.zip --min-sdk-version 24 --target-sdk-version 34
javac -encoding UTF-8 -source 17 -target 17 -cp "$AJAR" -d build/classes src/com/jonobarta/app/*.java
"$BT/d8" --lib "$AJAR" --min-api 24 --output build/dex $(find build/classes -name '*.class')
cd build && zip -q unsigned.apk -j dex/classes.dex && cd ..
"$BT/zipalign" -f 4 build/unsigned.apk build/aligned.apk
"$BT/apksigner" sign --ks build/debug.keystore --ks-pass pass:android --key-pass pass:android --out jonobarta-2.0.apk build/aligned.apk
"$BT/apksigner" verify --verbose jonobarta-2.0.apk | head -5
ls -lh jonobarta-2.0.apk
