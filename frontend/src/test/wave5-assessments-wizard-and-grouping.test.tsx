import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { setAccessToken } from '@/api/http'
import {
  ANSWER_REVEAL_POLICIES,
  ANSWER_REVEAL_POLICY_LABELS,
  SCORE_AGGREGATION_POLICIES,
  SCORE_AGGREGATION_POLICY_LABELS,
} from '@/api/student-learning-api'
import { AuthProvider } from '@/auth/AuthContext'
import { ToastProvider } from '@/components/ui'
import { ResultsListPage } from '@/pages/student/StudentAssessmentsPages'
import { CourseBuilderPage } from '@/pages/teacher/TeacherContentPages'
import { TeacherReportsPage } from '@/pages/teacher/TeacherOpsPages'
import { TeacherExamsPage } from '@/pages/teacher/TeacherReviewAndExamsPages'

const REPO_ROOT = resolve(process.cwd(), '..')

function readRepoFile(relative: string): string {
  return readFileSync(resolve(REPO_ROOT, relative), 'utf8')
}

function jsonOk(data: unknown, status = 200) {
  return new Response(JSON.stringify({ success: true, data }), {
    status,
    headers: { 'Content-Type': 'application/json' },
  })
}

const REFRESH_OK = {
  userId: 'tea-1',
  sessionId: 'sess-w5',
  accessToken: {
    accessToken: 'jwt-wave5-assessments-token-123456',
    tokenType: 'Bearer',
    expiresInSeconds: 900,
    expiresAt: '2026-12-30T16:00:00Z',
  },
}

const MOCK_TEACHER = {
  id: 'tea-1',
  phone: '01099998888',
  email: 'teacher@saidi.eg',
  fullName: 'الأستاذ خالد الكيمياء',
  role: 'TEACHER',
  status: 'ACTIVE',
  phoneVerifiedAt: '2026-11-01T10:00:00Z',
  createdAt: '2026-11-01T10:00:00Z',
  updatedAt: '2026-11-01T10:00:00Z',
  studentProfile: null,
}

const MOCK_MODERATOR = {
  ...MOCK_TEACHER,
  id: 'mod-1',
  fullName: 'محمود المعاون',
  role: 'MODERATOR',
}

const MOCK_STUDENT = {
  ...MOCK_TEACHER,
  id: 'stu-1',
  fullName: 'عمر الصعيدي',
  role: 'STUDENT',
}

