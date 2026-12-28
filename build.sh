#!/bin/bash
set -e
SDK=/tmp/sdk; BT=$SDK/android-14; PLAT=$SDK/android-34/android.jar; JAVA=/tmp/jdk/bin
DEPS=/tmp/deps
rm -rf build; mkdir -p build/gen build/classes build/dex
$BT/aapt2 compile --dir res -o build/res.zip
$BT/aapt2 link -o build/base.apk -I $PLAT --manifest AndroidManifest.xml -R build/res.zip \
  --java build/gen -A assets --min-sdk-version 24 --target-sdk-version 34 \
  --version-code 1 --version-name 1.0 --auto-add-overlay
CP="$PLAT:$(ls $DEPS/extractor.jar $DEPS/kotlin-stdlib-2.5.0.jar $DEPS/jsoup-1.24.1.jar $DEPS/jsr305-3.0.2.jar $DEPS/protobuf-javalite-4.37.0.jar $DEPS/rhino-1.7.14.jar $DEPS/rhino-engine-1.7.14.jar $DEPS/nanojson.jar | tr '\n' ':')"
$JAVA/javac -nowarn -encoding UTF-8 -source 8 -target 8 -bootclasspath $PLAT -classpath "$CP" -d build/classes \
  $(find src build/gen -name '*.java')
mkdir -p build/all
cp -r build/classes/* build/all/
for j in $DEPS/extractor.jar $DEPS/kotlin-stdlib-2.5.0.jar $DEPS/jsoup-1.24.1.jar $DEPS/jsr305-3.0.2.jar $DEPS/protobuf-javalite-4.37.0.jar $DEPS/rhino-1.7.14.jar $DEPS/rhino-engine-1.7.14.jar $DEPS/nanojson.jar; do
  (cd build/all && unzip -q -o "$j" -x 'META-INF/*' 'module-info.class' 'META-INF/versions/*' || true)
done
$BT/d8 --release --min-api 24 --lib $PLAT \
  --output build/dex \
  $(find build/all -name '*.class')
cp build/base.apk build/app.apk
(cd build/dex && zip -q -X ../app.apk classes*.dex)
if [ ! -f keystore.jks ]; then
  $JAVA/keytool -genkeypair -keystore keystore.jks -alias audiograb -keyalg RSA -keysize 2048 \
    -validity 10000 -storepass audiograb -keypass audiograb \
    -dname "CN=AudioGrab Pro, O=Amin, C=EG" >/dev/null 2>&1
fi
$BT/zipalign -f -p 4 build/app.apk build/aligned.apk
$BT/apksigner sign --ks keystore.jks --ks-pass pass:audiograb --key-pass pass:audiograb \
  --out AudioGrabPro.apk build/aligned.apk
$BT/apksigner verify --print-certs AudioGrabPro.apk | head -4
ls -la AudioGrabPro.apk
