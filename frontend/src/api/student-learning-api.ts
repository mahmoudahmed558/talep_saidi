import { API_BASE_URL } from './config'
import { http } from './http'
import type { GradeLevel, LessonDeliveryType } from './types'

/* ==================== 1. STUDENT DASHBOARD («ساحة الدار» — LRN-003 / FE-007) ==================== */

export interface StudentDashboardProfileDto {
  studentId: string
  fullName: string
  maskedPhone: string
  gradeLevel: GradeLevel | string | null
  governorate: string | null
}

export interface StudentDashboardStatsDto {
  activeCoursesCount: number
  completedCoursesCount: number
  totalPublishedLessonsCount: number
  completedLessonsCount: number
  totalWatchedSeconds: number
  overallProgressPercent: number
  availableAssessmentsCount: number
  upcomingExamsCount: number
  unreadNotificationsCount: number
}

export interface ResumeLessonCardDto {
  courseId: string
  courseTitle: string
  courseSlug: string
  teacherDisplayName: string
  lessonId: string
  lessonTitle: string
  lastPositionSec: number
  durationSec: number | null
  completionPercent: number
  lastActivityAt: string | null
}

export interface DashboardEnrolledCourseDto {
  enrollmentId: string
  courseId: string
  title: string
  slug: string
  gradeLevel: GradeLevel | string
  coverKey: string | null
  teacherId: string
  teacherDisplayName: string
  teacherSlug: string
  subject: string
  enrolledAt: string
  expiresAt: string | null
  totalLessons: number
  completedLessons: number
  inProgressLessons: number
  completionPercent: number
  resumeLessonId: string | null
  resumeLessonTitle: string | null
  resumePositionSec: number
  lastActivityAt: string | null
}

export type AssessmentKind = 'EXAM' | 'HOMEWORK'
export type ExamWindowState = 'UPCOMING' | 'OPEN' | 'CLOSED'
/** Must match backend `ExamResultPolicy` enum literals exactly (verified by contract test). */
export const EXAM_RESULT_POLICIES = ['IMMEDIATE', 'AFTER_CLOSE', 'MANUAL'] as const
export type ExamResultPolicy = (typeof EXAM_RESULT_POLICIES)[number]

export const EXAM_RESULT_POLICY_LABELS: Record<ExamResultPolicy, string> = {
  IMMEDIATE: 'فوري بعد التسليم (موصى به للتكليفات)',
  AFTER_CLOSE: 'بعد إغلاق نافذة الامتحان',
  MANUAL: 'إعلان يدوي من الأستاذ',
}

/** Must match backend `AnswerRevealPolicy` enum literals exactly. */
export const ANSWER_REVEAL_POLICIES = [
  'AFTER_EACH_ATTEMPT',
  'AFTER_ALL_ATTEMPTS',
  'AFTER_CLOSE',
  'AFTER_RELEASE',
  'NEVER',
] as const
export type AnswerRevealPolicy = (typeof ANSWER_REVEAL_POLICIES)[number]

export const ANSWER_REVEAL_POLICY_LABELS: Record<AnswerRevealPolicy, string> = {
  AFTER_EACH_ATTEMPT: 'بعد كل محاولة (عند إتاحة النتيجة)',
  AFTER_ALL_ATTEMPTS: 'بعد استنفاد جميع المحاولات أو الإغلاق (آمن للواجبات)',
  AFTER_CLOSE: 'بعد إغلاق نافذة الامتحان فقط (موصى به للامتحانات)',
  AFTER_RELEASE: 'بعد إعلان النتائج يدويًا من الأستاذ فقط',
  NEVER: 'لا يُكشف نموذج الإجابة للطلاب أبدًا',
}

/** Must match backend `ScoreAggregationPolicy` enum literals exactly. */
export const SCORE_AGGREGATION_POLICIES = [
  'FIRST_ATTEMPT',
  'HIGHEST_SCORE',
  'LATEST_ATTEMPT',
] as const
export type ScoreAggregationPolicy = (typeof SCORE_AGGREGATION_POLICIES)[number]

export const SCORE_AGGREGATION_POLICY_LABELS: Record<ScoreAggregationPolicy, string> = {
  FIRST_ATTEMPT: 'المحاولة الأولى (الافتراضي للامتحانات)',
  HIGHEST_SCORE: 'أعلى درجة محققة (الافتراضي للواجبات)',
  LATEST_ATTEMPT: 'آخر محاولة مُسلّمة',
}

export interface DashboardAssessmentCardDto {
  examId: string
  courseId: string
  courseTitle: string
  lessonId: string | null
  lessonTitle?: string | null
  kind: AssessmentKind
  title: string
  startsAt: string | null
  endsAt: string | null
  durationMin: number | null
  totalMarks: number
  maxAttempts: number
  attemptsUsed: number
  scoreAggregationPolicy?: ScoreAggregationPolicy | string
  answerRevealPolicy?: AnswerRevealPolicy | string
  activeAttemptId: string | null
  activeAttemptDeadlineAt: string | null
}

