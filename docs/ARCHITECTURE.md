# Neon16 GX — Architecture

Android emulator for **SNES, NES and SEGA** (Mega Drive/Genesis, Master System, Game Gear),
written in Kotlin + Jetpack Compose, running libretro cores through
[LibretroDroid](https://github.com/Swordfish90/LibretroDroid).

## Emulation
| System | Core | Extensions |
|---|---|---|
| SNES | Snes9x | sfc smc fig swc bs |
| NES / Famicom | FCEUmm | nes fds unf unif |
| SEGA | Genesis Plus GX | md gen smd bin sms gg sg |

Cores are **not committed**. `scripts/fetch-cores.sh` downloads prebuilt Android builds into
`app/src/main/jniLibs/<abi>/` and the CI runs it before `assembleDebug`.
`.zip` ROMs are unpacked on import.

## Code map
```
app/src/main/java/com/neon16/gx/
  MainActivity.kt        dashboard: home, library, favorites, history, saves, server, LAN pad, themes, settings
  GameActivity.kt        GLRetroView + touch pad + in-game menu (save/load slots, cheats, fast-forward, filters,
                         Wi-Fi player 2, cloud save upload/download), physical gamepad & keyboard input
  core/ConsoleSystem.kt  systems, cores, extensions, button layouts
  data/GameLibrary.kt    ROM import (copies into app storage, SHA-1 id), library index, save paths
  data/Settings.kt       preferences, cheats storage
  net/ServerClient.kt    HTTP client for the user's server (docs/SERVER_API.md)
  net/LanLink.kt         Wi-Fi second-controller link (TCP 5516, UDP discovery 5517)
  ui/                    neon theme, virtual gamepad
server/server.js         reference server (catalog, downloads, cloud saves)
```

## Saves
- Battery saves (SRAM): restored at boot, flushed every 30 s and on exit → `files/saves/<id>.srm`
- Save states: slots 1–3 + automatic slot 0 written on exit and loaded on next launch → `files/states/<id>/`
- Cloud: in-game menu uploads/downloads `state` and `sram` to the configured server.

## Multiplayer
"يد تحكم لاسلكية": a second phone on the same Wi-Fi becomes player 2's controller for the game running on
the first phone. Real two-screen netplay (rollback/lockstep) is not implemented.

## Legal
No commercial ROMs are bundled. LibretroDroid is GPLv3; Snes9x and Genesis Plus GX are non-commercial
licenses, so the app must be distributed free of charge.
