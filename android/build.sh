#!/usr/bin/env bash
# Builds release/TwoPort.apk without the full Android SDK.
#
# Needs: JDK 17+, and these files in ./tools (not committed):
#   android.jar          Android API 30 platform jar (e.g. github.com/Sable/android-platforms, android-30/android.jar)
#   dx.jar               Android dx 30.0.2 (bundled in dex2jar 2.4 as lib/dx-30.0.2.jar)
#   apktool.jar          Apktool 2.10.0
#   uber-apk-signer.jar  uber-apk-signer 1.3.0
#   twoport.jks          signing key (keep it private; updates must use the same key)
set -euo pipefail
cd "$(dirname "$0")"
T=../tools
rm -rf build && mkdir -p build/classes build/app assets

# 1. the screens: the web app is the home screen of the Android app
cp ../web/index.html assets/index.html

# 2. compile the in-app browser
javac -source 8 -target 8 -bootclasspath "$T/android.jar" -d build/classes java/com/twoport/app/MainActivity.java
(cd build/classes && jar cf ../app.jar com)
java -cp "$T/dx.jar" com.android.dx.command.Main --dex --min-sdk-version=24 --output=build/classes.dex build/app.jar

# 3. package resources, manifest and assets, then add the code
cp -r AndroidManifest.xml apktool.yml res assets build/app/
java -jar "$T/apktool.jar" b build/app -o build/unsigned.apk
(cd build && zip -q unsigned.apk classes.dex)

# 4. align and sign
java -jar "$T/uber-apk-signer.jar" -a build/unsigned.apk --ks "$T/twoport.jks" --ksAlias twoport \
  --ksPass "${KS_PASS:?set KS_PASS}" --ksKeyPass "${KS_PASS}" -o build/out
cp build/out/*aligned-signed.apk ../release/TwoPort.apk
echo "Built ../release/TwoPort.apk"
