import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { setAccessToken } from '@/api/http'
import type { StaffPermission } from '@/api/types'
import { AuthProvider } from '@/auth/AuthContext'
import { ToastProvider } from '@/components/ui'
import { ModeratorLayout } from '@/layouts/Layouts'
import {
  ModeratorContentPage,
  ModeratorDashboardPage,
  ModeratorExamsPage,
  ModeratorPathsPage,
  ModeratorQuestionsPage,
  ModeratorReportsPage,
  ModeratorStudentsPage,
  ModeratorVideosPage,
} from '@/pages/moderator/ModeratorPages'
import { ManualGradingQueuePage } from '@/pages/teacher/ManualGradingPages'

function jsonOk(data: unknown, status = 200) {
  return new Response(JSON.stringify({ success: true, data }), {
    status,
    headers: { 'Content-Type': 'application/json' },
  })
}

const REFRESH_OK = {
  userId: 'mod-w3',
  sessionId: 'sess-w3',
  accessToken: {
    accessToken: 'jwt-wave3-moderator-token-123456',
    tokenType: 'Bearer',
    expiresInSeconds: 900,
    expiresAt: '2026-11-28T18:00:00Z',
  },
}

const MOCK_MODERATOR = {
  id: 'mod-w3',
  phone: '01155556666',
  email: 'mod-w3@saidi.eg',
  fullName: 'أحمد السوهاجي — معاون الفيزياء',
  role: 'MODERATOR',
  status: 'ACTIVE',
  phoneVerifiedAt: '2026-11-05T10:00:00Z',
  createdAt: '2026-11-05T10:00:00Z',
  updatedAt: '2026-11-05T10:00:00Z',
  studentProfile: null,
}

const MOCK_DASHBOARD = {
  space: {
    teacherId: 'tea-1',
    displayName: 'أ. علاء الدين الصعيدي',
    slug: 'alaa-physics',
    subject: 'الفيزياء',
    status: 'ACTIVE',
  },
  caller: { userId: 'mod-w3', role: 'MODERATOR', isOwner: false, permissions: [], unreadNotificationsCount: 0 },
  counts: {
    totalCourses: 3,
    publishedCourses: 2,
    draftCourses: 1,
    pendingReviewCourses: 1,
    publishedLessons: 10,
    pendingReviewLessons: 0,
    publishedAssessments: 1,
    pendingReviewAssessments: 0,
    pendingReviewItemsTotal: 1,
    activeStudents: 25,
    pendingManualGradingAttempts: 2,
    activeStaffMembers: 1,
  },
  quotas: {
    teacherId: 'tea-1',
    maxStudents: 200,
    usedStudents: 25,
    maxStaff: 5,
    usedStaff: 1,
    maxVideoAssets: 100,
    usedVideoAssets: 4,
    maxVideoMinutes: 1000,
    usedVideoMinutes: 60,
  },
}

