#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
ANDROID_JAR="${ANDROID_JAR:-$PWD/tools/platform/android-35/android.jar}"
BUILD_TOOLS="${BUILD_TOOLS:-$PWD/tools/build-tools/android-15}"
ECJ_JAR="${ECJ_JAR:-$PWD/tools/ecj.jar}"
SIGN_KEY="${SIGN_KEY:-$PWD/private-sign/offline-connect.p12}"
SIGN_ALIAS=offline-connect
BC_JAR="${BC_JAR:-$PWD/tools/bcprov.jar}"
mkdir -p out/classes out/gen out/dex out/test release
rm -rf out/classes out/gen out/dex out/test
mkdir -p out/classes out/gen out/dex out/test
python3 - <<'PY'
from pathlib import Path
p=Path('app/src/main/AndroidManifest.xml').read_text()
p=p.replace('<manifest xmlns:android="http://schemas.android.com/apk/res/android">','<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="org.offlineconnect" android:versionCode="10" android:versionName="0.10.0">\n <uses-sdk android:minSdkVersion="26" android:targetSdkVersion="35"/>',1)
Path('out/AndroidManifest.xml').write_text(p)
PY
"$BUILD_TOOLS/aapt2" compile --dir app/src/main/res -o out/resources.zip
"$BUILD_TOOLS/aapt2" link -o out/base.apk -I "$ANDROID_JAR" --manifest out/AndroidManifest.xml --java out/gen --auto-add-overlay out/resources.zip
java -jar "$ECJ_JAR" -source 8 -target 8 -encoding UTF-8 -classpath "$ANDROID_JAR:$BC_JAR" -d out/classes $(find app/src/main/java out/gen -name '*.java') >out/compile.log 2>&1
java -jar "$ECJ_JAR" -source 8 -target 8 -encoding UTF-8 -classpath "$BC_JAR" -d out/test app/src/main/java/org/offlineconnect/SecureChannel.java app/src/main/java/org/offlineconnect/JoinCode.java  app/src/main/java/org/offlineconnect/CallMediaState.java app/src/main/java/org/offlineconnect/VoiceCodec.java app/src/main/java/org/offlineconnect/PairRequest.java app/src/main/java/org/offlineconnect/VoiceControlState.java app/src/main/java/org/offlineconnect/GroupVoiceMixer.java app/src/main/java/org/offlineconnect/ResumeHandshake.java app/src/main/java/org/offlineconnect/RecoveryPlan.java app/src/main/java/org/offlineconnect/ChatText.java app/src/main/java/org/offlineconnect/CallLayoutState.java tests/CallLayoutTest.java tests/ChatTextTest.java tests/ProtocolTest.java tests/JoinCodeTest.java tests/VoiceTest.java tests/PairRequestTest.java tests/VoiceControlTest.java app/src/main/java/org/offlineconnect/GroupWifiAddress.java tests/GroupWifiTest.java tests/GroupVoiceTest.java tests/RecoveryTest.java >out/test-compile.log 2>&1
java -cp "out/test:$BC_JAR" org.offlineconnect.ProtocolTest | tee out/protocol-test.txt
java -cp "out/test:$BC_JAR" org.offlineconnect.CallLayoutTest | tee -a out/protocol-test.txt
java -cp "out/test:$BC_JAR" org.offlineconnect.ChatTextTest | tee -a out/protocol-test.txt
java -cp "out/test:$BC_JAR" org.offlineconnect.JoinCodeTest | tee -a out/protocol-test.txt
java -cp "out/test:$BC_JAR" org.offlineconnect.VoiceTest | tee -a out/protocol-test.txt
java -cp "out/test:$BC_JAR" org.offlineconnect.PairRequestTest | tee -a out/protocol-test.txt
java -cp "out/test:$BC_JAR" org.offlineconnect.VoiceControlTest | tee -a out/protocol-test.txt
java -cp "out/test:$BC_JAR" org.offlineconnect.GroupWifiTest | tee -a out/protocol-test.txt
java -cp "out/test:$BC_JAR" org.offlineconnect.GroupVoiceTest | tee -a out/protocol-test.txt
java -cp "out/test:$BC_JAR" org.offlineconnect.RecoveryTest | tee -a out/protocol-test.txt
# Proximity threshold policy and guard compilation use platform classes; no physical sensor is simulated.
java -jar "$ECJ_JAR" -source 8 -target 8 -encoding UTF-8 -classpath "$ANDROID_JAR" -d out/test app/src/main/java/org/offlineconnect/CallProximityGuard.java tests/CallProximityTest.java
java -cp "out/test:$ANDROID_JAR" org.offlineconnect.CallProximityTest | tee -a out/protocol-test.txt
java -jar "$ECJ_JAR" -source 8 -target 8 -encoding UTF-8 -classpath "out/classes:$ANDROID_JAR" -d out/test tests/ThemePaletteTest.java
java -cp "out/test:out/classes:$ANDROID_JAR" org.offlineconnect.ThemePaletteTest | tee -a out/protocol-test.txt
python3 - "$BC_JAR" <<'PYBC'
import sys,zipfile
with zipfile.ZipFile(sys.argv[1]) as src, zipfile.ZipFile("out/bc-android.jar","w",zipfile.ZIP_DEFLATED) as dst:
 for info in src.infolist():
  if info.filename.endswith(".class") and not info.filename.startswith("META-INF/") and info.filename!="module-info.class": dst.writestr(info.filename,src.read(info))
PYBC
"$BUILD_TOOLS/d8" --release --min-api 26 --lib "$ANDROID_JAR" --output out/dex $(find out/classes -name '*.class') out/bc-android.jar
cp out/base.apk out/unsigned.apk
(cd out/dex && zip -q -0 ../unsigned.apk classes*.dex)
zip -q -j out/unsigned.apk BOUNCY-CASTLE-NOTICE.txt
"$BUILD_TOOLS/zipalign" -f -p 4 out/unsigned.apk out/aligned.apk
# Create the signing key once, and keep it outside all published source and artifacts.
if [[ ! -f "$SIGN_KEY" ]]; then
  mkdir -p "$(dirname "$SIGN_KEY")"; chmod 700 "$(dirname "$SIGN_KEY")"
  read -r -s -p "New local signing password: " OFFLINE_SIGN_PASSWORD; echo; export OFFLINE_SIGN_PASSWORD
  keytool -genkeypair -keystore "$SIGN_KEY" -storetype PKCS12 -storepass:env OFFLINE_SIGN_PASSWORD -alias "$SIGN_ALIAS" -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=Offline Connect Development'
  chmod 600 "$SIGN_KEY"
fi
if [[ -z "${OFFLINE_SIGN_PASSWORD:-}" ]]; then read -r -s -p "Signing password: " OFFLINE_SIGN_PASSWORD; echo; export OFFLINE_SIGN_PASSWORD; fi
"$BUILD_TOOLS/apksigner" sign --ks "$SIGN_KEY" --ks-key-alias "$SIGN_ALIAS" --ks-pass env:OFFLINE_SIGN_PASSWORD --out release/Offline-Connect-0.10.0.apk out/aligned.apk
"$BUILD_TOOLS/apksigner" verify --verbose --print-certs release/Offline-Connect-0.10.0.apk | tee out/apk-verification.txt
"$BUILD_TOOLS/zipalign" -c -p 4 release/Offline-Connect-0.10.0.apk
"$BUILD_TOOLS/aapt" dump badging release/Offline-Connect-0.10.0.apk >out/apk-badging.txt
unzip -t release/Offline-Connect-0.10.0.apk | tail -1
