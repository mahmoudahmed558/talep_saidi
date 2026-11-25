import { API_BASE_URL } from './config'
import type { ApiErrorEnvelope, ApiResponseEnvelope, RefreshResponseDto } from './types'
import { getDeviceFingerprint, getDeviceLabel } from '@/lib/device'

export class ApiClientError extends Error {
  readonly status: number
  readonly code: string
  readonly correlationId?: string
  readonly retryAfterSeconds?: number
  readonly fieldErrors?: Record<string, string>

  constructor(status: number, body: ApiErrorEnvelope = {}, correlationId?: string, retryAfter?: number) {
    super(body.message || 'حصل خطأ غير متوقع')
    this.name = 'ApiClientError'
    this.status = status
    this.code = body.code || (status === 0 ? 'NETWORK' : `HTTP-${status}`)
    this.correlationId = correlationId || body.correlationId
    this.retryAfterSeconds = retryAfter ?? body.retryAfterSeconds
    this.fieldErrors = body.fieldErrors ?? body.validationErrors
  }

  get isNetwork(): boolean {
    return this.status === 0
  }

  get isRateLimited(): boolean {
    return this.status === 429
  }

  get isDeviceBlocked(): boolean {
    return this.code === 'SEC-008' || this.code === 'SEC-009'
  }
}

export interface RequestOptions {
  body?: unknown
  query?: Record<string, string | number | boolean | undefined | null>
  auth?: boolean
  headers?: Record<string, string>
  signal?: AbortSignal
}

interface RawHttpResult {
  status: number
  headers: Record<string, string>
  data: unknown
}

/**
 * Security invariant (ID-008 / ID-009):
 * Access token lives strictly in JS memory; refresh token is an HttpOnly SameSite=Strict cookie.
 */
let inMemoryAccessToken: string | null = null

export const getAccessToken = (): string | null => inMemoryAccessToken
export const setAccessToken = (token: string | null): void => {
  inMemoryAccessToken = token
}

let onSessionExpiredCallback: (() => void) | null = null
export const setSessionExpiredHandler = (fn: (() => void) | null): void => {
  onSessionExpiredCallback = fn
}

let onDeviceBlockedCallback: ((code: string) => void) | null = null
export const setDeviceBlockedHandler = (fn: ((code: string) => void) | null): void => {
  onDeviceBlockedCallback = fn
}

export function buildApiUrl(path: string, query?: RequestOptions['query']): string {
  const normalizedPath = path.startsWith('/api/')
    ? path
    : `/api/v1${path.startsWith('/') ? path : `/${path}`}`
  if (!query) return normalizedPath

  const params = new URLSearchParams()
  for (const [key, value] of Object.entries(query)) {
    if (value !== undefined && value !== null && value !== '') {
      params.set(key, String(value))
    }
  }
  const qs = params.toString()
  return qs ? `${normalizedPath}?${qs}` : normalizedPath
}

function shouldAttachDeviceHeaders(url: string): boolean {
  return (
    url.includes('/auth/login') ||
    url.includes('/playback') ||
    url.includes('/student/devices')
  )
}

function shouldAttachCsrfHeader(url: string): boolean {
  return url.endsWith('/auth/refresh') || url.endsWith('/auth/logout')
}

async function executeFetch(
  method: string,
  url: string,
  opts: RequestOptions,
  token: string | null,
): Promise<RawHttpResult> {
  const headers: Record<string, string> = {
    Accept: 'application/json',
    ...opts.headers,
  }

  const isFormData = typeof FormData !== 'undefined' && opts.body instanceof FormData
  if (opts.body !== undefined && !isFormData) {
    headers['Content-Type'] = 'application/json'
  }

  if (token && opts.auth !== false) {
    headers.Authorization = `Bearer ${token}`
  }

  if (shouldAttachCsrfHeader(url)) {
    headers['X-Requested-With'] = 'XMLHttpRequest'
  }

  if (shouldAttachDeviceHeaders(url)) {
    headers['X-Device-Fingerprint'] = getDeviceFingerprint()
    headers['X-Device-Label'] = getDeviceLabel()
  }

  let response: Response
  try {
    response = await fetch(API_BASE_URL + url, {
      method,
      headers,
      credentials: 'include',
      body:
        opts.body === undefined
          ? undefined
          : isFormData
            ? (opts.body as FormData)
            : JSON.stringify(opts.body),
      signal: opts.signal,
    })
  } catch (err) {
    if ((err as Error)?.name === 'AbortError') throw err
    throw new ApiClientError(0, {
      code: 'NETWORK',
      message: 'تعذّر الاتصال بالخادم. تأكد من اتصالك بالإنترنت وحاول مرة أخرى.',
    })
  }

  const responseHeaders: Record<string, string> = {}
  response.headers.forEach((v, k) => {
    responseHeaders[k.toLowerCase()] = v
  })

  const rawText = await response.text()
  let parsed: unknown = undefined
  if (rawText) {
    try {
      parsed = JSON.parse(rawText)
    } catch {
      parsed = undefined
    }
  }

  return { status: response.status, headers: responseHeaders, data: parsed }
}

