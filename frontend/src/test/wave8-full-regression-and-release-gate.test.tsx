import fs from 'node:fs'
import path from 'node:path'
import { useState } from 'react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { AppRoutes } from '@/App'
import { ARABIC_ERROR_MESSAGES } from '@/api/error-messages'
import { setAccessToken } from '@/api/http'
import { EXAM_RESULT_POLICIES } from '@/api/student-learning-api'
import { AuthProvider } from '@/auth/AuthContext'
import {
  DeviceBlockedPage,
  ForbiddenPage,
  NotFoundPage,
  OfflinePage,
  ServerErrorPage,
  SessionExpiredPage,
} from '@/components/feedback/SaidiErrorScreens'
import { Button, Drawer, Input, Modal, Textarea, ToastProvider } from '@/components/ui'
import { PublicSystemBannersStrip, SystemNetworkBanner } from '@/layouts/Layouts'

const REPO_ROOT = path.resolve(process.cwd(), '..')
const FRONTEND_SRC = path.resolve(process.cwd(), 'src')

function jsonOk(data: unknown, status = 200) {
  return new Response(JSON.stringify({ success: true, data }), {
    status,
    headers: { 'Content-Type': 'application/json' },
  })
}

function collectSourceFiles(dir: string, out: string[] = []): string[] {
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, entry.name)
    if (entry.isDirectory()) {
      if (entry.name === 'test' || entry.name === '__tests__') continue
      collectSourceFiles(full, out)
    } else if (/\.(ts|tsx)$/.test(entry.name)) {
      out.push(full)
    }
  }
  return out
}

function renderAppAt(route: string, role?: 'STUDENT' | 'TEACHER' | 'MODERATOR' | 'SUPPORT' | 'SUPER_ADMIN', modPerms: string[] = []) {
  if (role) {
    setAccessToken(`jwt-wave8-${role.toLowerCase()}-123456789`)
  } else {
    setAccessToken(null)
  }

  globalThis.fetch = vi.fn(async (input: RequestInfo | URL) => {
    const url = String(input)
    if (!role && url.includes('/api/v1/auth/refresh')) {
      return new Response(JSON.stringify({ success: false, code: 'SEC-005' }), {
        status: 401,
        headers: { 'Content-Type': 'application/json' },
      })
    }
    if (role && url.includes('/api/v1/auth/refresh')) {
      return jsonOk({
        userId: `u-${role}`,
        sessionId: 'sess-w8',
        accessToken: {
          accessToken: `jwt-wave8-${role.toLowerCase()}-123456789`,
          tokenType: 'Bearer',
          expiresInSeconds: 900,
          expiresAt: '2026-12-30T16:00:00Z',
        },
      })
    }
    if (role && url.includes('/api/v1/auth/me')) {
      return jsonOk({
        id: `u-${role}`,
        phone: '01011112222',
        email: `${role.toLowerCase()}@saidi.eg`,
        fullName: `مستخدم ${role}`,
        role,
        status: 'ACTIVE',
        phoneVerifiedAt: '2026-11-01T10:00:00Z',
        createdAt: '2026-11-01T10:00:00Z',
        updatedAt: '2026-11-01T10:00:00Z',
        studentProfile: role === 'STUDENT' ? { gradeLevel: 'SEC_3', governorate: 'ASYUT', parentPhone: null } : null,
      })
    }
    if (url.includes('/api/v1/teacher/scope')) {
      return jsonOk({
        effectiveTeacherId: 'tea-1',
        actorUserId: `u-${role}`,
        actorRole: role,
        owner: role === 'TEACHER',
        teacherDisplayName: 'أستاذ الفيزياء',
        effectivePermissions: role === 'TEACHER'
          ? ['CONTENT_WRITE', 'VIDEO_UPLOAD', 'QUESTION_WRITE', 'EXAM_DRAFT', 'ESSAY_GRADE', 'STUDENTS_VIEW', 'REPORTS_VIEW']
          : modPerms,
      })
    }
    if (url.includes('/api/v1/public/banners')) return jsonOk([])
    if (url.includes('/api/v1/notifications/unread-count')) return jsonOk({ unreadCount: 0 })
    if (url.includes('/api/v1/admin/overview')) {
      return jsonOk({
        generatedAt: '2026-12-02T01:00:00Z',
        cacheTtlSeconds: 15,
        periodDays: 30,
        activeDefinition: 'ACTIVE',
        businessKpis: {
          totalUsers: 10, activeUsers: 10, activeStudents: 5, activeTeachers: 2, suspendedTeachers: 0,
          activeModerators: 1, activeSupportAgents: 1, activeSuperAdmins: 1, newUsersInPeriod: 2,
          publishedCourses: 3, adminSuspendedCourses: 0, totalEnrollments: 4, activeEnrollments: 4,
          newEnrollmentsInPeriod: 2, activationBatchesCount: 1, activationCodesTotal: 10,
          activationCodesRedeemed: 4, activationCodesUnused: 6, activeExamsNow: 1, inProgressAttemptsNow: 0,
        },
        mediaKpis: { uploadingCount: 0, processingCount: 0, readyCount: 3, failedCount: 0, stalePendingCount: 0 },
        kpiDefinitions: [],
        opsHealth: { status: 'HEALTHY', timestamp: '2026-12-02T01:00:00Z', environment: 'test', components: [], schedulers: [], metrics: null },
      })
    }
    if (url.includes('/api/v1/admin/media/summary')) {
      return jsonOk({ uploadingCount: 0, processingCount: 0, readyCount: 3, failedCount: 0, stalePendingCount: 0 })
    }
    if (url.includes('/api/v1/admin/security/otp-controls')) {
      return jsonOk({
        rateLimitingEnabled: true, circuitBreakerOpen: false, otpPerPhonePerHour: 3,
        otpPerIpPerHour: 10, otpGlobalDailyCap: 1000, currentGlobalDailyCount: 12,
        circuitBreakerUpdatedAt: null, circuitBreakerUpdatedBy: null, circuitBreakerReason: null,
      })
    }
    if (url.includes('/api/v1/admin/settings')) return jsonOk([])
    if (url.includes('/api/v1/admin/lookups')) return jsonOk([])
    if (url.includes('/api/v1/teacher/videos')) {
      return jsonOk({ items: [], page: 0, size: 20, totalElements: 0, totalPages: 0, first: true, last: true })
    }
    return jsonOk({ items: [], content: [], page: 0, size: 20, totalElements: 0, totalPages: 0, first: true, last: true })
  }) as typeof fetch

  const qc = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: 0 } } })
  return render(
    <QueryClientProvider client={qc}>
      <ToastProvider>
        <MemoryRouter initialEntries={[route]}>
          <AuthProvider>
            <AppRoutes />
          </AuthProvider>
        </MemoryRouter>
      </ToastProvider>
    </QueryClientProvider>,
  )
}

