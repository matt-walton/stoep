#!/usr/bin/env node
// Stoep helper: holds the Ring sign-in and serves the paired TV app on your home network.
//   POST /api/pair                          {code, name} -> {key}   (code from `npm run pair`)
//   GET  /api/cameras                       list of cameras
//   GET  /api/cameras/:id/snapshot          latest JPEG (cached)
//   GET  /api/cameras/:id/live/stream.m3u8  live view as HLS (started on demand, stopped when idle)
// Every /api route except /api/pair needs the header  Authorization: Bearer <key>.
import http from 'node:http'
import { mkdtempSync, rmSync, existsSync, createReadStream, readdirSync } from 'node:fs'
import { tmpdir } from 'node:os'
import path from 'node:path'
import { RingApi } from 'ring-client-api'
import { log, logErr, installRingLogger } from './lib/log.js'
import { readJson, writeJson, mtime, sha256, safeEqualHex, randomKey, ensureDataDir } from './lib/store.js'

installRingLogger()
ensureDataDir()

const PORT = Number(process.env.STOEP_PORT || 8787)
// Unset = every interface. Set it to the home-network address so the helper isn't reachable on other networks.
const HOST = process.env.STOEP_HOST || undefined
const FFMPEG = process.env.STOEP_FFMPEG || 'ffmpeg'
// copy = pass Ring's H.264 through (light on CPU); x264 = re-encode with regular keyframes (smoother start)
const VIDEO_MODE = process.env.STOEP_VIDEO || 'x264'
const MAX_LIVE = Number(process.env.STOEP_MAX_LIVE || 4)
const LIVE_IDLE_MS = 30_000
const WIRED_SNAPSHOT_MS = 10_000

// ---------- Ring connection ----------
let ring = null // { api, cameras: Map<id, RingCamera> }
let tokenWrittenByUs = null
let tokenMtime = 0

async function connect() {
  const saved = readJson('token.json', null)
  tokenMtime = mtime('token.json')
  if (!saved?.refreshToken) {
    log('Not signed in yet. Run `npm run signin` on this machine.')
    return
  }
  if (ring) disconnect()
  const api = new RingApi({
    refreshToken: saved.refreshToken,
    controlCenterDisplayName: 'Stoep',
    avoidSnapshotBatteryDrain: true,
    // Re-read device data every minute so a camera that is plugged in or unplugged is noticed.
    cameraStatusPollingSeconds: 60,
    ffmpegPath: FFMPEG,
  })
  api.onRefreshTokenUpdated.subscribe(({ newRefreshToken }) => {
    tokenWrittenByUs = newRefreshToken
    writeJson('token.json', { refreshToken: newRefreshToken, savedAt: new Date().toISOString() })
    tokenMtime = mtime('token.json')
  })
  try {
    const cams = await api.getCameras()
    ring = { api, cameras: new Map(cams.map((c) => [String(c.id), c])) }
    log(`Signed in to Ring. ${cams.length} camera(s) found.`)
    for (const c of cams) log(`  ${c.name}: ${powerLabel(c)}`)
  } catch (e) {
    logErr('Could not reach Ring with the saved sign-in:', e)
    logErr('If this keeps happening, run `npm run signin` again.')
    api.disconnect()
  }
}

function disconnect() {
  for (const id of [...live.keys()]) stopLive(id)
  ring?.api.disconnect()
  ring = null
}

// `npm run signin` writes a new token.json while we run: pick it up.
setInterval(() => {
  const m = mtime('token.json')
  if (m && m !== tokenMtime) {
    const saved = readJson('token.json', null)
    tokenMtime = m
    if (saved?.refreshToken && saved.refreshToken !== tokenWrittenByUs) {
      log('New sign-in found, reconnecting.')
      connect()
    }
  }
}, 3000).unref()

// ---------- Pairing and auth ----------
const pairFailures = { count: 0, until: 0 }

function devices() {
  return readJson('devices.json', [])
}

function authorised(req) {
  const m = /^Bearer (.+)$/.exec(req.headers.authorization || '')
  if (!m) return false
  const h = sha256(m[1])
  return devices().some((d) => safeEqualHex(d.keyHash, h))
}

