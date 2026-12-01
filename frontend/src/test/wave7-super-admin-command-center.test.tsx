import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { ARABIC_ERROR_MESSAGES } from '@/api/error-messages'
import { setAccessToken } from '@/api/http'
import { ToastProvider } from '@/components/ui'
import {
  AdminBroadcastsPage,
  AdminCoursesPage,
  AdminEnrollmentsAndCodesPage,
  AdminUsersPage,
} from '@/pages/admin/AdminCommandCenterPages'
import { AdminAuditLogPage, AdminHealthPage, AdminSettingsPage } from '@/pages/admin/AdminPages'

function jsonOk(data: unknown, status = 200) {
  return new Response(JSON.stringify({ success: true, data }), {
    status,
    headers: { 'Content-Type': 'application/json' },
  })
}

function renderWithProviders(ui: React.ReactNode) {
  setAccessToken('jwt-wave7-super-admin-token-123456')
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: 0 } } })
  return render(
    <QueryClientProvider client={qc}>
      <ToastProvider>
        <MemoryRouter>{ui}</MemoryRouter>
      </ToastProvider>
    </QueryClientProvider>,
  )
}

describe('Repair Wave 07 — Super Admin Command Center (ISS-01)', () => {
  const originalFetch = globalThis.fetch

  afterEach(() => {
    setAccessToken(null)
    globalThis.fetch = originalFetch
    vi.restoreAllMocks()
  })

  it('maps all Wave 07 admin error codes (ADM-005..ADM-010) to clear Arabic user messages', () => {
    for (const code of ['ADM-005', 'ADM-006', 'ADM-007', 'ADM-008', 'ADM-009', 'ADM-010']) {
      expect(ARABIC_ERROR_MESSAGES[code]).toBeTruthy()
      expect(ARABIC_ERROR_MESSAGES[code]).toMatch(/[\u0600-\u06FF]/)
    }
  })

  it('renders Executive + Ops Command Center KPIs, media pipeline strip, and KPI definitions', async () => {
    globalThis.fetch = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      if (url.includes('/api/v1/admin/overview')) {
        return jsonOk({
          generatedAt: '2026-12-01T18:00:00Z',
          cacheTtlSeconds: 15,
          periodDays: 30,
          activeDefinition: 'Active = status ACTIVE',
          businessKpis: {
            totalUsers: 420,
            activeUsers: 400,
            activeStudents: 350,
            activeTeachers: 25,
            suspendedTeachers: 2,
            activeModerators: 15,
            activeSupportAgents: 6,
            activeSuperAdmins: 2,
            newUsersInPeriod: 48,
            publishedCourses: 60,
            adminSuspendedCourses: 1,
            totalEnrollments: 900,
            activeEnrollments: 820,
            newEnrollmentsInPeriod: 120,
            activationBatchesCount: 40,
            activationCodesTotal: 1500,
            activationCodesRedeemed: 820,
            activationCodesUnused: 680,
            activeExamsNow: 12,
            inProgressAttemptsNow: 34,
          },
          mediaKpis: {
            uploadingCount: 1,
            processingCount: 2,
            readyCount: 140,
            failedCount: 3,
            stalePendingCount: 1,
          },
          kpiDefinitions: [
            {
              key: 'activeStudents',
              labelAr: 'الطلاب النشطون',
              source: 'users (role=STUDENT, status=ACTIVE)',
              definition: 'إجمالي حسابات الطلاب النشطة على المنصة.',
            },
          ],
          opsHealth: {
            status: 'HEALTHY',
            timestamp: '2026-12-01T18:00:00Z',
            environment: 'production',
            components: [{ name: 'PostgreSQL', status: 'UP', responseTimeMs: 4, summary: 'Connected', details: {} }],
            schedulers: [],
            metrics: {
              activeDbConnections: 3,
              idleDbConnections: 7,
              maxDbConnections: 20,
              heapUsedBytes: 256 * 1024 * 1024,
              heapMaxBytes: 1024 * 1024 * 1024,
              activeThreads: 28,
              jvmUptimeSeconds: 7200,
              freeDiskSpaceBytes: 10 * 1024 * 1024 * 1024,
              totalDiskSpaceBytes: 50 * 1024 * 1024 * 1024,
              nonHeapUsedBytes: null,
              systemCpuUsage: null,
              processCpuUsage: null,
            },
          },
        })
      }
      return jsonOk({})
    }) as typeof fetch

    renderWithProviders(<AdminHealthPage />)
    expect(await screen.findByRole('heading', { name: /مؤشرات الأعمال والتعليم الحية/ })).toBeInTheDocument()
    expect(screen.getAllByText(/PostgreSQL/).length).toBeGreaterThan(0)
    fireEvent.click(screen.getByRole('button', { name: /تعريفات المؤشرات/ }))
    expect(await screen.findByText(/الطلاب النشطون/)).toBeInTheDocument()
  })

  it('enforces guarded elevated confirmation before creating SUPPORT/SUPER_ADMIN user', async () => {
    const captured: { postedBody: Record<string, unknown> | null } = { postedBody: null }
    globalThis.fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input)
      if (url.includes('/api/v1/admin/users/privileged')) {
        captured.postedBody = JSON.parse(String(init?.body ?? '{}'))
        return jsonOk(
          {
            userId: 'u-sup-1',
            fullName: 'موظف دعم جديد',
            maskedPhone: '010****0011',
            maskedEmail: null,
            role: 'SUPPORT',
            status: 'ACTIVE',
            hasActiveSession: false,
            locked: false,
            lockedUntil: null,
            failedLoginCount: 0,
            phoneVerifiedAt: '2026-12-01T18:00:00Z',
            createdAt: '2026-12-01T18:00:00Z',
            updatedAt: '2026-12-01T18:00:00Z',
          },
          201,
        )
      }
      if (url.includes('/api/v1/admin/users')) {
        return jsonOk({
          content: [
            {
              userId: 'u-adm-1',
              fullName: 'المدير الأعلى',
              maskedPhone: '010****0001',
              maskedEmail: 'a***@saidi.eg',
              role: 'SUPER_ADMIN',
              status: 'ACTIVE',
              hasActiveSession: true,
              locked: false,
              lockedUntil: null,
              failedLoginCount: 0,
              phoneVerifiedAt: '2026-12-01T18:00:00Z',
              createdAt: '2026-12-01T18:00:00Z',
              updatedAt: '2026-12-01T18:00:00Z',
            },
          ],
          totalElements: 1,
          totalPages: 1,
          number: 0,
          size: 20,
        })
      }
      return jsonOk({})
    }) as typeof fetch

    renderWithProviders(<AdminUsersPage />)
    expect((await screen.findAllByText('010****0001')).length).toBeGreaterThan(0)

    fireEvent.click(screen.getByRole('button', { name: /إنشاء حساب دعم/ }))
    fireEvent.change(screen.getByLabelText(/الاسم الكامل/), { target: { value: 'موظف دعم جديد' } })
    fireEvent.change(screen.getByLabelText(/رقم الموبايل المصري/), { target: { value: '01012340011' } })
    fireEvent.change(screen.getByLabelText(/كلمة المرور/), { target: { value: 'StrongPass#2026' } })
    fireEvent.change(screen.getByLabelText(/السبب الإداري للإنشاء/), {
      target: { value: 'تعيين دعم فني لموسم الامتحانات' },
    })

    const submitBtn = screen.getByRole('button', { name: /تأكيد الإنشاء الصلاحي/ })
    expect(submitBtn).toBeDisabled()

    fireEvent.click(screen.getByRole('checkbox'))
    expect(submitBtn).toBeEnabled()
    fireEvent.click(submitBtn)

    await waitFor(() => expect(captured.postedBody).not.toBeNull())
    expect(captured.postedBody?.confirmElevatedCreation).toBe(true)
    expect(captured.postedBody?.role).toBe('SUPPORT')
  })

  it('triggers emergency course suspension with mandatory reason distinct from archive', async () => {
    const captured: { suspendUrl: string; suspendPayload: Record<string, unknown> | null } = {
      suspendUrl: '',
      suspendPayload: null,
    }
    globalThis.fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input)
      if (url.includes('/emergency-suspend')) {
        captured.suspendUrl = url
        captured.suspendPayload = JSON.parse(String(init?.body ?? '{}'))
        return jsonOk({ courseId: 'c-1', adminSuspended: true })
      }
      if (url.includes('/api/v1/admin/courses')) {
        return jsonOk({
          content: [
            {
              courseId: 'c-1',
              teacherId: 't-1',
              teacherDisplayName: 'أستاذ الكيمياء',
              title: 'كورس الكيمياء العضوية',
              slug: 'organic-chem',
              gradeLevel: 'SEC_3',
              status: 'PUBLISHED',
              adminSuspended: false,
              adminSuspendedAt: null,
              adminSuspendReason: null,
              lessonsCount: 12,
              activeEnrollmentsCount: 85,
              createdAt: '2026-12-01T10:00:00Z',
              updatedAt: '2026-12-01T10:00:00Z',
            },
          ],
          totalElements: 1,
          totalPages: 1,
          number: 0,
          size: 15,
        })
      }
      return jsonOk({})
    }) as typeof fetch

    renderWithProviders(<AdminCoursesPage />)
    expect(await screen.findByText('كورس الكيمياء العضوية')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: /إيقاف طوارئ فوري/ }))
    fireEvent.change(screen.getByLabelText(/السبب الإداري الإلزامي/), {
      target: { value: 'بلاغ مراجعة محتوى طارئ' },
    })
    fireEvent.click(screen.getByRole('button', { name: /تأكيد وتوثيق القرار/ }))

    await waitFor(() => expect(captured.suspendUrl).toContain('/api/v1/admin/courses/c-1/emergency-suspend'))
    expect(captured.suspendPayload?.reason).toBe('بلاغ مراجعة محتوى طارئ')
  })

  it('runs safe hash-only activation code inspection and broadcast preview with Idempotency-Key', async () => {
    let capturedIdempotencyHeader: string | null = null
    globalThis.fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input)
      if (url.includes('/api/v1/admin/activation-codes/inspect')) {
        return jsonOk({
          found: true,
          status: 'USED',
          hashFingerprintPrefix: 'a1b2c3...',
          batchId: 'b-1',
          teacherId: 't-1',
          teacherDisplayName: 'أستاذ الفيزياء',
          courseId: 'c-1',
          courseTitle: 'فيزياء حديثة',
          maskedRedeemerPhone: '010****4455',
          usedAt: '2026-12-01T12:00:00Z',
          expiresAt: null,
        })
      }
      if (url.includes('/api/v1/admin/activation-codes/batches')) {
        return jsonOk({ content: [], totalElements: 0, totalPages: 0, number: 0, size: 15 })
      }
      if (url.includes('/api/v1/admin/broadcasts/preview')) {
        return jsonOk({
          audienceType: 'ALL_STUDENTS',
          targetGrade: null,
          targetTeacherId: null,
          recipientCount: 350,
          audienceLabelAr: 'جميع الطلاب النشطين',
        })
      }
      if (url.includes('/api/v1/admin/broadcasts') && init?.method === 'POST') {
        const headers = init.headers as Record<string, string>
        capturedIdempotencyHeader = headers?.['Idempotency-Key'] ?? null
        return jsonOk(
          {
            id: 'bc-1',
            idempotencyKey: capturedIdempotencyHeader ?? 'k',
            title: 'تنبيه امتحان',
            body: 'موعد الامتحان غدًا',
            audienceType: 'ALL_STUDENTS',
            targetGrade: null,
            targetTeacherId: null,
            showAsBanner: false,
            bannerSeverity: 'INFO',
            status: 'QUEUED',
            scheduledAt: null,
            expiresAt: null,
            estimatedRecipients: 350,
            deliveredCount: 0,
            failedCount: 0,
            retryCount: 0,
            lastError: null,
            reason: 'إبلاغ جميع الطلاب بالموعد',
            createdBy: 'adm-1',
            createdAt: '2026-12-01T18:00:00Z',
            completedAt: null,
            cancelledBy: null,
            cancelledAt: null,
            idempotentReplay: false,
          },
          202,
        )
      }
      if (url.includes('/api/v1/admin/broadcasts')) {
        return jsonOk({ content: [], totalElements: 0, totalPages: 0, number: 0, size: 15 })
      }
      return jsonOk({})
    }) as typeof fetch

    const { unmount } = renderWithProviders(<AdminEnrollmentsAndCodesPage />)
    fireEvent.click(screen.getByRole('button', { name: /فحص كود بالبصمة/ }))
    fireEvent.change(screen.getByLabelText(/كود التفعيل المراد فحص حالته/), { target: { value: 'TS-9999-8888' } })
    fireEvent.change(screen.getByLabelText(/سبب الفحص الإداري/), { target: { value: 'مراجعة تذكرة دعم #99' } })
    fireEvent.click(screen.getByRole('button', { name: /فحص البصمة الآن/ }))
    expect(await screen.findByText('a1b2c3...')).toBeInTheDocument()
    unmount()

    renderWithProviders(<AdminBroadcastsPage />)
    fireEvent.click(screen.getByRole('button', { name: /معاينة عدد المستلمين/ }))
    expect(await screen.findByText(/نتيجة معاينة الجمهور قبل الإرسال/)).toBeInTheDocument()

    fireEvent.change(screen.getByLabelText(/عنوان التنبيه/), { target: { value: 'تنبيه امتحان' } })
    fireEvent.change(screen.getByLabelText(/نص الرسالة/), { target: { value: 'موعد الامتحان غدًا' } })
    fireEvent.change(screen.getByLabelText(/السبب الإداري/), { target: { value: 'إبلاغ جميع الطلاب بالموعد' } })
    fireEvent.click(screen.getByRole('button', { name: /إرسال \/ جدولة الحملة/ }))

    await waitFor(() => expect(capturedIdempotencyHeader).toMatch(/^bcast-/))
  })

  it('supports editing lookups and exporting PII-masked audit CSV', async () => {
    let lookupPutUrl = ''
    let auditExportUrl = ''
    globalThis.fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input)
      if (url.includes('/api/v1/admin/lookups/7') && init?.method === 'PUT') {
        lookupPutUrl = url
        return jsonOk({ id: 7, code: 'PHYS', nameAr: 'الفيزياء الحديثة', nameEn: 'Physics', sortOrder: 1, active: true, metadata: null })
      }
      if (url.includes('/api/v1/admin/lookups')) {
        return jsonOk([{ id: 7, code: 'PHYS', nameAr: 'الفيزياء', nameEn: 'Physics', sortOrder: 1, active: true, metadata: null }])
      }
      if (url.includes('/api/v1/admin/settings')) {
        return jsonOk([])
      }
      if (url.includes('/api/v1/admin/audit-logs/export')) {
        auditExportUrl = url
        return new Response('id,action\n1,ADMIN_USER_SUSPENDED\n', {
          status: 200,
          headers: { 'Content-Type': 'text/csv', 'Content-Disposition': 'attachment; filename="audit.csv"' },
        })
      }
      if (url.includes('/api/v1/admin/audit-logs')) {
        return jsonOk({ content: [], totalElements: 0, totalPages: 0, number: 0, size: 20 })
      }
      return jsonOk({})
    }) as typeof fetch

    const origCreateObjectUrl = URL.createObjectURL
    const origRevokeObjectUrl = URL.revokeObjectURL
    URL.createObjectURL = vi.fn(() => 'blob:mock-csv')
    URL.revokeObjectURL = vi.fn()

    try {
      const { unmount } = renderWithProviders(<AdminSettingsPage />)
      fireEvent.click(screen.getByRole('tab', { name: /الجداول المرجعية/ }))
      expect(await screen.findByText('الفيزياء')).toBeInTheDocument()
      fireEvent.click(screen.getByRole('button', { name: 'تعديل العنصر' }))
      const arabicNameInputs = screen.getAllByLabelText(/الاسم بالعربية/)
      fireEvent.change(arabicNameInputs[arabicNameInputs.length - 1], { target: { value: 'الفيزياء الحديثة' } })
      fireEvent.click(screen.getByRole('button', { name: 'حفظ التعديلات' }))
      await waitFor(() => expect(lookupPutUrl).toContain('/api/v1/admin/lookups/7'))
      unmount()

      renderWithProviders(<AdminAuditLogPage />)
      fireEvent.click(await screen.findByRole('button', { name: /تصدير CSV مقنّع للخصوصية/ }))
      await waitFor(() => expect(auditExportUrl).toContain('/api/v1/admin/audit-logs/export'))
    } finally {
      URL.createObjectURL = origCreateObjectUrl
      URL.revokeObjectURL = origRevokeObjectUrl
    }
  })
})
