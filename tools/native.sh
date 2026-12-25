#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
set -euo pipefail
cd "$(dirname "$0")/.."
ndk="${ANDROID_NDK_HOME:-${ANDROID_HOME:-$HOME/Android/Sdk}/ndk/28.0.13004108}"
bin="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
export CARGO_BUILD_JOBS=2
export CARGO_ENCODED_RUSTFLAGS="--remap-path-prefix=$PWD=/src"$'\x1f'"--remap-path-prefix=${CARGO_HOME:-$HOME/.cargo}=/cargo"$'\x1f'"-Clink-arg=-Wl,-z,max-page-size=16384"
for pair in x86_64:x86_64-linux-android arm64-v8a:aarch64-linux-android; do
    abi=${pair%:*}
    target=${pair#*:}
    key=${target//-/_}
    export "CARGO_TARGET_${key^^}_LINKER=$bin/${target}30-clang"
    args=()
    if ! compgen -G "$(rustc --print target-libdir --target "$target")/libstd-*.rlib" >/dev/null; then
        test -f "$(rustc --print sysroot)/lib/rustlib/src/rust/library/std/Cargo.toml"
        export RUSTC_BOOTSTRAP=1
        args=(-Zbuild-std=std,panic_abort)
    fi
    cargo build --manifest-path core/Cargo.toml --target "$target" --release --locked "${args[@]}"
    install -Dm644 "core/target/$target/release/libduobox.so" "app/build/rust/$abi/libduobox.so"
done
