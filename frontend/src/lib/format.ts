const AR_DIGITS = '٠١٢٣٤٥٦٧٨٩'
const FA_DIGITS = '۰۱۲۳۴۵۶۷۸۹'

/** Converts Arabic-Indic (٠-٩) and Persian (۰-۹) digits to standard ASCII digits. */
export function toLatinDigits(input: string): string {
  return input.replace(/[٠-٩۰-۹]/g, (d) => {
    const idx = AR_DIGITS.indexOf(d)
    return String(idx >= 0 ? idx : FA_DIGITS.indexOf(d))
  })
}

/**
 * Normalizes an Egyptian mobile number to the local 11-digit format (01XXXXXXXXX)
 * accepted by the backend's `@EgyptianPhone` validator & `PhoneNormalizer`.
 */
export function normalizeEgyptianPhone(input: string): string {
  let clean = toLatinDigits(input).replace(/[\s\-().]/g, '')
  if (clean.startsWith('+20')) clean = '0' + clean.slice(3)
  else if (clean.startsWith('0020')) clean = '0' + clean.slice(4)
  else if (clean.startsWith('20') && clean.length === 12) clean = '0' + clean.slice(2)
  return clean
}

export const EGYPTIAN_MOBILE_REGEX = /^01[0125]\d{8}$/

export function isEgyptianPhone(value: string): boolean {
  return EGYPTIAN_MOBILE_REGEX.test(normalizeEgyptianPhone(value))
}

export function maskPhone(phone: string): string {
  const normalized = normalizeEgyptianPhone(phone)
  if (normalized.length === 11) {
    return `${normalized.slice(0, 3)}****${normalized.slice(-4)}`
  }
  return phone || '***'
}

/** Formats minor EGP units (piastres, e.g. 15000 -> 150 EGP) or major EGP pounds cleanly. */
export function formatEGP(amountEgp: number): string {
  if (amountEgp <= 0) return 'مجاني'
  return new Intl.NumberFormat('ar-EG', {
    style: 'currency',
    currency: 'EGP',
    maximumFractionDigits: amountEgp % 1 === 0 ? 0 : 2,
  }).format(amountEgp)
}

export function minorToEgp(priceMinor: number): number {
  return Math.max(0, priceMinor) / 100
}

export function egpToMinor(priceEgp: number): number {
  return Math.max(0, Math.round(priceEgp * 100))
}

export const formatNumber = (n: number): string => new Intl.NumberFormat('ar-EG').format(n)

export function formatDate(iso?: string | null, withTime = false): string {
  if (!iso) return '—'
  const d = new Date(iso)
  if (Number.isNaN(d.getTime())) return '—'
  return new Intl.DateTimeFormat('ar-EG', {
    dateStyle: 'medium',
    ...(withTime ? { timeStyle: 'short' } : {}),
  }).format(d)
}

export function formatDuration(totalSeconds?: number | null): string {
  if (totalSeconds === undefined || totalSeconds === null || totalSeconds < 0) return '٠٠:٠٠'
  const s = Math.floor(totalSeconds)
  const h = Math.floor(s / 3600)
  const m = Math.floor((s % 3600) / 60)
  const sec = s % 60
  const pad = (n: number) => String(n).padStart(2, '0')
  return h > 0 ? `${pad(h)}:${pad(m)}:${pad(sec)}` : `${pad(m)}:${pad(sec)}`
}

/** Validates password against backend BCrypt policy (8..72 chars, <=72 UTF-8 bytes). */
export function passwordIssues(pw: string): string[] {
  const issues: string[] = []
  if (pw.length < 8) issues.push('٨ أحرف على الأقل')
  if (new TextEncoder().encode(pw).length > 72) issues.push('تجاوز الحد الأقصى الآمن (٧٢ بايت)')
  if (!/[A-Za-z\u0600-\u06FF]/.test(pw)) issues.push('حرف واحد على الأقل')
  if (!/\d/.test(toLatinDigits(pw))) issues.push('رقم واحد على الأقل')
  return issues
}

export const cn = (...classes: Array<string | false | null | undefined>): string =>
  classes.filter(Boolean).join(' ')
