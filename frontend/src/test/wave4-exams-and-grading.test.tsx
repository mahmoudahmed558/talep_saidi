import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { setAccessToken } from '@/api/http'
import { AuthProvider } from '@/auth/AuthContext'
import { ToastProvider } from '@/components/ui'
import { ExamRunnerPage } from '@/pages/student/ExamRunnerPage'
import { HomeworkPage, ResultDetailPage } from '@/pages/student/StudentAssessmentsPages'
import { ManualGradingDetailPage, ManualGradingQueuePage } from '@/pages/teacher/ManualGradingPages'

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
  fullName: 'أحمد الصعيدي',
  role: 'STUDENT',
  status: 'ACTIVE',
  phoneVerifiedAt: '2026-11-20T10:00:00Z',
  createdAt: '2026-11-20T10:00:00Z',
  updatedAt: '2026-11-20T10:00:00Z',
  studentProfile: { gradeLevel: 'SEC_3', governorate: 'QENA', parentPhone: null },
}

const MOCK_TEACHER_ME = {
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

function renderWithAuth(ui: React.ReactNode, initialEntries: string[]) {
  setAccessToken('jwt-wave4-valid-token-99999')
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

describe('Wave 4 (ASM-011 + FE-006 + FE-011): Timed Exam Runner, Homework, Results & Manual Grading', () => {
  const originalFetch = globalThis.fetch

  afterEach(() => {
    setAccessToken(null)
    sessionStorage.clear()
    globalThis.fetch = originalFetch
    vi.restoreAllMocks()
  })

  it('starts an exam idempotently, hydrates AttemptDraftCodec, autosaves monotonic clientSeq, and submits atomically', async () => {
    let receivedIdempotencyKey: string | null = null
    const autosavePayloads: unknown[] = []
    let submittedPayload: unknown = null

    const nowIso = new Date().toISOString()
    const deadlineIso = new Date(Date.now() + 20 * 60 * 1000).toISOString()

    globalThis.fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input)
      if (url.includes('/api/v1/auth/me')) return jsonOk(MOCK_STUDENT_ME)

      if (url.includes('/attempts/start') && init?.method === 'POST') {
        const hdrs = new Headers(init.headers)
        receivedIdempotencyKey = hdrs.get('Idempotency-Key')
        return jsonOk({
          attemptId: 'att-100',
          examId: 'ex-1',
          courseId: 'c-1',
          studentId: 'stu-1',
          kind: 'EXAM',
          title: 'لجنة الفيزياء الشهرية',
          attemptNo: 1,
          maxAttempts: 1,
          status: 'IN_PROGRESS',
          idempotentReplay: false,
          startedAt: nowIso,
          deadlineAt: deadlineIso,
          effectiveDeadlineAt: deadlineIso,
          graceSeconds: 5,
          disconnectTimeoutSeconds: 60,
          lastSeenAt: nowIso,
          submittedAt: null,
          serverTime: nowIso,
          remainingSeconds: 1200,
          inGraceWindow: false,
          expired: false,
          timezone: 'UTC',
          totalMarks: 10,
          answersDraft: {
            '101': { o: [1001], seq: 3, savedAt: nowIso },
          },
          questions: [
            {
              id: 101,
              examId: 'ex-1',
              type: 'MCQ_SINGLE',
              text: 'وحدة قياس شدة التيار الكهربي هي؟',
              imageKey: null,
              marks: 5,
              sortOrder: 1,
              options: [
                { id: 1001, text: 'الفولت', sortOrder: 1 },
                { id: 1002, text: 'الأمبير', sortOrder: 2 },
              ],
            },
          ],
        })
      }

      if (url.includes('/attempts/att-100/answers') && init?.method === 'PUT') {
        autosavePayloads.push(JSON.parse(String(init.body || '{}')))
        return jsonOk({
          attemptId: 'att-100',
          examId: 'ex-1',
          status: 'IN_PROGRESS',
          savedQuestionIds: [101],
          skippedOutOfOrderQuestionIds: [],
          lastSeenAt: nowIso,
          serverTime: nowIso,
          deadlineAt: deadlineIso,
          effectiveDeadlineAt: deadlineIso,
          remainingSeconds: 1195,
          inGraceWindow: false,
          recommendedDebounceMs: 2000,
          recommendedAutosaveIntervalSeconds: 25,
          timezone: 'UTC',
          version: 2,
          answersDraft: null,
        })
      }

      if (url.includes('/attempts/att-100/submit') && init?.method === 'POST') {
        submittedPayload = JSON.parse(String(init.body || '{}'))
        return jsonOk({
          attemptId: 'att-100',
          examId: 'ex-1',
          courseId: 'c-1',
          attemptNo: 1,
          status: 'GRADED',
          submitReason: 'MANUAL',
          alreadySubmitted: false,
          startedAt: nowIso,
          deadlineAt: deadlineIso,
          submittedAt: nowIso,
          serverTime: nowIso,
          timezone: 'UTC',
          totalQuestionCount: 1,
          answeredQuestionCount: 1,
        })
      }

      if (url.includes('/attempts/att-100/result')) {
        return jsonOk({
          attemptId: 'att-100',
          examId: 'ex-1',
          courseId: 'c-1',
          studentId: 'stu-1',
          kind: 'EXAM',
          title: 'لجنة الفيزياء الشهرية',
          attemptNo: 1,
          status: 'GRADED',
          submitReason: 'MANUAL',
          startedAt: nowIso,
          submittedAt: nowIso,
          serverTime: nowIso,
          timezone: 'UTC',
          resultPolicy: 'IMMEDIATE',
          resultsReleased: true,
          resultsAvailable: true,
          solutionsAvailable: true,
          autoScore: 5,
          manualScore: 0,
          finalScore: 5,
          totalMarks: 5,
          message: 'أحسنت يا بطل!',
          questions: [],
        })
      }

      return jsonOk({})
    })

    renderWithAuth(
      <Routes>
        <Route path="/student/courses/:courseId/exams/:examId/attempt" element={<ExamRunnerPage />} />
        <Route path="/student/results/:attemptId" element={<ResultDetailPage />} />
      </Routes>,
      ['/student/courses/c-1/exams/ex-1/attempt'],
    )

    expect(await screen.findByText(/ورقة الامتحان: لجنة الفيزياء الشهرية/)).toBeInTheDocument()
    expect(receivedIdempotencyKey).toBeTruthy()
    expect(screen.getByTestId('exam-countdown')).toBeInTheDocument()

    // Select option 1002 («الأمبير») -> must send clientSeq=4 (> hydrated seq=3)
    fireEvent.click(screen.getByLabelText('الأمبير'))
    await waitFor(() => expect(autosavePayloads.length).toBeGreaterThanOrEqual(1))

    const firstAutosave = autosavePayloads[0] as {
      answers: Array<{ examQuestionId: number; selectedOptionIds: number[]; clientSeq: number }>
    }
    expect(firstAutosave.answers[0]).toMatchObject({
      examQuestionId: 101,
      selectedOptionIds: [1002],
      clientSeq: 4,
    })
    expect(await screen.findByText('محفوظ على الخادم')).toBeInTheDocument()

    // Submit exam -> modal confirm -> redirects to result detail page
    fireEvent.click(screen.getByRole('button', { name: 'تسليم الورقة' }))
    fireEvent.click(await screen.findByRole('button', { name: 'تأكيد التسليم النهائي' }))

    await waitFor(() => expect(submittedPayload).not.toBeNull())
    expect(
      await screen.findByRole('heading', { name: /مراجعة محاولة: لجنة الفيزياء الشهرية/ }, { timeout: 4000 }),
    ).toBeInTheDocument()
  })

  it('queues answers locally and displays D-014 reconnection warning when autosave encounters a network drop', async () => {
    const nowIso = new Date().toISOString()
    const deadlineIso = new Date(Date.now() + 15 * 60 * 1000).toISOString()

    globalThis.fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input)
      if (url.includes('/api/v1/auth/me')) return jsonOk(MOCK_STUDENT_ME)
      if (url.includes('/attempts/start') && init?.method === 'POST') {
        return jsonOk({
          attemptId: 'att-offline',
          examId: 'ex-2',
          courseId: 'c-1',
          studentId: 'stu-1',
          kind: 'EXAM',
          title: 'لجنة اختبار الانقطاع',
          attemptNo: 1,
          maxAttempts: 1,
          status: 'IN_PROGRESS',
          idempotentReplay: false,
          startedAt: nowIso,
          deadlineAt: deadlineIso,
          effectiveDeadlineAt: deadlineIso,
          graceSeconds: 5,
          disconnectTimeoutSeconds: 60,
          lastSeenAt: nowIso,
          submittedAt: null,
          serverTime: nowIso,
          remainingSeconds: 900,
          inGraceWindow: false,
          expired: false,
          timezone: 'UTC',
          totalMarks: 5,
          answersDraft: {},
          questions: [
            {
              id: 201,
              examId: 'ex-2',
              type: 'TRUE_FALSE',
              text: 'الأمبير يساوي كولوم لكل ثانية.',
              imageKey: null,
              marks: 5,
              sortOrder: 1,
              options: [
                { id: 2001, text: 'صح', sortOrder: 1 },
                { id: 2002, text: 'خطأ', sortOrder: 2 },
              ],
            },
          ],
        })
      }
      if (url.includes('/answers')) {
        throw new TypeError('Failed to fetch')
      }
      return jsonOk({})
    })

    renderWithAuth(
      <Routes>
        <Route path="/student/courses/:courseId/exams/:examId/attempt" element={<ExamRunnerPage />} />
      </Routes>,
      ['/student/courses/c-1/exams/ex-2/attempt'],
    )

    expect(await screen.findByText(/لجنة اختبار الانقطاع/)).toBeInTheDocument()
    fireEvent.click(screen.getByLabelText('صح'))

    expect(await screen.findByText(/بالطابور المحلي/)).toBeInTheDocument()
    expect(await screen.findByText(/مهلة العودة الرسمية \(D-014\)/)).toBeInTheDocument()
  })

  it('submits a homework in «دفتر التكليفات» and reveals immediate D-008 model explanation', async () => {
    const nowIso = new Date().toISOString()
    globalThis.fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input)
      if (url.includes('/api/v1/auth/me')) return jsonOk(MOCK_STUDENT_ME)
      if (url.endsWith('/attempts') && (!init?.method || init.method === 'GET')) return jsonOk([])
      if (url.includes('/attempts/start') && init?.method === 'POST') {
        return jsonOk({
          attemptId: 'hw-att-1',
          examId: 'hw-1',
          courseId: 'c-1',
          studentId: 'stu-1',
          kind: 'HOMEWORK',
          title: 'تكليف قانون أوم',
          attemptNo: 1,
          maxAttempts: 3,
          status: 'IN_PROGRESS',
          idempotentReplay: false,
          startedAt: nowIso,
          deadlineAt: nowIso,
          effectiveDeadlineAt: nowIso,
          graceSeconds: 5,
          disconnectTimeoutSeconds: 60,
          lastSeenAt: nowIso,
          submittedAt: null,
          serverTime: nowIso,
          remainingSeconds: 9999,
          inGraceWindow: false,
          expired: false,
          timezone: 'UTC',
          totalMarks: 2,
          answersDraft: {},
          questions: [
            {
              id: 301,
              examId: 'hw-1',
              type: 'MCQ_SINGLE',
              text: 'فرق الجهد يساوي؟',
              imageKey: null,
              marks: 2,
              sortOrder: 1,
              options: [
                { id: 3001, text: 'I × R', sortOrder: 1 },
                { id: 3002, text: 'I / R', sortOrder: 2 },
              ],
            },
          ],
        })
      }
      if (url.includes('/submit') && init?.method === 'POST') {
        return jsonOk({
          attemptId: 'hw-att-1',
          examId: 'hw-1',
          courseId: 'c-1',
          attemptNo: 1,
          status: 'GRADED',
          submitReason: 'MANUAL',
          alreadySubmitted: false,
          startedAt: nowIso,
          deadlineAt: nowIso,
          submittedAt: nowIso,
          serverTime: nowIso,
          timezone: 'UTC',
          totalQuestionCount: 1,
          answeredQuestionCount: 1,
        })
      }
      if (url.includes('/result')) {
        return jsonOk({
          attemptId: 'hw-att-1',
          examId: 'hw-1',
          courseId: 'c-1',
          studentId: 'stu-1',
          kind: 'HOMEWORK',
          title: 'تكليف قانون أوم',
          attemptNo: 1,
          status: 'GRADED',
          submitReason: 'MANUAL',
          startedAt: nowIso,
          submittedAt: nowIso,
          serverTime: nowIso,
          timezone: 'UTC',
          resultPolicy: 'IMMEDIATE',
          resultsReleased: true,
          resultsAvailable: true,
          solutionsAvailable: true,
          autoScore: 2,
          manualScore: 0,
          finalScore: 2,
          totalMarks: 2,
          message: null,
          questions: [
            {
              examQuestionId: 301,
              type: 'MCQ_SINGLE',
              text: 'فرق الجهد يساوي؟',
              imageKey: null,
              marks: 2,
              awardedScore: 2,
              correct: true,
              selectedOptionIds: [3001],
              answerText: null,
              answerImageKey: null,
              options: [
                { id: 3001, text: 'I × R', correct: true, sortOrder: 1 },
                { id: 3002, text: 'I / R', correct: false, sortOrder: 2 },
              ],
              explanation: 'بحسب قانون أوم فإن V = I × R مباشرة.',
              feedback: null,
            },
          ],
        })
      }
      return jsonOk({})
    })

    renderWithAuth(
      <Routes>
        <Route path="/student/courses/:courseId/homeworks/:homeworkId" element={<HomeworkPage />} />
      </Routes>,
      ['/student/courses/c-1/homeworks/hw-1'],
    )

    expect(await screen.findByText(/دفتر التكليفات: تكليف قانون أوم/)).toBeInTheDocument()
    fireEvent.click(screen.getByLabelText('I × R'))
    fireEvent.click(screen.getByRole('button', { name: /تسليم التكليف الآن/ }))
    fireEvent.click(await screen.findByRole('button', { name: 'تأكيد التسليم النهائي' }))

    expect(await screen.findByText(/نتيجة التكليف: ٢ من ٢/)).toBeInTheDocument()
    expect(screen.getByText(/بحسب قانون أوم فإن V = I × R مباشرة/)).toBeInTheDocument()
  })

  it('hides scores in «كشف الدرجات» ResultDetailPage when ASM-014 resultsAvailable is false', async () => {
    const nowIso = new Date().toISOString()
    globalThis.fetch = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      if (url.includes('/api/v1/auth/me')) return jsonOk(MOCK_STUDENT_ME)
      if (url.includes('/result')) {
        return jsonOk({
          attemptId: 'att-hidden',
          examId: 'ex-9',
          courseId: 'c-1',
          studentId: 'stu-1',
          kind: 'EXAM',
          title: 'امتحان نصف العام المغلق',
          attemptNo: 1,
          status: 'GRADED',
          submitReason: 'MANUAL',
          startedAt: nowIso,
          submittedAt: nowIso,
          serverTime: nowIso,
          timezone: 'UTC',
          resultPolicy: 'AFTER_EXAM_CLOSES',
          resultsReleased: false,
          resultsAvailable: false,
          solutionsAvailable: false,
          autoScore: null,
          manualScore: null,
          finalScore: null,
          totalMarks: 50,
          message: 'ستُعلن الدرجة فور إغلاق نافذة الامتحان رسميًا.',
          questions: [],
        })
      }
      return jsonOk({})
    })

    renderWithAuth(
      <Routes>
        <Route path="/student/results/:attemptId" element={<ResultDetailPage />} />
      </Routes>,
      ['/student/results/att-hidden?courseId=c-1&examId=ex-9'],
    )

    expect(await screen.findByText('الدرجة والإجابات النموذجية غير معروضة حاليًا')).toBeInTheDocument()
    expect(screen.getByText('محجوبة حاليًا')).toBeInTheDocument()
    expect(screen.getByText('لم تُعلن بعد')).toBeInTheDocument()
  })

  it('supports FIFO grading queue, atomic batch essay grading, and BR-12 mandatory reason score adjustment', async () => {
    let graded = false
    let adjustedPayload: unknown = null
    let batchPayload: unknown = null

    globalThis.fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input)
      if (url.includes('/api/v1/auth/refresh')) {
        return jsonOk({
          userId: 'tea-1',
          sessionId: 'sess-tea-1',
          accessToken: {
            accessToken: 'jwt-wave4-teacher-refreshed-token-12345',
            tokenType: 'Bearer',
            expiresInSeconds: 900,
            expiresAt: '2026-11-25T15:00:00Z',
          },
        })
      }
      if (url.includes('/api/v1/auth/me')) return jsonOk(MOCK_TEACHER_ME)
      if (url.includes('/api/v1/teacher/scope')) {
        return jsonOk({
          effectiveTeacherId: 'tea-1',
          actorUserId: 'tea-1',
          actorRole: 'TEACHER',
          owner: true,
          effectivePermissions: ['ESSAY_GRADE'],
        })
      }
      if (url.includes('/api/v1/teacher/grading/queue')) {
        return jsonOk({
          items: [
            {
              attemptId: 'att-g1',
              examId: 'ex-g1',
              examKind: 'EXAM',
              examTitle: 'امتحان علل المقالي',
              courseId: 'c-1',
              courseTitle: 'الفيزياء 3ث',
              studentId: 'stu-1',
              studentFullName: 'أحمد الصعيدي',
              studentMaskedPhone: '010****5678',
              attemptNo: 1,
              status: 'PENDING_MANUAL',
              submitReason: 'MANUAL',
              submittedAt: '2026-11-25T10:00:00Z',
              autoScore: 10,
              manualScore: 0,
              finalScore: null,
              maxScore: 15,
              totalEssayCount: 1,
              gradedEssayCount: 0,
              pendingEssayCount: 1,
              scoreVersion: 4,
            },
          ],
          page: 0,
          size: 20,
          totalElements: 1,
          totalPages: 1,
          first: true,
          last: true,
        })
      }
      if (url.endsWith('/api/v1/teacher/grading/attempts/att-g1') && (!init?.method || init.method === 'GET')) {
        return jsonOk({
          attemptId: 'att-g1',
          examId: 'ex-g1',
          examKind: 'EXAM',
          examTitle: 'امتحان علل المقالي',
          courseId: 'c-1',
          courseTitle: 'الفيزياء 3ث',
          studentId: 'stu-1',
          studentFullName: 'أحمد الصعيدي',
          studentMaskedPhone: '010****5678',
          attemptNo: 1,
          status: graded ? 'GRADED' : 'PENDING_MANUAL',
          submitReason: 'MANUAL',
          startedAt: '2026-11-25T09:30:00Z',
          submittedAt: '2026-11-25T10:00:00Z',
          autoScore: 10,
          autoMaxScore: 10,
          manualScore: graded ? 4 : 0,
          manualMaxScore: 5,
          finalScore: graded ? 14 : null,
          maxScore: 15,
          percentage: graded ? 93.33 : null,
          totalEssayCount: 1,
          gradedEssayCount: graded ? 1 : 0,
          pendingEssayCount: graded ? 0 : 1,
          scoreVersion: graded ? 5 : 4,
          essayAnswers: [
            {
              examQuestionId: 901,
              sortOrder: 1,
              questionText: 'علل: تزداد المقاومة النوعية برفع درجة الحرارة.',
              questionImageKey: null,
              maxMarks: 5,
              modelAnswerRubric: 'بسبب زيادة سعة اهتزاز جزيئات الموصل وزيادة معدل التصادمات.',
              studentAnswerText: 'لأن تصادم الإلكترونات يزداد بارتفاع الحرارة.',
              studentAnswerImageKey: null,
              hasStudentResponse: true,
              awardedScore: graded ? 4 : null,
              correct: graded ? true : null,
              feedback: graded ? 'إجابة ممتازة' : null,
              gradedBy: graded ? 'tea-1' : null,
              gradedByName: graded ? 'الأستاذ محمود الصعيدي' : null,
              gradedAt: graded ? '2026-11-25T10:10:00Z' : null,
              pending: !graded,
            },
          ],
        })
      }
      if (url.includes('/grade-essays') && init?.method === 'POST') {
        batchPayload = JSON.parse(String(init.body || '{}'))
        graded = true
        return jsonOk({
          attemptId: 'att-g1',
          examId: 'ex-g1',
          attemptStatus: 'GRADED',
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
          scoreVersion: 5,
          idempotentReplay: false,
        })
      }
      if (url.includes('/questions/901/adjust') && init?.method === 'PUT') {
        adjustedPayload = JSON.parse(String(init.body || '{}'))
        return jsonOk({
          attemptId: 'att-g1',
          examId: 'ex-g1',
          examQuestionId: 901,
          previousScore: 4,
          newScore: 5,
          scoreDelta: 1,
          maxMarks: 5,
          isCorrect: true,
          reason: 'مراجعة تظلم الطالب واحتساب التعليل العلمي كاملًا',
          feedback: 'إجابة كاملة',
          adjustedBy: 'tea-1',
          adjustedAt: '2026-11-25T10:15:00Z',
          attemptStatus: 'GRADED',
          autoScore: 10,
          autoMaxScore: 10,
          manualScore: 5,
          manualMaxScore: 5,
          finalScore: 15,
          maxScore: 15,
          percentage: 100,
          scoreVersion: 6,
        })
      }
      return jsonOk({})
    })

    renderWithAuth(
      <Routes>
        <Route path="/teacher/grading" element={<ManualGradingQueuePage />} />
        <Route path="/teacher/grading/:attemptId" element={<ManualGradingDetailPage />} />
      </Routes>,
      ['/teacher/grading'],
    )

    expect(await screen.findByText('010****5678')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'بدء الجرد والتصحيح' }))

    expect(await screen.findByRole('heading', { name: /جرد ورقة الطالب: أحمد الصعيدي/ })).toBeInTheDocument()
    expect(screen.getByText(/بسبب زيادة سعة اهتزاز جزيئات الموصل/)).toBeInTheDocument()

    // Grade pending essay with expectedVersion=4
    fireEvent.change(screen.getByLabelText(/الدرجة المستحقة/), { target: { value: '4' } })
    fireEvent.change(screen.getByLabelText(/ملاحظات وتوجيهات للطالب/), { target: { value: 'إجابة ممتازة' } })
    fireEvent.click(screen.getByRole('button', { name: /اعتماد درجات المقالي/ }))

    await waitFor(() => expect(batchPayload).not.toBeNull())
    expect(batchPayload).toMatchObject({
      expectedVersion: 4,
      items: [{ examQuestionId: 901, score: 4, feedback: 'إجابة ممتازة' }],
    })

    // After grading, open BR-12 Adjustment modal
    fireEvent.click(await screen.findByRole('button', { name: /تعديل الدرجة بسبب موثق/ }))

    // Short reason (< 5 chars) blocked locally
    fireEvent.change(screen.getByLabelText(/الدرجة الجديدة/), { target: { value: '5' } })
    fireEvent.change(screen.getByLabelText(/سبب تعديل الدرجة/), { target: { value: 'تعديل' } })
    // Wait: 'تعديل' is 5 Arabic chars; test 3 chars first!
    fireEvent.change(screen.getByLabelText(/سبب تعديل الدرجة/), { target: { value: 'خطأ' } })
    fireEvent.click(screen.getByRole('button', { name: 'حفظ التعديل وتوثيقه' }))
    expect(await screen.findByText(/٥ أحرف على الأقل/)).toBeInTheDocument()

    // Valid mandatory audit reason -> calls PUT .../adjust with expectedVersion=5
    fireEvent.change(screen.getByLabelText(/سبب تعديل الدرجة/), {
      target: { value: 'مراجعة تظلم الطالب واحتساب التعليل العلمي كاملًا' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'حفظ التعديل وتوثيقه' }))

    await waitFor(() => expect(adjustedPayload).not.toBeNull())
    expect(adjustedPayload).toMatchObject({
      newScore: 5,
      expectedVersion: 5,
      reason: 'مراجعة تظلم الطالب واحتساب التعليل العلمي كاملًا',
    })
  })
})
