import { describe, expect, it, vi, beforeEach, afterEach } from 'vitest'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { ToastProvider } from '@/components/ui'
import {
  AdminAuditLogPage,
  AdminHealthPage,
  AdminSecurityControlsPage,
  AdminTeachersPage,
} from '@/pages/admin/AdminPages'
import { SupportStudentDetailPage, SupportStudentsPage } from '@/pages/support/SupportPages'
import { PwaInstallPrompt } from '@/components/pwa/PwaInstallPrompt'

function jsonResponse(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  })
}

function renderWithProviders(ui: React.ReactNode, initialEntries: string[] = ['/']) {
  const qc = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  })
  return render(
    <QueryClientProvider client={qc}>
      <ToastProvider>
        <MemoryRouter initialEntries={initialEntries}>{ui}</MemoryRouter>
      </ToastProvider>
    </QueryClientProvider>,
  )
}

describe('Wave 6 — Admin Portal, Support Portal, and PWA Polish (FE-010, FE-012)', () => {
  beforeEach(() => {
    vi.restoreAllMocks()
    localStorage.clear()
  })

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('renders AdminHealthPage with live PostgreSQL, JVM, and ShedLock telemetry (ADM-005)', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL) => {
        const url = String(input)
        if (url.includes('/api/v1/admin/health/dashboard')) {
          return jsonResponse({
            success: true,
            data: {
              status: 'HEALTHY',
              timestamp: '2026-11-25T15:00:00Z',
              environment: 'production',
              components: [
                { name: 'postgres', status: 'UP', responseTimeMs: 4, summary: 'PostgreSQL 18.6', details: {} },
                { name: 'redis', status: 'UP', responseTimeMs: 2, summary: 'Redis 7', details: {} },
              ],
              schedulers: [
                {
                  jobName: 'ExamAutoSubmitScheduler',
                  status: 'OK',
                  lockedAt: '2026-11-25T15:00:00Z',
                  lockUntil: '2026-11-25T15:01:00Z',
                  lockedBy: 'node-1',
                  lagSeconds: 0,
                },
              ],
              metrics: {
                activeDbConnections: 4,
                idleDbConnections: 12,
                maxDbConnections: 20,
                heapUsedBytes: 256 * 1024 * 1024,
                heapMaxBytes: 1024 * 1024 * 1024,
                activeThreads: 42,
                jvmUptimeSeconds: 7200,
                freeDiskSpaceBytes: 20 * 1024 * 1024 * 1024,
              },
            },
          })
        }
        return jsonResponse({ success: true, data: {} })
      }),
    )

    renderWithProviders(<AdminHealthPage />)

    expect(await screen.findByText('ديوان الإدارة وصيانة الدار')).toBeInTheDocument()
    expect(screen.getByText('HEALTHY')).toBeInTheDocument()
    expect(screen.getByText('ExamAutoSubmitScheduler')).toBeInTheDocument()
  })

  it('lists teachers, updates quotas with mandatory reason (ADM-003), and never exposes Delete (BR-13)', async () => {
    const quotaPayloads: Array<Record<string, unknown>> = []

    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
        const url = String(input)
        if (url.includes('/api/v1/admin/teachers/t-1/quotas') && init?.method === 'PUT') {
          quotaPayloads.push(JSON.parse(String(init.body)))
          return jsonResponse({ success: true, data: {} })
        }
        if (url.includes('/api/v1/admin/teachers')) {
          return jsonResponse({
            success: true,
            data: {
              content: [
                {
                  userId: 't-1',
                  displayName: 'أ. محمود الصعيدي',
                  slug: 'mahmoud-saidi',
                  subject: 'الفيزياء',
                  status: 'ACTIVE',
                  maskedPhone: '010****4321',
                  maxStudents: 1000,
                  maxStaff: 5,
                  maxVideoAssets: 200,
                  maxVideoMinutes: 12000,
                },
              ],
              page: 0,
              size: 10,
              totalElements: 1,
              totalPages: 1,
            },
          })
        }
        return jsonResponse({ success: true, data: {} })
      }),
    )

    renderWithProviders(<AdminTeachersPage />)

    expect(await screen.findByText('أ. محمود الصعيدي')).toBeInTheDocument()
    // BR-13: Hard-delete of teacher spaces is strictly forbidden
    expect(screen.queryByRole('button', { name: /حذف المساحة|حذف الأستاذ/ })).not.toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: /ضبط السعة والكوتة/ }))
    const reasonField = await screen.findByLabelText(/السبب الإداري/)
    fireEvent.change(reasonField, { target: { value: 'زيادة سعة الأستاذ لطلاب الثانوية العامة' } })
    fireEvent.click(screen.getByRole('button', { name: /حفظ الحدود وتوثيق السبب/ }))

    await waitFor(() => {
      expect(quotaPayloads).toHaveLength(1)
      expect(quotaPayloads[0]).toMatchObject({
        maxStudents: 1000,
        reason: 'زيادة سعة الأستاذ لطلاب الثانوية العامة',
      })
    })
  })

  it('toggles live OTP emergency circuit breaker with mandatory audit reason (AD-05)', async () => {
    const togglePayloads: Array<Record<string, unknown>> = []
    let circuitOpen = false

    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
        const url = String(input)
        if (url.includes('/api/v1/admin/security/otp-controls/circuit-breaker') && init?.method === 'PUT') {
          const parsed = JSON.parse(String(init.body))
          togglePayloads.push(parsed)
          circuitOpen = Boolean(parsed.open)
          return jsonResponse({
            success: true,
            data: {
              circuitBreakerOpen: circuitOpen,
              circuitBreakerReason: parsed.reason,
              circuitBreakerUpdatedAt: '2026-11-25T15:10:00Z',
              currentGlobalDailyCount: 340,
              otpGlobalDailyCap: 1000,
              otpPerPhonePerHour: 3,
              otpPerIpPerHour: 15,
            },
          })
        }
        if (url.includes('/api/v1/admin/security/otp-controls')) {
          return jsonResponse({
            success: true,
            data: {
              circuitBreakerOpen: circuitOpen,
              circuitBreakerReason: null,
              circuitBreakerUpdatedAt: null,
              currentGlobalDailyCount: 340,
              otpGlobalDailyCap: 1000,
              otpPerPhonePerHour: 3,
              otpPerIpPerHour: 15,
            },
          })
        }
        return jsonResponse({ success: true, data: {} })
      }),
    )

    renderWithProviders(<AdminSecurityControlsPage />)

    expect(await screen.findByText('مفاتيح الحماية والطوارئ')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: /تفعيل قاطع الطوارئ/ }))

    const reasonInput = await screen.findByLabelText(/السبب الإداري الإلزامي/)
    fireEvent.change(reasonInput, { target: { value: 'رصد محاولات استنزاف SMS Pumping' } })
    fireEvent.click(screen.getByRole('button', { name: /تأكيد التنفيذ الفوري/ }))

    await waitFor(() => {
      expect(togglePayloads).toEqual([
        { open: true, reason: 'رصد محاولات استنزاف SMS Pumping' },
      ])
    })
  })

  it('displays append-only AdminAuditLogPage rows and opens read-only detail drawer (AUD-001)', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL) => {
        const url = String(input)
        if (url.includes('/api/v1/admin/audit-logs')) {
          return jsonResponse({
            success: true,
            data: {
              content: [
                {
                  id: 'aud-99',
                  actorId: 'admin-1',
                  actorRole: 'SUPER_ADMIN',
                  action: 'OTP_CIRCUIT_BREAKER_TOGGLED',
                  entityType: 'SECURITY',
                  entityId: 'otp-breaker',
                  ip: '127.0.0.1',
                  createdAt: '2026-11-25T15:10:00Z',
                  meta: { open: true, correlationId: 'corr-123' },
                },
              ],
              page: 0,
              size: 15,
              totalElements: 1,
              totalPages: 1,
            },
          })
        }
        return jsonResponse({ success: true, data: {} })
      }),
    )

    renderWithProviders(<AdminAuditLogPage />)

    const matches = await screen.findAllByText('OTP_CIRCUIT_BREAKER_TOGGLED')
    expect(matches.length).toBeGreaterThan(0)

    const viewButtons = screen.getAllByRole('button', { name: /عرض|فحص البيانات/ })
    fireEvent.click(viewButtons[0])

    expect(await screen.findByText('تفاصيل سجل التدقيق (للقراءة فقط)')).toBeInTheDocument()
    expect(screen.getByText(/corr-123/)).toBeInTheDocument()
  })

  it('supports masked PII student search and audited device reset in Support Portal (ADM-004)', async () => {
    const resetPayloads: Array<Record<string, unknown>> = []

    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
        const url = String(input)
        if (url.includes('/api/v1/support/students/search')) {
          return jsonResponse({
            success: true,
            data: [
              {
                userId: 'stu-44',
                fullName: 'أحمد حسن الصعيدي',
                maskedPhone: '011****8899',
                activeDeviceCount: 2,
                activeSessionPresent: true,
                lockedUntil: null,
                governorate: 'أسيوط',
              },
            ],
          })
        }
        if (url.includes('/api/v1/support/students/stu-44/devices/reset') && init?.method === 'POST') {
          resetPayloads.push(JSON.parse(String(init.body)))
          return jsonResponse({ success: true, data: {} })
        }
        if (url.includes('/api/v1/support/students/stu-44/session')) {
          return jsonResponse({
            success: true,
            data: {
              activeDevicesCount: 2,
              hasActiveSession: true,
              failedLoginCount: 1,
              isLocked: false,
              lockedUntil: null,
            },
          })
        }
        if (url.includes('/api/v1/support/students/stu-44')) {
          return jsonResponse({
            success: true,
            data: {
              userId: 'stu-44',
              fullName: 'أحمد حسن الصعيدي',
              maskedPhone: '011****8899',
              activeDeviceCount: 2,
              activeSessionPresent: true,
              lockedUntil: null,
            },
          })
        }
        return jsonResponse({ success: true, data: {} })
      }),
    )

    renderWithProviders(
      <Routes>
        <Route path="/support/students" element={<SupportStudentsPage />} />
        <Route path="/support/students/:studentId" element={<SupportStudentDetailPage />} />
      </Routes>,
      ['/support/students'],
    )

    fireEvent.change(screen.getByLabelText(/اسم الطالب أو رقم موبايله/), { target: { value: 'أحمد' } })
    fireEvent.click(screen.getByRole('button', { name: /بحث مقنّع/ }))

    expect(await screen.findByText('أحمد حسن الصعيدي')).toBeInTheDocument()
    expect(screen.getByText('011****8899')).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: /فتح مكتب دعم الطالب/ }))

    expect(await screen.findByText(/مكتب دعم الطالب: أحمد حسن الصعيدي/)).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: /فك ارتباط الجهاز وإنهاء الجلسات/ }))

    const reasonInput = await screen.findByLabelText(/السبب التشغيلي/)
    fireEvent.change(reasonInput, { target: { value: 'الطالب استبدل هاتفه بعد التحقق من هويته' } })
    fireEvent.click(screen.getByRole('button', { name: /تأكيد وتنفيذ العملية/ }))

    await waitFor(() => {
      expect(resetPayloads).toEqual([
        { reason: 'الطالب استبدل هاتفه بعد التحقق من هويته' },
      ])
    })
  })

  it('shows Arabic PWA install banner on beforeinstallprompt and triggers native prompt (FE-012)', async () => {
    const promptSpy = vi.fn().mockResolvedValue(undefined)
    renderWithProviders(<PwaInstallPrompt />)

    expect(screen.queryByRole('region', { name: 'تثبيت تطبيق طالب صعيدي' })).not.toBeInTheDocument()

    const evt = new Event('beforeinstallprompt') as Event & {
      prompt: () => Promise<void>
      userChoice: Promise<{ outcome: 'accepted' | 'dismissed' }>
    }
    evt.prompt = promptSpy
    evt.userChoice = Promise.resolve({ outcome: 'accepted' })
    fireEvent(window, evt)

    expect(await screen.findByRole('region', { name: 'تثبيت تطبيق طالب صعيدي' })).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: /تثبيت التطبيق/ }))

    await waitFor(() => {
      expect(promptSpy).toHaveBeenCalledTimes(1)
    })
  })
})
