import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { setAccessToken } from '@/api/http'
import { AuthProvider } from '@/auth/AuthContext'
import { ToastProvider } from '@/components/ui'
import { ModeratorContentPage, ModeratorDashboardPage } from '@/pages/moderator/ModeratorPages'
import { TeacherDashboardPage } from '@/pages/teacher/TeacherContentPages'
import { TeacherCodesPage, TeacherStaffPage } from '@/pages/teacher/TeacherOpsPages'
import { TeacherReviewsPage } from '@/pages/teacher/TeacherReviewAndExamsPages'

function jsonOk(data: unknown) {
  return new Response(JSON.stringify({ success: true, data }), {
    status: 200,
    headers: { 'Content-Type': 'application/json' },
  })
}

const REFRESH_OK = {
  userId: 'u-1',
  sessionId: 'sess-1',
  accessToken: {
    accessToken: 'jwt-wave5-valid-token-123456',
    tokenType: 'Bearer',
    expiresInSeconds: 900,
    expiresAt: '2026-11-25T16:00:00Z',
  },
}

const MOCK_TEACHER = {
  id: 'tea-1',
  phone: '01099998888',
  email: 'teacher@saidi.eg',
  fullName: 'الأستاذ محمود الصعيدي',
  role: 'TEACHER',
  status: 'ACTIVE',
  phoneVerifiedAt: '2026-11-01T10:00:00Z',
  createdAt: '2026-11-01T10:00:00Z',
  updatedAt: '2026-11-01T10:00:00Z',
  studentProfile: null,
}

const MOCK_MODERATOR = {
  id: 'mod-1',
  phone: '01122223333',
  email: 'mod@saidi.eg',
  fullName: 'حسن معاون الديوان',
  role: 'MODERATOR',
  status: 'ACTIVE',
  phoneVerifiedAt: '2026-11-05T10:00:00Z',
  createdAt: '2026-11-05T10:00:00Z',
  updatedAt: '2026-11-05T10:00:00Z',
  studentProfile: null,
}

function renderWithAuth(ui: React.ReactNode, initialEntries: string[]) {
  setAccessToken('jwt-wave5-valid-token-123456')
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: 0 } } })
  return render(
    <QueryClientProvider client={qc}>
      <ToastProvider>
        <MemoryRouter initialEntries={initialEntries}>
          <AuthProvider>{ui}</AuthProvider>
        </MemoryRouter>
      </ToastProvider>
    </QueryClientProvider>,
  )
}

