#!/usr/bin/env bash
# Generates local debug.keystore and my-upload-key.jks for CLI builds after cloning outside AI Studio.
# Note: Do NOT commit keystore files to version control.
set -euo pipefail

if [[ -f "debug.keystore" ]]; then
  echo "debug.keystore already exists — skipping."
else
  keytool -genkeypair -v \
    -keystore debug.keystore \
    -storepass android \
    -alias androiddebugkey \
    -keypass android \
    -keyalg RSA \
    -keysize 2048 \
    -validity 10000 \
    -dname "CN=Android Debug,O=Android,C=US"
fi

if [[ -f "my-upload-key.jks" ]]; then
  echo "my-upload-key.jks already exists — skipping."
else
  keytool -genkeypair -v \
    -keystore my-upload-key.jks \
    -storepass cinereel2026 \
    -alias upload \
    -keypass cinereel2026 \
    -keyalg RSA \
    -keysize 2048 \
    -validity 10000 \
    -dname "CN=CinePro,O=CinePro,C=EG"
fi

echo ""
echo "Keystores ready:"
echo "  debug.keystore   -> alias: androiddebugkey | storepass/keypass: android"
echo "  my-upload-key.jks -> alias: upload          | storepass/keypass: cinereel2026"
