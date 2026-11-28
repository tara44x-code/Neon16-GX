#!/usr/bin/env bash
# Downloads the libretro cores (Snes9x = SNES, FCEUmm = NES/FDS, Genesis Plus GX = Sega, PicoDrive = 32X, FinalBurn Neo = Neo Geo) for each ABI
# into app/src/main/jniLibs so they ship inside the APK.
# Snes9x and Genesis Plus GX are licensed for NON-COMMERCIAL use only -> this app must stay free.
set -euo pipefail
cd "$(dirname "$0")/.."

BASE="https://buildbot.libretro.com/nightly/android/latest"
CORES=("genesis_plus_gx" "snes9x" "fceumm" "picodrive" "fbneo")
ABIS=("arm64-v8a" "armeabi-v7a")

tmp="$(mktemp -d)"
for abi in "${ABIS[@]}"; do
  out="app/src/main/jniLibs/$abi"
  mkdir -p "$out"
  for core in "${CORES[@]}"; do
    name="${core}_libretro_android.so"
    echo ">> $abi / $name"
    curl -fL --retry 3 -o "$tmp/$name.zip" "$BASE/$abi/$name.zip"
    unzip -o -q "$tmp/$name.zip" -d "$tmp/$abi"
    # The "lib" prefix is required so Android extracts it to nativeLibraryDir.
    mv "$tmp/$abi/$name" "$out/lib$name"
  done
done
rm -rf "$tmp"
echo "Cores ready."
