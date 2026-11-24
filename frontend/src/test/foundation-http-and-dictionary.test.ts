import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import {
  ApiClientError,
  extractJwtString,
  getAccessToken,
  getArabicErrorMessage,
  http,
  setAccessToken,
  setDeviceBlockedHandler,
  setSessionExpiredHandler,
  unwrapApiResponse,
} from '@/api/http'
import {
  EGYPTIAN_GOVERNORATES,
  STAFF_PERMISSION_LABELS,
  normalizePage,
  toBackendPageParams,
  type StaffPermission,
} from '@/api/types'
import {
  SAIDI_DICTIONARY,
  SAIDI_ERROR_COPY,
  SAIDI_RESERVED_FUTURE_TERMS,
} from '@/constants/saidi-dictionary'
import { isEgyptianPhone, normalizeEgyptianPhone, passwordIssues, toLatinDigits } from '@/lib/format'

describe('FE-001 Foundation: HTTP Envelope Unwrapping, Single-Flight Refresh & Contracts', () => {
  const originalFetch = globalThis.fetch

  beforeEach(() => {
    setAccessToken(null)
    setSessionExpiredHandler(null)
    setDeviceBlockedHandler(null)
  })

  afterEach(() => {
    globalThis.fetch = originalFetch
    vi.restoreAllMocks()
  })

  it('unwraps Spring Boot ApiResponse<T> envelope and extracts nested AccessTokenView JWT', () => {
    const wrapped = {
      success: true,
      message: 'Login successful',
      data: {
        userId: 'u-1',
        accessToken: {
          accessToken: 'eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.payload.sig',
          tokenType: 'Bearer',
          expiresInSeconds: 900,
          expiresAt: '2026-11-24T22:00:00Z',
        },
      },
    }

    const unwrapped = unwrapApiResponse<{ userId: string; accessToken: unknown }>(wrapped)
    expect(unwrapped.userId).toBe('u-1')
    expect(extractJwtString(unwrapped.accessToken)).toBe(
      'eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.payload.sig',
    )
  })

  it('shares a single POST /api/v1/auth/refresh across concurrent 401 responses and replays with rotated JWT', async () => {
    setAccessToken('expired-jwt-token')
    let refreshCallCount = 0

    globalThis.fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input)
      const headers = (init?.headers ?? {}) as Record<string, string>

      if (url.endsWith('/api/v1/auth/refresh')) {
        refreshCallCount++
        expect(headers['X-Requested-With']).toBe('XMLHttpRequest')
        return new Response(
          JSON.stringify({
            success: true,
            data: {
              userId: 'u-1',
              sessionId: 's-1',
              accessToken: {
                accessToken: 'fresh-rotated-jwt-token',
                tokenType: 'Bearer',
                expiresInSeconds: 900,
                expiresAt: '2026-11-24T23:00:00Z',
              },
            },
          }),
          { status: 200, headers: { 'Content-Type': 'application/json' } },
        )
      }

      if (headers.Authorization === 'Bearer expired-jwt-token') {
        return new Response(JSON.stringify({ status: 401, code: 'SEC-001' }), { status: 401 })
      }

      expect(headers.Authorization).toBe('Bearer fresh-rotated-jwt-token')
      return new Response(
        JSON.stringify({ success: true, data: { endpoint: url } }),
        { status: 200, headers: { 'Content-Type': 'application/json' } },
      )
    })

    const [r1, r2] = await Promise.all([
      http.get<{ endpoint: string }>('/student/dashboard'),
      http.get<{ endpoint: string }>('/notifications/unread-count'),
    ])

    expect(refreshCallCount).toBe(1)
    expect(getAccessToken()).toBe('fresh-rotated-jwt-token')
    expect(r1.endpoint).toContain('/api/v1/student/dashboard')
    expect(r2.endpoint).toContain('/api/v1/notifications/unread-count')
  })

  it('invokes session-expired callback when silent refresh fails and captures X-Correlation-Id', async () => {
    setAccessToken('dead-jwt')
    const expiredSpy = vi.fn()
    setSessionExpiredHandler(expiredSpy)

    globalThis.fetch = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      if (url.endsWith('/api/v1/auth/refresh')) {
        return new Response(JSON.stringify({ status: 401, code: 'SEC-005' }), { status: 401 })
      }
      return new Response(JSON.stringify({ status: 401, code: 'SEC-005', message: 'Expired' }), {
        status: 401,
        headers: { 'X-Correlation-Id': 'corr-xyz-999' },
      })
    })

    await expect(http.get('/student/dashboard')).rejects.toMatchObject({
      status: 401,
      code: 'SEC-005',
      correlationId: 'corr-xyz-999',
    })
    expect(expiredSpy).toHaveBeenCalledTimes(1)
    expect(getAccessToken()).toBeNull()
  })

  it('triggers device-blocked handler on SEC-008 and maps Arabic error messages safely', async () => {
    const deviceSpy = vi.fn()
    setDeviceBlockedHandler(deviceSpy)

    globalThis.fetch = vi.fn(async () => {
      return new Response(JSON.stringify({ status: 403, code: 'SEC-008' }), { status: 403 })
    })

    let caught: unknown
    try {
      await http.post('/student/courses/c1/lessons/l1/playback')
    } catch (e) {
      caught = e
    }

    expect(caught).toBeInstanceOf(ApiClientError)
    expect(deviceSpy).toHaveBeenCalledWith('SEC-008')
    expect(getArabicErrorMessage(caught)).toContain('باب العون')
  })

  it('converts 1-based UI pagination <-> 0-based backend PageResponse and Spring Data Page', () => {
    expect(toBackendPageParams(1, 20)).toEqual({ page: 0, size: 20 })
    expect(toBackendPageParams(3, 15)).toEqual({ page: 2, size: 15 })

    const fromPageResponse = normalizePage({
      items: ['a', 'b'],
      page: 0,
      size: 20,
      totalElements: 42,
      totalPages: 3,
      first: true,
      last: false,
    })
    expect(fromPageResponse.uiPage).toBe(1)
    expect(fromPageResponse.totalPages).toBe(3)
    expect(fromPageResponse.items).toEqual(['a', 'b'])

    const fromSpringPage = normalizePage({
      content: ['x'],
      number: 2,
      size: 10,
      totalElements: 21,
      totalPages: 3,
    })
    expect(fromSpringPage.uiPage).toBe(3)
    expect(fromSpringPage.isLast).toBe(true)
  })

  it('normalizes Arabic-Indic Egyptian mobile numbers and enforces 72-byte BCrypt password rule', () => {
    expect(toLatinDigits('٠١٠١٢٣٤٥٦٧٨')).toBe('01012345678')
    expect(normalizeEgyptianPhone('+20 111 234 5678')).toBe('01112345678')
    expect(isEgyptianPhone('٠١٥٩٨٧٦٥٤٣٢')).toBe(true)
    expect(isEgyptianPhone('0223456789')).toBe(false)

    expect(passwordIssues('Pass1234')).toEqual([])
    // 40 Arabic characters = 80 UTF-8 bytes (> 72-byte BCrypt ceiling)
    expect(passwordIssues('أ'.repeat(40) + '1')).toContain('تجاوز الحد الأقصى الآمن (٧٢ بايت)')
  })

  it('exposes the complete Saidi Identity Dictionary, Upper Egypt governorates, and canonical 7 StaffPermissions', () => {
    expect(SAIDI_DICTIONARY.public.catalog.title).toBe('دوار العُمد')
    expect(SAIDI_DICTIONARY.auth.login.title).toBe('باب الدار')
    expect(SAIDI_DICTIONARY.auth.register.title).toBe('الالتحاق بالدار')
    expect(SAIDI_DICTIONARY.student.dashboard.title).toBe('ساحة الدار')
    expect(SAIDI_DICTIONARY.student.examCenter.title).toBe('بندر الامتحانات')
    expect(SAIDI_DICTIONARY.teacher.dashboard.title).toBe('ديوان الأستاذ')
    expect(SAIDI_DICTIONARY.teacher.grading.navLabel).toBe('الجرد')
    expect(SAIDI_DICTIONARY.support.areaTitle).toBe('باب العون')
    expect(SAIDI_ERROR_COPY.FORBIDDEN_403.headline).toContain('رايح فين يا ولد')
    expect(SAIDI_RESERVED_FUTURE_TERMS.chatbot.term).toBe('الغفير')

    const canonicalKeys: StaffPermission[] = [
      'CONTENT_WRITE',
      'VIDEO_UPLOAD',
      'QUESTION_WRITE',
      'EXAM_DRAFT',
      'ESSAY_GRADE',
      'STUDENTS_VIEW',
      'REPORTS_VIEW',
    ]
    expect(Object.keys(STAFF_PERMISSION_LABELS).sort()).toEqual(canonicalKeys.slice().sort())
    expect(EGYPTIAN_GOVERNORATES[0].code).toBe('ASWAN')
  })
})