export interface RecentAttemptResultCardDto {
  attemptId: string
  examId: string
  examTitle: string
  kind: AssessmentKind
  courseId: string
  courseTitle: string
  attemptNo: number
  maxAttempts?: number
  status: 'IN_PROGRESS' | 'SUBMITTED' | 'PENDING_MANUAL' | 'GRADED' | string
  resultPolicy: ExamResultPolicy | string
  answerRevealPolicy?: AnswerRevealPolicy | string
  scoreAggregationPolicy?: ScoreAggregationPolicy | string
  submittedAt: string
  totalMarks: number
  scoreReleased: boolean
  finalScore: number | null
}

export interface DashboardRecentNotificationDto {
  id: number
  type: string
  title: string
  body: string
  read: boolean
  createdAt: string
}

export interface StudentDashboardDto {
  profile: StudentDashboardProfileDto
  stats: StudentDashboardStatsDto
  resumeLesson: ResumeLessonCardDto | null
  courses: DashboardEnrolledCourseDto[]
  availableAssessments: DashboardAssessmentCardDto[]
  upcomingExams: DashboardAssessmentCardDto[]
  recentAttempts: RecentAttemptResultCardDto[]
  recentNotifications: DashboardRecentNotificationDto[]
}

/* ==================== 2. ENROLLMENTS & ATOMIC CODE REDEMPTION («حصصي» — ENR-003) ==================== */

export type EnrollmentStatus = 'ACTIVE' | 'SUSPENDED' | 'EXPIRED' | 'REVOKED'

export interface StudentEnrollmentDto {
  id: string
  courseId: string
  courseTitle: string
  courseSlug: string
  courseCoverKey: string | null
  courseGradeLevel: GradeLevel | string
  teacherId: string
  teacherName: string
  source: string
  status: EnrollmentStatus
  startsAt: string
  expiresAt: string | null
  active: boolean
  createdAt: string
}

export interface RedeemActivationCodeResponseDto {
  enrollmentId: string
  courseId: string
  courseTitle: string
  courseSlug: string
  teacherId: string
  teacherDisplayName: string
  status: EnrollmentStatus
  startsAt: string
  expiresAt: string | null
  idempotentReplay: boolean
}

/* ==================== 3. COURSE SYLLABUS, PROGRESS & ASSESSMENTS («مجلس المادة» — FE-005) ==================== */

export interface StudentSyllabusLessonDto {
  id: string
  title: string
  deliveryType?: LessonDeliveryType
  thumbnailKey?: string | null
  durationSec: number | null
  freePreview: boolean
  sortOrder: number
  locked: boolean
}

export interface StudentSyllabusSectionDto {
  id: string
  title: string
  sortOrder: number
  lessons: StudentSyllabusLessonDto[]
}

export interface StudentCourseSyllabusDto {
  courseId: string
  title: string
  slug: string
  description: string | null
  gradeLevel: GradeLevel | string
  coverKey: string | null
  teacherId: string
  teacherName: string
  teacherSubject: string
  enrolled: boolean
  enrollmentExpiresAt: string | null
  sections: StudentSyllabusSectionDto[]
}

export type LessonProgressStatus = 'NOT_STARTED' | 'IN_PROGRESS' | 'COMPLETED'

export interface LessonProgressDto {
  lessonId: string
  courseId?: string
  status: LessonProgressStatus
  lastPositionSec: number
  watchedSec: number
  durationSec: number | null
  completionPercent: number
  viewsUsed: number
  maxViews: number | null
  completed: boolean
  completedAt: string | null
  lastActivityAt: string | null
}

export interface CourseProgressSummaryDto {
  studentId: string
  courseId: string
  courseTitle: string
  totalLessons: number
  completedLessons: number
  inProgressLessons: number
  notStartedLessons: number
  courseCompletionPercent: number
  resumeLessonId: string | null
  lastActivityAt: string | null
  lessons: LessonProgressDto[]
}

export interface StudentAssessmentDto {
  id: string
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
  answersVisibleAfterSubmission: boolean
  shuffleQuestions: boolean
  shuffleOptions?: boolean
  totalMarks: number
  windowState: ExamWindowState
}

/* ==================== 4. PROTECTED LESSON PLAYER & ATTACHMENTS («مجلس الشرح» — LRN-002 / MED-007 / MED-008) ==================== */

export interface StudentAttachmentDto {
  id: string
  lessonId: string
  fileName: string
  contentType: string
  sizeBytes: number
  downloadUrl: string | null
}

export interface StudentLessonDetailDto {
  id: string
  courseId: string
  sectionId: string
  title: string
  description: string | null
  deliveryType?: LessonDeliveryType
  contentText?: string | null
  thumbnailKey?: string | null
  durationSec: number | null
  freePreview: boolean
  sortOrder: number
  videoAssetId: string | null
  hasFullAccess: boolean
  attachments: StudentAttachmentDto[]
}