function pair(body) {
  if (Date.now() < pairFailures.until) return [429, { error: 'Too many wrong codes. Wait a minute.' }]
  const p = readJson('pairing.json', null)
  const code = String(body?.code || '').replace(/\D/g, '')
  if (!p?.codeHash || !(Date.now() < p.expires)) return [403, { error: 'No pairing code is open. Run `npm run pair` on the helper.' }]
  if (!safeEqualHex(p.codeHash, sha256(code))) {
    if (++pairFailures.count >= 5) {
      pairFailures.count = 0
      pairFailures.until = Date.now() + 60_000
      writeJson('pairing.json', {}) // burn the code
    }
    return [403, { error: 'That code is not right.' }]
  }
  pairFailures.count = 0
  writeJson('pairing.json', {}) // one use
  const key = randomKey()
  const name = String(body?.name || 'TV').slice(0, 60)
  writeJson('devices.json', [...devices(), { name, keyHash: sha256(key), paired: new Date().toISOString() }])
  log(`Paired a new TV (${name}).`)
  return [200, { key }]
}

// ---------- Cameras and snapshots ----------
// A battery camera counts as powered when it is plugged in: Ring reports external_connection (charging)
// or power_mode "wired" for it. Wired cameras without a battery are always powered.
function isPowered(c) {
  return !c.operatingOnBattery || c.isCharging
}

function powerLabel(c) {
  if (!c.hasBattery) return 'wired'
  return isPowered(c) ? `plugged in (battery ${c.batteryLevel}%)` : `on battery (${c.batteryLevel}%)`
}

function cameraJson(c) {
  const powered = isPowered(c)
  return {
    id: String(c.id),
    name: c.name,
    kind: c.isDoorbot ? 'doorbell' : 'camera',
    battery: c.hasBattery,
    batteryLevel: c.batteryLevel,
    powered,
    // Live video in the grid only for cameras that are not draining a battery
    liveTile: powered && !c.isOffline,
    offline: c.isOffline,
    refreshSeconds: powered ? WIRED_SNAPSHOT_MS / 1000 : 120,
  }
}

const snaps = new Map() // id -> { buf, at, pending }

async function snapshot(cam) {
  const id = String(cam.id)
  const s = snaps.get(id) || {}
  snaps.set(id, s)
  const fresh = s.buf && Date.now() - s.at < (isPowered(cam) ? WIRED_SNAPSHOT_MS : 600_000)
  if (fresh || cam.snapshotsAreBlocked) return s.buf
  if (!s.pending) {
    s.pending = cam
      .getSnapshot()
      .then((buf) => {
        s.buf = buf
        s.at = Date.now()
      })
      .catch((e) => logErr(`Snapshot failed for ${cam.name}:`, e))
      .finally(() => (s.pending = null))
  }
  if (!s.buf) await s.pending
  return s.buf
}

// ---------- Live view (HLS) ----------
const live = new Map() // id -> { session, dir, lastHit, ended }

async function startLive(cam) {
  const id = String(cam.id)
  if (live.size >= MAX_LIVE) {
    const oldest = [...live.entries()].sort((a, b) => a[1].lastHit - b[1].lastHit)[0]
    if (oldest) stopLive(oldest[0])
  }
  const dir = mkdtempSync(path.join(tmpdir(), 'stoep-'))
  const entry = { session: null, dir, lastHit: Date.now(), ended: false }
  live.set(id, entry)
  const video =
    VIDEO_MODE === 'copy'
      ? ['-vcodec', 'copy']
      : ['-vcodec', 'libx264', '-preset', 'ultrafast', '-tune', 'zerolatency', '-pix_fmt', 'yuv420p',
         '-g', '30', '-keyint_min', '30', '-sc_threshold', '0']
  const hls = (prefix, playlist) => ['-f', 'hls', '-hls_time', '1', '-hls_list_size', '6',
    '-hls_flags', 'delete_segments+independent_segments+omit_endlist',
    '-hls_segment_filename', path.join(dir, `${prefix}%05d.ts`), path.join(dir, playlist)]
  try {
    entry.session = await cam.streamVideo({
      video,
      audio: ['-acodec', 'aac', '-ac', '1', '-b:a', '64k'],
      output: [
        // full quality, for full screen
        ...hls('s', 'stream.m3u8'),
        // small and silent, for a live tile in the grid
        '-vf', 'scale=640:-2', '-vcodec', 'libx264', '-preset', 'ultrafast', '-tune', 'zerolatency',
        '-pix_fmt', 'yuv420p', '-b:v', '700k', '-maxrate', '900k', '-bufsize', '900k',
        '-g', '30', '-keyint_min', '30', '-sc_threshold', '0', '-an',
        ...hls('t', 'tile.m3u8'),
      ],
    })
    entry.session.onCallEnded.subscribe(() => {
      entry.ended = true
      log(`Live view ended for ${cam.name}.`)
    })
    log(`Live view started for ${cam.name}.`)
  } catch (e) {
    logErr(`Live view failed for ${cam.name}:`, e)
    stopLive(id)
  }
  return entry
}