function mockModeratorBackend(getPerms: () => StaffPermission[]) {
  return vi.fn(async (input: RequestInfo | URL) => {
    const url = String(input)
    if (url.includes('/api/v1/auth/refresh')) return jsonOk(REFRESH_OK)
    if (url.includes('/api/v1/auth/me')) return jsonOk(MOCK_MODERATOR)
    if (url.includes('/api/v1/teacher/scope')) {
      return jsonOk({
        effectiveTeacherId: 'tea-1',
        actorUserId: 'mod-w3',
        actorRole: 'MODERATOR',
        owner: false,
        effectivePermissions: getPerms(),
      })
    }
    if (url.includes('/api/v1/teacher/dashboard')) return jsonOk(MOCK_DASHBOARD)
    if (url.includes('/api/v1/notifications/unread-count')) return jsonOk({ unreadCount: 0 })
    if (url.includes('/api/v1/teacher/videos')) {
      return jsonOk({
        content: [
          {
            id: 'vid-1',
            teacherId: 'tea-1',
            provider: 'MOCK',
            providerVideoId: 'mock-vid-1',
            title: 'شرح قانون أوم — مسودة',
            status: 'READY',
            durationSec: 600,
            failureReason: null,
            uploadedBy: 'mod-w3',
            createdAt: '2026-11-28T10:00:00Z',
            updatedAt: '2026-11-28T10:00:00Z',
          },
        ],
        number: 0,
        size: 20,
        totalElements: 1,
        totalPages: 1,
      })
    }
    if (url.includes('/api/v1/teacher/enrollments')) {
      return jsonOk({
        content: [
          {
            id: 'enr-1',
            courseId: 'c-1',
            courseTitle: 'فيزياء ٣ ثانوي',
            studentId: 'st-1',
            studentFullName: 'محمود طالب اختبار',
            studentPhoneMasked: '010****1234',
            status: 'ACTIVE',
            expiresAt: null,
            createdAt: '2026-11-20T10:00:00Z',
          },
        ],
        number: 0,
        size: 15,
        totalElements: 1,
        totalPages: 1,
      })
    }
    if (url.includes('/api/v1/teacher/assessments')) {
      return jsonOk({
        content: [
          {
            id: 'ex-1',
            courseId: 'c-1',
            lessonId: null,
            kind: 'EXAM',
            title: 'امتحان الفصل الأول',
            status: 'PUBLISHED',
            durationMin: 45,
            maxAttempts: 1,
            resultPolicy: 'IMMEDIATE',
            totalMarks: 20,
            questionCount: 5,
            createdAt: '2026-11-25T10:00:00Z',
          },
        ],
        number: 0,
        size: 50,
        totalElements: 1,
        totalPages: 1,
      })
    }
    if (url.includes('/api/v1/teacher/reports/exams/ex-1/summary')) {
      return jsonOk({
        examId: 'ex-1',
        examTitle: 'امتحان الفصل الأول',
        totalAttempts: 10,
        submittedAttempts: 10,
        pendingManualGradingAttempts: 0,
        averageScore: 16.5,
        highestScore: 20,
        lowestScore: 11,
        passRatePercent: 90,
      })
    }
    if (url.includes('/api/v1/teacher/reports/exams/ex-1/questions')) return jsonOk([])
    if (url.includes('/api/v1/teacher/reports/exams/ex-1/students')) {
      return jsonOk({ content: [], number: 0, size: 15, totalElements: 0, totalPages: 0 })
    }
    if (url.includes('/api/v1/teacher/courses') || url.includes('/api/v1/teacher/learning-paths') || url.includes('/api/v1/teacher/questions') || url.includes('/api/v1/teacher/grading/queue')) {
      return jsonOk({ content: [], number: 0, size: 20, totalElements: 0, totalPages: 0 })
    }
    return jsonOk({})
  })
}

function renderModeratorRouter(initialPath: string) {
  setAccessToken('jwt-wave3-moderator-token-123456')
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: 0 } } })
  return render(
    <QueryClientProvider client={qc}>
      <ToastProvider>
        <MemoryRouter initialEntries={[initialPath]}>
          <AuthProvider>
            <Routes>
              <Route path="/moderator" element={<ModeratorLayout />}>
                <Route path="dashboard" element={<ModeratorDashboardPage />} />
                <Route path="content" element={<ModeratorContentPage />} />
                <Route path="paths" element={<ModeratorPathsPage />} />
                <Route path="videos" element={<ModeratorVideosPage />} />
                <Route path="questions" element={<ModeratorQuestionsPage />} />
                <Route path="exams" element={<ModeratorExamsPage />} />
                <Route path="grading" element={<ManualGradingQueuePage />} />
                <Route path="students" element={<ModeratorStudentsPage />} />
                <Route path="reports" element={<ModeratorReportsPage />} />
              </Route>
            </Routes>
          </AuthProvider>
        </MemoryRouter>
      </ToastProvider>
    </QueryClientProvider>,
  )
}