/**
 * Unwraps Spring Boot's `ApiResponse<T>` (`{ success: true, message, data }`) automatically.
 */
export function unwrapApiResponse<T>(payload: unknown): T {
  if (
    payload !== null &&
    typeof payload === 'object' &&
    'success' in payload &&
    typeof (payload as ApiResponseEnvelope<T>).success === 'boolean' &&
    'data' in payload
  ) {
    return (payload as ApiResponseEnvelope<T>).data
  }
  return payload as T
}

/**
 * Extracts raw JWT string from either `AccessTokenViewDto` (`{ accessToken: "..." }`) or plain string.
 */
export function extractJwtString(tokenPayload: unknown): string | null {
  if (typeof tokenPayload === 'string' && tokenPayload.length > 10) {
    return tokenPayload
  }
  if (tokenPayload && typeof tokenPayload === 'object' && 'accessToken' in tokenPayload) {
    const nested = (tokenPayload as { accessToken?: unknown }).accessToken
    if (typeof nested === 'string' && nested.length > 10) return nested
    if (nested && typeof nested === 'object' && 'accessToken' in nested) {
      const inner = (nested as { accessToken?: unknown }).accessToken
      if (typeof inner === 'string' && inner.length > 10) return inner
    }
  }
  return null
}

/** Single-flight silent token refresh so concurrent 401s share a single `/api/v1/auth/refresh` call. */
let pendingRefresh: Promise<boolean> | null = null

export function refreshSession(): Promise<boolean> {
  if (!pendingRefresh) {
    pendingRefresh = (async () => {
      try {
        const res = await executeFetch('POST', '/api/v1/auth/refresh', { auth: false }, null)
        if (res.status >= 200 && res.status < 300 && res.data) {
          const unwrapped = unwrapApiResponse<RefreshResponseDto>(res.data)
          const jwt = extractJwtString(unwrapped?.accessToken ?? unwrapped)
          if (jwt) {
            inMemoryAccessToken = jwt
            return true
          }
        }
        return false
      } catch {
        return false
      }
    })().finally(() => {
      pendingRefresh = null
    })
  }
  return pendingRefresh
}

const AUTH_EXEMPT_PREFIXES = [
  '/auth/login',
  '/auth/refresh',
  '/auth/logout',
  '/auth/register',
  '/auth/password/forgot',
  '/auth/password/reset',
]

export async function request<T>(method: string, path: string, opts: RequestOptions = {}): Promise<T> {
  const url = buildApiUrl(path, opts.query)
  const cleanPath = path.startsWith('/') ? path : `/${path}`
  const isAuthExempt = AUTH_EXEMPT_PREFIXES.some((prefix) => cleanPath.startsWith(prefix))

  let res = await executeFetch(method, url, opts, inMemoryAccessToken)

  if (res.status === 401 && !isAuthExempt && opts.auth !== false) {
    const refreshed = await refreshSession()
    if (!refreshed) {
      inMemoryAccessToken = null
      onSessionExpiredCallback?.()
      const correlationId = res.headers['x-correlation-id']
      throw new ApiClientError(401, (res.data as ApiErrorEnvelope) ?? { code: 'SEC-005' }, correlationId)
    }
    res = await executeFetch(method, url, opts, inMemoryAccessToken)
  }

  if (res.status >= 200 && res.status < 300) {
    return unwrapApiResponse<T>(res.data)
  }

  const errBody = (res.data as ApiErrorEnvelope) ?? {}
  const correlationId = res.headers['x-correlation-id']
  const retryAfterHeader = res.headers['retry-after']
  const retryAfter = retryAfterHeader ? Number.parseInt(retryAfterHeader, 10) : undefined

  const clientError = new ApiClientError(
    res.status,
    errBody,
    correlationId,
    Number.isFinite(retryAfter) ? retryAfter : undefined,
  )

  if (clientError.isDeviceBlocked && !cleanPath.startsWith('/auth/login')) {
    onDeviceBlockedCallback?.(clientError.code)
  }

  throw clientError
}