function stopLive(id) {
  const e = live.get(id)
  if (!e) return
  live.delete(id)
  try {
    e.session?.stop()
  } catch {}
  setTimeout(() => rmSync(e.dir, { recursive: true, force: true }), 2000)
}

setInterval(() => {
  for (const [id, e] of live) if (Date.now() - e.lastHit > LIVE_IDLE_MS) stopLive(id)
}, 5000).unref()

async function waitForFile(f, ms) {
  const end = Date.now() + ms
  while (Date.now() < end) {
    if (existsSync(f)) return true
    await new Promise((r) => setTimeout(r, 250))
  }
  return false
}

// ---------- HTTP ----------
function send(res, status, body, type = 'application/json') {
  const data = type === 'application/json' ? JSON.stringify(body) : body
  res.writeHead(status, { 'Content-Type': type, 'Cache-Control': 'no-store' })
  res.end(data)
}

function readBody(req) {
  return new Promise((resolve) => {
    let s = ''
    req.on('data', (c) => {
      s += c
      if (s.length > 4096) req.destroy()
    })
    req.on('end', () => {
      try {
        resolve(JSON.parse(s || '{}'))
      } catch {
        resolve({})
      }
    })
  })
}

const server = http.createServer(async (req, res) => {
  try {
    const url = new URL(req.url, 'http://x')
    const p = url.pathname
    if (p === '/' || p === '/health') return send(res, 200, 'Stoep helper is running.\n', 'text/plain')
    if (p === '/api/pair' && req.method === 'POST') {
      const [status, body] = pair(await readBody(req))
      return send(res, status, body)
    }
    if (!p.startsWith('/api/')) return send(res, 404, { error: 'Not found' })
    if (!authorised(req)) return send(res, 401, { error: 'This TV is not paired.' })
    if (!ring) return send(res, 503, { error: 'The helper is not signed in to Ring. Run `npm run signin` on it.' })

    if (p === '/api/cameras') return send(res, 200, { cameras: [...ring.cameras.values()].map(cameraJson) })

    const m = /^\/api\/cameras\/([^/]+)\/(snapshot|live\/([A-Za-z0-9_.]+))$/.exec(p)
    const cam = m && ring.cameras.get(m[1])
    if (!cam) return send(res, 404, { error: 'No such camera' })

    if (m[2] === 'snapshot') {
      const buf = await snapshot(cam)
      if (!buf) return send(res, 204, '', 'text/plain')
      const age = Math.max(0, Math.round((Date.now() - (snaps.get(String(cam.id))?.at || Date.now())) / 1000))
      res.writeHead(200, { 'Content-Type': 'image/jpeg', 'Cache-Control': 'no-store', 'X-Snapshot-Age': String(age) })
      return res.end(buf)
    }

    const name = m[3]
    let entry = live.get(m[1])
    if (name === 'stream.m3u8' || name === 'tile.m3u8') {
      if (entry?.ended) {
        stopLive(m[1])
        entry = null
      }
      if (!entry) entry = await startLive(cam)
      entry.lastHit = Date.now()
      const f = path.join(entry.dir, name)
      if (!(await waitForFile(f, 25_000))) return send(res, 504, { error: 'The camera did not start streaming.' })
      return createReadStream(f).on('open', () => {
        res.writeHead(200, { 'Content-Type': 'application/vnd.apple.mpegurl', 'Cache-Control': 'no-store' })
      }).pipe(res)
    }
    if (!entry || !/^[st]\d{5}\.ts$/.test(name)) return send(res, 404, { error: 'Not found' })
    entry.lastHit = Date.now()
    const f = path.join(entry.dir, name)
    if (!existsSync(f)) return send(res, 404, { error: 'Segment gone' })
    res.writeHead(200, { 'Content-Type': 'video/mp2t', 'Cache-Control': 'no-store' })
    createReadStream(f).pipe(res)
  } catch (e) {
    logErr('Request failed:', e)
    if (!res.headersSent) send(res, 500, { error: 'Helper error' })
  }
})

// Remove stale stream folders from an earlier run
for (const d of readdirSync(tmpdir())) if (d.startsWith('stoep-')) rmSync(path.join(tmpdir(), d), { recursive: true, force: true })

server.listen(PORT, HOST, () => log(`Stoep helper listening on ${HOST ? `${HOST}:${PORT}` : `port ${PORT}`}.`))
connect()

for (const sig of ['SIGINT', 'SIGTERM'])
  process.on(sig, () => {
    disconnect()
    process.exit(0)
  })
