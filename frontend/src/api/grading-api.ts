import { http } from './http'
import {
  normalizePage,
  toBackendPageParams,
  type BackendPageResponse,
  type NormalizedPage,
} from './types'

export interface ManualGradingQueueItemDto {
  attemptId: string
  examId: string
  examKind: 'EXAM' | 'HOMEWORK' | string
  examTitle: string
  courseId: string
  courseTitle: string
  studentId: string
  studentFullName: string
  studentMaskedPhone: string
  attemptNo: number
  status: 'PENDING_MANUAL' | 'GRADED' | string
  submitReason: string | null
  submittedAt: string
  autoScore: number | null
  manualScore: number | null
  finalScore: number | null
  maxScore: number
  totalEssayCount: number
  gradedEssayCount: number
  pendingEssayCount: number
  scoreVersion: number
}

export interface EssayAnswerGradingItemDto {
  examQuestionId: number
  sortOrder: number
  questionText: string
  questionImageKey: string | null
  maxMarks: number
  modelAnswerRubric: string | null
  studentAnswerText: string | null
  studentAnswerImageKey: string | null
  hasStudentResponse: boolean
  awardedScore: number | null
  correct: boolean | null
  feedback: string | null
  gradedBy: string | null
  gradedByName: string | null
  gradedAt: string | null
  pending: boolean
}

export interface ManualGradingAttemptDetailDto {
  attemptId: string
  examId: string
  examKind: 'EXAM' | 'HOMEWORK' | string
  examTitle: string
  courseId: string
  courseTitle: string
  studentId: string
  studentFullName: string
  studentMaskedPhone: string
  attemptNo: number
  status: 'PENDING_MANUAL' | 'GRADED' | string
  submitReason: string | null
  startedAt: string
  submittedAt: string
  autoScore: number | null
  autoMaxScore: number | null
  manualScore: number | null
  manualMaxScore: number | null
  finalScore: number | null
  maxScore: number
  percentage: number | null
  totalEssayCount: number
  gradedEssayCount: number
  pendingEssayCount: number
  scoreVersion: number
  essayAnswers: EssayAnswerGradingItemDto[]
}

export interface BatchGradeEssayItemPayload {
  examQuestionId: number
  score: number
  feedback?: string
}

export interface BatchGradeEssayAnswersPayload {
  items: BatchGradeEssayItemPayload[]
  expectedVersion?: number
}

export interface BatchGradeEssayAnswersResponseDto {
  attemptId: string
  examId: string
  attemptStatus: string
  autoScore: number | null
  autoMaxScore: number | null
  manualScore: number | null
  manualMaxScore: number | null
  finalScore: number | null
  maxScore: number
  percentage: number | null
  totalEssayCount: number
  gradedEssayCount: number
  pendingEssayCount: number
  scoreVersion: number
  idempotentReplay: boolean
}

export interface AdjustScorePayload {
  newScore: number
  reason: string
  feedback?: string
  expectedVersion?: number
}

export interface AdjustScoreResponseDto {
  attemptId: string
  examId: string
  examQuestionId: number
  previousScore: number | null
  newScore: number
  scoreDelta: number | null
  maxMarks: number
  isCorrect: boolean | null
  reason: string
  feedback: string | null
  adjustedBy: string
  adjustedAt: string
  attemptStatus: string
  autoScore: number | null
  manualScore: number | null
  finalScore: number | null
  maxScore: number
  percentage: number | null
  scoreVersion: number
}

export interface GradingQueueFilterParams {
  examId?: string
  courseId?: string
  studentId?: string
  studentQuery?: string
  uiPage?: number
  size?: number
}

export const gradingApi = {
  async listQueue(params: GradingQueueFilterParams = {}): Promise<NormalizedPage<ManualGradingQueueItemDto>> {
    const { page, size } = toBackendPageParams(params.uiPage ?? 1, params.size ?? 20)
    const raw = await http.get<BackendPageResponse<ManualGradingQueueItemDto>>('/teacher/grading/queue', {
      examId: params.examId || undefined,
      courseId: params.courseId || undefined,
      studentId: params.studentId || undefined,
      studentQuery: params.studentQuery?.trim() || undefined,
      page,
      size,
    })
    return normalizePage(raw, params.uiPage ?? 1, size)
  },

  getAttemptDetail(attemptId: string) {
    return http.get<ManualGradingAttemptDetailDto>(`/teacher/grading/attempts/${attemptId}`)
  },

  gradeEssaySingle(
    attemptId: string,
    examQuestionId: number,
    payload: { score: number; feedback?: string; expectedVersion?: number },
  ) {
    return http.put<BatchGradeEssayAnswersResponseDto>(
      `/teacher/grading/attempts/${attemptId}/questions/${examQuestionId}`,
      payload,
    )
  },

  gradeEssaysBatch(attemptId: string, payload: BatchGradeEssayAnswersPayload) {
    return http.post<BatchGradeEssayAnswersResponseDto>(
      `/teacher/grading/attempts/${attemptId}/grade-essays`,
      payload,
    )
  },

  adjustScore(attemptId: string, examQuestionId: number, payload: AdjustScorePayload) {
    return http.put<AdjustScoreResponseDto>(
      `/teacher/grading/attempts/${attemptId}/questions/${examQuestionId}/adjust`,
      payload,
    )
  },

  releaseAssessmentResults(assessmentId: string) {
    return http.post<unknown>(`/teacher/assessments/${assessmentId}/release-results`, {})
  },
}
