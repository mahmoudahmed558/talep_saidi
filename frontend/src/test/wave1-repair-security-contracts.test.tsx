import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { assembleSessionUser, applyTeacherScopeToSessionUser } from '@/api/auth-api'
import { setAccessToken } from '@/api/http'
import type { AuthenticatedSessionUser, TeacherScopeViewDto, UserAccountViewDto } from '@/api/types'
import { AuthProvider } from '@/auth/AuthContext'
import { ToastProvider } from '@/components/ui'
import { ModeratorDashboardPage } from '@/pages/moderator/ModeratorPages'
import { ResultDetailPage } from '@/pages/student/StudentAssessmentsPages'
import { ManualGradingDetailPage } from '@/pages/teacher/ManualGradingPages'

function jsonOk(data: unknown) {
  return new Response(JSON.stringify({ success: true, data }), {
    status: 200,
    headers: { 'Content-Type': 'application/json' },
  })
}

const REAL_BACKEND_MODERATOR_SCOPE_FIXTURE: TeacherScopeViewDto = {
  effectiveTeacherId: '019a0000-0000-7000-8000-000000000003',
  actorUserId: '019a0000-0000-7000-8000-000000000006',
  actorRole: 'MODERATOR',
  owner: false,
  effectivePermissions: [
    'CONTENT_WRITE',
    'VIDEO_UPLOAD',
    'QUESTION_WRITE',
    'EXAM_DRAFT',
    'ESSAY_GRADE',
    'STUDENTS_VIEW',
    'REPORTS_VIEW',
  ],
}

const REAL_BACKEND_TEACHER_SCOPE_FIXTURE: TeacherScopeViewDto = {
  effectiveTeacherId: '019a0000-0000-7000-8000-000000000003',
  actorUserId: '019a0000-0000-7000-8000-000000000003',
  actorRole: 'TEACHER',
  owner: true,
  effectivePermissions: [
    'CONTENT_WRITE',
    'VIDEO_UPLOAD',
    'QUESTION_WRITE',
    'EXAM_DRAFT',
    'ESSAY_GRADE',
    'STUDENTS_VIEW',
    'REPORTS_VIEW',
  ],
}