/** Downloads binary blobs (e.g. ENR-004 printable activation code CSV/PDF sheets) with full JWT + silent refresh. */
export async function requestBlob(
  path: string,
  query?: RequestOptions['query'],
  method: 'GET' | 'POST' = 'GET',
  body?: unknown,
): Promise<{ blob: Blob; filename?: string }> {
  const url = buildApiUrl(path, query)
  const doFetch = async () => {
    const headers: Record<string, string> = {}
    if (inMemoryAccessToken) {
      headers.Authorization = `Bearer ${inMemoryAccessToken}`
    }
    if (method === 'POST' && body !== undefined) {
      headers['Content-Type'] = 'application/json'
    }
    return fetch(API_BASE_URL + url, {
      method,
      headers,
      credentials: 'include',
      ...(method === 'POST' && body !== undefined ? { body: JSON.stringify(body) } : {}),
    })
  }

  let res = await doFetch()
  if (res.status === 401) {
    const ok = await refreshSession()
    if (!ok) {
      inMemoryAccessToken = null
      onSessionExpiredCallback?.()
      throw new ApiClientError(401, { code: 'SEC-005', message: 'انتهت جلستك الحالية' })
    }
    res = await doFetch()
  }

  if (!res.ok) {
    let errBody: ApiErrorEnvelope = {}
    try {
      errBody = (await res.json()) as ApiErrorEnvelope
    } catch {
      /* ignore non-JSON error body */
    }
    throw new ApiClientError(res.status, errBody, res.headers.get('x-correlation-id') ?? undefined)
  }

  const disposition = res.headers.get('content-disposition') ?? ''
  const match = /filename\*?=(?:UTF-8'')?"?([^";]+)"?/i.exec(disposition)
  const filename = match?.[1] ? decodeURIComponent(match[1]) : undefined
  const blob = await res.blob()
  return { blob, filename }
}

export const http = {
  get: <T>(path: string, query?: RequestOptions['query'], opts?: Omit<RequestOptions, 'query'>) =>
    request<T>('GET', path, { ...opts, query }),
  post: <T>(path: string, body?: unknown, opts?: Omit<RequestOptions, 'body'>) =>
    request<T>('POST', path, { ...opts, body: body ?? {} }),
  put: <T>(path: string, body?: unknown, opts?: Omit<RequestOptions, 'body'>) =>
    request<T>('PUT', path, { ...opts, body: body ?? {} }),
  patch: <T>(path: string, body?: unknown, opts?: Omit<RequestOptions, 'body'>) =>
    request<T>('PATCH', path, { ...opts, body: body ?? {} }),
  del: <T>(path: string, body?: unknown, opts?: Omit<RequestOptions, 'body'>) =>
    request<T>('DELETE', path, { ...opts, ...(body !== undefined ? { body } : {}) }),
  blob: (path: string, query?: RequestOptions['query']) => requestBlob(path, query, 'GET'),
  postBlob: (path: string, body?: unknown, query?: RequestOptions['query']) =>
    requestBlob(path, query, 'POST', body),
}

