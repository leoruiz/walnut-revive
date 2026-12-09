#!/bin/sh
set -eu
cd "$(dirname "$0")"
: "${ANDROID_JAR:?Set ANDROID_JAR to a compile SDK android.jar}"
: "${ANDROID_BUILD_TOOLS:?Set ANDROID_BUILD_TOOLS to the Linux build-tools directory}"
: "${FRAME_PAIRING_JAR:?Set the pinned Bouncy Castle J-PAKE build input}"
printf '%s  %s\n' e78f96eb59066c94c94fb2d6b5eb80f52feac6f5f9776898634f8addec6e2137 "$FRAME_PAIRING_JAR" | sha256sum -c -
export PATH="$ANDROID_BUILD_TOOLS:$PATH"
mkdir -p out/classes out/dex out/tests out/client
javac --release 8 -encoding UTF-8 -cp "$ANDROID_JAR:$FRAME_PAIRING_JAR" -d out/classes src/*.java
javac --release 8 -cp "out/classes:$FRAME_PAIRING_JAR" -d out/tests tests/*.java
java -cp out/classes:out/tests app.ruiz.framecontroller.DisplayWindowTest
java -cp out/classes:out/tests app.ruiz.framecontroller.StatusApiTest
java -cp out/classes:out/tests app.ruiz.framecontroller.FrameScheduleTest
java -cp out/classes:out/tests app.ruiz.framecontroller.NightWakeTest
java -cp out/classes:out/tests app.ruiz.framecontroller.FrameKeyMapTest
java -cp out/classes:out/tests app.ruiz.framecontroller.FrameBrightnessTest
java -cp out/classes:out/tests app.ruiz.framecontroller.FrameNameTest
java -cp out/classes:out/tests app.ruiz.framecontroller.ScheduleTextTest
java -cp out/classes:out/tests app.ruiz.framecontroller.GestureFilterTest
java -cp out/classes:out/tests app.ruiz.framecontroller.ControlModeTest
java -cp out/classes:out/tests app.ruiz.framecontroller.PhotoAppListTest
java -cp out/classes:out/tests app.ruiz.framecontroller.PhotoAppGrantsTest
java -cp out/classes:out/tests app.ruiz.framecontroller.FocusRepairTest
java -cp out/classes:out/tests app.ruiz.framecontroller.AccessibilityListTest
java -cp "out/classes:out/tests:$FRAME_PAIRING_JAR" app.ruiz.framecontroller.FrameWireTest
javac --release 8 -cp "$FRAME_PAIRING_JAR" -d out/client src/FrameWire.java client/FrameClient.java
jar cfe out/frame-lan-client.jar app.ruiz.framecontroller.FrameClient -C out/client .
jar cf out/classes.jar -C out/classes .
java -cp "$ANDROID_BUILD_TOOLS/lib/d8.jar" com.android.tools.r8.R8 --min-api 33 \
    --lib "$ANDROID_JAR" --pg-conf frame-r8.pro --output out/dex out/classes.jar "$FRAME_PAIRING_JAR"
aapt2 compile --dir res -o out/resources.zip
aapt2 link --manifest AndroidManifest.xml -I "$ANDROID_JAR" -o out/unsigned.apk out/resources.zip
(cd out/dex && zip -q ../unsigned.apk classes.dex)
zipalign -f 4 out/unsigned.apk out/aligned.apk
if [ -n "${FRAME_PLATFORM_CERT:-}" ]; then
    : "${FRAME_PLATFORM_KEY:?Set FRAME_PLATFORM_KEY to the matching PKCS#8 key}"
    apk=out/frame-controller-system.apk
    apksigner sign --v4-signing-enabled false --key "$FRAME_PLATFORM_KEY" \
        --cert "$FRAME_PLATFORM_CERT" --out "$apk" out/aligned.apk
    apksigner verify --print-certs "$apk" | grep -Fx \
        'Signer #1 certificate SHA-256 digest: c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8'
else
    : "${FRAME_DEBUG_KEY:?Set FRAME_DEBUG_KEY to a dedicated debug keystore}"
    apk=out/frame-controller-debug.apk
    apksigner sign --v4-signing-enabled false --ks "$FRAME_DEBUG_KEY" --ks-pass pass:android \
        --out "$apk" out/aligned.apk
fi
zipalign -c 4 "$apk"
apksigner verify --verbose --min-sdk-version 33 "$apk"
