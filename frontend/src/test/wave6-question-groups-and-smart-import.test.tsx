import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { ARABIC_ERROR_MESSAGES } from '@/api/error-messages'
import { setAccessToken } from '@/api/http'
import { AuthProvider } from '@/auth/AuthContext'
import { ToastProvider } from '@/components/ui'
import { TeacherExamsPage, TeacherQuestionsPage } from '@/pages/teacher/TeacherReviewAndExamsPages'

function jsonOk(data: unknown, status = 200) {
  return new Response(JSON.stringify({ success: true, data }), {
    status,
    headers: { 'Content-Type': 'application/json' },
  })
}

const REFRESH_OK = {
  userId: 'tea-w6',
  sessionId: 'sess-w6',
  accessToken: {
    accessToken: 'jwt-wave6-smart-import-token-123456',
    tokenType: 'Bearer',
    expiresInSeconds: 900,
    expiresAt: '2026-12-30T16:00:00Z',
  },
}

const MOCK_TEACHER = {
  id: 'tea-w6',
  phone: '01088887777',
  email: 'teacher-w6@saidi.eg',
  fullName: 'الأستاذ طارق الفيزياء',
  role: 'TEACHER',
  status: 'ACTIVE',
  phoneVerifiedAt: '2026-11-01T10:00:00Z',
  createdAt: '2026-11-01T10:00:00Z',
  updatedAt: '2026-11-01T10:00:00Z',
  studentProfile: null,
}

