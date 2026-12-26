#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
set -euo pipefail
cd "$(dirname "$0")/.."
tools="${ANDROID_HOME:-$HOME/Android/Sdk}/build-tools/36.0.0"
apk="${1:-dist/Rooftop-1.3.0.apk}"
(cd dist && sha256sum -c SHA256SUMS)
cmp "$apk" dist/Rooftop-1.3.0.apk
"$tools/apksigner" verify --print-certs "$apk"
"$tools/zipalign" -c -P 16 4 "$apk"
"$tools/aapt" dump badging "$apk" | grep -E '^(package|sdkVersion|targetSdkVersion|native-code|launchable-activity):'
permissions=$("$tools/aapt" dump permissions "$apk")
printf '%s\n' "$permissions"
test "$(printf '%s\n' "$permissions" | grep '^uses-permission:' | sort)" = "uses-permission: name='android.permission.INTERACT_ACROSS_PROFILES'
uses-permission: name='tw.chris.duobox.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION'
uses-permission: name='tw.chris.duobox.HUB'"
"$tools/aapt" dump xmltree "$apk" AndroidManifest.xml | grep -F 'android.intent.action.SEND'
python3 - "$apk" <<'PY'
import sys,struct,zipfile,os
with zipfile.ZipFile(sys.argv[1]) as z:
    assert not any(n.endswith(('.jks','.keystore','.p12','.pem','.key')) for n in z.namelist())
    assert {n for n in z.namelist() if n.endswith('.so')} == {'lib/'+abi+'/'+lib for abi in ['arm64-v8a','x86_64'] for lib in ['libduobox.so','libandroidx.graphics.path.so']}
    for n in z.namelist():
        if not n.endswith('.so'): continue
        b=z.read(n)
        assert b.startswith(b'\x7fELF\x02\x01') and os.fsencode(os.path.expanduser('~/')) not in b
        offset,=struct.unpack_from('<Q',b,32)
        size,count=struct.unpack_from('<HH',b,54)
        ph=[struct.unpack_from('<IIQQQQQQ',b,offset+i*size) for i in range(count)]
        align=[hdr[-1] for hdr in ph if hdr[0]==1]
        assert align and min(align)>=16384
        print(n,align)
PY
