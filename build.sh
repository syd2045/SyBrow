#!/usr/bin/env bash
# Build APK di PC (Linux/macOS) atau Termux. Pakai: ./build.sh [debug|release]
set -euo pipefail
cd "$(dirname "$0")"

case "${1:-debug}" in
    debug)   task=assembleDebug;   out=app/build/outputs/apk/debug/app-debug.apk ;;
    release) task=assembleRelease; out=app/build/outputs/apk/release/app-release.apk ;;
    *) echo "Pakai: $0 [debug|release]"; exit 1 ;;
esac

command -v java >/dev/null || { echo "JDK 17 belum terpasang (Termux: pkg install openjdk-17)"; exit 1; }

if [ ! -f local.properties ]; then
    sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
    if [ -z "$sdk" ]; then
        for d in "$HOME/Android/Sdk" "$HOME/Library/Android/sdk" "$HOME/android-sdk"; do
            if [ -d "$d" ]; then sdk="$d"; break; fi
        done
    fi
    [ -n "$sdk" ] || { echo "Android SDK tidak ditemukan. Set ANDROID_HOME dulu."; exit 1; }
    echo "sdk.dir=$sdk" > local.properties
fi

args=()
# AAPT2 dari Google Maven dibuat untuk x86_64, jadi Termux harus memakai aapt2 miliknya sendiri.
if [ -n "${TERMUX_VERSION:-}" ]; then
    command -v aapt2 >/dev/null || { echo "Jalankan: pkg install aapt2"; exit 1; }
    args+=("-Pandroid.aapt2FromMavenOverride=$(command -v aapt2)")
fi

bash ./gradlew "$task" ${args[@]+"${args[@]}"}
echo "Selesai: $PWD/$out"