describe('Wave 5 (CAT-008 + FE-008 + FE-009): Teacher & Moderator Workspaces', () => {
  const originalFetch = globalThis.fetch

  afterEach(() => {
    setAccessToken(null)
    globalThis.fetch = originalFetch
    vi.restoreAllMocks()
  })

  it('renders «ديوان الأستاذ» TeacherDashboardPage with live quotas and pending reviews', async () => {
    globalThis.fetch = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      if (url.includes('/api/v1/auth/refresh')) return jsonOk(REFRESH_OK)
      if (url.includes('/api/v1/auth/me')) return jsonOk(MOCK_TEACHER)
      if (url.includes('/api/v1/teacher/scope')) {
        return jsonOk({
          effectiveTeacherId: 'tea-1',
          actorUserId: 'tea-1',
          actorRole: 'TEACHER',
          owner: true,
          effectivePermissions: [],
        })
      }
      if (url.includes('/api/v1/teacher/dashboard')) {
        return jsonOk({
          space: { teacherId: 'tea-1', displayName: 'أستاذ محمود الصعيدي', slug: 'mahmoud', subject: 'الفيزياء', status: 'ACTIVE' },
          caller: { userId: 'tea-1', role: 'TEACHER', isOwner: true, permissions: [], unreadNotificationsCount: 0 },
          counts: {
            totalCourses: 4,
            publishedCourses: 3,
            draftCourses: 1,
            pendingReviewCourses: 1,
            publishedLessons: 20,
            pendingReviewLessons: 1,
            publishedAssessments: 2,
            pendingReviewAssessments: 0,
            pendingReviewItemsTotal: 2,
            activeStudents: 85,
            pendingManualGradingAttempts: 3,
            activeStaffMembers: 2,
          },
          quotas: {
            teacherId: 'tea-1',
            maxStudents: 200,
            usedStudents: 85,
            maxStaff: 5,
            usedStaff: 2,
            maxVideoAssets: 100,
            usedVideoAssets: 22,
            maxVideoMinutes: 1000,
            usedVideoSeconds: 18000,
          },
          recentCourses: [],
          recentPendingReviews: [
            {
              entityType: 'LESSON',
              entityId: 'l-9',
              title: 'درس الحث الكهرومغناطيسي',
              submittedBy: 'mod-1',
              submittedByName: 'حسن معاون الديوان',
              submittedAt: '2026-11-25T10:00:00Z',
              parentId: 'c-1',
              parentTitle: 'الفيزياء 3ث',
            },
          ],
        })
      }
      return jsonOk({})
    })

    renderWithAuth(<TeacherDashboardPage />, ['/teacher/dashboard'])

    expect(await screen.findByRole('heading', { name: /ديوان الأستاذ — أستاذ محمود الصعيدي/ })).toBeInTheDocument()
    expect(screen.getByText('درس الحث الكهرومغناطيسي')).toBeInTheDocument()
    expect(screen.getByText(/الطلاب: ٨٥ من ٢٠٠/)).toBeInTheDocument()
  })

  it('rejects a pending draft in «مراجعة الدروس والاعتماد» with mandatory REV-003 review note', async () => {
    let rejectedBody: unknown = null
    globalThis.fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input)
      if (url.includes('/api/v1/auth/refresh')) return jsonOk(REFRESH_OK)
      if (url.includes('/api/v1/auth/me')) return jsonOk(MOCK_TEACHER)
      if (url.includes('/api/v1/teacher/scope')) {
        return jsonOk({ effectiveTeacherId: 'tea-1', actorUserId: 'tea-1', actorRole: 'TEACHER', owner: true, effectivePermissions: [] })
      }
      if (url.includes('/api/v1/teacher/reviews/inbox')) {
        return jsonOk({
          items: [
            {
              entityType: 'COURSE',
              entityId: 'c-draft-1',
              title: 'مراجعة نهائية فيزياء 3ث',
              status: 'PENDING_REVIEW',
              submittedBy: 'mod-1',
              submittedByName: 'حسن معاون الديوان',
              submittedAt: '2026-11-25T11:00:00Z',
              submissionNote: 'جاهز للمراجعة',
              parentId: null,
              parentTitle: null,
              updatedAt: '2026-11-25T11:00:00Z',
            },
          ],
          page: 0,
          size: 15,
          totalElements: 1,
          totalPages: 1,
          first: true,
          last: true,
        })
      }
      if (url.includes('/api/v1/teacher/courses/c-draft-1/reject') && init?.method === 'POST') {
        rejectedBody = JSON.parse(String(init.body || '{}'))
        return jsonOk({ id: 'c-draft-1', status: 'REJECTED' })
      }
      return jsonOk({})
    })

    renderWithAuth(<TeacherReviewsPage />, ['/teacher/reviews'])

    expect(await screen.findByText('مراجعة نهائية فيزياء 3ث')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: /رد للتعديل/ }))
    fireEvent.change(screen.getByLabelText(/سبب الرفض/), {
      target: { value: 'يرجى استكمال وصف الأبواب قبل الاعتماد' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'تأكيد الرد وتوثيق السبب' }))

    await waitFor(() => expect(rejectedBody).not.toBeNull())
    expect(rejectedBody).toEqual({ note: 'يرجى استكمال وصف الأبواب قبل الاعتماد' })
  })

  it('generates an activation code batch in «دفتر الأكواد» and displays one-time plaintext codes', async () => {
    globalThis.fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input)
      if (url.includes('/api/v1/auth/refresh')) return jsonOk(REFRESH_OK)
      if (url.includes('/api/v1/auth/me')) return jsonOk(MOCK_TEACHER)
      if (url.includes('/api/v1/teacher/scope')) {
        return jsonOk({ effectiveTeacherId: 'tea-1', actorUserId: 'tea-1', actorRole: 'TEACHER', owner: true, effectivePermissions: [] })
      }
      if (url.includes('/api/v1/teacher/courses')) {
        return jsonOk({
          content: [
            {
              id: 'c-pub-1',
              teacherId: 'tea-1',
              subject: 'الفيزياء',
              title: 'فيزياء الكهربية 3ث',
              slug: 'elec-3',
              description: null,
              gradeLevel: 'SEC_3',
              coverKey: null,
              priceMinor: 15000,
              currency: 'EGP',
              status: 'PUBLISHED',
              createdBy: 'tea-1',
              approvedBy: 'tea-1',
              reviewNote: null,
              publishedAt: '2026-11-20T10:00:00Z',
              createdAt: '2026-11-20T10:00:00Z',
              updatedAt: '2026-11-20T10:00:00Z',
              version: 1,
            },
          ],
          number: 0,
          size: 50,
          totalElements: 1,
          totalPages: 1,
        })
      }
      if (url.includes('/api/v1/teacher/activation-batches') && init?.method === 'POST') {
        return jsonOk({
          id: 'batch-1',
          teacherId: 'tea-1',
          courseId: 'c-pub-1',
          courseTitle: 'فيزياء الكهربية 3ث',
          quantity: 2,
          expiresAt: null,
          note: 'سنتر قنا',
          createdAt: '2026-11-25T12:00:00Z',
          codesShownOnce: true,
          codes: ['ABCD-EFGH-JKLM-NPQR', 'WXYZ-2345-6789-ABCD'],
        })
      }
      if (url.includes('/api/v1/teacher/activation-batches')) {
        return jsonOk({ items: [], page: 0, size: 15, totalElements: 0, totalPages: 0, first: true, last: true })
      }
      return jsonOk({})
    })

    renderWithAuth(<TeacherCodesPage />, ['/teacher/codes'])

    fireEvent.click(await screen.findByRole('button', { name: /توليد دفعة أكواد جديدة/ }))
    fireEvent.change(screen.getByLabelText(/المقرر المنشور/), { target: { value: 'c-pub-1' } })
    fireEvent.click(screen.getByRole('button', { name: 'توليد الأكواد الآن' }))

    expect(await screen.findByText('ABCD-EFGH-JKLM-NPQR')).toBeInTheDocument()
    expect(screen.getByText('WXYZ-2345-6789-ABCD')).toBeInTheDocument()
  })

  it('displays team roster and saves live 7-key staff permissions in «معاونو الديوان»', async () => {
    let savedPermsBody: unknown = null
    globalThis.fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input)
      if (url.includes('/api/v1/auth/refresh')) return jsonOk(REFRESH_OK)
      if (url.includes('/api/v1/auth/me')) return jsonOk(MOCK_TEACHER)
      if (url.includes('/api/v1/teacher/scope')) {
        return jsonOk({ effectiveTeacherId: 'tea-1', actorUserId: 'tea-1', actorRole: 'TEACHER', owner: true, effectivePermissions: [] })
      }
      if (url.includes('/api/v1/teacher/team')) {
        return jsonOk([
          {
            staffId: 'st-1',
            teacherId: 'tea-1',
            staffUserId: 'mod-1',
            fullName: 'حسن معاون الديوان',
            maskedPhone: '011****3333',
            status: 'ACTIVE',
            permissions: ['CONTENT_WRITE'],
            createdAt: '2026-11-20T10:00:00Z',
          },
        ])
      }
      if (url.includes('/api/v1/teacher/staff/mod-1/permissions') && init?.method === 'PUT') {
        savedPermsBody = JSON.parse(String(init.body || '{}'))
        return jsonOk({ staffId: 'st-1', permissions: ['CONTENT_WRITE', 'ESSAY_GRADE'] })
      }
      return jsonOk({})
    })

    renderWithAuth(<TeacherStaffPage />, ['/teacher/staff'])

    expect(await screen.findByText('حسن معاون الديوان')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: /ضبط الصلاحيات/ }))
    fireEvent.click(await screen.findByLabelText(/الجرد وتصحيح المقالي/))
    fireEvent.click(screen.getByRole('button', { name: /حفظ الصلاحيات فورًا/ }))

    await waitFor(() => expect(savedPermsBody).not.toBeNull())
    expect(savedPermsBody).toEqual({ permissions: ['CONTENT_WRITE', 'ESSAY_GRADE'] })
  })

  it('enforces BR-02 in «ديوان المعاون»: shows granted permissions and hides Publish/Approve controls', async () => {
    globalThis.fetch = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      if (url.includes('/api/v1/auth/refresh')) return jsonOk(REFRESH_OK)
      if (url.includes('/api/v1/auth/me')) return jsonOk(MOCK_MODERATOR)
      if (url.includes('/api/v1/teacher/scope')) {
        return jsonOk({
          effectiveTeacherId: 'tea-1',
          actorUserId: 'mod-1',
          actorRole: 'MODERATOR',
          owner: false,
          effectivePermissions: ['CONTENT_WRITE'],
        })
      }
      if (url.includes('/api/v1/teacher/dashboard')) {
        return jsonOk({
          space: { teacherId: 'tea-1', displayName: 'أستاذ محمود الصعيدي', slug: 'mahmoud', subject: 'الفيزياء', status: 'ACTIVE' },
          caller: { userId: 'mod-1', role: 'MODERATOR', isOwner: false, permissions: ['CONTENT_WRITE'], unreadNotificationsCount: 0 },
          counts: {
            totalCourses: 2,
            publishedCourses: 1,
            draftCourses: 1,
            pendingReviewCourses: 1,
            publishedLessons: 5,
            pendingReviewLessons: 0,
            publishedAssessments: 1,
            pendingReviewAssessments: 0,
            pendingReviewItemsTotal: 1,
            activeStudents: 40,
            pendingManualGradingAttempts: 0,
            activeStaffMembers: 1,
          },
          quotas: { teacherId: 'tea-1', maxStudents: 200, usedStudents: 40, maxStaff: 5, usedStaff: 1, maxVideoAssets: 100, usedVideoAssets: 5, maxVideoMinutes: 1000, usedVideoSeconds: 3000 },
          recentCourses: [],
          recentPendingReviews: [],
        })
      }
      if (url.includes('/api/v1/teacher/courses')) {
        return jsonOk({
          content: [
            {
              id: 'c-mod-1',
              teacherId: 'tea-1',
              subject: 'الفيزياء',
              title: 'مسودة كورس الميكانيكا',
              slug: 'mech-1',
              description: 'مسودة قيد المراجعة',
              gradeLevel: 'SEC_2',
              coverKey: null,
              priceMinor: 10000,
              currency: 'EGP',
              status: 'PENDING_REVIEW',
              createdBy: 'mod-1',
              approvedBy: null,
              reviewNote: null,
              publishedAt: null,
              createdAt: '2026-11-24T10:00:00Z',
              updatedAt: '2026-11-24T10:00:00Z',
              version: 1,
            },
          ],
          number: 0,
          size: 12,
          totalElements: 1,
          totalPages: 1,
        })
      }
      return jsonOk({})
    })

    renderWithAuth(
      <Routes>
        <Route path="/moderator/dashboard" element={<ModeratorDashboardPage />} />
        <Route path="/moderator/content" element={<ModeratorContentPage />} />
      </Routes>,
      ['/moderator/dashboard'],
    )

    expect(await screen.findByText(/قاعدة الاعتماد والنشر \(BR-02\)/)).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: /تجهيز الحصص والمسودات/ }))

    expect(await screen.findByText('مسودة كورس الميكانيكا')).toBeInTheDocument()
    // Moderator MUST NEVER see Approve or Publish buttons (BR-02)
    expect(screen.queryByRole('button', { name: 'اعتماد' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'نشر للطلاب الآن' })).not.toBeInTheDocument()
  })
})
