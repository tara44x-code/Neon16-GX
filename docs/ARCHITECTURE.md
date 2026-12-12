# Neon16 GX — Architecture

Android emulator for **SNES, NES / Famicom Disk System and SEGA** (Mega Drive / Genesis, Master System,
Game Gear, SG-1000), built on the NeonDrive engine: Kotlin + Jetpack Compose on top of a vendored and
extended [LibretroDroid](https://github.com/Swordfish90/LibretroDroid) (`libretrodroid/` module, GPLv3).

## Cores (downloaded by `scripts/fetch_cores.sh`, not committed)
| System | Core |
|---|---|
| SNES | Snes9x |
| NES, FDS | FCEUmm |
| Mega Drive, Master System, Game Gear, SG-1000 | Genesis Plus GX |
| Sega 32X | PicoDrive (no BIOS needed) |
| Sega CD / Mega-CD (chd, cue+bin, iso) | Genesis Plus GX + bios_CD_U/E/J.bin |
| Neo Geo (FBNeo .zip sets, .neo) | FinalBurn Neo + neogeo.zip |

## Features → code
| Feature | Where |
|---|---|
| Pick a folder → every game inside (sub-folders, zip) | `data/Library.kt` (`scan`), `ui/LibraryScreen.kt` |
| Game identification (No-Intro CRC32, headerless NES/SNES CRC, cartridge serial, fuzzy title) | `data/GameDatabase.kt`, `data/TitleMatch.kt` |
| Box art, title screen and in-game screenshot | `data/Systems.kt` (`LibretroUrls`, libretro-thumbnails) |
| Cheats: bundled offline pack + automatic online lookup + manual search | `data/Cheats.kt`, `data/OfflineDb.kt`, `scripts/fetch_db.sh` |
| Picture filters: xBRZ, xBR, CUT2, CUT3, CRT, LCD, sharp, auto by GPU | `libretrodroid/src/main/cpp/neonshaders.h`, `device/DeviceProfiler.kt` |
| Screen modes: original, pixel-perfect, 16:9, 16:10, 3:2, full screen (default, under the notch) | `game/GameActivity.kt` |
| Touch controls: every button movable / resizable / hideable, per console; NES turbo | `game/TouchControls.kt` |
| Recording with chosen quality (480p–1440p), screenshots | `game/GameRecorder.kt`, `data/MediaSaver.kt` |
| Two-player lockstep netplay: Wi-Fi (DNS-SD) and online (relay room code) | `net/`, `libretrodroid/src/main/cpp/netplay.h` |
| Rewind, fast-forward, 4 save slots + thumbnails, auto resume, SRAM | `game/GameActivity.kt`, `game/GameMenuActivity.kt` |
| Downloads from share links: Google Drive, Dropbox, MEGA (decrypted in-app), direct links; game packs unpacked | `net/LinkSources.kt`, `MainActivity.kt` (DownloadsScreen) |
| Controller mapping, crash reports | `game/ControllerSetupActivity.kt`, `CrashReporter.kt` |

## Legal
No games or BIOS are bundled. Snes9x and Genesis Plus GX are licensed for non-commercial use only, so
the app must stay free. Code is GPL-3.0-or-later.
