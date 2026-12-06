#!/usr/bin/env node
// Print a one-time code for pairing the Stoep TV app with this helper. Valid for 10 minutes, one use.
import { writeJson, randomCode, sha256 } from './lib/store.js'
import os from 'node:os'

const code = randomCode()
writeJson('pairing.json', { codeHash: sha256(code), expires: Date.now() + 10 * 60 * 1000 })

const port = Number(process.env.STOEP_PORT || 8787)
const host = process.env.STOEP_HOST
const addrs = host ? [`${host}:${port}`] : Object.values(os.networkInterfaces())
  .flat()
  .filter((a) => a && a.family === 'IPv4' && !a.internal)
  .map((a) => `${a.address}:${port}`)

console.log(`Pairing code: ${code.slice(0, 4)} ${code.slice(4)}   (valid 10 minutes, one use)`)
console.log(`Helper address for the TV: ${addrs.join('  or  ') || `<this machine's IP>:${port}`}`)
