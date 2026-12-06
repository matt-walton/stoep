// Small JSON files in DATA_DIR, each written atomically and readable by the owner only.
// token.json   the current Ring refresh token (rotated by Ring about hourly)
// pairing.json a one-time pairing code (hashed) and its expiry, written by `npm run pair`
// devices.json TVs that paired, each with a hashed key
import { mkdirSync, readFileSync, renameSync, writeFileSync, statSync, chmodSync } from 'node:fs'
import { createHash, randomBytes, timingSafeEqual } from 'node:crypto'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const here = path.dirname(fileURLToPath(import.meta.url))
export const DATA_DIR = path.resolve(process.env.STOEP_DATA_DIR || path.join(here, '..', 'data'))

export function ensureDataDir() {
  mkdirSync(DATA_DIR, { recursive: true, mode: 0o700 })
  try {
    chmodSync(DATA_DIR, 0o700)
  } catch {}
}

function file(name) {
  return path.join(DATA_DIR, name)
}

export function readJson(name, fallback) {
  try {
    return JSON.parse(readFileSync(file(name), 'utf8'))
  } catch {
    return fallback
  }
}

export function writeJson(name, value) {
  ensureDataDir()
  const tmp = file(`.${name}.${process.pid}.tmp`)
  writeFileSync(tmp, JSON.stringify(value, null, 2), { mode: 0o600 })
  renameSync(tmp, file(name))
}

export function mtime(name) {
  try {
    return statSync(file(name)).mtimeMs
  } catch {
    return 0
  }
}

export const sha256 = (s) => createHash('sha256').update(s).digest('hex')

export function safeEqualHex(a, b) {
  if (typeof a !== 'string' || typeof b !== 'string' || a.length !== b.length) return false
  return timingSafeEqual(Buffer.from(a, 'hex'), Buffer.from(b, 'hex'))
}

export const randomKey = () => randomBytes(32).toString('base64url')

export function randomCode() {
  // 8 digits, no leading-zero surprises on a TV keypad
  return String(10_000_000 + (randomBytes(4).readUInt32BE(0) % 90_000_000))
}