function renderWithAuth(ui: React.ReactNode, initialEntries: string[]) {
  setAccessToken('jwt-wave6-smart-import-token-123456')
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

describe('Repair Wave 06 — Question Groups & Smart Question Import (ISS-06)', () => {
  const originalFetch = globalThis.fetch

  afterEach(() => {
    setAccessToken(null)
    globalThis.fetch = originalFetch
    vi.restoreAllMocks()
  })

  it('maps all Wave 06 error codes (ASM-011..ASM-016) to clear Arabic user messages', () => {
    for (const code of ['ASM-011', 'ASM-012', 'ASM-013', 'ASM-014', 'ASM-015', 'ASM-016']) {
      expect(ARABIC_ERROR_MESSAGES[code]).toBeTruthy()
      expect(ARABIC_ERROR_MESSAGES[code]).toMatch(/[\u0600-\u06FF]/)
    }
  })

  it('blocks saving extracted staging questions when correct answer is null or math review is unconfirmed, then saves atomically with Idempotency-Key', async () => {
    const captured: {
      batchPayload: Record<string, unknown> | null
      idempotencyHeader: string | null
    } = {
      batchPayload: null,
      idempotencyHeader: null,
    }

    globalThis.fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input)
      const method = init?.method ?? 'GET'
      if (url.includes('/api/v1/auth/refresh')) return jsonOk(REFRESH_OK)
      if (url.includes('/api/v1/auth/me')) return jsonOk(MOCK_TEACHER)
      if (url.includes('/api/v1/teacher/scope')) {
        return jsonOk({
          effectiveTeacherId: 'tea-w6',
          actorUserId: 'tea-w6',
          actorRole: 'TEACHER',
          owner: true,
          effectivePermissions: [],
        })
      }
      if (url.includes('/api/v1/teacher/question-groups') && method === 'GET') {
        return jsonOk({ content: [], page: 0, size: 100, totalElements: 0, totalPages: 0 })
      }
      if (url.includes('/api/v1/teacher/questions/extract/capabilities')) {
        return jsonOk({
          visionConfigured: false,
          textFallbackSupported: true,
          pdfTextExtractionSupported: true,
          maxFiles: 10,
          maxTotalBytes: 15728640,
          maxPdfPages: 20,
          maxQuestionsPerBatch: 150,
          extractionsPerTeacherPerHour: 30,
          supportedMimeTypes: ['image/jpeg', 'image/png', 'image/webp', 'application/pdf'],
        })
      }
      if (url.includes('/api/v1/teacher/assessments') && method === 'GET') {
        return jsonOk({ content: [], page: 0, size: 50, totalElements: 0, totalPages: 0 })
      }
      if (url.includes('/api/v1/teacher/questions/extract') && method === 'POST') {
        return jsonOk({
          providerUsed: 'STRUCTURED_TEXT_FALLBACK',
          visionConfigured: false,
          fallbackUsed: false,
          processedFiles: 0,
          totalPagesInspected: 1,
          globalWarnings: [],
          items: [
            {
              index: 0,
              stem: 'احسب طاقة الحركة من العلاقة K = 1/2 m v^2 عندما تتضاعف السرعة؟',
              choices: ['تزداد للضعف', 'تزداد أربع مرات', 'تقل للنصف', 'تظل ثابتة'],
              questionType: 'MCQ_SINGLE',
              suggestedCorrectIndices: [1],
              suggestedAnswer: 'تزداد أربع مرات',
              explanation: null,
              pageNumber: 1,
              sourceFileName: 'نص مُلصق',
              confidence: 0.7,
              containsMathOrEquation: true,
              requiresHumanReview: true,
              warnings: ['يحتوي السؤال على رموز أو معادلات رياضية/علمية — يُرجى مراجعة الرموز والصياغة يدويًا'],
            },
            {
              index: 1,
              stem: 'ما وحدة قياس المقاومة النوعية في النظام الدولي؟',
              choices: ['أوم', 'أوم.متر', 'فولت/أمبير', 'تسلا'],
              questionType: 'MCQ_SINGLE',
              suggestedCorrectIndices: null,
              suggestedAnswer: null,
              explanation: null,
              pageNumber: 1,
              sourceFileName: 'نص مُلصق',
              confidence: 0.78,
              containsMathOrEquation: false,
              requiresHumanReview: true,
              warnings: ['لم تظهر الإجابة الصحيحة بوضوح في الورقة — يلزم تحديد الإجابة الصحيحة يدويًا قبل الحفظ'],
            },
          ],
        })
      }
      if (url.includes('/api/v1/teacher/questions/batch') && method === 'POST') {
        const headersObj = init?.headers as Record<string, string> | undefined
        captured.idempotencyHeader = headersObj?.['Idempotency-Key'] ?? null
        captured.batchPayload = JSON.parse(String(init?.body ?? '{}'))
        return jsonOk(
          {
            idempotentReplay: false,
            idempotencyKey: captured.idempotencyHeader,
            group: {
              id: 'grp-new-1',
              teacherId: 'tea-w6',
              name: 'بنك الطاقة والمقاومة',
              tag: 'ch1',
              topic: 'الفيزياء الكهربية',
              defaultType: 'MCQ_SINGLE',
              defaultDifficulty: 'MEDIUM',
              defaultMarks: 2,
              status: 'ACTIVE',
              activeQuestionCount: 2,
              version: 0,
              createdBy: 'tea-w6',
              createdAt: '2026-12-01T12:00:00Z',
              updatedAt: '2026-12-01T12:00:00Z',
            },
            questions: [
              { id: 'q-1', prompt: 'س1', type: 'MCQ_SINGLE', marks: 2, difficulty: 'MEDIUM', options: [] },
              { id: 'q-2', prompt: 'س2', type: 'MCQ_SINGLE', marks: 5, difficulty: 'HARD', options: [] },
            ],
          },
          201,
        )
      }
      if (url.includes('/api/v1/teacher/questions') && method === 'GET') {
        return jsonOk({ content: [], page: 0, size: 15, totalElements: 0, totalPages: 0 })
      }
      return jsonOk({})
    }) as unknown as typeof fetch

    renderWithAuth(
      <Routes>
        <Route path="/teacher/questions" element={<TeacherQuestionsPage />} />
      </Routes>,
      ['/teacher/questions'],
    )

    const smartBtn = await screen.findByRole('button', { name: /المسح والاستيراد الذكي/ })
    fireEvent.click(smartBtn)

    // Switch to structured text fallback tab
    const textTab = await screen.findByRole('tab', { name: /لصق نص أسئلة مهيكل/ })
    fireEvent.click(textTab)

    fireEvent.click(screen.getByRole('button', { name: /إدراج نموذج تجريبي/ }))
    fireEvent.click(screen.getByRole('button', { name: /بدء الاستخراج للمراجعة البشرية/ }))

    // Staging review opens; save button MUST be disabled because Q2 has no answer & Q1 math review is unconfirmed
    const saveBatchBtn = await screen.findByRole('button', { name: /اعتماد وحفظ الدفعة ذريًا/ })
    expect(saveBatchBtn).toBeDisabled()
    expect(screen.getByText(/الإجابة الصحيحة غير محددة/)).toBeInTheDocument()

    // Set group name & tag
    fireEvent.change(screen.getByLabelText(/اسم مجموعة الأسئلة/), {
      target: { value: 'بنك الطاقة والمقاومة' },
    })
    fireEvent.change(screen.getByLabelText(/وسم المجموعة/), {
      target: { value: 'ch1' },
    })

    // Confirm human review checkboxes — save MUST STILL be disabled until Q2's missing answer is chosen by human!
    const reviewAckCheckboxes = screen.getAllByRole('checkbox', {
      name: /راجعت النص والرموز\/المعادلات في هذا السؤال وتأكدت من دقتها يدويًا/,
    })
    for (const cb of reviewAckCheckboxes) {
      fireEvent.click(cb)
    }
    expect(saveBatchBtn).toBeDisabled()

    // Select Option #2 ("أوم.متر") as the correct answer for Question #2
    const q2Option2Radio = screen.getByLabelText('تحديد الاختيار 2 كإجابة صحيحة للسؤال 2')
    fireEvent.click(q2Option2Radio)

    // Override Question #2 marks to 5 (per-question exception inside the group!)
    const marksInputs = screen.getAllByLabelText(/^الدرجة$/)
    fireEvent.change(marksInputs[1], { target: { value: '5' } })

    await waitFor(() => expect(saveBatchBtn).not.toBeDisabled())
    fireEvent.click(saveBatchBtn)

    await waitFor(() => expect(captured.batchPayload).not.toBeNull())
    expect(captured.idempotencyHeader).toMatch(/^qbatch-/)
    const newGroup = captured.batchPayload?.newGroup as Record<string, unknown>
    expect(newGroup.name).toBe('بنك الطاقة والمقاومة')
    expect(newGroup.tag).toBe('ch1')

    const items = captured.batchPayload?.items as Array<Record<string, unknown>>
    expect(items).toHaveLength(2)
    expect(items[0].marks).toBe(2)
    expect(items[1].marks).toBe(5)
    const q2Opts = items[1].options as Array<{ text: string; correct: boolean }>
    expect(q2Opts.find((o) => o.text === 'أوم.متر')?.correct).toBe(true)
  }, 15_000)

  it('imports an entire Question Group in one click inside AssessmentWizardModal Step 2', async () => {
    let importedGroupUrl = ''
    const attachedQuestions: Array<Record<string, unknown>> = []

    globalThis.fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input)
      const method = init?.method ?? 'GET'
      if (url.includes('/api/v1/auth/refresh')) return jsonOk(REFRESH_OK)
      if (url.includes('/api/v1/auth/me')) return jsonOk(MOCK_TEACHER)
      if (url.includes('/api/v1/teacher/scope')) {
        return jsonOk({
          effectiveTeacherId: 'tea-w6',
          actorUserId: 'tea-w6',
          actorRole: 'TEACHER',
          owner: true,
          effectivePermissions: [],
        })
      }
      if (url.includes('/api/v1/teacher/courses') && method === 'GET') {
        return jsonOk({
          content: [{ id: 'course-1', title: 'فيزياء 3ث', status: 'PUBLISHED' }],
          page: 0,
          size: 50,
          totalElements: 1,
          totalPages: 1,
        })
      }
      if (url.includes('/api/v1/teacher/assessments') && method === 'GET' && !url.includes('/questions')) {
        return jsonOk({
          content: [
            {
              id: 'exam-draft-w6',
              teacherId: 'tea-w6',
              courseId: 'course-1',
              courseTitle: 'فيزياء 3ث',
              lessonId: null,
              kind: 'EXAM',
              title: 'امتحان تجريبي شامل',
              instructions: null,
              startsAt: '2027-05-01T10:00:00Z',
              endsAt: '2027-05-01T12:00:00Z',
              durationMin: 60,
              maxAttempts: 1,
              resultPolicy: 'AFTER_CLOSE',
              answerRevealPolicy: 'AFTER_CLOSE',
              scoreAggregationPolicy: 'FIRST_ATTEMPT',
              shuffleQuestions: true,
              shuffleOptions: false,
              questionCount: attachedQuestions.length,
              totalMarks: attachedQuestions.length * 3,
              status: 'DRAFT',
              windowState: 'UPCOMING',
              resultsReleasedAt: null,
              createdBy: 'tea-w6',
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
        })
      }
      if (url.includes('/api/v1/teacher/question-groups') && method === 'GET') {
        return jsonOk({
          content: [
            {
              id: 'grp-kirchhoff',
              teacherId: 'tea-w6',
              name: 'مجموعة قانون كيرشوف',
              tag: 'kirchhoff',
              topic: 'الدوائر الكهربية',
              defaultType: 'MCQ_SINGLE',
              defaultDifficulty: 'HARD',
              defaultMarks: 3,
              status: 'ACTIVE',
              activeQuestionCount: 2,
              version: 0,
              createdBy: 'tea-w6',
              createdAt: '2026-12-01T10:00:00Z',
              updatedAt: '2026-12-01T10:00:00Z',
            },
          ],
          page: 0,
          size: 50,
          totalElements: 1,
          totalPages: 1,
        })
      }
      if (url.includes('/questions/from-group/grp-kirchhoff') && method === 'POST') {
        importedGroupUrl = url
        attachedQuestions.push(
          {
            id: 501,
            examId: 'exam-draft-w6',
            sourceQuestionId: 'q-k1',
            type: 'MCQ_SINGLE',
            text: 'سؤال كيرشوف الأول',
            imageKey: null,
            marks: 3,
            explanation: null,
            sortOrder: 0,
            options: [
              { id: 1, text: 'حفظ الشحنة', correct: true, sortOrder: 0 },
              { id: 2, text: 'حفظ الطاقة', correct: false, sortOrder: 1 },
            ],
          },
          {
            id: 502,
            examId: 'exam-draft-w6',
            sourceQuestionId: 'q-k2',
            type: 'MCQ_SINGLE',
            text: 'سؤال كيرشوف الثاني',
            imageKey: null,
            marks: 3,
            explanation: null,
            sortOrder: 1,
            options: [
              { id: 3, text: 'حفظ الطاقة', correct: true, sortOrder: 0 },
              { id: 4, text: 'حفظ الكتلة', correct: false, sortOrder: 1 },
            ],
          },
        )
        return jsonOk(attachedQuestions, 201)
      }
      if (url.includes('/api/v1/teacher/assessments/exam-draft-w6/questions') && method === 'GET') {
        return jsonOk(attachedQuestions)
      }
      if (url.includes('/api/v1/teacher/questions') && method === 'GET') {
        return jsonOk({ content: [], page: 0, size: 10, totalElements: 0, totalPages: 0 })
      }
      return jsonOk({})
    }) as unknown as typeof fetch

    renderWithAuth(
      <Routes>
        <Route path="/teacher/exams" element={<TeacherExamsPage />} />
      </Routes>,
      ['/teacher/exams'],
    )

    // Open existing draft directly into Step 2 ("الأسئلة (٠)")
    const questionsBtn = await screen.findByRole('button', { name: /الأسئلة \(/ })
    fireEvent.click(questionsBtn)

    const groupSelect = await screen.findByLabelText(/إدراج مجموعة أسئلة كاملة دفعة واحدة/)
    await screen.findByRole('option', { name: /مجموعة قانون كيرشوف/ })
    fireEvent.change(groupSelect, { target: { value: 'grp-kirchhoff' } })

    const importGroupBtn = screen.getByRole('button', { name: /إدراج المجموعة في الورقة/ })
    fireEvent.click(importGroupBtn)

    await waitFor(() =>
      expect(importedGroupUrl).toContain(
        '/api/v1/teacher/assessments/exam-draft-w6/questions/from-group/grp-kirchhoff',
      ),
    )
    expect(await screen.findByText(/إجمالي الدرجات: ٦ درجة|إجمالي الدرجات: 6 درجة/)).toBeInTheDocument()
  }, 15_000)
})