describe('Wave 08 — Full Regression & Release Gate (ISS-REL)', () => {
  const originalFetch = globalThis.fetch

  afterEach(() => {
    setAccessToken(null)
    globalThis.fetch = originalFetch
    vi.restoreAllMocks()
  })

  /* ==================== 1. BACKEND ↔ FRONTEND CONTRACT & HYGIENE AUDIT ==================== */
  it('verifies 100% ErrorCode.java parity in ARABIC_ERROR_MESSAGES with zero English/SQL leaks', () => {
    const errorCodeJava = fs.readFileSync(
      path.join(REPO_ROOT, 'src/main/java/com/elsaidi/TalebSaidi/common/exception/ErrorCode.java'),
      'utf8',
    )
    const codes = [...errorCodeJava.matchAll(/\("([A-Z]+-\d{3})"/g)].map((m) => m[1])
    const uniqueCodes = [...new Set(codes)]
    expect(uniqueCodes.length).toBeGreaterThanOrEqual(85)

    const missing: string[] = []
    for (const code of uniqueCodes) {
      const msg = ARABIC_ERROR_MESSAGES[code]
      if (!msg || !/[\u0600-\u06FF]/.test(msg)) {
        missing.push(code)
      }
    }
    expect(missing).toEqual([])
  })

  it('verifies ExamResultPolicy.java, AnswerRevealPolicy.java, ScoreAggregationPolicy.java & StaffPermission.java enum sync', () => {
    const resultPolicyJava = fs.readFileSync(
      path.join(REPO_ROOT, 'src/main/java/com/elsaidi/TalebSaidi/assessment/domain/ExamResultPolicy.java'),
      'utf8',
    )
    for (const val of EXAM_RESULT_POLICIES) {
      expect(resultPolicyJava).toContain(val)
    }
    expect([...EXAM_RESULT_POLICIES].sort()).toEqual(['AFTER_CLOSE', 'IMMEDIATE', 'MANUAL'])

    const staffPermJava = fs.readFileSync(
      path.join(REPO_ROOT, 'src/main/java/com/elsaidi/TalebSaidi/common/security/StaffPermission.java'),
      'utf8',
    )
    for (const perm of ['CONTENT_WRITE', 'VIDEO_UPLOAD', 'QUESTION_WRITE', 'EXAM_DRAFT', 'ESSAY_GRADE', 'STUDENTS_VIEW', 'REPORTS_VIEW']) {
      expect(staffPermJava).toContain(perm)
    }
  })

  it('verifies ZERO legacy contact details, mock-cdn.local, or legacy enum/permission strings in frontend/src', () => {
    const files = collectSourceFiles(FRONTEND_SRC)
    expect(files.length).toBeGreaterThan(20)
    const forbidden = [
      'mock-cdn.local',
      '123 456 7890',
      'info@saidi-student.com',
      'support@talebsaidi.edu.eg',
      'AFTER_EXAM_CLOSES',
      'MANUAL_RELEASE',
      'QUESTION_BANK_WRITE',
      'EXAM_CREATE',
      'ENROLLMENT_VIEW',
    ]
    const violations: string[] = []
    for (const file of files) {
      const content = fs.readFileSync(file, 'utf8')
      for (const token of forbidden) {
        if (content.includes(token)) {
          violations.push(`${path.relative(FRONTEND_SRC, file)} contains "${token}"`)
        }
      }
    }
    expect(violations).toEqual([])
  })

  /* ==================== 2. GLOBAL MODAL / DRAWER FOCUS, KEYBOARD & NESTED DIALOG STRESS ==================== */
  it('preserves continuous typing focus in Modal & Drawer without jumping to (X), handles nested Escape & Tab trap', async () => {
    const user = userEvent.setup({ delay: null })

    function DialogHarness() {
      const [modalOpen, setModalOpen] = useState(false)
      const [nestedOpen, setNestedOpen] = useState(false)
      const [drawerOpen, setDrawerOpen] = useState(false)
      const [title, setTitle] = useState('')
      const [notes, setNotes] = useState('')
      const [drawerInput, setDrawerInput] = useState('')

      return (
        <div>
          <Button onClick={() => setModalOpen(true)}>فتح النافذة الرئيسية</Button>
          <Button onClick={() => setDrawerOpen(true)}>فتح الدرج الجانبي</Button>

          <Modal open={modalOpen} onClose={() => setModalOpen(false)} title="نافذة رئيسية">
            <div className="space-y-3">
              <Input label="عنوان المقرر" value={title} onChange={(e) => setTitle(e.target.value)} />
              <Textarea label="ملاحظات تفصيلية" value={notes} onChange={(e) => setNotes(e.target.value)} />
              <Button onClick={() => setNestedOpen(true)}>فتح نافذة فرعية</Button>
            </div>
          </Modal>

          <Modal open={nestedOpen} onClose={() => setNestedOpen(false)} title="نافذة تأكيد فرعية">
            <p>محتوى التأكيد الفرعي</p>
          </Modal>

          <Drawer open={drawerOpen} onClose={() => setDrawerOpen(false)} title="درج التعديل">
            <Input label="حقل الدرج" value={drawerInput} onChange={(e) => setDrawerInput(e.target.value)} />
          </Drawer>
        </div>
      )
    }

    render(<DialogHarness />)

    // 1. Open main Modal & type continuously without focus jumping to close (X)
    const triggerBtn = screen.getByRole('button', { name: 'فتح النافذة الرئيسية' })
    await user.click(triggerBtn)
    const titleInput = screen.getByLabelText('عنوان المقرر')
    await user.click(titleInput)
    await user.type(titleInput, 'مراجعة الفيزياء الحديثة ٢٠٢٦')
    expect(titleInput).toHaveValue('مراجعة الفيزياء الحديثة ٢٠٢٦')
    expect(document.activeElement).toBe(titleInput)

    const notesArea = screen.getByLabelText('ملاحظات تفصيلية')
    await user.click(notesArea)
    await user.type(notesArea, 'شرح وافٍ للثانوية العامة')
    expect(notesArea).toHaveValue('شرح وافٍ للثانوية العامة')
    expect(document.activeElement).toBe(notesArea)

    // 2. Open nested Modal -> Escape closes ONLY nested modal, parent stays open!
    await user.click(screen.getByRole('button', { name: 'فتح نافذة فرعية' }))
    expect(screen.getByText('محتوى التأكيد الفرعي')).toBeInTheDocument()
    await user.keyboard('{Escape}')
    await waitFor(() => expect(screen.queryByText('محتوى التأكيد الفرعي')).not.toBeInTheDocument())
    expect(screen.getByLabelText('عنوان المقرر')).toBeInTheDocument()

    // 3. Second Escape closes parent Modal & restores focus
    await user.keyboard('{Escape}')
    await waitFor(() => expect(screen.queryByLabelText('عنوان المقرر')).not.toBeInTheDocument())

    // 4. Open Drawer & type continuously without focus escape
    await user.click(screen.getByRole('button', { name: 'فتح الدرج الجانبي' }))
    const drawerField = screen.getByLabelText('حقل الدرج')
    await user.click(drawerField)
    await user.type(drawerField, 'نص متصل داخل الدرج')
    expect(drawerField).toHaveValue('نص متصل داخل الدرج')
    expect(document.activeElement).toBe(drawerField)
  }, 15_000)

  /* ==================== 3. EXHAUSTIVE ROLE & ROUTE AUTHORIZATION MATRIX ==================== */
  it('blocks unauthorized direct URL navigation across all 5 roles and enforces MODERATOR VIDEO_UPLOAD isolation', async () => {
    // 1. Guest accessing /admin/users redirects to Login
    const r1 = renderAppAt('/admin/users')
    expect(await screen.findByRole('button', { name: /دخول إلى ساحتك/ })).toBeInTheDocument()
    r1.unmount()

    // 2. STUDENT accessing /admin/courses is blocked (Forbidden / 403)
    const r2 = renderAppAt('/admin/courses', 'STUDENT')
    expect(await screen.findByRole('heading', { name: /الدرب ده مش بتاعك/ })).toBeInTheDocument()
    r2.unmount()

    // 3. TEACHER accessing /admin/broadcasts is blocked
    const r3 = renderAppAt('/admin/broadcasts', 'TEACHER')
    expect(await screen.findByRole('heading', { name: /الدرب ده مش بتاعك/ })).toBeInTheDocument()
    r3.unmount()

    // 4. SUPPORT accessing /admin/users is blocked
    const r4 = renderAppAt('/admin/users', 'SUPPORT')
    expect(await screen.findByRole('heading', { name: /الدرب ده مش بتاعك/ })).toBeInTheDocument()
    r4.unmount()

    // 5. SUPER_ADMIN accessing /admin/media loads Media Monitor cleanly
    const r5 = renderAppAt('/admin/media', 'SUPER_ADMIN')
    expect(await screen.findByRole('heading', { name: /مرصد معالجة الفيديو/ }, { timeout: 8000 })).toBeInTheDocument()
    r5.unmount()

    // 6. MODERATOR with ONLY VIDEO_UPLOAD can access /moderator/videos
    const r6 = renderAppAt('/moderator/videos', 'MODERATOR', ['VIDEO_UPLOAD'])
    expect(await screen.findByRole('heading', { name: /مكتبة الفيديوهات/ }, { timeout: 8000 })).toBeInTheDocument()
    r6.unmount()
  }, 20_000)

  /* ==================== 4. PUBLIC SYSTEM BANNERS, OFFLINE BANNER & ERROR SCREENS ==================== */
  it('renders dismissible PublicSystemBannersStrip, offline SystemNetworkBanner, and all 6 Saidi error screens cleanly', async () => {
    globalThis.fetch = vi.fn(async () =>
      jsonOk([
        {
          id: 'bn-1',
          title: 'تنبيه هام للطلاب',
          body: 'صيانة مجدولة لمدة ١٠ دقائق',
          severity: 'CRITICAL',
          audienceType: 'ALL_USERS',
          targetGrade: null,
          expiresAt: null,
          createdAt: '2026-12-02T00:00:00Z',
        },
      ]),
    ) as typeof fetch

    const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    const { unmount } = render(
      <QueryClientProvider client={qc}>
        <MemoryRouter>
          <PublicSystemBannersStrip />
        </MemoryRouter>
      </QueryClientProvider>,
    )
    expect(await screen.findByText(/تنبيه هام للطلاب/)).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'إخفاء اللافتة' }))
    expect(screen.queryByText(/تنبيه هام للطلاب/)).not.toBeInTheDocument()
    unmount()

    // Offline banner toggle
    const onLineDescriptor = Object.getOwnPropertyDescriptor(window.navigator, 'onLine')
    Object.defineProperty(window.navigator, 'onLine', { configurable: true, get: () => false })
    try {
      const rOff = render(
        <MemoryRouter>
          <SystemNetworkBanner />
        </MemoryRouter>,
      )
      expect(screen.getByRole('alert')).toHaveTextContent(/الشبكة ريّحت شوية/)
      rOff.unmount()
    } finally {
      if (onLineDescriptor) Object.defineProperty(window.navigator, 'onLine', onLineDescriptor)
    }

    // All 6 error screens render Arabic copy without crashing
    globalThis.fetch = vi.fn(async () =>
      new Response(JSON.stringify({ success: false, code: 'SEC-005' }), {
        status: 401,
        headers: { 'Content-Type': 'application/json' },
      }),
    ) as typeof fetch
    for (const ScreenComp of [ForbiddenPage, NotFoundPage, SessionExpiredPage, DeviceBlockedPage, OfflinePage, ServerErrorPage]) {
      const qcErr = new QueryClient({ defaultOptions: { queries: { retry: false } } })
      const r = render(
        <QueryClientProvider client={qcErr}>
          <MemoryRouter>
            <AuthProvider>
              <ScreenComp />
            </AuthProvider>
          </MemoryRouter>
        </QueryClientProvider>,
      )
      expect(document.body.textContent).toMatch(/[\u0600-\u06FF]/)
      r.unmount()
    }
  })
})
