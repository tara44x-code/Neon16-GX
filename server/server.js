#!/usr/bin/env node
/*
 * Neon16 GX reference server — zero dependencies, Node.js 18+.
 *
 *   node server.js                       # http://0.0.0.0:8080
 *   PORT=9000 TOKEN=secret node server.js
 *
 * Layout on disk:
 *   games/snes/*.sfc|smc|zip   games/nes/*.nes|zip   games/sega/*.md|gen|sms|gg|zip
 *   games/games.json (optional) — overrides the directory scan with your own catalog
 *   saves/<gameId>/<slot>.bin   — written by the app ("state" and "sram" slots)
 *
 * Only put games you have the right to distribute here (homebrew, your own dumps for personal use).
 * The API is documented in ../docs/SERVER_API.md.
 */
const http = require('http');
const fs = require('fs');
const path = require('path');

const PORT = parseInt(process.env.PORT || '8080', 10);
const TOKEN = process.env.TOKEN || '';
const NAME = process.env.SERVER_NAME || 'Neon16 Server';
const MOTD = process.env.MOTD || 'أهلاً بك في سيرفر Neon16';
const GAMES_DIR = path.resolve(process.env.GAMES_DIR || path.join(__dirname, 'games'));
const SAVES_DIR = path.resolve(process.env.SAVES_DIR || path.join(__dirname, 'saves'));
const MAX_SAVE = 16 * 1024 * 1024;
const VERSION = '1.0.0';

const SYSTEMS = {
  snes: ['sfc', 'smc', 'fig', 'swc', 'bs', 'zip'],
  nes: ['nes', 'fds', 'unf', 'unif', 'zip'],
  sega: ['md', 'gen', 'smd', 'bin', '32x', 'sms', 'gg', 'sg', 'zip'],
};
const SAFE = /^[A-Za-z0-9._-]{1,128}$/;

for (const d of [GAMES_DIR, SAVES_DIR, ...Object.keys(SYSTEMS).map((s) => path.join(GAMES_DIR, s))]) {
  fs.mkdirSync(d, { recursive: true });
}

function send(res, code, body, type = 'application/json; charset=utf-8') {
  const data = typeof body === 'string' || Buffer.isBuffer(body) ? body : JSON.stringify(body);
  res.writeHead(code, { 'Content-Type': type, 'Access-Control-Allow-Origin': '*' });
  res.end(data);
}

function titleOf(file) {
  return file.replace(/\.[^.]+$/, '').replace(/_/g, ' ').replace(/\s*[[(][^\])]*[\])]/g, '').trim() || file;
}

function catalog() {
  const custom = path.join(GAMES_DIR, 'games.json');
  if (fs.existsSync(custom)) return JSON.parse(fs.readFileSync(custom, 'utf8'));
  const out = [];
  for (const [system, exts] of Object.entries(SYSTEMS)) {
    const dir = path.join(GAMES_DIR, system);
    for (const file of fs.readdirSync(dir).sort()) {
      const ext = file.split('.').pop().toLowerCase();
      if (!exts.includes(ext)) continue;
      const stat = fs.statSync(path.join(dir, file));
      out.push({
        id: `${system}-${file}`,
        title: titleOf(file),
        system,
        file,
        size: stat.size,
        url: `/files/${system}/${encodeURIComponent(file)}`,
      });
    }
  }
  return out;
}

function authorized(req) {
  if (!TOKEN) return true;
  return (req.headers.authorization || '') === `Bearer ${TOKEN}`;
}

const server = http.createServer((req, res) => {
  const url = new URL(req.url, 'http://localhost');
  const parts = url.pathname.split('/').filter(Boolean).map(decodeURIComponent);
  console.log(new Date().toISOString(), req.method, url.pathname);

  if (url.pathname === '/' || url.pathname === '/health') return send(res, 200, { ok: true, name: NAME });
  if (!authorized(req)) return send(res, 401, { error: 'unauthorized' });

  try {
    // GET /api/status
    if (req.method === 'GET' && url.pathname === '/api/status') {
      return send(res, 200, { name: NAME, version: VERSION, motd: MOTD, systems: Object.keys(SYSTEMS) });
    }
    // GET /api/games
    if (req.method === 'GET' && url.pathname === '/api/games') return send(res, 200, catalog());

    // GET /files/<system>/<file>
    if (req.method === 'GET' && parts[0] === 'files' && parts.length === 3) {
      const [, system, file] = parts;
      const dir = path.join(GAMES_DIR, system);
      const p = path.join(dir, file);
      if (!SYSTEMS[system] || path.dirname(p) !== dir || file.includes('..')) return send(res, 400, { error: 'bad path' });
      if (!fs.existsSync(p)) return send(res, 404, { error: 'not found' });
      const stat = fs.statSync(p);
      res.writeHead(200, { 'Content-Type': 'application/octet-stream', 'Content-Length': stat.size });
      return fs.createReadStream(p).pipe(res);
    }

    // /api/saves/<gameId>[/<slot>]
    if (parts[0] === 'api' && parts[1] === 'saves' && parts[2]) {
      const gameId = parts[2];
      const slot = parts[3];
      if (!SAFE.test(gameId) || (slot && !SAFE.test(slot))) return send(res, 400, { error: 'bad id' });
      const dir = path.join(SAVES_DIR, gameId);

      if (req.method === 'GET' && !slot) {
        if (!fs.existsSync(dir)) return send(res, 200, []);
        return send(res, 200, fs.readdirSync(dir).filter((f) => f.endsWith('.bin')).map((f) => {
          const st = fs.statSync(path.join(dir, f));
          return { slot: f.slice(0, -4), size: st.size, updatedAt: Math.round(st.mtimeMs) };
        }));
      }
      if (req.method === 'GET' && slot) {
        const p = path.join(dir, `${slot}.bin`);
        if (!fs.existsSync(p)) return send(res, 404, { error: 'no save' });
        return send(res, 200, fs.readFileSync(p), 'application/octet-stream');
      }
      if ((req.method === 'PUT' || req.method === 'POST') && slot) {
        const chunks = [];
        let size = 0;
        req.on('data', (c) => {
          size += c.length;
          if (size > MAX_SAVE) { send(res, 413, { error: 'too large' }); req.destroy(); return; }
          chunks.push(c);
        });
        req.on('end', () => {
          if (size > MAX_SAVE) return;
          fs.mkdirSync(dir, { recursive: true });
          fs.writeFileSync(path.join(dir, `${slot}.bin`), Buffer.concat(chunks));
          send(res, 200, { ok: true, size });
        });
        return;
      }
    }
    send(res, 404, { error: 'not found' });
  } catch (e) {
    console.error(e);
    send(res, 500, { error: String(e.message || e) });
  }
});

server.listen(PORT, '0.0.0.0', () => {
  console.log(`${NAME} listening on http://0.0.0.0:${PORT}`);
  console.log(`games: ${GAMES_DIR}\nsaves: ${SAVES_DIR}\nauth:  ${TOKEN ? 'Bearer token required' : 'open'}`);
});
