import { http } from './http'
import type {
  AnswerRevealPolicy,
  AssessmentKind,
  ExamResultPolicy,
  ExamWindowState,
  ScoreAggregationPolicy,
} from './student-learning-api'

export type QuestionType = 'MCQ_SINGLE' | 'MCQ_MULTI' | 'TRUE_FALSE' | 'ESSAY'
export type ExamAttemptStatus = 'IN_PROGRESS' | 'SUBMITTED' | 'PENDING_MANUAL' | 'GRADED'
export type ExamAttemptSubmitReason = 'MANUAL' | 'TIMEOUT' | 'DISCONNECT_TIMEOUT' | string

export const QUESTION_TYPE_LABELS: Record<QuestionType, string> = {
  MCQ_SINGLE: 'اختيار من متعدد',
  MCQ_MULTI: 'اختيار متعدد الإجابات',
  TRUE_FALSE: 'صح أم خطأ',
  ESSAY: 'سؤال مقالي',
}

export interface StudentAssessmentEntryDto {
  assessmentId: string
  courseId: string
  lessonId: string | null
  kind: AssessmentKind
  title: string
  instructions: string | null
  startsAt: string | null
  endsAt: string | null
  durationMin: number | null
  maxAttempts: number
  resultPolicy: ExamResultPolicy
  answerRevealPolicy?: AnswerRevealPolicy
  scoreAggregationPolicy?: ScoreAggregationPolicy
  shuffleQuestions: boolean
  shuffleOptions?: boolean
  totalMarks: number
  questionCount: number
  windowState: ExamWindowState
  serverTime: string
}

export interface StudentExamQuestionOptionDto {
  id: number
  text: string
  sortOrder: number
}

export interface StudentExamQuestionDto {
  id: number
  examId: string
  type: QuestionType
  text: string
  imageKey: string | null
  marks: number
  sortOrder: number
  options: StudentExamQuestionOptionDto[]
}

export interface StudentExamAttemptDto {
  attemptId: string
  examId: string
  courseId: string
  studentId: string
  kind: AssessmentKind
  title: string
  attemptNo: number
  maxAttempts: number
  status: ExamAttemptStatus
  idempotentReplay: boolean
  startedAt: string
  deadlineAt: string
  effectiveDeadlineAt: string
  graceSeconds: number
  disconnectTimeoutSeconds: number
  lastSeenAt: string
  submittedAt: string | null
  serverTime: string
  remainingSeconds: number
  inGraceWindow: boolean
  expired: boolean
  timezone: string
  totalMarks: number
  answersDraft: Record<string, unknown> | null
  questions: StudentExamQuestionDto[]
}

export interface StudentExamAttemptSummaryDto {
  attemptId: string
  examId: string
  attemptNo: number
  status: ExamAttemptStatus
  submitReason: ExamAttemptSubmitReason | null
  startedAt: string
  deadlineAt: string
  effectiveDeadlineAt: string
  graceSeconds: number
  lastSeenAt: string
  submittedAt: string | null
  serverTime: string
  remainingSeconds: number
  inGraceWindow: boolean
  expired: boolean
  timezone: string
  finalScore: number | null
}

export interface AutosaveAnswerItemPayload {
  examQuestionId: number
  selectedOptionIds?: number[]
  answerText?: string
  answerImageKey?: string
  clientSeq?: number
}

export interface AutosaveAnswersResponseDto {
  attemptId: string
  examId: string
  status: ExamAttemptStatus
  savedQuestionIds: number[]
  skippedOutOfOrderQuestionIds: number[]
  lastSeenAt: string
  serverTime: string
  deadlineAt: string
  effectiveDeadlineAt: string
  remainingSeconds: number
  inGraceWindow: boolean
  recommendedDebounceMs: number
  recommendedAutosaveIntervalSeconds: number
  timezone: string
  version: number
  answersDraft: Record<string, unknown> | null
}

export interface SubmitExamAttemptViewDto {
  attemptId: string
  examId: string
  courseId: string
  attemptNo: number
  status: ExamAttemptStatus
  submitReason: ExamAttemptSubmitReason | null
  alreadySubmitted: boolean
  startedAt: string
  deadlineAt: string
  submittedAt: string
  serverTime: string
  timezone: string
  totalQuestionCount: number
  answeredQuestionCount: number
}

export interface StudentExamResultOptionDto {
  id: number
  text: string
  correct?: boolean | null
  sortOrder: number
}

export interface StudentExamQuestionResultDto {
  examQuestionId: number
  type: QuestionType
  text: string
  imageKey: string | null
  marks: number
  awardedScore: number | null
  correct: boolean | null
  selectedOptionIds: number[] | null
  answerText: string | null
  answerImageKey: string | null
  options: StudentExamResultOptionDto[]
  explanation: string | null
  feedback: string | null
}

export interface StudentExamResultDto {
  attemptId: string
  examId: string
  courseId: string
  studentId: string
  kind: AssessmentKind
  title: string
  attemptNo: number
  status: ExamAttemptStatus
  submitReason: ExamAttemptSubmitReason | null
  startedAt: string
  submittedAt: string
  serverTime: string
  timezone: string
  resultPolicy: ExamResultPolicy
  answerRevealPolicy?: AnswerRevealPolicy
  scoreAggregationPolicy?: ScoreAggregationPolicy
  resultsReleased: boolean
  resultsAvailable: boolean
  solutionsAvailable: boolean
  autoScore: number | null
  manualScore: number | null
  finalScore: number | null
  totalMarks: number
  message: string | null
  questions: StudentExamQuestionResultDto[]
}

