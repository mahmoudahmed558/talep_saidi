import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { setAccessToken } from '@/api/http'
import { AuthProvider } from '@/auth/AuthContext'
import { ToastProvider } from '@/components/ui'
import { StudentLayout } from '@/layouts/Layouts'
import { NotificationsPage } from '@/pages/shared/NotificationsPage'
import {
  LessonViewerPage,
  MyCoursesPage,
  StudentCourseCurriculumPage,
  StudentDashboardPage,
} from '@/pages/student/StudentLearningPages'

function jsonOk(data: unknown) {
  return new Response(JSON.stringify({ success: true, data }), {
    status: 200,
    headers: { 'Content-Type': 'application/json' },
  })
}

const MOCK_STUDENT_ME = {
  id: 'stu-1',
  phone: '01012345678',
  email: null,
  fullName: 'عبدالرحمن الصعيدي',
  role: 'STUDENT',
  status: 'ACTIVE',
  phoneVerifiedAt: '2026-11-20T10:00:00Z',
  createdAt: '2026-11-20T10:00:00Z',
  updatedAt: '2026-11-20T10:00:00Z',
  studentProfile: {
    gradeLevel: 'SEC_3',
    governorate: 'QENA',
    parentPhone: '01112345678',
  },
}

function renderAuthenticated(ui: React.ReactNode, initialEntries = ['/student/dashboard']) {
  setAccessToken('jwt-student-valid-token-12345')
  const qc = new QueryClient({
    defaultOptions: { queries: { retry: false, staleTime: 0 } },
  })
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

describe('Wave 3 (LRN-002 + FE-005 + FE-007 + REV-005): Student Learning Portal & Notifications', () => {
  const originalFetch = globalThis.fetch

  afterEach(() => {
    setAccessToken(null)
    globalThis.fetch = originalFetch
    vi.restoreAllMocks()
  })

  it('renders «ساحة الدار» StudentDashboardPage with resume lesson and strict ASM-014 score disclosure', async () => {
    globalThis.fetch = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      if (url.includes('/api/v1/auth/me')) return jsonOk(MOCK_STUDENT_ME)
      if (url.includes('/api/v1/student/dashboard')) {
        return jsonOk({
          profile: {
            studentId: 'stu-1',
            fullName: 'عبدالرحمن الصعيدي',
            maskedPhone: '010****5678',
            gradeLevel: 'SEC_3',
            governorate: 'QENA',
          },
          stats: {
            activeCoursesCount: 2,
            completedCoursesCount: 0,
            totalPublishedLessonsCount: 10,
            completedLessonsCount: 4,
            totalWatchedSeconds: 3600,
            overallProgressPercent: 40,
            availableAssessmentsCount: 1,
            upcomingExamsCount: 1,
            unreadNotificationsCount: 2,
          },
          resumeLesson: {
            courseId: 'c-1',
            courseTitle: 'فيزياء الكهربية 3ث',
            courseSlug: 'physics-3',
            teacherDisplayName: 'الأستاذ محمود الصعيدي',
            lessonId: 'l-2',
            lessonTitle: 'قانون أوم للدائرة المغلقة',
            lastPositionSec: 420,
            durationSec: 1200,
            completionPercent: 35,
            lastActivityAt: '2026-11-25T09:00:00Z',
          },
          courses: [
            {
              enrollmentId: 'enr-1',
              courseId: 'c-1',
              title: 'فيزياء الكهربية 3ث',
              slug: 'physics-3',
              gradeLevel: 'SEC_3',
              coverKey: null,
              teacherId: 't-1',
              teacherDisplayName: 'الأستاذ محمود الصعيدي',
              teacherSlug: 'mahmoud',
              subject: 'الفيزياء',
              enrolledAt: '2026-11-01T10:00:00Z',
              expiresAt: null,
              totalLessons: 5,
              completedLessons: 2,
              inProgressLessons: 1,
              completionPercent: 40,
              resumeLessonId: 'l-2',
              resumeLessonTitle: 'قانون أوم للدائرة المغلقة',
              resumePositionSec: 420,
              lastActivityAt: '2026-11-25T09:00:00Z',
            },
          ],
          availableAssessments: [
            {
              examId: 'ex-1',
              courseId: 'c-1',
              courseTitle: 'فيزياء الكهربية 3ث',
              lessonId: null,
              kind: 'EXAM',
              title: 'امتحان الفصل الأول الشامل',
              startsAt: '2026-11-25T08:00:00Z',
              endsAt: '2026-11-26T20:00:00Z',
              durationMin: 45,
              totalMarks: 30,
              maxAttempts: 1,
              attemptsUsed: 0,
              activeAttemptId: null,
              activeAttemptDeadlineAt: null,
            },
          ],
          upcomingExams: [],
          recentAttempts: [
            {
              attemptId: 'att-released',
              examId: 'ex-0',
              examTitle: 'تسميع الدرس الأول',
              kind: 'HOMEWORK',
              courseId: 'c-1',
              courseTitle: 'فيزياء الكهربية 3ث',
              attemptNo: 1,
              status: 'GRADED',
              resultPolicy: 'IMMEDIATE',
              submittedAt: '2026-11-24T12:00:00Z',
              totalMarks: 20,
              scoreReleased: true,
              finalScore: 18,
            },
            {
              attemptId: 'att-hidden',
              examId: 'ex-2',
              examTitle: 'لجنة الشهر المغلقة',
              kind: 'EXAM',
              courseId: 'c-1',
              courseTitle: 'فيزياء الكهربية 3ث',
              attemptNo: 1,
              status: 'GRADED',
              resultPolicy: 'AFTER_EXAM_CLOSES',
              submittedAt: '2026-11-25T10:00:00Z',
              totalMarks: 50,
              scoreReleased: false,
              finalScore: null,
            },
            {
              attemptId: 'att-essay',
              examId: 'ex-3',
              examTitle: 'اختبار علل المقالي',
              kind: 'EXAM',
              courseId: 'c-1',
              courseTitle: 'فيزياء الكهربية 3ث',
              attemptNo: 1,
              status: 'PENDING_MANUAL',
              resultPolicy: 'IMMEDIATE',
              submittedAt: '2026-11-25T11:00:00Z',
              totalMarks: 15,
              scoreReleased: false,
              finalScore: null,
            },
          ],
          recentNotifications: [
            {
              id: 101,
              type: 'ENROLLMENT',
              title: 'تأكيد اشتراكك',
              body: 'تم تفعيل فيزياء الكهربية بنجاح',
              read: false,
              createdAt: '2026-11-25T08:00:00Z',
            },
          ],
        })
      }
      return jsonOk({ unreadCount: 2 })
    })

    renderAuthenticated(<StudentDashboardPage />)

    expect(await screen.findByRole('heading', { name: /ساحة الدار — نورت يا عبدالرحمن/ })).toBeInTheDocument()
    expect(screen.getByText('قانون أوم للدائرة المغلقة')).toBeInTheDocument()
    expect(screen.getByText('١٨ / ٢٠')).toBeInTheDocument()
    expect(screen.getByText('تُعلن وفق سياسة اللجنة')).toBeInTheDocument()
    expect(screen.getByText('بانتظار الجرد المقالي')).toBeInTheDocument()
    expect(screen.queryByText('٠ / ٥٠')).not.toBeInTheDocument()
  })

  it('redeems an activation code atomically in «حصصي» MyCoursesPage only after backend confirmation', async () => {
    let redeemed = false
    globalThis.fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input)
      if (url.includes('/api/v1/auth/me')) return jsonOk(MOCK_STUDENT_ME)
      if (url.includes('/api/v1/student/activation-codes/redeem') && init?.method === 'POST') {
        redeemed = true
        return jsonOk({
          enrollmentId: 'enr-99',
          courseId: 'c-chem',
          courseTitle: 'الكيمياء العضوية للثانوية',
          courseSlug: 'organic-chem',
          teacherId: 't-2',
          teacherDisplayName: 'الأستاذ حسن الكيميائي',
          status: 'ACTIVE',
          startsAt: '2026-11-25T12:00:00Z',
          expiresAt: null,
          idempotentReplay: false,
        })
      }
      if (url.includes('/api/v1/student/enrollments')) {
        return jsonOk(
          redeemed
            ? [
                {
                  id: 'enr-99',
                  courseId: 'c-chem',
                  courseTitle: 'الكيمياء العضوية للثانوية',
                  courseSlug: 'organic-chem',
                  courseCoverKey: null,
                  courseGradeLevel: 'SEC_3',
                  teacherId: 't-2',
                  teacherName: 'الأستاذ حسن الكيميائي',
                  source: 'ACTIVATION_CODE',
                  status: 'ACTIVE',
                  startsAt: '2026-11-25T12:00:00Z',
                  expiresAt: null,
                  active: true,
                  createdAt: '2026-11-25T12:00:00Z',
                },
              ]
            : [],
        )
      }
      if (url.includes('/api/v1/student/dashboard')) {
        return jsonOk({
          profile: { studentId: 'stu-1', fullName: 'عبدالرحمن', maskedPhone: '010****5678', gradeLevel: 'SEC_3', governorate: 'QENA' },
          stats: { activeCoursesCount: 0, completedCoursesCount: 0, totalPublishedLessonsCount: 0, completedLessonsCount: 0, totalWatchedSeconds: 0, overallProgressPercent: 0, availableAssessmentsCount: 0, upcomingExamsCount: 0, unreadNotificationsCount: 0 },
          resumeLesson: null,
          courses: [],
          availableAssessments: [],
          upcomingExams: [],
          recentAttempts: [],
          recentNotifications: [],
        })
      }
      return jsonOk({ unreadCount: 0 })
    })

    renderAuthenticated(<MyCoursesPage />, ['/student/courses'])

    expect(await screen.findByRole('heading', { name: 'حصصي' })).toBeInTheDocument()

    // Short code rejected locally
    fireEvent.change(screen.getByLabelText('كود التفعيل'), { target: { value: 'ABC' } })
    fireEvent.click(screen.getByRole('button', { name: 'تحقق وفعّل الكود الآن' }))
    expect(await screen.findByText(/٦ أحرف أو أرقام على الأقل/)).toBeInTheDocument()

    // Valid code redeemed via backend
    fireEvent.change(screen.getByLabelText('كود التفعيل'), { target: { value: 'saidi-2026-chem' } })
    fireEvent.click(screen.getByRole('button', { name: 'تحقق وفعّل الكود الآن' }))

    expect(await screen.findByText(/تم تأكيد اشتراكك في: الكيمياء العضوية للثانوية/)).toBeInTheDocument()
  })

  it('renders «مجلس المادة» StudentCourseCurriculumPage with locked/unlocked lessons and course exams', async () => {
    globalThis.fetch = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      if (url.includes('/api/v1/auth/me')) return jsonOk(MOCK_STUDENT_ME)
      if (url.includes('/api/v1/courses/c-1/syllabus')) {
        return jsonOk({
          courseId: 'c-1',
          title: 'فيزياء الكهربية 3ث',
          slug: 'physics-3',
          description: 'منهج كامل',
          gradeLevel: 'SEC_3',
          coverKey: null,
          teacherId: 't-1',
          teacherName: 'الأستاذ محمود الصعيدي',
          teacherSubject: 'الفيزياء',
          enrolled: true,
          enrollmentExpiresAt: null,
          sections: [
            {
              id: 'sec-1',
              title: 'التيار الكهربي وقانون أوم',
              sortOrder: 1,
              lessons: [
                { id: 'l-1', title: 'شدة التيار وفرق الجهد', durationSec: 900, freePreview: true, sortOrder: 1, locked: false },
                { id: 'l-2', title: 'توصيل المقاومات', durationSec: 1200, freePreview: false, sortOrder: 2, locked: true },
              ],
            },
          ],
        })
      }
      if (url.includes('/api/v1/student/courses/c-1/progress')) {
        return jsonOk({
          studentId: 'stu-1',
          courseId: 'c-1',
          courseTitle: 'فيزياء الكهربية 3ث',
          totalLessons: 2,
          completedLessons: 1,
          inProgressLessons: 0,
          notStartedLessons: 1,
          courseCompletionPercent: 50,
          resumeLessonId: 'l-1',
          lastActivityAt: '2026-11-25T10:00:00Z',
          lessons: [
            {
              lessonId: 'l-1',
              status: 'COMPLETED',
              lastPositionSec: 900,
              watchedSec: 900,
              durationSec: 900,
              completionPercent: 100,
              viewsUsed: 1,
              maxViews: 4,
              completed: true,
              completedAt: '2026-11-25T10:00:00Z',
              lastActivityAt: '2026-11-25T10:00:00Z',
            },
          ],
        })
      }
      if (url.includes('/api/v1/student/courses/c-1/assessments')) {
        return jsonOk([
          {
            id: 'hw-1',
            courseId: 'c-1',
            lessonId: 'l-1',
            kind: 'HOMEWORK',
            title: 'تكليف الدرس الأول',
            instructions: null,
            startsAt: null,
            endsAt: null,
            durationMin: null,
            maxAttempts: 3,
            resultPolicy: 'IMMEDIATE',
            answersVisibleAfterSubmission: true,
            shuffleQuestions: false,
            totalMarks: 10,
            windowState: 'OPEN',
          },
          {
            id: 'ex-1',
            courseId: 'c-1',
            lessonId: null,
            kind: 'EXAM',
            title: 'لجنة الباب الأول المؤقتة',
            instructions: null,
            startsAt: '2026-11-25T08:00:00Z',
            endsAt: '2026-11-28T20:00:00Z',
            durationMin: 30,
            maxAttempts: 1,
            resultPolicy: 'AFTER_EXAM_CLOSES',
            answersVisibleAfterSubmission: false,
            shuffleQuestions: true,
            totalMarks: 25,
            windowState: 'OPEN',
          },
        ])
      }
      return jsonOk({ unreadCount: 0 })
    })

    renderAuthenticated(
      <Routes>
        <Route path="/student/courses/:courseId" element={<StudentCourseCurriculumPage />} />
      </Routes>,
      ['/student/courses/c-1'],
    )

    expect(await screen.findByRole('heading', { name: /مجلس المادة: فيزياء الكهربية 3ث/ })).toBeInTheDocument()
    expect(screen.getByText('شدة التيار وفرق الجهد')).toBeInTheDocument()
    expect(screen.getByText('مغلق بالتتابع')).toBeInTheDocument()
    expect(screen.getByText('لجنة الباب الأول المؤقتة')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'دخول ورقة الامتحان' })).toBeInTheDocument()
  })

  it('renders «مجلس الشرح» LessonViewerPage with forensic watermark, session heartbeat, and signed PDF ticket', async () => {
    const heartbeatCalls: unknown[] = []

    globalThis.fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input)
      if (url.includes('/api/v1/auth/me')) return jsonOk(MOCK_STUDENT_ME)
      if (url.endsWith('/api/v1/student/courses/c-1/lessons/l-1')) {
        return jsonOk({
          id: 'l-1',
          courseId: 'c-1',
          sectionId: 'sec-1',
          title: 'محاضرة قانون كيرشوف الأول',
          description: 'شرح تفصيلي بالأمثلة وحل المسائل.',
          durationSec: 1000,
          freePreview: false,
          sortOrder: 1,
          videoAssetId: 'vid-1',
          hasFullAccess: true,
          attachments: [
            {
              id: 'att-pdf-1',
              lessonId: 'l-1',
              fileName: 'ملزمة_كيرشوف_الصعيدي.pdf',
              contentType: 'application/pdf',
              sizeBytes: 512000,
              downloadUrl: null,
            },
          ],
        })
      }
      if (url.endsWith('/api/v1/student/courses/c-1/lessons/l-1/progress')) {
        return jsonOk({
          lessonId: 'l-1',
          status: 'IN_PROGRESS',
          lastPositionSec: 120,
          watchedSec: 120,
          durationSec: 1000,
          completionPercent: 12,
          viewsUsed: 1,
          maxViews: 3,
          completed: false,
          completedAt: null,
          lastActivityAt: '2026-11-25T10:00:00Z',
        })
      }
      if (url.endsWith('/api/v1/student/courses/c-1/lessons/l-1/playback') && init?.method === 'POST') {
        return jsonOk({
          lessonId: 'l-1',
          courseId: 'c-1',
          videoAssetId: 'vid-1',
          providerName: 'bunny-stream',
          hlsUrl: 'https://cdn.saidi.example/signed/kirchhoff.mp4',
          expiresAt: '2026-11-25T14:00:00Z',
          ttlSeconds: 300,
          durationSec: 1000,
          freePreview: false,
          perSegmentUserIdentityEnforced: true,
          watermark: {
            displayText: 'عبدالرحمن الصعيدي • 010****5678 • V-9812',
            studentName: 'عبدالرحمن الصعيدي',
            maskedPhone: '010****5678',
            viewerRef: 'V-9812',
            sessionId: 'sess-1',
            serverTimestamp: '2026-11-25T13:00:00Z',
            intervalSeconds: 20,
            signature: 'sig-hmac',
            deterrenceNotice: null,
          },
        })
      }
      if (url.endsWith('/api/v1/student/courses/c-1/lessons/l-1/heartbeat') && init?.method === 'POST') {
        heartbeatCalls.push(JSON.parse(String(init.body || '{}')))
        return jsonOk({
          lessonId: 'l-1',
          status: 'IN_PROGRESS',
          lastPositionSec: 120,
          watchedSec: 125,
          durationSec: 1000,
          completionPercent: 13,
          viewsUsed: 2,
          maxViews: 3,
          completed: false,
          completedAt: null,
          lastActivityAt: '2026-11-25T13:01:00Z',
        })
      }
      if (url.includes('/attachments/att-pdf-1/ticket') && init?.method === 'POST') {
        return jsonOk({
          attachmentId: 'att-pdf-1',
          lessonId: 'l-1',
          courseId: 'c-1',
          fileName: 'ملزمة_كيرشوف_الصعيدي.pdf',
          contentType: 'application/pdf',
          sizeBytes: 512000,
          downloadUrl: '/api/v1/courses/c-1/lessons/l-1/attachments/att-pdf-1/download?expires=1799999999&token=signed123',
          expiresAt: '2026-11-25T13:05:00Z',
          ttlSeconds: 300,
        })
      }
      if (url.includes('/syllabus')) {
        return jsonOk({
          courseId: 'c-1',
          title: 'فيزياء الكهربية 3ث',
          slug: 'physics-3',
          description: null,
          gradeLevel: 'SEC_3',
          coverKey: null,
          teacherId: 't-1',
          teacherName: 'الأستاذ محمود الصعيدي',
          teacherSubject: 'الفيزياء',
          enrolled: true,
          enrollmentExpiresAt: null,
          sections: [],
        })
      }
      if (url.includes('/homeworks')) return jsonOk([])
      return jsonOk({ unreadCount: 0 })
    })

    renderAuthenticated(
      <Routes>
        <Route path="/student/courses/:courseId/lessons/:lessonId" element={<LessonViewerPage />} />
      </Routes>,
      ['/student/courses/c-1/lessons/l-1'],
    )

    expect(await screen.findByRole('heading', { name: /مجلس الشرح: محاضرة قانون كيرشوف الأول/ })).toBeInTheDocument()

    // Forensic moving watermark rendered
    const wm = await screen.findByTestId('forensic-watermark')
    expect(wm).toHaveTextContent('عبدالرحمن الصعيدي • 010****5678 • V-9812')

    // First play sends startSession=true heartbeat
    fireEvent.click(screen.getByRole('button', { name: 'تشغيل المحاضرة' }))
    await waitFor(() => expect(heartbeatCalls.length).toBeGreaterThanOrEqual(1))
    expect((heartbeatCalls[0] as { startSession: boolean }).startSession).toBe(true)

    // Mint signed PDF ticket
    fireEvent.click(screen.getByRole('button', { name: /طلب رابط موقّع/ }))
    const downloadAnchor = await screen.findByRole('link', { name: /فتح وتحميل الملزمة/ })
    expect(downloadAnchor.getAttribute('href')).toContain('token=signed123')
  })

  it('renders live unread Bell badge in StudentLayout and marks all notifications read in «التنبيهات»', async () => {
    let unread = 2

    globalThis.fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input)
      if (url.includes('/api/v1/auth/me')) return jsonOk(MOCK_STUDENT_ME)
      if (url.includes('/api/v1/notifications/unread-count')) {
        return jsonOk({ unreadCount: unread })
      }
      if (url.includes('/api/v1/notifications/read-all') && init?.method === 'POST') {
        unread = 0
        return jsonOk({ markedCount: 2 })
      }
      if (url.includes('/api/v1/notifications')) {
        return jsonOk({
          items: [
            {
              id: 501,
              userId: 'stu-1',
              type: 'GRADING_COMPLETED',
              title: 'ظهرت درجتك في اختبار الفصل الأول',
              body: 'تم رصد الدرجة النهائية وملاحظات الأستاذ.',
              payload: { courseId: 'c-1', examId: 'ex-1', attemptId: 'att-1' },
              read: unread === 0,
              readAt: null,
              createdAt: '2026-11-25T11:30:00Z',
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
      return jsonOk({})
    })

    renderAuthenticated(
      <Routes>
        <Route element={<StudentLayout />}>
          <Route path="/notifications" element={<NotificationsPage />} />
        </Route>
      </Routes>,
      ['/notifications'],
    )

    expect(await screen.findByRole('heading', { name: 'التنبيهات' })).toBeInTheDocument()
    const badge = await screen.findByTestId('unread-bell-badge')
    expect(badge).toHaveTextContent('٢')

    expect(await screen.findByText('ظهرت درجتك في اختبار الفصل الأول')).toBeInTheDocument()

    // Mark all as read -> clears badge
    fireEvent.click(screen.getByRole('button', { name: /تحديد الكل كمقروء/ }))
    await waitFor(() => {
      expect(screen.queryByTestId('unread-bell-badge')).not.toBeInTheDocument()
    })
  })
})
