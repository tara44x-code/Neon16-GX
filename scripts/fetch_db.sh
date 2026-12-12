#!/usr/bin/env bash
# Bundles the game database + cheat files for every supported console inside the APK, so games
# are identified and cheats work with NO internet. (CI runs this automatically.)
set -euo pipefail
cd "$(dirname "$0")/.."

# KEY | libretro-database name | metadat folder of the DAT
SYSTEMS=(
  "SNES|Nintendo - Super Nintendo Entertainment System|no-intro"
  "NES|Nintendo - Nintendo Entertainment System|no-intro"
  "FDS|Nintendo - Family Computer Disk System|no-intro"
  "GENESIS|Sega - Mega Drive - Genesis|no-intro"
  "SEGA_32X|Sega - 32X|no-intro"
  "SEGA_CD|Sega - Mega-CD - Sega CD|redump"
  "MASTER_SYSTEM|Sega - Master System - Mark III|no-intro"
  "GAME_GEAR|Sega - Game Gear|no-intro"
  "SG1000|Sega - SG-1000|no-intro"
  "NEO_GEO|FBNeo - Arcade Games|"
)
FBNEO_DAT="metadat/fbneo-split/FBNeo - Arcade Games.dat"
NEOGEO_DAT="dat/SNK - Neo Geo.dat"

tmp="$(mktemp -d)"
git clone -q --depth 1 --filter=blob:none --sparse https://github.com/libretro/libretro-database "$tmp/db"
paths=("$FBNEO_DAT" "$NEOGEO_DAT")
for s in "${SYSTEMS[@]}"; do
  IFS='|' read -r key name folder <<< "$s"
  paths+=("cht/$name")
  [ -n "$folder" ] && paths+=("metadat/$folder/$name.dat")
done
git -C "$tmp/db" sparse-checkout set --no-cone "${paths[@]/#//}"

assets="app/src/main/assets"
rm -rf "$assets/db" "$assets/cheats.zip"
mkdir -p "$assets/db" "$tmp/cht"
for s in "${SYSTEMS[@]}"; do
  IFS='|' read -r key name folder <<< "$s"
  if [ -n "$folder" ]; then
    if [ -f "$tmp/db/metadat/$folder/$name.dat" ]; then cp "$tmp/db/metadat/$folder/$name.dat" "$assets/db/$key.dat"
    else echo "warn: no DAT for $name"; fi
  fi
  if [ -d "$tmp/db/cht/$name" ]; then
    mkdir -p "$tmp/cht/$key"
    cp "$tmp/db/cht/$name/"*.cht "$tmp/cht/$key/"
  fi
done

# Neo Geo: short set name -> full name (FinalBurn Neo list), flag 1 = known Neo Geo game.
python3 - "$tmp/db/$FBNEO_DAT" "$tmp/db/$NEOGEO_DAT" "$assets/db/NEO_GEO.tsv" <<'PY'
import re, sys
fbneo, neogeo, out = sys.argv[1:4]
names = {}
text = open(fbneo, encoding="utf-8", errors="replace").read()
for m in re.finditer(r'game \(\s*name "([^"]+)"(.*?)\n\)', text, re.S):
    r = re.search(r'rom \( name ([^\s"]+?)\.zip ', m.group(2))
    if r: names[r.group(1).lower()] = m.group(1)
neo = set()
for m in re.finditer(r'rom \( name "?([^"\s]+)\.neo"?', open(neogeo, encoding="utf-8", errors="replace").read()):
    neo.add(m.group(1).lower())
with open(out, "w", encoding="utf-8") as f:
    for short in sorted(set(names) | neo):
        f.write(f"{short}\t{names.get(short, short)}\t{1 if short in neo else 0}\n")
print(f"NEO_GEO.tsv: {len(names)} FBNeo sets, {len(neo)} Neo Geo games")
PY

( cd "$tmp/cht" && zip -q -r -9 "$OLDPWD/$assets/cheats.zip" . )

# FinalBurn Neo reads its own cheat files (<set>.ini), not libretro .cht codes.
git clone -q --depth 1 https://github.com/finalburnneo/FBNeo-cheats "$tmp/fbcheats"
rm -f "$assets/fbneo_cheats.zip"
( cd "$tmp/fbcheats/cheats" && zip -q -9 "$OLDPWD/$assets/fbneo_cheats.zip" *.ini )
echo "FBNeo cheats: $(ls "$tmp/fbcheats/cheats" | wc -l) files"
date -u +%Y-%m-%d > "$assets/db/version.txt"
rm -rf "$tmp"
echo "Offline database ready:"; ls -la "$assets/db" "$assets/cheats.zip"
