#!/usr/bin/env bash
# شبكتي العائلة: separate family app, same codebase/protocol as owner v24.
export KOTLIN_OPTS="${KOTLIN_OPTS:--Xmx2560m}"
set -euo pipefail
export JAVA_HOME="${JAVA_HOME:?Set JAVA_HOME to a JDK 17 installation}"
export PATH="$JAVA_HOME/bin:$PATH"
APP="$(cd "$(dirname "$0")" && pwd)"
bash "$APP/restore-assets.sh"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:?Set ANDROID_HOME to your Android SDK}}"
BT="$SDK/build-tools/34.0.0"
DL="${TEST_DEPS_DIR:-$APP/tools/dl}"
KOTLINC="${KOTLINC:-kotlinc}"
KOTLIN_STDLIB="${KOTLIN_STDLIB:-$(dirname "$(command -v "$KOTLINC")")/../lib/kotlin-stdlib.jar}"
mkdir -p "$DL"
for dep in "junit/junit/4.13.2/junit-4.13.2.jar" "org/hamcrest/hamcrest-core/1.3/hamcrest-core-1.3.jar" "org/json/json/20240303/json-20240303.jar"; do f="$DL/$(basename "$dep")"; [ -f "$f" ] || curl -fL "https://repo1.maven.org/maven2/$dep" -o "$f"; done
OUT="${OUT:-$APP/build/shabakaty-family.apk}"
B="$APP/build/family"
rm -rf "$B/classes" "$B/test-classes" "$B/router-classes" "$B/dex"
mkdir -p "$B/classes" "$B/test-classes" "$B/router-classes" "$B/dex"
"$KOTLINC" -jvm-target 17 \
  -classpath "$SDK/platforms/android-34/android.jar" \
  -d "$B/router-classes" \
  "$APP"/app/src/main/java/com/zizo/netsaver/Router*.kt
"$KOTLINC" -jvm-target 17 \
  -classpath "$SDK/platforms/android-34/android.jar:$B/router-classes" \
  -d "$B/classes" \
  $(ls "$APP"/app/src/main/java/com/zizo/netsaver/*.kt | grep -v '/Router')
(cd "$B/router-classes" && cp -r com "$B/classes/")
"$KOTLINC" -jvm-target 17 \
  -module-name netsaver -Xfriend-paths=$B/classes -classpath "$B/classes:$DL/junit-4.13.2.jar:$SDK/platforms/android-34/android.jar" \
  -d "$B/test-classes" \
  "$APP"/app/src/test/java/com/zizo/netsaver/*.kt
java -cp "$B/test-classes:$B/classes:$DL/junit-4.13.2.jar:$DL/hamcrest-core-1.3.jar:$DL/json-20240303.jar:$KOTLIN_STDLIB" \
  org.junit.runner.JUnitCore com.zizo.netsaver.PacketTest com.zizo.netsaver.PrefsLogicTest com.zizo.netsaver.Ipv6Test com.zizo.netsaver.FamilyTest com.zizo.netsaver.SmartTest com.zizo.netsaver.UpdateTest com.zizo.netsaver.V9Test com.zizo.netsaver.StabilityTest com.zizo.netsaver.V12Test com.zizo.netsaver.V13Test com.zizo.netsaver.V14Test com.zizo.netsaver.V15Test com.zizo.netsaver.V17Test com.zizo.netsaver.V19Test com.zizo.netsaver.V21Test com.zizo.netsaver.V23Test com.zizo.netsaver.V24Test com.zizo.netsaver.FamilyAppTest com.zizo.netsaver.V25Test
(cd "$B/classes" && jar cf ../app-classes.jar .)
"$BT/d8" --min-api 24 --lib "$SDK/platforms/android-34/android.jar" \
  --output "$B/dex" "$B/app-classes.jar" \
  "$KOTLIN_STDLIB"
sed -e 's|<manifest |<manifest package="com.zizo.netsaver.family" |' \
    -e 's|android:label="شبكتي"|android:label="شبكتي العائلة"|' \
    -e 's|com.zizo.netsaver.INSTALL_RESULT|com.zizo.netsaver.family.INSTALL_RESULT|' \
  "$APP/app/src/main/AndroidManifest.xml" > "$B/AndroidManifest.xml"
rm -rf "$B/assets-clean"; mkdir -p "$B/assets-clean"; cp "$APP"/app/src/main/assets/*.ttf "$B/assets-clean/"
mkdir -p "$B/res-compiled"
rm -rf "$B/res-clean"; mkdir -p "$B/res-clean"; (cd "$APP/app/src/main/res" && tar cf - --exclude="*.b64" .) | (cd "$B/res-clean" && tar xf -)
"$BT/aapt2" compile --dir "$B/res-clean" -o "$B/res-compiled/res.zip"
"$BT/aapt2" link -o "$B/unsigned.apk" \
  -I "$SDK/platforms/android-34/android.jar" \
  "$B/res-compiled/res.zip" \
  --manifest "$B/AndroidManifest.xml" \
  -A "$B/assets-clean" \
  --min-sdk-version 24 --target-sdk-version 34 \
  --version-code ${VC:-2} --version-name ${VN:-family-1.1}
(cd "$B/dex" && zip -q ../unsigned.apk classes.dex)
"$BT/zipalign" -f 4 "$B/unsigned.apk" "$B/aligned.apk"
# Same fixed signing key as owner app (debug keystore in build/manual).
KS="${KEYSTORE:-$APP/build/manual/debug.keystore}"
mkdir -p "$(dirname "$KS")"
if [ ! -f "$KS" ]; then
  keytool -genkeypair -keystore "$KS" -storepass android -keypass android -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
fi
mkdir -p "$(dirname "$OUT")"
"$BT/apksigner" sign --ks "$KS" \
  --ks-pass pass:android --key-pass pass:android \
  --out "$OUT" "$B/aligned.apk"
"$BT/apksigner" verify "$OUT"
echo "APK: $OUT"
