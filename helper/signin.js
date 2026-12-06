#!/usr/bin/env node
// Sign in to Ring once, in this terminal: email, password (hidden), then the two-step code Ring sends.
// Only the resulting refresh token is kept, in data/token.json (owner-only). The password is never stored
// or logged. A running helper notices the new token within a few seconds.
import readline from 'node:readline'
import { RingRestClient } from 'ring-client-api/rest-client'
import { writeJson, ensureDataDir } from './lib/store.js'
import { installRingLogger } from './lib/log.js'

installRingLogger()

function ask(question, { hidden = false } = {}) {
  return new Promise((resolve) => {
    const rl = readline.createInterface({ input: process.stdin, output: process.stdout, terminal: true })
    if (hidden) {
      rl._writeToOutput = (s) => {
        if (s.startsWith(question)) rl.output.write(question)
        else if (s.includes('\n') || s.includes('\r')) rl.output.write('\n')
        else rl.output.write('*'.repeat(s.length))
      }
    }
    rl.question(question, (answer) => {
      rl.close()
      resolve(answer.trim())
    })
  })
}

const email = await ask('Ring email: ')
const password = await ask('Ring password: ', { hidden: true })
const client = new RingRestClient({ email, password, controlCenterDisplayName: 'Stoep' })

let auth
try {
  auth = await client.getCurrentAuth()
} catch (e) {
  if (!client.promptFor2fa) {
    console.error('\nSign-in failed. Check the email and password, then run this again.')
    process.exit(1)
  }
  console.log(`\n${client.promptFor2fa}`)
  for (let tries = 0; !auth && tries < 5; tries++) {
    const code = await ask('Two-step code: ')
    try {
      auth = await client.getAuth(code)
    } catch {
      console.log('That code did not work. Try again.')
    }
  }
}
if (!auth) {
  console.error('Sign-in did not finish.')
  process.exit(1)
}

ensureDataDir()
writeJson('token.json', { refreshToken: auth.refresh_token, savedAt: new Date().toISOString() })
console.log('\nSigned in. The token is saved in data/token.json on this machine only.')
console.log('Ring will list this sign-in as "Stoep" in Control Center, where you can remove it at any time.')
process.exit(0)
