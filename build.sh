#!/bin/bash
# Build without Gradle. Needs Android SDK build-tools (aapt, zipalign, apksigner), d8/r8 and android.jar (API 29).
# usage: ANDROID_JAR=/path/android.jar KEYSTORE=your.jks KS_PASS=... KEY_ALIAS=... ./build.sh out.apk
set -e
OUT=${1:-ProxyFinder.apk}; AJ=${ANDROID_JAR:?set ANDROID_JAR}
B=build; rm -rf $B; mkdir -p $B/gen $B/classes $B/dex
aapt package -f -M AndroidManifest.xml -S res -A assets -I $AJ -F $B/app.unsigned.apk -J $B/gen
javac -nowarn -source 8 -target 8 -encoding UTF-8 -bootclasspath $AJ -classpath $AJ -d $B/classes $B/gen/R.java $(find src -name '*.java')
d8 --lib $AJ --min-api 21 --release --output $B/dex $(find $B/classes -name '*.class')
(cd $B/dex && aapt add ../app.unsigned.apk classes.dex >/dev/null)
zipalign -f 4 $B/app.unsigned.apk $B/app.aligned.apk
apksigner sign --ks "${KEYSTORE:?}" --ks-pass pass:"${KS_PASS:?}" --ks-key-alias "${KEY_ALIAS:?}" --out "$OUT" $B/app.aligned.apk
