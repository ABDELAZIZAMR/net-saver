#!/usr/bin/env bash
export KOTLIN_OPTS="${KOTLIN_OPTS:--Xmx2560m}"
set -euo pipefail
export JAVA_HOME="$HOME/workspace/tools/jdk"
export PATH="$JAVA_HOME/bin:$PATH"
APP="$(cd "$(dirname "$0")" && pwd)"
SDK="$HOME/workspace/tools/android-sdk"
BT="$SDK/build-tools/34.0.0"
DL="$HOME/workspace/tools/dl"
OUT="${OUT:-$HOME/workspace/your_files/net-saver/net-saver-v1.apk}"
rm -rf "$APP/build/manual/classes" "$APP/build/manual/test-classes"; mkdir -p "$APP/build/manual/classes" "$APP/build/manual/test-classes" "$APP/build/manual/dex"
# Two-stage compile (router module first) keeps kotlinc heap in bounds.
mkdir -p "$APP/build/manual/router-classes"
"$HOME/workspace/tools/kotlinc/bin/kotlinc" -jvm-target 17 \
  -classpath "$SDK/platforms/android-34/android.jar" \
  -d "$APP/build/manual/router-classes" \
  "$APP"/app/src/main/java/com/zizo/netsaver/Router*.kt
"$HOME/workspace/tools/kotlinc/bin/kotlinc" -jvm-target 17 \
  -classpath "$SDK/platforms/android-34/android.jar:$APP/build/manual/router-classes" \
  -d "$APP/build/manual/classes" \
  $(ls "$APP"/app/src/main/java/com/zizo/netsaver/*.kt | grep -v '/Router')
(cd "$APP/build/manual/router-classes" && cp -r com "$APP/build/manual/classes/")
"$HOME/workspace/tools/kotlinc/bin/kotlinc" -jvm-target 17 \
  -module-name netsaver -Xfriend-paths=$APP/build/manual/classes -classpath "$APP/build/manual/classes:$DL/junit-4.13.2.jar:$SDK/platforms/android-34/android.jar" \
  -d "$APP/build/manual/test-classes" \
  "$APP"/app/src/test/java/com/zizo/netsaver/*.kt
java -cp "$APP/build/manual/test-classes:$APP/build/manual/classes:$DL/junit-4.13.2.jar:$DL/hamcrest-core-1.3.jar:$DL/json-20240303.jar:$HOME/workspace/tools/kotlinc/lib/kotlin-stdlib.jar" \
  org.junit.runner.JUnitCore com.zizo.netsaver.PacketTest com.zizo.netsaver.PrefsLogicTest com.zizo.netsaver.Ipv6Test com.zizo.netsaver.FamilyTest com.zizo.netsaver.SmartTest com.zizo.netsaver.UpdateTest com.zizo.netsaver.V9Test com.zizo.netsaver.StabilityTest com.zizo.netsaver.V12Test com.zizo.netsaver.V13Test com.zizo.netsaver.V14Test com.zizo.netsaver.V15Test com.zizo.netsaver.V17Test com.zizo.netsaver.V19Test com.zizo.netsaver.V21Test com.zizo.netsaver.V23Test com.zizo.netsaver.V24Test
(cd "$APP/build/manual/classes" && jar cf ../app-classes.jar .)
"$BT/d8" --min-api 24 --lib "$SDK/platforms/android-34/android.jar" \
  --output "$APP/build/manual/dex" \
  "$APP/build/manual/app-classes.jar" \
  "$HOME/workspace/tools/kotlinc/lib/kotlin-stdlib.jar"
sed 's|<manifest |<manifest package="com.zizo.netsaver" |' \
  "$APP/app/src/main/AndroidManifest.xml" > "$APP/build/manual/AndroidManifest.xml"
mkdir -p "$APP/build/manual/res-compiled"
"$BT/aapt2" compile --dir "$APP/app/src/main/res" -o "$APP/build/manual/res-compiled/res.zip"
"$BT/aapt2" link -o "$APP/build/manual/unsigned.apk" \
  -I "$SDK/platforms/android-34/android.jar" \
  "$APP/build/manual/res-compiled/res.zip" \
  --manifest "$APP/build/manual/AndroidManifest.xml" \
  -A "$APP/app/src/main/assets" \
  --min-sdk-version 24 --target-sdk-version 34 \
  --version-code ${VC:-1} --version-name ${VN:-1.0}
(cd "$APP/build/manual/dex" && zip -q ../unsigned.apk classes.dex)
"$BT/zipalign" -f 4 "$APP/build/manual/unsigned.apk" "$APP/build/manual/aligned.apk"
if [ ! -f "$APP/build/manual/debug.keystore" ]; then
  keytool -genkeypair -keystore "$APP/build/manual/debug.keystore" \
    -storepass android -keypass android -alias androiddebugkey \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
fi
mkdir -p "$(dirname "$OUT")"
"$BT/apksigner" sign --ks "$APP/build/manual/debug.keystore" \
  --ks-pass pass:android --key-pass pass:android \
  --out "$OUT" "$APP/build/manual/aligned.apk"
"$BT/apksigner" verify "$OUT"
echo "APK: $OUT"
