// One logger for the helper and for ring-client-api. It never prints objects (an HTTP error object can
// carry request or response bodies), and it masks anything that looks like a token or an email address.
import { useLogger } from 'ring-client-api/util'

function redact(value) {
  if (value instanceof Error) value = value.message
  if (typeof value !== 'string') {
    const status = value && (value.status || value.statusCode)
    return status ? `[response ${status}]` : '[object]'
  }
  return value
    .replace(/[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}/g, '[email]')
    .replace(/[A-Za-z0-9+/_=-]{40,}/g, '[secret]')
}

const stamp = () => new Date().toISOString()
export const log = (...m) => console.log(stamp(), ...m.map(redact))
export const logErr = (...m) => console.error(stamp(), ...m.map(redact))

export function installRingLogger() {
  useLogger({
    logInfo: (...m) => (process.env.STOEP_DEBUG ? log('[ring]', ...m) : undefined),
    logError: (m) => logErr('[ring]', m),
  })
}