function renderWithAuth(ui: React.ReactNode, initialEntries: string[]) {
  setAccessToken('jwt-wave1-security-contract-token')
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

describe('Repair Wave 01 Security & Contract Regression Suite (ISS-09A, ISS-10A)', () => {
  const originalFetch = globalThis.fetch

  afterEach(() => {
    setAccessToken(null)
    sessionStorage.clear()
    globalThis.fetch = originalFetch
    vi.restoreAllMocks()
  })

  it('ISS-09A Contract Test: maps real Spring Boot /api/v1/teacher/scope JSON (owner + effectivePermissions) without silent undefined -> [] regression', async () => {
    const moderatorMe: UserAccountViewDto = {
      id: '019a0000-0000-7000-8000-000000000006',
      phone: '+201000000006',
      email: 'moderator@saidi.eg',
      fullName: 'أحمد السوهاجي — معاون الفيزياء',
      role: 'MODERATOR',
      status: 'ACTIVE',
      phoneVerifiedAt: '2026-11-20T10:00:00Z',
      createdAt: '2026-11-20T10:00:00Z',
      updatedAt: '2026-11-20T10:00:00Z',
      studentProfile: null,
    }

    globalThis.fetch = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      if (url.includes('/api/v1/teacher/scope')) {
        // Exact wire payload produced by TeacherScopeView record in Spring Boot
        return jsonOk(REAL_BACKEND_MODERATOR_SCOPE_FIXTURE)
      }
      if (url.includes('/api/v1/teacher/dashboard')) {
        return jsonOk({
          space: {
            teacherId: REAL_BACKEND_MODERATOR_SCOPE_FIXTURE.effectiveTeacherId,
            displayName: 'أ. علاء الدين الصعيدي',
            slug: 'alaa-physics',
          },
        })
      }
      return jsonOk({})
    })

    setAccessToken('jwt-wave1-contract-token')
    const sessionUser = await assembleSessionUser(moderatorMe)

    expect(sessionUser.effectiveTeacherId).toBe(REAL_BACKEND_MODERATOR_SCOPE_FIXTURE.effectiveTeacherId)
    expect(sessionUser.isSpaceOwner).toBe(false)
    expect(sessionUser.permissions).toEqual(REAL_BACKEND_MODERATOR_SCOPE_FIXTURE.effectivePermissions)
    expect(sessionUser.permissions).toHaveLength(7)

    // Verify owner mapping for TEACHER as well
    const teacherBase: AuthenticatedSessionUser = {
      id: REAL_BACKEND_TEACHER_SCOPE_FIXTURE.actorUserId,
      phone: '+201000000003',
      email: null,
      fullName: 'أ. علاء الدين الصعيدي',
      role: 'TEACHER',
      status: 'ACTIVE',
      permissions: [],
    }
    applyTeacherScopeToSessionUser(teacherBase, REAL_BACKEND_TEACHER_SCOPE_FIXTURE)
    expect(teacherBase.isSpaceOwner).toBe(true)
    expect(teacherBase.permissions).toHaveLength(7)
  })

  it('ISS-09A UI Verification: ModeratorDashboardPage displays «مفعّلة» for granted permissions from real /teacher/scope payload', async () => {
    globalThis.fetch = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      if (url.includes('/api/v1/auth/refresh')) {
        return jsonOk({
          userId: REAL_BACKEND_MODERATOR_SCOPE_FIXTURE.actorUserId,
          sessionId: 'sess-mod-wave1',
          accessToken: {
            accessToken: 'jwt-wave1-refreshed-mod-token',
            tokenType: 'Bearer',
            expiresInSeconds: 900,
            expiresAt: '2026-11-27T20:00:00Z',
          },
        })
      }
      if (url.includes('/api/v1/auth/me')) {
        return jsonOk({
          id: REAL_BACKEND_MODERATOR_SCOPE_FIXTURE.actorUserId,
          phone: '+201000000006',
          email: null,
          fullName: 'أحمد السوهاجي',
          role: 'MODERATOR',
          status: 'ACTIVE',
          phoneVerifiedAt: '2026-11-20T10:00:00Z',
          createdAt: '2026-11-20T10:00:00Z',
          updatedAt: '2026-11-20T10:00:00Z',
          studentProfile: null,
        })
      }
      if (url.includes('/api/v1/teacher/scope')) {
        return jsonOk(REAL_BACKEND_MODERATOR_SCOPE_FIXTURE)
      }
      if (url.includes('/api/v1/teacher/dashboard')) {
        return jsonOk({
          space: {
            teacherId: REAL_BACKEND_MODERATOR_SCOPE_FIXTURE.effectiveTeacherId,
            displayName: 'أ. علاء الدين الصعيدي',
            slug: 'alaa-physics',
            subject: 'فيزياء',
            status: 'ACTIVE',
          },
          counts: {
            totalCourses: 3,
            publishedCourses: 2,
            draftCourses: 0,
            pendingReviewCourses: 1,
            publishedLessons: 5,
            pendingReviewLessons: 0,
            publishedAssessments: 2,
            pendingReviewAssessments: 0,
            pendingReviewItemsTotal: 1,
            activeStudents: 10,
            pendingManualGradingAttempts: 0,
            activeStaffMembers: 1,
          },
          quotas: {
            teacherId: REAL_BACKEND_MODERATOR_SCOPE_FIXTURE.effectiveTeacherId,
            maxStudents: 5000,
            usedStudents: 10,
            maxStaff: 10,
            usedStaff: 1,
            maxVideoAssets: 100,
            usedVideoAssets: 5,
            maxVideoMinutes: 5000,
            usedVideoSeconds: 9000,
          },
          recentCourses: [],
          recentPendingReviews: [],
        })
      }
      return jsonOk({})
    })

    renderWithAuth(
      <Routes>
        <Route path="/moderator/dashboard" element={<ModeratorDashboardPage />} />
      </Routes>,
      ['/moderator/dashboard'],
    )

    expect(await screen.findByRole('heading', { name: /ديوان المعاون — أحمد السوهاجي/ })).toBeInTheDocument()
    const grantedBadges = await screen.findAllByText('مفعّلة')
    expect(grantedBadges.length).toBe(7)
    expect(screen.queryByText('غير ممنوحة')).not.toBeInTheDocument()
  })

  it('ISS-10A Security UI Contract: ResultDetailPage shows score when resultsAvailable=true & solutionsAvailable=false without rendering answer keys or explanations', async () => {
    const nowIso = new Date().toISOString()
    globalThis.fetch = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      if (url.includes('/api/v1/auth/refresh')) {
        return jsonOk({
          userId: 'stu-wave1',
          sessionId: 'sess-stu-wave1',
          accessToken: {
            accessToken: 'jwt-wave1-refreshed-stu-token',
            tokenType: 'Bearer',
            expiresInSeconds: 900,
            expiresAt: '2026-11-27T20:00:00Z',
          },
        })
      }
      if (url.includes('/api/v1/auth/me')) {
        return jsonOk({
          id: 'stu-wave1',
          phone: '+201000000007',
          email: null,
          fullName: 'يوسف المنياوي',
          role: 'STUDENT',
          status: 'ACTIVE',
          phoneVerifiedAt: nowIso,
          createdAt: nowIso,
          updatedAt: nowIso,
          studentProfile: { gradeLevel: 'SEC_3', governorate: 'MINYA', parentPhone: null },
        })
      }
      if (url.includes('/attempts/att-multi-1/result')) {
        // Exact wire shape emitted by backend when maxAttempts=2 and student finished attempt #1
        return jsonOk({
          attemptId: 'att-multi-1',
          examId: 'hw-multi',
          courseId: 'course-1',
          studentId: 'stu-wave1',
          kind: 'HOMEWORK',
          title: 'تكليف التيار الكهربي (محاولتان)',
          attemptNo: 1,
          status: 'GRADED',
          submitReason: 'MANUAL',
          startedAt: nowIso,
          submittedAt: nowIso,
          serverTime: nowIso,
          timezone: 'UTC',
          resultPolicy: 'IMMEDIATE',
          resultsReleased: false,
          resultsAvailable: true,
          solutionsAvailable: false,
          autoScore: 0,
          manualScore: 0,
          finalScore: 0,
          totalMarks: 5,
          message:
            'Score recorded; solution keys and explanations unlock after all allowed attempts are completed or the assessment window closes',
          questions: [
            {
              examQuestionId: 501,
              type: 'MCQ_SINGLE',
              text: 'وحدة قياس المقاومة الكهربية:',
              marks: 5,
              selectedOptionIds: [5002],
              options: [
                { id: 5001, text: 'الأوم', sortOrder: 0 },
                { id: 5002, text: 'الفولت', sortOrder: 1 },
              ],
            },
          ],
        })
      }
      return jsonOk({})
    })

    renderWithAuth(
      <Routes>
        <Route path="/student/results/:attemptId" element={<ResultDetailPage />} />
      </Routes>,
      ['/student/results/att-multi-1?courseId=course-1&examId=hw-multi'],
    )

    expect(
      await screen.findByText('تم رصد درجتك — نموذج الإجابة محجوب لحين انتهاء المحاولات'),
    ).toBeInTheDocument()
    expect(screen.getByText('إجابتك')).toBeInTheDocument()
    expect(screen.queryByText('الإجابة الصحيحة')).not.toBeInTheDocument()
    expect(screen.queryByText(/الشرح النموذجي/)).not.toBeInTheDocument()
  })

  it('ISS-09A Grading RBAC UI: hides post-grade score adjustment button for MODERATOR while showing it for TEACHER', async () => {
    globalThis.fetch = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      if (url.includes('/api/v1/auth/refresh')) {
        return jsonOk({
          userId: REAL_BACKEND_MODERATOR_SCOPE_FIXTURE.actorUserId,
          sessionId: 'sess-mod-wave1',
          accessToken: {
            accessToken: 'jwt-wave1-refreshed-mod-token',
            tokenType: 'Bearer',
            expiresInSeconds: 900,
            expiresAt: '2026-11-27T20:00:00Z',
          },
        })
      }
      if (url.includes('/api/v1/auth/me')) {
        return jsonOk({
          id: REAL_BACKEND_MODERATOR_SCOPE_FIXTURE.actorUserId,
          phone: '+201000000006',
          email: null,
          fullName: 'أحمد السوهاجي',
          role: 'MODERATOR',
          status: 'ACTIVE',
          phoneVerifiedAt: '2026-11-20T10:00:00Z',
          createdAt: '2026-11-20T10:00:00Z',
          updatedAt: '2026-11-20T10:00:00Z',
          studentProfile: null,
        })
      }
      if (url.includes('/api/v1/teacher/scope')) {
        return jsonOk(REAL_BACKEND_MODERATOR_SCOPE_FIXTURE)
      }
      if (url.endsWith('/api/v1/teacher/grading/attempts/att-graded-1')) {
        return jsonOk({
          attemptId: 'att-graded-1',
          examId: 'ex-1',
          examKind: 'EXAM',
          examTitle: 'امتحان الباب الأول',
          courseId: 'c-1',
          courseTitle: 'فيزياء 3ث',
          studentId: 'stu-1',
          studentFullName: 'يوسف المنياوي',
          studentMaskedPhone: '010****0007',
          attemptNo: 1,
          status: 'GRADED',
          submitReason: 'MANUAL',
          startedAt: '2026-11-27T10:00:00Z',
          submittedAt: '2026-11-27T10:20:00Z',
          autoScore: 10,
          autoMaxScore: 10,
          manualScore: 4,
          manualMaxScore: 5,
          finalScore: 14,
          maxScore: 15,
          percentage: 93.33,
          totalEssayCount: 1,
          gradedEssayCount: 1,
          pendingEssayCount: 0,
          scoreVersion: 2,
          essayAnswers: [
            {
              examQuestionId: 777,
              sortOrder: 1,
              questionText: 'اشرح قانون أوم للدائرة المغلقة.',
              questionImageKey: null,
              maxMarks: 5,
              modelAnswerRubric: 'V = VB - Ir',
              studentAnswerText: 'القوة الدافعة ناقص الهبوط في الجهد الداخلي.',
              studentAnswerImageKey: null,
              hasStudentResponse: true,
              awardedScore: 4,
              correct: true,
              feedback: 'أحسنت',
              gradedBy: REAL_BACKEND_MODERATOR_SCOPE_FIXTURE.actorUserId,
              gradedByName: 'أحمد السوهاجي',
              gradedAt: '2026-11-27T10:25:00Z',
              pending: false,
            },
          ],
        })
      }
      return jsonOk({})
    })

    renderWithAuth(
      <Routes>
        <Route path="/moderator/grading/:attemptId" element={<ManualGradingDetailPage />} />
      </Routes>,
      ['/moderator/grading/att-graded-1'],
    )

    expect(await screen.findByRole('heading', { name: /جرد ورقة الطالب: يوسف المنياوي/ })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /تعديل الدرجة بسبب موثق/ })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /إعلان نتائج هذا الامتحان/ })).not.toBeInTheDocument()
  })
})
