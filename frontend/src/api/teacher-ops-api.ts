import { http } from './http'
import type { EnrollmentStatus } from './student-learning-api'
import type { TeacherQuotaUsageDto } from './teacher-content-api'
import {
  normalizePage,
  toBackendPageParams,
  type BackendPageResponse,
  type NormalizedPage,
  type PermissionBundleKey,
  type StaffPermission,
} from './types'

/* ==================== 1. ACTIVATION CODE BATCHES (ENR-002 / ENR-004) ==================== */

export interface ActivationCodeBatchSummaryDto {
  id: string
  teacherId: string
  courseId: string
  courseTitle: string
  quantity: number
  expiresAt: string | null
  note: string | null
  createdAt: string
  newCount: number
  usedCount: number
  revokedCount: number
}

export interface CreatedActivationCodeBatchDto {
  id: string
  teacherId: string
  courseId: string
  courseTitle: string
  quantity: number
  expiresAt: string | null
  note: string | null
  createdAt: string
  codesShownOnce: boolean
  codes: string[]
}

/* ==================== 2. STUDENT ENROLLMENTS MANAGEMENT (ENR-005) ==================== */

export interface TeacherCourseEnrollmentDto {
  id: string
  studentId: string
  studentFullName: string
  studentPhoneMasked: string
  courseId: string
  courseTitle: string
  status: EnrollmentStatus
  startsAt: string
  expiresAt: string | null
  active: boolean
  statusReason: string | null
  statusChangedAt: string | null
  createdAt: string
}

/* ==================== 3. TEAM & 7-KEY PERMISSIONS (TEN-002 / TEN-003 / TEN-005) ==================== */

export interface TeamMemberDto {
  staffId: string
  teacherId: string
  staffUserId: string
  fullName: string
  maskedPhone: string
  status: 'ACTIVE' | 'DISABLED' | string
  permissions: StaffPermission[]
  createdAt: string
}

export interface InviteStaffPayload {
  fullName: string
  phone: string
  email?: string | null
  temporaryPassword: string
  bundle?: PermissionBundleKey | null
  permissions?: StaffPermission[]
}

/* ==================== 4. GRADING ANALYTICS & REPORTS (GRD-006) ==================== */

export interface ExamReportSummaryDto {
  examId: string
  examTitle: string
  examKind: string
  courseId: string
  courseTitle: string
  scoreAggregationPolicy?: string
  totalMarks: number
  passingMarks: number
  uniqueStudentsCount?: number
  totalAttempts: number
  completedAttempts: number
  pendingManualAttempts: number
  inProgressAttempts: number
  averageScore: number | null
  maxScore: number | null
  minScore: number | null
  passCount: number
  failCount: number
  passRatePercentage: number | null
}

export interface QuestionAnalyticsReportItemDto {
  examQuestionId: number
  sortOrder: number
  type: string
  text: string
  marks: number
  totalAnswersCount: number
  correctAnswersCount: number
  incorrectAnswersCount: number
  averageScore: number | null
  errorRatePercentage: number | null
}

export interface StudentExamScoreReportItemDto {
  attemptId: string
  studentId: string
  studentName: string
  studentMaskedPhone: string
  attemptNo: number
  attemptsCount?: number
  scoreAggregationPolicy?: string
  status: string
  submitReason: string | null
  startedAt: string
  submittedAt: string | null
  autoScore: number | null
  manualScore: number | null
  finalScore: number | null
  officialScore?: number | null
  firstScore?: number | null
  highestScore?: number | null
  latestScore?: number | null
  totalMarks: number
  percentage: number | null
  passed: boolean
}

export interface StudentAttemptReportDetailDto {
  attemptId: string
  attemptNo: number
  status: string
  submitReason: string | null
  startedAt: string
  submittedAt: string | null
  autoScore: number | null
  manualScore: number | null
  finalScore: number | null
  totalMarks: number
  percentage: number | null
  official: boolean
}

/* ==================== 5. TEACHER SPACE PROFILE & SETTINGS (TEN-001 / TEN-006) ==================== */

export interface TeacherProfileDto {
  userId: string
  displayName: string
  slug: string
  subject: string
  bio: string | null
  avatarKey?: string | null
  status: 'ACTIVE' | 'SUSPENDED' | string
  maxStudents: number
  maxStaff: number
  maxVideoAssets: number
  maxVideoMinutes: number
  createdAt: string
}

export function triggerBlobDownload(blob: Blob, filename: string): void {
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = filename
  document.body.appendChild(a)
  a.click()
  a.remove()
  window.setTimeout(() => URL.revokeObjectURL(url), 1000)
}

