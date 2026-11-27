#!/usr/bin/env bash
# Downloads the prebuilt libretro cores used by Neon16 GX into app/src/main/jniLibs/<abi>/.
#   Snes9x          -> SNES
#   FCEUmm          -> NES / Famicom
#   Genesis Plus GX -> Sega Mega Drive / Genesis, Master System, Game Gear
# Builds come from the LemuroidCores repository (Android builds of libretro cores, already named lib*.so).
set -euo pipefail
VERSION="${CORES_VERSION:-1.17.0}"
BASE="https://github.com/Swordfish90/LemuroidCores/raw/${VERSION}"
CORES="snes9x fceumm genesis_plus_gx"
ABIS="${ABIS:-arm64-v8a armeabi-v7a x86_64}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
for core in $CORES; do
  for abi in $ABIS; do
    dest="$ROOT/app/src/main/jniLibs/$abi/lib${core}_libretro_android.so"
    mkdir -p "$(dirname "$dest")"
    if [ -s "$dest" ]; then echo "✓ $abi/$core (cached)"; continue; fi
    echo "↓ $abi/$core"
    curl -fsSL --retry 4 --retry-delay 3 -o "$dest" "$BASE/lemuroid_core_${core}/src/main/jniLibs/${abi}/lib${core}_libretro_android.so"
    # Sanity check: must be an ELF shared object, not an HTML error page / LFS pointer
    head -c 4 "$dest" | grep -q "ELF" || { echo "✗ $dest is not an ELF file"; exit 1; }
  done
done
ls -la "$ROOT"/app/src/main/jniLibs/*/
