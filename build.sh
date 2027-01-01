#!/usr/bin/env bash
set -euo pipefail
mkdir -p out/tests
javac -encoding UTF-8 --release 8 -d out/tests app/src/main/java/ru/sapphire/sms/Rules.java tests/Checks.java
java -ea -cp out/tests ru.sapphire.sms.Checks

sdk="${ANDROID_HOME:?Set ANDROID_HOME}"
bt="$sdk/build-tools/36.0.0"
jar="$sdk/platforms/android-36/android.jar"
src=app/src/main
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir -p "$work/gen" "$work/classes" "$work/dex"
sed 's/<manifest /<manifest package="ru.sapphire.sms" /' "$src/AndroidManifest.xml" >"$work/AndroidManifest.xml"
"$bt/aapt2" compile --dir "$src/res" -o "$work/res.zip"
"$bt/aapt2" link -I "$jar" --manifest "$work/AndroidManifest.xml" \
   --min-sdk-version 26 --target-sdk-version 36 --version-code 3 --version-name 1.2 \
   --java "$work/gen" --auto-add-overlay -o "$work/base.apk" "$work/res.zip"
find "$src/java" "$work/gen" -name '*.java' -print >"$work/src"
javac -encoding UTF-8 --release 8 -cp "$jar" -d "$work/classes" @"$work/src"
( cd "$work/classes" && jar cf "$work/classes.jar" . )
"$bt/d8" --min-api 26 --lib "$jar" --release --output "$work/dex" "$work/classes.jar"
( cd "$work/dex" && zip -q -0 "$work/base.apk" classes*.dex )
"$bt/zipalign" -f -p 4 "$work/base.apk" "$work/aligned.apk"
if [[ -z "${SIGNING_FILE:-}" ]]; then
    export SIGNING_FILE="$work/signer.p12"
    export SMS_PASSWORD="$(openssl rand -hex 32)"
    keytool -genkeypair -storetype PKCS12 -keystore "$SIGNING_FILE" -storepass:env SMS_PASSWORD \
       -alias sms -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=Sapphire SMS"
fi
apk="out/Sapphire-SMS-1.2.apk"
"$bt/apksigner" sign --ks "$SIGNING_FILE" --ks-key-alias sms --ks-pass env:SMS_PASSWORD \
   --v4-signing-enabled false --out "$apk" "$work/aligned.apk"
"$bt/zipalign" -c -p 4 "$apk"
"$bt/apksigner" verify --verbose --print-certs "$apk"
"$bt/aapt2" dump badging "$apk" | head -n 40 || true
"$bt/aapt2" dump permissions "$apk" | tee out/permissions.txt
grep -q 'android.permission.SEND_SMS' out/permissions.txt
grep -q 'android.permission.READ_PHONE_STATE' out/permissions.txt
! grep -Eq 'android.permission.(INTERNET|READ_SMS|READ_CONTACTS|READ_CALL_LOG|CALL_PHONE)' out/permissions.txt || exit 1
( cd out && sha256sum Sapphire-SMS-1.2.apk | tee SHA256SUMS )
if [[ -f tests/Smoke.java ]]; then
    mkdir -p "$work/test-classes" "$work/test-dex"
    "$bt/aapt2" link -I "$jar" --manifest tests/AndroidManifest.xml --min-sdk-version 26 \
      --target-sdk-version 36 -o "$work/test.apk"
    javac -encoding UTF-8 --release 8 -cp "$jar:$work/classes" -d "$work/test-classes" tests/Smoke.java
    ( cd "$work/test-classes" && jar cf "$work/tests.jar" . )
    "$bt/d8" --min-api 26 --lib "$jar" --classpath "$work/classes.jar" --release \
      --output "$work/test-dex" "$work/tests.jar"
    ( cd "$work/test-dex" && zip -q -0 "$work/test.apk" classes*.dex )
    "$bt/zipalign" -f -p 4 "$work/test.apk" "$work/test-aligned.apk"
    "$bt/apksigner" sign --ks "$SIGNING_FILE" --ks-key-alias sms --ks-pass env:SMS_PASSWORD \
      --v4-signing-enabled false --out out/smoke.apk "$work/test-aligned.apk"
fi
# The release key stays off the runner. The same aligned, unsigned payload
# can be signed separately and compared with the instrumented build.
cp "$work/aligned.apk" out/Sapphire-SMS-unsigned.apk
cp "$bt/lib/apksigner.jar" out/apksigner.jar
( cd out && sha256sum apksigner.jar Sapphire-SMS-unsigned.apk | tee input-checksums.txt )
