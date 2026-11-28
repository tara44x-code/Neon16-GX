#!/usr/bin/env bash
# Bundles the game database + all SNES / NES / Sega cheat files inside the APK, so games are
# identified and cheats work with NO internet. (CI runs this automatically.)
set -euo pipefail
cd "$(dirname "$0")/.."

SYSTEMS=(
  "SNES|Nintendo - Super Nintendo Entertainment System"
  "NES|Nintendo - Nintendo Entertainment System"
  "FDS|Nintendo - Family Computer Disk System"
  "GENESIS|Sega - Mega Drive - Genesis"
  "SEGA_32X|Sega - 32X"
  "MASTER_SYSTEM|Sega - Master System - Mark III"
  "GAME_GEAR|Sega - Game Gear"
  "SG1000|Sega - SG-1000"
)

tmp="$(mktemp -d)"
git clone -q --depth 1 --filter=blob:none --sparse https://github.com/libretro/libretro-database "$tmp/db"
paths=()
for s in "${SYSTEMS[@]}"; do
  name="${s#*|}"
  paths+=("cht/$name" "metadat/no-intro/$name.dat")
done
git -C "$tmp/db" sparse-checkout set --no-cone "${paths[@]/#//}"

assets="app/src/main/assets"
rm -rf "$assets/db" "$assets/cheats.zip"
mkdir -p "$assets/db" "$tmp/cht"
for s in "${SYSTEMS[@]}"; do
  key="${s%%|*}"; name="${s#*|}"
  if [ -f "$tmp/db/metadat/no-intro/$name.dat" ]; then cp "$tmp/db/metadat/no-intro/$name.dat" "$assets/db/$key.dat"; else echo "warn: no DAT for $name"; fi
  if [ -d "$tmp/db/cht/$name" ]; then
    mkdir -p "$tmp/cht/$key"
    cp "$tmp/db/cht/$name/"*.cht "$tmp/cht/$key/"
  fi
done
( cd "$tmp/cht" && zip -q -r -9 "$OLDPWD/$assets/cheats.zip" . )
date -u +%Y-%m-%d > "$assets/db/version.txt"
rm -rf "$tmp"
echo "Offline database ready:"; ls -la "$assets/db" "$assets/cheats.zip"