export const teacherOpsApi = {
  /* Activation Code Batches */
  async listCodeBatches(params: { courseId?: string; uiPage?: number; size?: number } = {}): Promise<NormalizedPage<ActivationCodeBatchSummaryDto>> {
    const { page, size } = toBackendPageParams(params.uiPage ?? 1, params.size ?? 20)
    const raw = await http.get<BackendPageResponse<ActivationCodeBatchSummaryDto>>(
      '/teacher/activation-batches',
      {
        courseId: params.courseId || undefined,
        page,
        size,
      },
    )
    return normalizePage(raw, params.uiPage ?? 1, size)
  },

  createCodeBatch(payload: { courseId: string; quantity: number; expiresAt?: string | null; note?: string }) {
    return http.post<CreatedActivationCodeBatchDto>('/teacher/activation-batches', payload)
  },

  exportCodeBatch(batchId: string, format: 'PDF' | 'CSV') {
    return http.postBlob(`/teacher/activation-batches/${batchId}/export`, undefined, { format })
  },

  /* Student Enrollments */
  async searchEnrollments(params: {
    courseId?: string
    status?: EnrollmentStatus | ''
    q?: string
    uiPage?: number
    size?: number
  } = {}): Promise<NormalizedPage<TeacherCourseEnrollmentDto>> {
    const { page, size } = toBackendPageParams(params.uiPage ?? 1, params.size ?? 20)
    const raw = await http.get<BackendPageResponse<TeacherCourseEnrollmentDto>>('/teacher/enrollments', {
      courseId: params.courseId || undefined,
      status: params.status || undefined,
      q: params.q?.trim() || undefined,
      page,
      size,
    })
    return normalizePage(raw, params.uiPage ?? 1, size)
  },

  suspendEnrollment(courseId: string, studentId: string, reason: string) {
    return http.patch<TeacherCourseEnrollmentDto>(
      `/teacher/courses/${courseId}/enrollments/students/${studentId}/suspend`,
      { reason },
    )
  },

  reactivateEnrollment(courseId: string, studentId: string, reason: string) {
    return http.patch<TeacherCourseEnrollmentDto>(
      `/teacher/courses/${courseId}/enrollments/students/${studentId}/reactivate`,
      { reason },
    )
  },

  revokeEnrollment(courseId: string, studentId: string, reason: string) {
    return http.patch<TeacherCourseEnrollmentDto>(
      `/teacher/courses/${courseId}/enrollments/students/${studentId}/revoke`,
      { reason },
    )
  },

  updateEnrollmentExpiration(courseId: string, studentId: string, expiresAt: string | null, reason: string) {
    return http.patch<TeacherCourseEnrollmentDto>(
      `/teacher/courses/${courseId}/enrollments/students/${studentId}/expiration`,
      { expiresAt, reason },
    )
  },

  /* Team & Staff Permissions */
  listTeam() {
    return http.get<TeamMemberDto[]>('/teacher/team')
  },

  inviteStaff(payload: InviteStaffPayload) {
    return http.post<TeamMemberDto>('/teacher/staff/invite', payload)
  },

  toggleStaffStatus(staffUserId: string, enable: boolean) {
    return http.patch<unknown>(`/teacher/staff/${staffUserId}/${enable ? 'enable' : 'disable'}`, {})
  },

  replaceStaffPermissions(staffUserId: string, permissions: StaffPermission[]) {
    return http.put<unknown>(`/teacher/staff/${staffUserId}/permissions`, { permissions })
  },

  applyStaffBundle(staffUserId: string, bundle: PermissionBundleKey, merge = false) {
    return http.put<unknown>(
      `/teacher/staff/${staffUserId}/permissions/bundle/${bundle}?merge=${String(merge)}`,
      {},
    )
  },

  /* Reports (`GRD-006`) */
  getExamReportSummary(examId: string) {
    return http.get<ExamReportSummaryDto>(`/teacher/grading/reports/exams/${examId}/summary`)
  },

  getExamQuestionsAnalytics(examId: string) {
    return http.get<QuestionAnalyticsReportItemDto[]>(
      `/teacher/grading/reports/exams/${examId}/questions-analytics`,
    )
  },

  async getExamStudentScores(
    examId: string,
    params: { studentQuery?: string; uiPage?: number; size?: number } = {},
  ): Promise<NormalizedPage<StudentExamScoreReportItemDto>> {
    const { page, size } = toBackendPageParams(params.uiPage ?? 1, params.size ?? 20)
    const raw = await http.get<BackendPageResponse<StudentExamScoreReportItemDto>>(
      `/teacher/grading/reports/exams/${examId}/students`,
      {
        studentQuery: params.studentQuery?.trim() || undefined,
        page,
        size,
      },
    )
    return normalizePage(raw, params.uiPage ?? 1, size)
  },

  getExamStudentAttempts(examId: string, studentId: string) {
    return http.get<StudentAttemptReportDetailDto[]>(
      `/teacher/grading/reports/exams/${examId}/students/${studentId}/attempts`,
    )
  },

  /* Teacher Profile & Quotas */
  getMyProfile() {
    return http.get<TeacherProfileDto>('/teacher/profile')
  },

  getMyQuotas() {
    return http.get<TeacherQuotaUsageDto>('/teacher/quotas')
  },

  updateMyProfile(payload: { displayName: string; subject: string; bio?: string | null }) {
    return http.put<TeacherProfileDto>('/teacher/profile', payload)
  },
}