/** Local UI answer state keyed by numeric `examQuestionId`. */
export interface LocalAnswerValue {
  selectedOptionIds?: number[]
  answerText?: string
  clientSeq?: number
}

/**
 * Hydrates `exam_attempts.answers_draft` JSONB map produced by backend `AttemptDraftCodec`:
 * `{ "<examQuestionId>": { "o": number[], "t"?: string, "img"?: string, "seq"?: number } }`.
 */
export function hydrateDraftAnswers(rawDraft: Record<string, unknown> | null | undefined): {
  answers: Record<number, LocalAnswerValue>
  maxSeq: number
} {
  const answers: Record<number, LocalAnswerValue> = {}
  let maxSeq = 0
  if (!rawDraft || typeof rawDraft !== 'object') {
    return { answers, maxSeq }
  }

  for (const [key, entry] of Object.entries(rawDraft)) {
    const qId = Number(key)
    if (!Number.isFinite(qId) || !entry || typeof entry !== 'object') continue
    const obj = entry as Record<string, unknown>

    const rawOpts = Array.isArray(obj.o) ? obj.o : Array.isArray(obj.selectedOptionIds) ? obj.selectedOptionIds : []
    const optionIds = rawOpts.map((v) => Number(v)).filter((n) => Number.isFinite(n))
    const text =
      typeof obj.t === 'string'
        ? obj.t
        : typeof obj.answerText === 'string'
          ? obj.answerText
          : undefined
    const seq = typeof obj.seq === 'number' && Number.isFinite(obj.seq) ? obj.seq : undefined
    if (seq !== undefined && seq > maxSeq) maxSeq = seq

    answers[qId] = {
      ...(optionIds.length > 0 ? { selectedOptionIds: optionIds } : {}),
      ...(text !== undefined ? { answerText: text } : {}),
      ...(seq !== undefined ? { clientSeq: seq } : {}),
    }
  }

  return { answers, maxSeq }
}

/**
 * Converts local answer map into strict `AutosaveAnswerItem` list honoring `AttemptDraftCodec`
 * (ESSAY never sends `selectedOptionIds`; objective types never send `answerText`).
 */
export function buildAutosavePayloadItems(
  entries: Record<number, LocalAnswerValue>,
  questionTypesById: Map<number, QuestionType>,
): AutosaveAnswerItemPayload[] {
  const items: AutosaveAnswerItemPayload[] = []
  for (const [rawId, val] of Object.entries(entries)) {
    const examQuestionId = Number(rawId)
    if (!Number.isFinite(examQuestionId)) continue
    const qType = questionTypesById.get(examQuestionId)
    if (qType === 'ESSAY') {
      items.push({
        examQuestionId,
        answerText: val.answerText ?? '',
        ...(val.clientSeq !== undefined ? { clientSeq: val.clientSeq } : {}),
      })
    } else {
      items.push({
        examQuestionId,
        selectedOptionIds: val.selectedOptionIds ?? [],
        ...(val.clientSeq !== undefined ? { clientSeq: val.clientSeq } : {}),
      })
    }
  }
  return items
}

export function isLocalAnswerPopulated(val: LocalAnswerValue | undefined): boolean {
  if (!val) return false
  return Boolean(
    (val.selectedOptionIds && val.selectedOptionIds.length > 0) ||
      (val.answerText && val.answerText.trim().length > 0),
  )
}

export const studentAssessmentsApi = {
  enterAssessment(courseId: string, assessmentId: string) {
    return http.get<StudentAssessmentEntryDto>(
      `/student/courses/${courseId}/assessments/${assessmentId}/enter`,
    )
  },

  startAttempt(courseId: string, assessmentId: string, idempotencyKey: string) {
    return http.post<StudentExamAttemptDto>(
      `/student/courses/${courseId}/assessments/${assessmentId}/attempts/start`,
      {},
      { headers: { 'Idempotency-Key': idempotencyKey } },
    )
  },

  listAttempts(courseId: string, assessmentId: string) {
    return http.get<StudentExamAttemptSummaryDto[]>(
      `/student/courses/${courseId}/assessments/${assessmentId}/attempts`,
    )
  },

  getAttempt(courseId: string, assessmentId: string, attemptId: string) {
    return http.get<StudentExamAttemptDto>(
      `/student/courses/${courseId}/assessments/${assessmentId}/attempts/${attemptId}`,
    )
  },

  autosaveAnswers(
    courseId: string,
    assessmentId: string,
    attemptId: string,
    answers: AutosaveAnswerItemPayload[],
  ) {
    return http.put<AutosaveAnswersResponseDto>(
      `/student/courses/${courseId}/assessments/${assessmentId}/attempts/${attemptId}/answers`,
      { answers },
    )
  },

  submitAttempt(
    courseId: string,
    assessmentId: string,
    attemptId: string,
    finalAnswers?: AutosaveAnswerItemPayload[],
  ) {
    return http.post<SubmitExamAttemptViewDto>(
      `/student/courses/${courseId}/assessments/${assessmentId}/attempts/${attemptId}/submit`,
      finalAnswers && finalAnswers.length > 0 ? { finalAnswers } : {},
    )
  },

  getAttemptResult(courseId: string, assessmentId: string, attemptId: string) {
    return http.get<StudentExamResultDto>(
      `/student/courses/${courseId}/assessments/${assessmentId}/attempts/${attemptId}/result`,
    )
  },
}