const ARABIC_ERROR_MESSAGES: Record<string, string> = {
  'SEC-001': 'يلزم تسجيل الدخول للمتابعة.',
  'SEC-002': 'هذه الصفحة أو العملية غير متاحة لصلاحيات حسابك الحالي.',
  'SEC-003': 'غير مسموح بالوصول لبيانات مساحة أستاذ آخر.',
  'SEC-004': 'رقم الموبايل أو كلمة المرور غير صحيحة.',
  'SEC-005': 'انتهت جلستك أو تم فتح الحساب من مكان آخر. سجّل دخولك مجددًا.',
  'SEC-006': 'رمز التحقق غير صحيح أو انتهت صلاحيته.',
  'SEC-007': 'وصلت للحد الأقصى لإرسال رموز التحقق مؤقتًا. انتظر قليلًا ثم حاول.',
  'SEC-008': 'حسابك مربوط بجهازك المسجل الأصلي بالفعل. تواصل مع باب العون لإعادة ضبط الجهاز.',
  'SEC-009': 'تم إيقاف هذا الجهاز. تواصل مع باب العون لإعادة التفعيل.',
  'SEC-010': 'طلبات متلاحقة كثيرة. انتظر لحظات ثم جرّب مرة أخرى.',
  'SEC-011': 'يلزم التحقق الأمني للمتابعة.',
  'IDN-001': 'الحساب المطلوب غير موجود.',
  'IDN-002': 'رقم الموبايل مسجّل بالفعل على المنصة.',
  'IDN-003': 'البريد الإلكتروني مسجّل بالفعل.',
  'IDN-004': 'حالة الحساب الحالية لا تسمح بهذه العملية.',
  'BIZ-001': 'تم تحديث البيانات من مستخدم آخر في نفس اللحظة. حدّث الصفحة وحاول ثانية.',
  'BIZ-002': 'كود التفعيل هذا تم استخدامه من قبل.',
  'BIZ-003': 'كود التفعيل غير صحيح أو منتهي الصلاحية.',
  'BIZ-004': 'يلزم اشتراك نشط في هذا المقرر لفتح الدرس.',
  'BIZ-005': 'المعاون لا يملك صلاحية النشر المباشر؛ أرسل المسودة لمراجعة الأستاذ.',
  'BIZ-006': 'تم تسليم ورقة الامتحان مسبقًا.',
  'BIZ-007': 'انتهى الوقت المخصص للجنة الامتحان.',
  'BIZ-008': 'انتهت مهلة انقطاع الاتصال (٦٠ ثانية) وتم تسليم إجاباتك المحفوظة تلقائيًا.',
  'TEN-001': 'مساحة الأستاذ المطلوبة غير موجودة أو غير نشطة.',
  'TEN-002': 'المعرّف المختصر (Slug) مستخدم بالفعل لأستاذ آخر.',
  'TEN-004': 'وصلت للحد الأقصى المسموح به من المعاونين في باقتك.',
  'TEN-007': 'مساحة الأستاذ موقوفة مؤقتًا.',
  'TEN-009': 'لا تملك صلاحية تنفيذ هذا الإجراء داخل ديوان الأستاذ.',
  'TEN-012': 'وصلت مساحة الأستاذ للحد الأقصى لسعة الطلاب المشتركين.',
  'TEN-013': 'وصلت مساحة الأستاذ للحد الأقصى لسعة الفيديوهات.',
  'CAT-012': 'لا يمكن اعتماد أو نشر الدرس قبل اكتمال معالجة الفيديو وجاهزيته.',
  'CAT-016': 'يجب كتابة سبب واضح عند رد المحتوى للتعديل.',
  'MED-005': 'الفيديو قيد المعالجة حاليًا وسيكون متاحًا خلال دقائق.',
  'MED-007': 'استنفدت الحد الأقصى المسموح به لمرات مشاهدة هذا الدرس.',
  'MED-008': 'انتهت صلاحية رابط الملزمة المؤقت. اضغط لتحميل رابط جديد.',
  'ENR-001': 'انتهت نافذة تصدير هذه الدفعة أو تم تصديرها مسبقًا لدواعي الأمان.',
  'ASM-007': 'لجنة الامتحان مغلقة حاليًا أو لم يبدأ موعدها بعد.',
  'ASM-008': 'لديك محاولة جارية بالفعل لهذا الامتحان؛ يمكنك استكمالها مباشرة.',
  'ASM-009': 'استنفدت جميع المحاولات المتاحة لهذا الامتحان.',
  'GRD-007': 'يجب كتابة سبب تعديل الدرجة (٥ أحرف على الأقل) لحفظه في سجل التدقيق.',
  'ADM-001': 'حذف مساحات الأساتذة نهائيًا محظور لحماية سجلات الطلاب؛ استخدم الإيقاف بدلًا منه.',
  'ADM-003': 'لا يمكن خفض حدود السعة لأقل من الاستهلاك الفعلي الحالي للأستاذ.',
  'SUP-001': 'عمليات باب العون مقتصرة على حسابات الطلاب فقط.',
  'SUP-002': 'يجب إدخال سبب تشغيلي واضح (٥ أحرف على الأقل) لتنفيذ إجراء الدعم.',
}

/** Converts any error into a clear, safe, Arabic user-facing message without leaking stack traces. */
export function getArabicErrorMessage(error: unknown): string {
  if (!(error instanceof ApiClientError)) {
    return 'حصل خطأ غير متوقع. حاول مرة أخرى بعد لحظات.'
  }
  if (error.isNetwork) {
    return 'الشبكة غير متاحة حاليًا أو تعذّر الوصول للخادم. تأكد من الإنترنت وحاول مجددًا.'
  }
  if (error.isRateLimited && !ARABIC_ERROR_MESSAGES[error.code]) {
    return error.retryAfterSeconds
      ? `طلبات متكررة كثيرة. انتظر ${error.retryAfterSeconds} ثانية ثم أعد المحاولة.`
      : 'طلبات متكررة كثيرة. انتظر قليلًا ثم أعد المحاولة.'
  }
  if (ARABIC_ERROR_MESSAGES[error.code]) {
    return ARABIC_ERROR_MESSAGES[error.code]
  }
  if (error.status >= 500) {
    return 'واجه الخادم كبوة مؤقتة أثناء تنفيذ الطلب. حاول مرة أخرى بعد قليل.'
  }
  return error.message || 'تعذّر إتمام العملية المطلوبة.'
}