export interface VideoWatermarkDto {
  displayText: string
  studentName: string
  maskedPhone: string
  viewerRef: string
  sessionId: string
  serverTimestamp: string
  intervalSeconds: number
  signature: string
  deterrenceNotice: string | null
}

export interface AuthorizedLessonPlaybackDto {
  lessonId: string
  courseId: string
  videoAssetId: string
  providerName: string
  hlsUrl: string
  expiresAt: string
  ttlSeconds: number
  durationSec: number | null
  freePreview: boolean
  perSegmentUserIdentityEnforced: boolean
  watermark: VideoWatermarkDto | null
}

export interface LessonHeartbeatPayload {
  positionSec: number
  deltaSec: number
  startSession: boolean
  clientTimestamp?: string
}

export interface UpdateLessonProgressPayload {
  lastPositionSec: number
  watchedDeltaSec: number
  markCompleted?: boolean
}

export interface AttachmentDownloadTicketDto {
  attachmentId: string
  lessonId: string
  courseId: string
  fileName: string
  contentType: string
  sizeBytes: number
  downloadUrl: string
  expiresAt: string
  ttlSeconds: number
}

export function resolveSignedDownloadUrl(downloadUrl: string): string {
  if (/^https?:\/\//i.test(downloadUrl)) return downloadUrl
  return `${API_BASE_URL}${downloadUrl.startsWith('/') ? '' : '/'}${downloadUrl}`
}

export const studentLearningApi = {
  getDashboard(coursesLimit = 50) {
    return http.get<StudentDashboardDto>('/student/dashboard', { coursesLimit })
  },

  listEnrollments() {
    return http.get<StudentEnrollmentDto[]>('/student/enrollments')
  },

  redeemActivationCode(code: string) {
    return http.post<RedeemActivationCodeResponseDto>('/student/activation-codes/redeem', {
      code: code.trim(),
    })
  },

  getCourseSyllabus(courseId: string) {
    return http.get<StudentCourseSyllabusDto>(`/courses/${courseId}/syllabus`)
  },

  getCourseProgress(courseId: string) {
    return http.get<CourseProgressSummaryDto>(`/student/courses/${courseId}/progress`)
  },

  listCourseAssessments(courseId: string, kind?: AssessmentKind) {
    return http.get<StudentAssessmentDto[]>(`/student/courses/${courseId}/assessments`, {
      kind: kind || undefined,
    })
  },

  listLessonHomeworks(courseId: string, lessonId: string) {
    return http.get<StudentAssessmentDto[]>(`/student/courses/${courseId}/lessons/${lessonId}/homeworks`)
  },

  getLessonDetail(courseId: string, lessonId: string) {
    return http.get<StudentLessonDetailDto>(`/student/courses/${courseId}/lessons/${lessonId}`)
  },

  getLessonProgress(courseId: string, lessonId: string) {
    return http.get<LessonProgressDto>(`/student/courses/${courseId}/lessons/${lessonId}/progress`)
  },

  authorizePlayback(courseId: string, lessonId: string) {
    return http.post<AuthorizedLessonPlaybackDto>(
      `/student/courses/${courseId}/lessons/${lessonId}/playback`,
      {},
    )
  },

  getWatermark(courseId: string, lessonId: string) {
    return http.get<VideoWatermarkDto>(`/student/courses/${courseId}/lessons/${lessonId}/watermark`)
  },

  sendHeartbeat(courseId: string, lessonId: string, payload: LessonHeartbeatPayload) {
    return http.post<LessonProgressDto>(
      `/student/courses/${courseId}/lessons/${lessonId}/heartbeat`,
      {
        positionSec: Math.max(0, Math.floor(payload.positionSec)),
        deltaSec: Math.max(0, Math.min(60, Math.floor(payload.deltaSec))),
        startSession: Boolean(payload.startSession),
        clientTimestamp: payload.clientTimestamp ?? new Date().toISOString(),
      },
    )
  },

  updateProgress(courseId: string, lessonId: string, payload: UpdateLessonProgressPayload) {
    return http.put<LessonProgressDto>(
      `/student/courses/${courseId}/lessons/${lessonId}/progress`,
      {
        lastPositionSec: Math.max(0, Math.floor(payload.lastPositionSec)),
        watchedDeltaSec: Math.max(0, Math.floor(payload.watchedDeltaSec)),
        markCompleted: payload.markCompleted ?? false,
      },
    )
  },

  mintAttachmentTicket(courseId: string, lessonId: string, attachmentId: string) {
    return http.post<AttachmentDownloadTicketDto>(
      `/student/courses/${courseId}/lessons/${lessonId}/attachments/${attachmentId}/ticket`,
      {},
    )
  },
}
