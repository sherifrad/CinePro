#!/usr/bin/env bash
# Creates the two keystores that app/build.gradle.kts expects but .gitignore keeps out of git.
# Without them `./gradlew assembleDebug` fails on validateSigningDebug.
set -euo pipefail
cd "$(dirname "$0")/.."

if [ ! -f debug.keystore ]; then
  echo "→ generating debug.keystore"
  keytool -genkeypair -v -keystore debug.keystore \
    -storepass android -keypass android \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Android Debug,O=Android,C=US"
fi

if [ ! -f my-upload-key.jks ]; then
  echo "→ generating my-upload-key.jks (change the passwords before publishing)"
  keytool -genkeypair -v -keystore my-upload-key.jks \
    -storepass cinereel2026 -keypass cinereel2026 \
    -alias upload -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=CinePro,O=CinePro,C=EG"
  echo "export STORE_PASSWORD=cinereel2026"
  echo "export KEY_PASSWORD=cinereel2026"
fi

echo "done."