function renderWithAuth(ui: React.ReactNode, initialEntries: string[]) {
  setAccessToken('jwt-wave5-assessments-token-123456')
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

describe('Repair Wave 05 — Policy Contract Tests (ISS-07A-2)', () => {
  it('frontend AnswerRevealPolicy & ScoreAggregationPolicy literals match backend Java enums 1:1', () => {
    const stripComments = (src: string) =>
      src.replace(/\r\n/g, '\n').replace(/\/\*[\s\S]*?\*\//g, '').replace(/\/\/.*$/gm, '')

    const revealSource = stripComments(
      readRepoFile('src/main/java/com/elsaidi/TalebSaidi/assessment/domain/AnswerRevealPolicy.java'),
    )
    const revealBody = /public enum AnswerRevealPolicy \{([\s\S]*?);/.exec(revealSource)?.[1] ?? ''
    const backendReveal = Array.from(revealBody.matchAll(/^\s*([A-Z_]+)\s*,?\s*$/gm)).map((m) => m[1])
    expect([...ANSWER_REVEAL_POLICIES].sort()).toEqual([...backendReveal].sort())
    for (const p of ANSWER_REVEAL_POLICIES) {
      expect(ANSWER_REVEAL_POLICY_LABELS[p]).toMatch(/[\u0600-\u06FF]/)
    }

    const scoreSource = stripComments(
      readRepoFile('src/main/java/com/elsaidi/TalebSaidi/assessment/domain/ScoreAggregationPolicy.java'),
    )
    const scoreBody = /public enum ScoreAggregationPolicy \{([\s\S]*?);/.exec(scoreSource)?.[1] ?? ''
    const backendScore = Array.from(scoreBody.matchAll(/^\s*([A-Z_]+)\s*,?\s*$/gm)).map((m) => m[1])
    expect([...SCORE_AGGREGATION_POLICIES].sort()).toEqual([...backendScore].sort())
    for (const p of SCORE_AGGREGATION_POLICIES) {
      expect(SCORE_AGGREGATION_POLICY_LABELS[p]).toMatch(/[\u0600-\u06FF]/)
    }
  })
})

describe('Repair Wave 05 — 3-Step Wizard, Lesson Homework Link, Upgraded Reports & Grouped Results', () => {
  const originalFetch = globalThis.fetch

  afterEach(() => {
    setAccessToken(null)
    globalThis.fetch = originalFetch
    vi.restoreAllMocks()
  })

  it('completes 3-step Exam Wizard: creates draft -> auto-advances to Step 2 -> multi-select batch add -> Step 3 direct publish by owner', async () => {
    const captured: {
      createdPayload: Record<string, unknown> | null
      batchAddedPayload: unknown
      publishedCalled: boolean
    } = {
      createdPayload: null,
      batchAddedPayload: null,
      publishedCalled: false,
    }
    const attachedQuestions: Array<Record<string, unknown>> = []

    globalThis.fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input)
      const method = init?.method ?? 'GET'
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
      if (url.includes('/api/v1/teacher/courses') && method === 'GET') {
        return jsonOk({
          content: [{ id: 'c-1', title: 'كيمياء 3ث', status: 'PUBLISHED' }],
          number: 0,
          size: 50,
          totalElements: 1,
          totalPages: 1,
        })
      }
      if (url.includes('/api/v1/teacher/assessments/exams') && method === 'POST') {
        const body = JSON.parse(String(init?.body || '{}')) as Record<string, unknown>
        captured.createdPayload = body
        return jsonOk(
          {
            id: 'ex-100',
            teacherId: 'tea-1',
            courseId: 'c-1',
            courseTitle: 'كيمياء 3ث',
            lessonId: null,
            lessonTitle: null,
            kind: 'EXAM',
            title: body.title,
            instructions: null,
            startsAt: body.startsAt,
            endsAt: body.endsAt,
            durationMin: 45,
            maxAttempts: 1,
            resultPolicy: body.resultPolicy ?? 'AFTER_CLOSE',
            answerRevealPolicy: body.answerRevealPolicy ?? 'AFTER_CLOSE',
            scoreAggregationPolicy: body.scoreAggregationPolicy ?? 'FIRST_ATTEMPT',
            shuffleQuestions: true,
            shuffleOptions: false,
            questionCount: 0,
            totalMarks: 0,
            status: 'DRAFT',
            windowState: 'UPCOMING',
            resultsReleasedAt: null,
            createdBy: 'tea-1',
            approvedBy: null,
            reviewNote: null,
            version: 0,
            createdAt: '2026-12-01T10:00:00Z',
            updatedAt: '2026-12-01T10:00:00Z',
          },
          201,
        )
      }
      if (url.includes('/api/v1/teacher/questions') && method === 'GET') {
        return jsonOk({
          items: [
            {
              id: 'q-1',
              type: 'MCQ_SINGLE',
              prompt: 'العدد الذري للحديد هو؟',
              marks: 4,
              difficulty: 'EASY',
              topic: 'العناصر الانتقالية',
              status: 'ACTIVE',
              options: [],
            },
            {
              id: 'q-2',
              type: 'MCQ_SINGLE',
              prompt: 'أي العناصر غير انتقالي؟',
              marks: 6,
              difficulty: 'MEDIUM',
              topic: 'العناصر الانتقالية',
              status: 'ACTIVE',
              options: [],
            },
          ],
          page: 0,
          size: 10,
          totalElements: 2,
          totalPages: 1,
          first: true,
          last: true,
        })
      }
      if (url.includes('/api/v1/teacher/assessments/ex-100/questions/batch') && method === 'POST') {
        captured.batchAddedPayload = JSON.parse(String(init?.body || '{}'))
        attachedQuestions.push(
          {
            id: 11,
            examId: 'ex-100',
            sourceQuestionId: 'q-1',
            type: 'MCQ_SINGLE',
            text: 'العدد الذري للحديد هو؟',
            imageKey: null,
            marks: 4,
            explanation: null,
            sortOrder: 0,
            options: [{ id: 1, text: '26', correct: true, sortOrder: 0 }],
          },
          {
            id: 12,
            examId: 'ex-100',
            sourceQuestionId: 'q-2',
            type: 'MCQ_SINGLE',
            text: 'أي العناصر غير انتقالي؟',
            imageKey: null,
            marks: 6,
            explanation: null,
            sortOrder: 1,
            options: [{ id: 2, text: 'Zn', correct: true, sortOrder: 0 }],
          },
        )
        return jsonOk(attachedQuestions, 201)
      }
      if (url.includes('/api/v1/teacher/assessments/ex-100/questions') && method === 'GET') {
        return jsonOk(attachedQuestions)
      }
      if (url.includes('/api/v1/teacher/assessments/ex-100/publish') && method === 'POST') {
        captured.publishedCalled = true
        return jsonOk({ id: 'ex-100', status: 'PUBLISHED' })
      }
      if (url.includes('/api/v1/teacher/assessments') && method === 'GET') {
        return jsonOk({
          items: [],
          page: 0,
          size: 15,
          totalElements: 0,
          totalPages: 0,
          first: true,
          last: true,
        })
      }
      return jsonOk({})
    })

    renderWithAuth(<TeacherExamsPage />, ['/teacher/exams'])

    // Open wizard & wait for course option to populate before selecting
    fireEvent.click(await screen.findByRole('button', { name: /تجهيز لجنة امتحان جديدة/ }))
    await screen.findByRole('option', { name: 'كيمياء 3ث' })
    fireEvent.change(screen.getByLabelText(/المقرر الدراسي/), { target: { value: 'c-1' } })
    fireEvent.change(screen.getByLabelText(/عنوان لجنة الامتحان/), {
      target: { value: 'لجنة الفصل الأول النهائية' },
    })

    // Save Step 1 -> auto-advances to Step 2
    fireEvent.click(screen.getByRole('button', { name: /حفظ المسودة والانتقال لاختيار الأسئلة/ }))

    await waitFor(() => expect(captured.createdPayload).not.toBeNull())
    expect(captured.createdPayload?.resultPolicy).toBe('AFTER_CLOSE')
    expect(captured.createdPayload?.answerRevealPolicy).toBe('AFTER_CLOSE')
    expect(captured.createdPayload?.scoreAggregationPolicy).toBe('FIRST_ATTEMPT')

    // Step 2: multi-select 2 questions and batch-add
    const q1Label = await screen.findByText('العدد الذري للحديد هو؟')
    const q2Label = screen.getByText('أي العناصر غير انتقالي؟')
    fireEvent.click(q1Label)
    fireEvent.click(q2Label)
    fireEvent.click(screen.getByRole('button', { name: /إضافة المحدد دفعة واحدة/ }))

    await waitFor(() => expect(captured.batchAddedPayload).not.toBeNull())
    expect(captured.batchAddedPayload).toEqual({
      questions: [{ questionId: 'q-1' }, { questionId: 'q-2' }],
    })

    // Advance to Step 3 student preview and direct-publish
    const nextToStep3 = await screen.findByRole('button', { name: /التالي: معاينة ورقة الطالب/ })
    await waitFor(() => expect(nextToStep3).not.toBeDisabled())
    fireEvent.click(nextToStep3)

    expect(await screen.findByText('معاينة ورقة الأسئلة كما سيراها الطالب')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: /اعتماد ونشر وتجميد الورقة الآن/ }))

    await waitFor(() => expect(captured.publishedCalled).toBe(true))
  }, 15_000)

  it('hides direct Publish controls for MODERATOR and exposes Submit-for-Review only (BR-02)', async () => {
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
          effectivePermissions: ['EXAM_DRAFT', 'CONTENT_WRITE', 'QUESTION_WRITE'],
        })
      }
      if (url.includes('/api/v1/teacher/assessments')) {
        return jsonOk({
          items: [
            {
              id: 'ex-mod-1',
              teacherId: 'tea-1',
              courseId: 'c-1',
              courseTitle: 'كيمياء 3ث',
              lessonId: null,
              lessonTitle: null,
              kind: 'EXAM',
              title: 'مسودة لجنة المعاون',
              instructions: null,
              startsAt: '2027-01-01T10:00:00Z',
              endsAt: '2027-01-01T12:00:00Z',
              durationMin: 45,
              maxAttempts: 1,
              resultPolicy: 'AFTER_CLOSE',
              answerRevealPolicy: 'AFTER_CLOSE',
              scoreAggregationPolicy: 'FIRST_ATTEMPT',
              shuffleQuestions: true,
              shuffleOptions: false,
              questionCount: 2,
              totalMarks: 10,
              status: 'DRAFT',
              windowState: 'UPCOMING',
              resultsReleasedAt: null,
              createdBy: 'mod-1',
              approvedBy: null,
              reviewNote: null,
              version: 0,
              createdAt: '2026-12-01T10:00:00Z',
              updatedAt: '2026-12-01T10:00:00Z',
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

    renderWithAuth(<TeacherExamsPage isModeratorMode />, ['/moderator/exams'])
    expect(await screen.findByText('مسودة لجنة المعاون')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /إرسال للاعتماد/ })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /اعتماد ونشر مباشر/ })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /نشر وتجميد الأسئلة/ })).not.toBeInTheDocument()
  })

  it('launches locked Homework creation directly from Lesson card inside CourseBuilderPage', async () => {
    const capturedHw: { payload: Record<string, unknown> | null } = { payload: null }

    globalThis.fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input)
      const method = init?.method ?? 'GET'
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
      if (url.includes('/api/v1/teacher/courses/c-1/sections')) {
        return jsonOk([{ id: 'sec-1', courseId: 'c-1', title: 'الباب الأول', sortOrder: 0, hidden: false }])
      }
      if (url.includes('/api/v1/teacher/courses/c-1/lessons')) {
        return jsonOk([
          {
            id: 'les-9',
            courseId: 'c-1',
            sectionId: 'sec-1',
            title: 'حصة الحديد وسبائكه',
            description: null,
            deliveryType: 'READING',
            contentText: 'شرح كامل',
            sortOrder: 0,
            freePreview: false,
            maxViews: null,
            videoAssetId: null,
            videoStatus: null,
            videoDurationSec: null,
            status: 'PUBLISHED',
            reviewNote: null,
            attachments: [],
            createdAt: '2026-12-01T10:00:00Z',
            updatedAt: '2026-12-01T10:00:00Z',
            version: 1,
          },
        ])
      }
      if (url.includes('/api/v1/teacher/courses/c-1')) {
        return jsonOk({ id: 'c-1', title: 'كيمياء 3ث', status: 'PUBLISHED', version: 1 })
      }
      if (url.includes('/api/v1/teacher/videos')) {
        return jsonOk({ content: [], number: 0, size: 50, totalElements: 0, totalPages: 0 })
      }
      if (url.includes('/api/v1/teacher/assessments/homeworks') && method === 'POST') {
        const body = JSON.parse(String(init?.body || '{}')) as Record<string, unknown>
        capturedHw.payload = body
        return jsonOk(
          {
            id: 'hw-99',
            teacherId: 'tea-1',
            courseId: 'c-1',
            courseTitle: 'كيمياء 3ث',
            lessonId: 'les-9',
            lessonTitle: 'حصة الحديد وسبائكه',
            kind: 'HOMEWORK',
            title: body.title,
            instructions: null,
            startsAt: null,
            endsAt: null,
            durationMin: null,
            maxAttempts: 3,
            resultPolicy: 'IMMEDIATE',
            answerRevealPolicy: 'AFTER_ALL_ATTEMPTS',
            scoreAggregationPolicy: 'HIGHEST_SCORE',
            shuffleQuestions: false,
            shuffleOptions: false,
            questionCount: 0,
            totalMarks: 0,
            status: 'DRAFT',
            windowState: 'OPEN',
            resultsReleasedAt: null,
            createdBy: 'tea-1',
            approvedBy: null,
            reviewNote: null,
            version: 0,
            createdAt: '2026-12-01T10:00:00Z',
            updatedAt: '2026-12-01T10:00:00Z',
          },
          201,
        )
      }
      if (url.includes('/api/v1/teacher/assessments/hw-99/questions')) return jsonOk([])
      if (url.includes('/api/v1/teacher/questions')) {
        return jsonOk({ items: [], page: 0, size: 10, totalElements: 0, totalPages: 0, first: true, last: true })
      }
      if (url.includes('/api/v1/teacher/assessments')) {
        return jsonOk({ items: [], page: 0, size: 100, totalElements: 0, totalPages: 0, first: true, last: true })
      }
      return jsonOk({})
    })

    renderWithAuth(
      <Routes>
        <Route path="/teacher/courses/:courseId/builder" element={<CourseBuilderPage />} />
      </Routes>,
      ['/teacher/courses/c-1/builder'],
    )

    const createHwBtn = await screen.findByRole('button', { name: /إنشاء واجب الحصة/ })
    fireEvent.click(createHwBtn)

    expect(await screen.findByText(/ربط مباشر بحصة محددة/)).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: /حفظ المسودة والانتقال لاختيار الأسئلة/ }))

    await waitFor(() => expect(capturedHw.payload).not.toBeNull())
    expect(capturedHw.payload?.courseId).toBe('c-1')
    expect(capturedHw.payload?.lessonId).toBe('les-9')
  })

  it('displays official/first/highest/attemptsCount and student attempt drill-down in TeacherReportsPage', async () => {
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
      if (url.includes('/api/v1/teacher/assessments')) {
        return jsonOk({
          items: [{ id: 'ex-rep-1', title: 'واجب الحديد الشامل', kind: 'HOMEWORK' }],
          page: 0,
          size: 50,
          totalElements: 1,
          totalPages: 1,
          first: true,
          last: true,
        })
      }
      if (url.includes('/summary')) {
        return jsonOk({
          examId: 'ex-rep-1',
          examTitle: 'واجب الحديد الشامل',
          examKind: 'HOMEWORK',
          courseId: 'c-1',
          courseTitle: 'كيمياء 3ث',
          scoreAggregationPolicy: 'HIGHEST_SCORE',
          totalMarks: 10,
          passingMarks: 5,
          uniqueStudentsCount: 1,
          totalAttempts: 3,
          completedAttempts: 1,
          pendingManualAttempts: 0,
          inProgressAttempts: 0,
          averageScore: 9,
          maxScore: 9,
          minScore: 9,
          passCount: 1,
          failCount: 0,
          passRatePercentage: 100,
        })
      }
      if (url.includes('/questions-analytics')) return jsonOk([])
      if (url.includes('/students/stu-1/attempts')) {
        return jsonOk([
          { attemptId: 'a-1', attemptNo: 1, status: 'GRADED', submitReason: 'STUDENT', startedAt: '2026-12-01T10:00:00Z', submittedAt: '2026-12-01T10:10:00Z', autoScore: 4, manualScore: 0, finalScore: 4, totalMarks: 10, percentage: 40, official: false },
          { attemptId: 'a-2', attemptNo: 2, status: 'GRADED', submitReason: 'STUDENT', startedAt: '2026-12-01T11:00:00Z', submittedAt: '2026-12-01T11:10:00Z', autoScore: 9, manualScore: 0, finalScore: 9, totalMarks: 10, percentage: 90, official: true },
        ])
      }
      if (url.includes('/students')) {
        return jsonOk({
          items: [
            {
              attemptId: 'a-2',
              studentId: 'stu-1',
              studentName: 'عمر الصعيدي',
              studentMaskedPhone: '012****11',
              attemptNo: 2,
              attemptsCount: 3,
              scoreAggregationPolicy: 'HIGHEST_SCORE',
              status: 'GRADED',
              submitReason: 'STUDENT',
              startedAt: '2026-12-01T11:00:00Z',
              submittedAt: '2026-12-01T11:10:00Z',
              autoScore: 9,
              manualScore: 0,
              finalScore: 9,
              officialScore: 9,
              firstScore: 4,
              highestScore: 9,
              latestScore: 7,
              totalMarks: 10,
              percentage: 90,
              passed: true,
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

    renderWithAuth(<TeacherReportsPage />, ['/teacher/reports'])

    expect(await screen.findByText(/سياسة الدرجة الرسمية المعتمدة: أعلى درجة محققة/)).toBeInTheDocument()
    expect(await screen.findAllByText('عمر الصعيدي')).not.toHaveLength(0)

    fireEvent.click(screen.getAllByRole('button', { name: /تفاصيل المحاولات/ })[0])
    expect(await screen.findByText('المحاولة الرسمية')).toBeInTheDocument()
  })

  it('groups multi-attempt student history by assessment in ResultsListPage (1 card per exam, not flat duplicates)', async () => {
    globalThis.fetch = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      if (url.includes('/api/v1/auth/refresh')) return jsonOk(REFRESH_OK)
      if (url.includes('/api/v1/auth/me')) return jsonOk(MOCK_STUDENT)
      if (url.includes('/api/v1/student/dashboard')) {
        return jsonOk({
          profile: { studentId: 'stu-1', fullName: 'عمر الصعيدي', maskedPhone: '012****11', gradeLevel: 'SEC_3', governorate: 'قنا' },
          stats: {
            activeCoursesCount: 1,
            completedCoursesCount: 0,
            totalPublishedLessonsCount: 5,
            completedLessonsCount: 2,
            totalWatchedSeconds: 1200,
            overallProgressPercent: 40,
            availableAssessmentsCount: 0,
            upcomingExamsCount: 0,
            unreadNotificationsCount: 0,
          },
          resumeLesson: null,
          courses: [],
          availableAssessments: [],
          upcomingExams: [],
          recentAttempts: [
            {
              attemptId: 'att-3',
              examId: 'hw-1',
              examTitle: 'واجب الحصة الأولى',
              kind: 'HOMEWORK',
              courseId: 'c-1',
              courseTitle: 'كيمياء 3ث',
              attemptNo: 3,
              maxAttempts: 3,
              status: 'GRADED',
              resultPolicy: 'IMMEDIATE',
              answerRevealPolicy: 'AFTER_ALL_ATTEMPTS',
              scoreAggregationPolicy: 'HIGHEST_SCORE',
              submittedAt: '2026-12-01T12:00:00Z',
              totalMarks: 10,
              scoreReleased: true,
              finalScore: 7,
            },
            {
              attemptId: 'att-2',
              examId: 'hw-1',
              examTitle: 'واجب الحصة الأولى',
              kind: 'HOMEWORK',
              courseId: 'c-1',
              courseTitle: 'كيمياء 3ث',
              attemptNo: 2,
              maxAttempts: 3,
              status: 'GRADED',
              resultPolicy: 'IMMEDIATE',
              answerRevealPolicy: 'AFTER_ALL_ATTEMPTS',
              scoreAggregationPolicy: 'HIGHEST_SCORE',
              submittedAt: '2026-12-01T11:00:00Z',
              totalMarks: 10,
              scoreReleased: true,
              finalScore: 9,
            },
            {
              attemptId: 'att-1',
              examId: 'hw-1',
              examTitle: 'واجب الحصة الأولى',
              kind: 'HOMEWORK',
              courseId: 'c-1',
              courseTitle: 'كيمياء 3ث',
              attemptNo: 1,
              maxAttempts: 3,
              status: 'GRADED',
              resultPolicy: 'IMMEDIATE',
              answerRevealPolicy: 'AFTER_ALL_ATTEMPTS',
              scoreAggregationPolicy: 'HIGHEST_SCORE',
              submittedAt: '2026-12-01T10:00:00Z',
              totalMarks: 10,
              scoreReleased: true,
              finalScore: 4,
            },
            {
              attemptId: 'att-exam-1',
              examId: 'ex-1',
              examTitle: 'امتحان منتصف الباب',
              kind: 'EXAM',
              courseId: 'c-1',
              courseTitle: 'كيمياء 3ث',
              attemptNo: 1,
              maxAttempts: 1,
              status: 'GRADED',
              resultPolicy: 'AFTER_CLOSE',
              answerRevealPolicy: 'AFTER_CLOSE',
              scoreAggregationPolicy: 'FIRST_ATTEMPT',
              submittedAt: '2026-12-01T13:00:00Z',
              totalMarks: 20,
              scoreReleased: true,
              finalScore: 18,
            },
          ],
          recentNotifications: [],
        })
      }
      return jsonOk({})
    })

    renderWithAuth(<ResultsListPage />, ['/student/results'])

    // Strictly ONE heading per assessment (NOT 3 duplicate cards for hw-1!)
    const hwHeadings = await screen.findAllByRole('heading', { name: 'واجب الحصة الأولى' })
    expect(hwHeadings).toHaveLength(1)
    expect(screen.getByRole('heading', { name: 'امتحان منتصف الباب' })).toBeInTheDocument()

    // Official score for HIGHEST_SCORE is 9 / 10 (Attempt #2) and all 3 individual attempts are listed
    expect(screen.getAllByText(/٩ \/ ١٠/)).not.toHaveLength(0)
    expect(screen.getByText(/محاولة ١/)).toBeInTheDocument()
    expect(screen.getByText(/محاولة ٢/)).toBeInTheDocument()
    expect(screen.getByText(/محاولة ٣/)).toBeInTheDocument()
  })
})
