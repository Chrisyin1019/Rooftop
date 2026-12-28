#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
set -euo pipefail
cd "$(dirname "$0")/.."
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
tools="$ANDROID_HOME/build-tools/36.0.0"
signing="${ROOFTOP_KEYS:-$HOME/.android/rooftop-signing}"
if [ "${1:-}" = init ]; then
    umask 077
    mkdir -m 700 "$signing"
    openssl rand -base64 40 > "$signing/password"
    keytool -genkeypair -storetype PKCS12 -keystore "$signing/upload.p12" -alias duobox \
        -keyalg RSA -keysize 3072 -validity 10950 -dname "CN=Rooftop" \
        -storepass:file "$signing/password" -keypass:file "$signing/password"
    exit
fi
test -s "$signing/upload.p12" && test -s "$signing/password" || { echo 'Missing signing material'; exit 1; }
cargo test --manifest-path core/Cargo.toml --locked
./gradlew "${@:1}" :app:test :app:assembleRelease
mkdir -p dist
unsigned=app/build/outputs/apk/release/app-release-unsigned.apk
version=$("$tools/aapt" dump badging "$unsigned" | sed -n "s/^package: .*versionName='\\([^']*\\)'.*/\\1/p")
[[ "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]
dest="dist/天台-$version.apk"
"$tools/apksigner" sign --ks "$signing/upload.p12" --ks-key-alias duobox --ks-pass "file:$signing/password" \
   --v4-signing-enabled false --out "$dest" "$unsigned"
"$tools/zipalign" -c -P 16 4 "$dest"
"$tools/apksigner" verify --verbose --print-certs "$dest"
(cd dist && sha256sum "${dest##*/}" > SHA256SUMS && cat SHA256SUMS)