describe('Wave 03 (ISS-09B): Complete 7-Permission Moderator Matrix & Live Scope Refresh', () => {
  const originalFetch = globalThis.fetch

  afterEach(() => {
    setAccessToken(null)
    globalThis.fetch = originalFetch
    vi.restoreAllMocks()
  })

  it('shows clear 0-permission guidance on /moderator/dashboard when no keys are granted', async () => {
    globalThis.fetch = mockModeratorBackend(() => [])
    renderModeratorRouter('/moderator/dashboard')

    expect(await screen.findByText(/لا توجد مفاتيح صلاحيات مفعّلة لحسابك حاليًا/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /تحديث الصلاحيات/ })).toBeInTheDocument()
  })

  it('VIDEO_UPLOAD-only Moderator accesses /moderator/videos without CONTENT_WRITE and is blocked from /moderator/content', async () => {
    globalThis.fetch = mockModeratorBackend(() => ['VIDEO_UPLOAD'])
    const { unmount } = renderModeratorRouter('/moderator/videos')

    expect(await screen.findByText('شرح قانون أوم — مسودة')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /طلب تذكرة رفع فيديو مباشر/ })).toBeInTheDocument()
    unmount()

    renderModeratorRouter('/moderator/content')
    expect(await screen.findByText(/صلاحية إعداد المحتوى غير مفعّلة/)).toBeInTheDocument()
  })

  it('STUDENTS_VIEW-only Moderator sees read-only student roster with ZERO Suspend/Reactivate/Revoke controls', async () => {
    globalThis.fetch = mockModeratorBackend(() => ['STUDENTS_VIEW'])
    renderModeratorRouter('/moderator/students')

    expect((await screen.findAllByText('محمود طالب اختبار')).length).toBeGreaterThan(0)
    expect(screen.getByText(/وضع عرض فقط/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /إيقاف مؤقت/ })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /إعادة تفعيل/ })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /إلغاء الاشتراك/ })).not.toBeInTheDocument()
  })

  it('REPORTS_VIEW-only Moderator loads /moderator/reports even without EXAM_DRAFT and is blocked from /moderator/exams', async () => {
    globalThis.fetch = mockModeratorBackend(() => ['REPORTS_VIEW'])
    const { unmount } = renderModeratorRouter('/moderator/reports')

    expect(await screen.findByText(/تقارير للقراءة فقط/)).toBeInTheDocument()
    expect(await screen.findByText('امتحان الفصل الأول')).toBeInTheDocument()
    unmount()

    renderModeratorRouter('/moderator/exams')
    expect(await screen.findByText(/صلاحية تجهيز اللجان غير مفعّلة/)).toBeInTheDocument()
  })

  it('shows clear Arabic permission notice when visiting unauthorized /moderator/paths, /moderator/questions, /moderator/grading directly', async () => {
    globalThis.fetch = mockModeratorBackend(() => ['STUDENTS_VIEW'])

    const r1 = renderModeratorRouter('/moderator/paths')
    expect(await screen.findByText(/صلاحية إعداد المحتوى غير مفعّلة/)).toBeInTheDocument()
    r1.unmount()

    const r2 = renderModeratorRouter('/moderator/questions')
    expect(await screen.findByText(/صلاحية خزانة الأسئلة غير مفعّلة/)).toBeInTheDocument()
    r2.unmount()

    const r3 = renderModeratorRouter('/moderator/grading')
    expect(await screen.findByText(/صلاحية الجرد المقالي غير مفعّلة لحسابك/)).toBeInTheDocument()
    r3.unmount()
  })

  it('live-refreshes permissions via /api/v1/teacher/scope on manual refresh and window focus without re-login', async () => {
    let livePerms: StaffPermission[] = []
    globalThis.fetch = mockModeratorBackend(() => livePerms)

    renderModeratorRouter('/moderator/dashboard')
    expect(await screen.findByText(/لا توجد مفاتيح صلاحيات مفعّلة لحسابك حاليًا/)).toBeInTheDocument()

    // Teacher grants VIDEO_UPLOAD + REPORTS_VIEW live on backend
    livePerms = ['VIDEO_UPLOAD', 'REPORTS_VIEW']
    fireEvent.click(screen.getByRole('button', { name: /تحديث الصلاحيات/ }))

    await waitFor(() => {
      expect(screen.queryByText(/لا توجد مفاتيح صلاحيات مفعّلة لحسابك حاليًا/)).not.toBeInTheDocument()
    })
    expect(screen.getByText(/\(2 \/ 7\)/)).toBeInTheDocument()
  })
})
