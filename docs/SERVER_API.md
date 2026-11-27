# Neon16 GX — Server API

The app talks to **your own server** over plain HTTP(S). Set its address in
**التخصيص والثيمات ← سيرفر الألعاب ← رابط السيرفر** (e.g. `https://games.example.com` or `http://192.168.1.10:8080`).
If you set a token, every request carries `Authorization: Bearer <token>`.

A ready-to-run implementation is in [`server/server.js`](../server/server.js) (Node 18+, no dependencies).
If you already have a server, implement the endpoints below (or put a small adapter in front of it).

| Method | Path | Purpose |
|---|---|---|
| GET | `/api/status` | Health check. Returns `{"name": "...", "version": "...", "motd": "..."}`. Any 2xx = online. |
| GET | `/api/games` | Game catalog (see below). Either a JSON array or `{"games": [...]}`. |
| GET | *(game `url`)* | Raw ROM bytes or a `.zip` containing one ROM. |
| GET | `/api/saves/{gameId}` | List of cloud saves: `[{"slot": "state", "size": 1234, "updatedAt": 1700000000000}]` |
| GET | `/api/saves/{gameId}/{slot}` | Download a save (binary). 404 if none. |
| PUT | `/api/saves/{gameId}/{slot}` | Upload a save (binary body, `application/octet-stream`). |

`gameId` is the CRC32 of the ROM file (8 hex digits, e.g. `A1B2C3D4`), so the same game on two phones shares its cloud saves.
The app uses slot `state` (save state) and `sram` (in-game battery save).

## Catalog entry

```json
{
  "id": "nes-alter-ego",
  "title": "Alter Ego",
  "system": "nes",
  "url": "/files/nes/alter_ego.nes",
  "file": "alter_ego.nes",
  "size": 40976,
  "description": "Homebrew puzzle platformer"
}
```

- `system`: `snes`, `nes`, `fds`, `genesis`, `sms`, `gg`, `sg` — or `sega` (then the extension decides).
  If omitted, it is guessed from the file extension.
- `url`: absolute (`https://cdn.example.com/x.sfc`) or relative to the server base URL.
- `file`: optional; used to detect the format. Defaults to the last segment of `url`.

## Running the reference server

```bash
cd server
mkdir -p games/snes games/nes games/sega
# copy ROMs you are allowed to distribute into those folders
TOKEN=my-secret PORT=8080 node server.js
```

Expose it on the internet behind HTTPS (nginx, Caddy, Cloudflare Tunnel…) or use it directly on your LAN.

> This server is only for the game catalog and cloud saves. Online two-player uses the existing
> relay (`RELAY_URL`, Cloudflare Worker shared with NeonDrive / DragonNES); change it in
> Settings ← اللعب الأونلاين or with the `RELAY_URL` repository variable at build time.
