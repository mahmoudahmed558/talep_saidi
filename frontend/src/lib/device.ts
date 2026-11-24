/**
 * Device identity helper (D-021: single registered device per student).
 * Generates a stable random UUIDv4 per browser profile stored in localStorage (`ts.device.id`).
 * Never Fingerprints hardware/canvas/PII.
 */
const DEVICE_STORAGE_KEY = 'ts.device.id'

function generateUuid(): string {
  if (globalThis.crypto?.randomUUID) {
    return globalThis.crypto.randomUUID()
  }
  const bytes = new Uint8Array(16)
  globalThis.crypto.getRandomValues(bytes)
  return Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('')
}

export function getDeviceFingerprint(): string {
  try {
    let existing = localStorage.getItem(DEVICE_STORAGE_KEY)
    if (!existing || existing.trim().length < 16) {
      existing = generateUuid()
      localStorage.setItem(DEVICE_STORAGE_KEY, existing)
    }
    return existing
  } catch {
    return 'ephemeral-' + generateUuid()
  }
}

export function getDeviceLabel(): string {
  const ua = typeof navigator !== 'undefined' ? navigator.userAgent : ''
  const browser = /Edg\//.test(ua)
    ? 'Edge'
    : /Chrome\//.test(ua)
      ? 'Chrome'
      : /Firefox\//.test(ua)
        ? 'Firefox'
        : /Safari\//.test(ua)
          ? 'Safari'
          : 'Browser'
  const os = /Android/.test(ua)
    ? 'Android'
    : /iPhone|iPad/.test(ua)
      ? 'iOS'
      : /Windows/.test(ua)
        ? 'Windows'
        : /Mac OS/.test(ua)
          ? 'macOS'
          : /Linux/.test(ua)
            ? 'Linux'
            : 'Device'
  return `${browser} (${os})`
}
