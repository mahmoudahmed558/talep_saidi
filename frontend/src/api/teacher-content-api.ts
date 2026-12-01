import { http } from './http'
import type { QuestionType } from './student-assessments-api'
import type {
  AnswerRevealPolicy,
  AssessmentKind,
  AttachmentDownloadTicketDto,
  ExamResultPolicy,
  ExamWindowState,
  ScoreAggregationPolicy,
} from './student-learning-api'
import {
  normalizePage,
  toBackendPageParams,
  type BackendPageResponse,
  type GradeLevel,
  type LessonDeliveryType,
  type NormalizedPage,
  type PublishStatus,
  type SpringDataPage,
  type StaffPermission,
} from './types'

/* ==================== 1. TEACHER & MODERATOR DASHBOARD («ديوان الأستاذ» — TEN-008) ==================== */

export interface TeacherQuotaUsageDto {
  teacherId: string
  maxStudents: number
  usedStudents: number
  maxStaff: number
  usedStaff: number
  maxVideoAssets: number
  usedVideoAssets: number
  maxVideoMinutes: number
  usedVideoSeconds: number
}

export interface TeacherDashboardDto {
  space: {
    teacherId: string
    displayName: string
    slug: string
    subject: string
    status: string
  }
  caller: {
    userId: string
    role: string
    isOwner: boolean
    permissions: StaffPermission[]
    unreadNotificationsCount: number
  }
  counts: {
    totalCourses: number
    publishedCourses: number
    draftCourses: number
    pendingReviewCourses: number
    publishedLessons: number
    pendingReviewLessons: number
    publishedAssessments: number
    pendingReviewAssessments: number
    pendingReviewItemsTotal: number
    activeStudents: number
    pendingManualGradingAttempts: number
    activeStaffMembers: number
  }
  quotas: TeacherQuotaUsageDto
  recentCourses: Array<{
    courseId: string
    title: string
    slug: string
    gradeLevel: GradeLevel | string
    status: PublishStatus
    priceMinor: number
    updatedAt: string
  }>
  recentPendingReviews: Array<{
    entityType: string
    entityId: string
    title: string
    submittedBy: string
    submittedByName: string
    submittedAt: string
    parentId: string | null
    parentTitle: string | null
  }>
}

/* ==================== 2. COURSES, SECTIONS, LESSONS & MEDIA (CAT-001..008 / MED-003) ==================== */

export interface TeacherCourseDto {
  id: string
  teacherId: string
  subject: string
  title: string
  slug: string
  description: string | null
  gradeLevel: GradeLevel
  coverKey: string | null
  priceMinor: number
  currency: string
  status: PublishStatus
  createdBy: string
  approvedBy: string | null
  reviewNote: string | null
  publishedAt: string | null
  createdAt: string
  updatedAt: string
  version: number
}

export interface CreateCoursePayload {
  title: string
  slug?: string
  description?: string
  gradeLevel: GradeLevel
  coverKey?: string
  priceMinor: number
  currency?: string
}

export interface UpdateCoursePayload extends CreateCoursePayload {
  version?: number
}

export interface CourseSectionDto {
  id: string
  courseId: string
  title: string
  sortOrder: number
  hidden: boolean
  createdAt: string
}

export interface LessonAttachmentDto {
  id: string
  lessonId: string
  fileKey: string
  fileName: string
  contentType: string
  sizeBytes: number
  createdAt: string
}

export interface TeacherLessonDto {
  id: string
  courseId: string
  sectionId: string
  title: string
  description: string | null
  deliveryType?: LessonDeliveryType
  contentText?: string | null
  thumbnailKey?: string | null
  sortOrder: number
  freePreview: boolean
  maxViews: number | null
  videoAssetId: string | null
  videoStatus: 'UPLOADING' | 'PROCESSING' | 'READY' | 'FAILED' | 'CANCELED' | string | null
  videoDurationSec: number | null
  status: PublishStatus
  reviewNote: string | null
  attachments: LessonAttachmentDto[]
  createdAt: string
  updatedAt: string
  version: number
}

export interface CreateLessonPayload {
  title: string
  description?: string
  deliveryType?: LessonDeliveryType
  contentText?: string | null
  sortOrder?: number
  freePreview?: boolean
  maxViews?: number | null
  videoAssetId?: string | null
}

export interface UpdateLessonPayload {
  title?: string
  description?: string
  deliveryType?: LessonDeliveryType
  contentText?: string | null
  clearContentText?: boolean
  freePreview?: boolean
  maxViews?: number | null
  clearMaxViews?: boolean
  videoAssetId?: string | null
  clearVideoAsset?: boolean
  version?: number
}

export interface VideoUploadTicketDto {
  assetId: string
  provider: string
  providerVideoId: string
  uploadUrl: string
  protocol?: 'TUS' | 'DIRECT_PUT' | string
  expiresAt: string
  uploadHeaders: Record<string, string> | null
}

export interface TeacherVideoPreviewDto {
  assetId: string
  provider: string
  playbackUrl: string
  expiresAt: string
  durationSec: number | null
}

export interface VideoAssetDto {
  id: string
  teacherId: string
  provider: string
  providerVideoId: string
  title: string
  status: 'UPLOADING' | 'PROCESSING' | 'READY' | 'FAILED' | 'CANCELED' | string
  durationSec: number | null
  codec?: string | null
  sizeBytes?: number | null
  failureReason: string | null
  uploadedBy: string
  createdAt: string
  updatedAt: string
}

/* ==================== 3. LEARNING PATHS (CAT-004) ==================== */

export interface LearningPathCourseItemDto {
  courseId: string
  title: string
  slug: string
  gradeLevel: GradeLevel
  priceMinor: number
  currency: string
  status: PublishStatus
  sortOrder: number
}

export interface TeacherLearningPathDto {
  id: string
  teacherId: string
  title: string
  description: string | null
  status: PublishStatus
  createdBy: string
  courses: LearningPathCourseItemDto[]
  createdAt: string
  updatedAt: string
  version: number
}

/* ==================== 4. REVIEW INBOX & HISTORY (REV-001..003) ==================== */

export interface ReviewInboxItemDto {
  entityType: 'COURSE' | 'LESSON' | 'EXAM' | 'LEARNING_PATH' | string
  entityId: string
  title: string
  status: string
  submittedBy: string
  submittedByName: string
  submittedAt: string
  submissionNote: string | null
  parentId: string | null
  parentTitle: string | null
  updatedAt: string
}

export interface ReviewHistoryEntryDto {
  id: number
  entityType: string
  entityId: string
  action: string
  actorId: string
  actorName: string
  note: string | null
  createdAt: string
}

/* ==================== 5. QUESTION BANK & ASSESSMENTS (ASM-001..007) ==================== */

export type QuestionDifficulty = 'EASY' | 'MEDIUM' | 'HARD'
export type QuestionStatus = 'ACTIVE' | 'ARCHIVED'
export type ExplanationPolicy = 'AFTER_SUBMISSION' | 'AFTER_RESULTS_RELEASE' | 'NEVER'

export const DIFFICULTY_LABELS: Record<QuestionDifficulty, string> = {
  EASY: 'سهل',
  MEDIUM: 'متوسط',
  HARD: 'صعب',
}

export interface QuestionOptionDto {
  id?: number
  text: string
  correct: boolean
  sortOrder: number
}

export interface QuestionImageUploadDto {
  imageKey: string
  imageUrl: string
  contentType: string
  width: number
  height: number
  sizeBytes: number
}

export interface TeacherQuestionDto {
  id: string
  teacherId: string
  type: QuestionType
  prompt: string
  imageKey: string | null
  imageUrl?: string | null
  marks: number
  explanation: string | null
  explanationPolicy: ExplanationPolicy
  topic: string | null
  subject: string | null
  difficulty: QuestionDifficulty
  tags: string[]
  status: QuestionStatus
  version: number
  createdBy: string
  createdAt: string
  updatedAt: string
  options: QuestionOptionDto[]
  groupId?: string | null
  groupName?: string | null
}

export interface CreateQuestionPayload {
  type: QuestionType
  prompt: string
  imageKey?: string | null
  marks: number
  explanation?: string | null
  explanationPolicy?: ExplanationPolicy
  topic?: string | null
  subject?: string | null
  difficulty?: QuestionDifficulty
  tags?: string[]
  options?: Array<{ text: string; correct: boolean; sortOrder?: number }>
  groupId?: string | null
}

export interface TeacherQuestionGroupDto {
  id: string
  teacherId: string
  name: string
  tag: string | null
  topic: string | null
  defaultType: QuestionType
  defaultDifficulty: QuestionDifficulty
  defaultMarks: number
  status: QuestionStatus
  activeQuestionCount: number
  version: number
  createdBy: string
  createdAt: string
  updatedAt: string
}

export interface CreateQuestionGroupPayload {
  name: string
  tag?: string | null
  topic?: string | null
  defaultType: QuestionType
  defaultDifficulty?: QuestionDifficulty
  defaultMarks?: number
}

export interface UpdateQuestionGroupPayload {
  name: string
  tag?: string | null
  topic?: string | null
  defaultType: QuestionType
  defaultDifficulty?: QuestionDifficulty
  defaultMarks?: number
  expectedVersion?: number
}

export interface BatchQuestionItemPayload {
  type?: QuestionType | null
  prompt: string
  imageKey?: string | null
  marks?: number | null
  explanation?: string | null
  explanationPolicy?: ExplanationPolicy
  topic?: string | null
  subject?: string | null
  difficulty?: QuestionDifficulty | null
  tags?: string[]
  options?: Array<{ text: string; correct: boolean; sortOrder?: number }>
}

export interface BatchCreateQuestionsPayload {
  idempotencyKey?: string
  existingGroupId?: string | null
  newGroup?: CreateQuestionGroupPayload | null
  defaultType?: QuestionType
  defaultDifficulty?: QuestionDifficulty
  defaultMarks?: number
  defaultTopic?: string | null
  defaultTags?: string[]
  items: BatchQuestionItemPayload[]
}

export interface BatchCreateQuestionsResponseDto {
  idempotentReplay: boolean
  idempotencyKey: string | null
  group: TeacherQuestionGroupDto | null
  questions: TeacherQuestionDto[]
}

export interface ExtractionCapabilitiesDto {
  visionConfigured: boolean
  textFallbackSupported: boolean
  pdfTextExtractionSupported: boolean
  maxFiles: number
  maxTotalBytes: number
  maxPdfPages: number
  maxQuestionsPerBatch: number
  extractionsPerTeacherPerHour: number
  supportedMimeTypes: string[]
}

export interface ExtractedQuestionDraftDto {
  index: number
  stem: string
  choices: string[]
  questionType: QuestionType
  suggestedCorrectIndices: number[] | null
  suggestedAnswer: string | null
  explanation: string | null
  pageNumber: number | null
  sourceFileName: string | null
  confidence: number
  containsMathOrEquation: boolean
  requiresHumanReview: boolean
  warnings: string[]
}

export interface ExtractionResultDto {
  providerUsed: string
  visionConfigured: boolean
  fallbackUsed: boolean
  processedFiles: number
  totalPagesInspected: number
  globalWarnings: string[]
  items: ExtractedQuestionDraftDto[]
}

export interface TeacherAssessmentDto {
  id: string
  teacherId: string
  courseId: string
  courseTitle?: string | null
  lessonId: string | null
  lessonTitle?: string | null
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
  questionCount?: number
  totalMarks: number
  status: PublishStatus
  windowState: ExamWindowState
  resultsReleasedAt: string | null
  createdBy: string
  approvedBy: string | null
  reviewNote: string | null
  version: number
  createdAt: string
  updatedAt: string
}

export interface TeacherExamQuestionDto {
  id: number
  examId: string
  sourceQuestionId: string | null
  type: QuestionType
  text: string
  imageKey: string | null
  imageUrl?: string | null
  marks: number
  explanation: string | null
  sortOrder: number
  options: Array<{ id: number; text: string; correct: boolean; sortOrder: number }>
}

export interface CreateHomeworkPayload {
  courseId: string
  lessonId: string
  title: string
  instructions?: string
  startsAt?: string | null
  dueAt?: string | null
  durationMin?: number | null
  maxAttempts?: number
  resultPolicy?: ExamResultPolicy
  answerRevealPolicy?: AnswerRevealPolicy
  scoreAggregationPolicy?: ScoreAggregationPolicy
  shuffleQuestions?: boolean
  shuffleOptions?: boolean
}

export interface CreateExamPayload {
  courseId: string
  lessonId?: string | null
  title: string
  instructions?: string
  startsAt: string
  endsAt: string
  durationMin: number
  maxAttempts?: number
  resultPolicy?: ExamResultPolicy
  answerRevealPolicy?: AnswerRevealPolicy
  scoreAggregationPolicy?: ScoreAggregationPolicy
  shuffleQuestions?: boolean
  shuffleOptions?: boolean
}

export interface UpdateAssessmentPayload {
  lessonId?: string | null
  title: string
  instructions?: string | null
  startsAt?: string | null
  endsAt?: string | null
  durationMin?: number | null
  maxAttempts?: number
  resultPolicy?: ExamResultPolicy
  answerRevealPolicy?: AnswerRevealPolicy
  scoreAggregationPolicy?: ScoreAggregationPolicy
  shuffleQuestions?: boolean
  shuffleOptions?: boolean
  expectedVersion?: number
}

export const teacherContentApi = {
  /* Dashboard */
  getDashboard() {
    return http.get<TeacherDashboardDto>('/teacher/dashboard')
  },

  /* Courses */
  async listCourses(params: { status?: PublishStatus | ''; gradeLevel?: GradeLevel | ''; uiPage?: number; size?: number } = {}): Promise<NormalizedPage<TeacherCourseDto>> {
    const { page, size } = toBackendPageParams(params.uiPage ?? 1, params.size ?? 20)
    const raw = await http.get<SpringDataPage<TeacherCourseDto>>('/teacher/courses', {
      status: params.status || undefined,
      gradeLevel: params.gradeLevel || undefined,
      page,
      size,
    })
    return normalizePage(raw, params.uiPage ?? 1, size)
  },

  getCourse(courseId: string) {
    return http.get<TeacherCourseDto>(`/teacher/courses/${courseId}`)
  },

  createCourse(payload: CreateCoursePayload) {
    return http.post<TeacherCourseDto>('/teacher/courses', {
      ...payload,
      currency: payload.currency ?? 'EGP',
    })
  },

  updateCourse(courseId: string, payload: UpdateCoursePayload) {
    return http.put<TeacherCourseDto>(`/teacher/courses/${courseId}`, {
      ...payload,
      currency: payload.currency ?? 'EGP',
    })
  },

  submitCourse(courseId: string, note?: string) {
    return http.post<TeacherCourseDto>(`/teacher/courses/${courseId}/submit`, note ? { note } : {})
  },

  approveCourse(courseId: string, note?: string) {
    return http.post<TeacherCourseDto>(`/teacher/courses/${courseId}/approve`, note ? { note } : {})
  },

  rejectCourse(courseId: string, note: string) {
    return http.post<TeacherCourseDto>(`/teacher/courses/${courseId}/reject`, { note })
  },

  publishCourse(courseId: string) {
    return http.post<TeacherCourseDto>(`/teacher/courses/${courseId}/publish`, {})
  },

  directPublishCourse(courseId: string, note?: string) {
    return http.post<TeacherCourseDto>(
      `/teacher/courses/${courseId}/direct-publish`,
      note ? { note } : {},
    )
  },

  uploadCourseCover(courseId: string, file: File) {
    const fd = new FormData()
    fd.append('file', file)
    return http.post<TeacherCourseDto>(`/teacher/courses/${courseId}/cover`, fd)
  },

  archiveCourse(courseId: string) {
    return http.patch<TeacherCourseDto>(`/teacher/courses/${courseId}/archive`, {})
  },

  restoreCourse(courseId: string) {
    return http.patch<TeacherCourseDto>(`/teacher/courses/${courseId}/restore`, {})
  },

  /* Sections */
  listSections(courseId: string) {
    return http.get<CourseSectionDto[]>(`/teacher/courses/${courseId}/sections`)
  },

  createSection(courseId: string, title: string, sortOrder?: number) {
    return http.post<CourseSectionDto>(`/teacher/courses/${courseId}/sections`, { title, sortOrder })
  },

  renameSection(courseId: string, sectionId: string, title: string) {
    return http.put<CourseSectionDto>(`/teacher/courses/${courseId}/sections/${sectionId}`, { title })
  },

  reorderSections(courseId: string, sectionIds: string[]) {
    return http.put<CourseSectionDto[]>(`/teacher/courses/${courseId}/sections/reorder`, { sectionIds })
  },

  toggleSectionVisibility(courseId: string, sectionId: string, hidden: boolean) {
    return http.patch<CourseSectionDto>(
      `/teacher/courses/${courseId}/sections/${sectionId}/${hidden ? 'hide' : 'unhide'}`,
      {},
    )
  },

  /* Lessons & Attachments */
  listLessons(courseId: string, sectionId?: string) {
    return http.get<TeacherLessonDto[]>(`/teacher/courses/${courseId}/lessons`, {
      sectionId: sectionId || undefined,
    })
  },

  createLesson(courseId: string, sectionId: string, payload: CreateLessonPayload) {
    return http.post<TeacherLessonDto>(
      `/teacher/courses/${courseId}/sections/${sectionId}/lessons`,
      payload,
    )
  },

  updateLesson(courseId: string, lessonId: string, payload: UpdateLessonPayload) {
    return http.put<TeacherLessonDto>(`/teacher/courses/${courseId}/lessons/${lessonId}`, payload)
  },

  reorderLessons(courseId: string, sectionId: string, lessonIds: string[]) {
    return http.put<TeacherLessonDto[]>(
      `/teacher/courses/${courseId}/sections/${sectionId}/lessons/reorder`,
      { lessonIds },
    )
  },

  addLessonAttachment(
    courseId: string,
    lessonId: string,
    payload: { fileKey: string; fileName: string; contentType: string; sizeBytes: number },
  ) {
    return http.post<LessonAttachmentDto>(
      `/teacher/courses/${courseId}/lessons/${lessonId}/attachments`,
      payload,
    )
  },

  uploadLessonPdfAttachment(courseId: string, lessonId: string, file: File, title?: string) {
    const fd = new FormData()
    fd.append('file', file)
    return http.post<LessonAttachmentDto>(
      `/teacher/courses/${courseId}/lessons/${lessonId}/attachments/upload`,
      fd,
      { query: { title: title?.trim() || undefined } },
    )
  },

  mintTeacherAttachmentTicket(courseId: string, lessonId: string, attachmentId: string) {
    return http.post<AttachmentDownloadTicketDto>(
      `/teacher/courses/${courseId}/lessons/${lessonId}/attachments/${attachmentId}/ticket`,
      {},
    )
  },

  uploadLessonThumbnail(courseId: string, lessonId: string, file: File) {
    const fd = new FormData()
    fd.append('file', file)
    return http.post<TeacherLessonDto>(
      `/teacher/courses/${courseId}/lessons/${lessonId}/thumbnail`,
      fd,
    )
  },

  removeLessonAttachment(courseId: string, lessonId: string, attachmentId: string) {
    return http.del<void>(`/teacher/courses/${courseId}/lessons/${lessonId}/attachments/${attachmentId}`)
  },

  submitLesson(courseId: string, lessonId: string, note?: string) {
    return http.post<TeacherLessonDto>(
      `/teacher/courses/${courseId}/lessons/${lessonId}/submit`,
      note ? { note } : {},
    )
  },

  approveLesson(courseId: string, lessonId: string, note?: string) {
    return http.post<TeacherLessonDto>(
      `/teacher/courses/${courseId}/lessons/${lessonId}/approve`,
      note ? { note } : {},
    )
  },

  rejectLesson(courseId: string, lessonId: string, note: string) {
    return http.post<TeacherLessonDto>(`/teacher/courses/${courseId}/lessons/${lessonId}/reject`, {
      note,
    })
  },

  publishLesson(courseId: string, lessonId: string) {
    return http.post<TeacherLessonDto>(`/teacher/courses/${courseId}/lessons/${lessonId}/publish`, {})
  },

  directPublishLesson(courseId: string, lessonId: string, note?: string) {
    return http.post<TeacherLessonDto>(
      `/teacher/courses/${courseId}/lessons/${lessonId}/direct-publish`,
      note ? { note } : {},
    )
  },

  softDeleteLesson(courseId: string, lessonId: string) {
    return http.del<TeacherLessonDto>(`/teacher/courses/${courseId}/lessons/${lessonId}`)
  },

  /* Direct Video Upload (`MED-003` / Wave 04 `ISS-05B`) */
  requestVideoUploadTicket(title: string, expectedSizeBytes?: number) {
    return http.post<VideoUploadTicketDto>('/teacher/videos/uploads', {
      title,
      expectedSizeBytes: expectedSizeBytes || 50_000_000,
    })
  },

  retryVideoUpload(assetId: string, expectedSizeBytes?: number) {
    return http.post<VideoUploadTicketDto>(
      `/teacher/videos/${assetId}/retry-upload`,
      {},
      { query: { expectedSizeBytes } },
    )
  },

  cancelVideoUpload(assetId: string) {
    return http.post<VideoAssetDto>(`/teacher/videos/${assetId}/cancel-upload`, {})
  },

  previewVideo(assetId: string) {
    return http.post<TeacherVideoPreviewDto>(`/teacher/videos/${assetId}/preview-playback`, {})
  },

  async listVideos(uiPage = 1, pageSize = 30): Promise<NormalizedPage<VideoAssetDto>> {
    const { page, size } = toBackendPageParams(uiPage, pageSize)
    const raw = await http.get<SpringDataPage<VideoAssetDto>>('/teacher/videos', { page, size })
    return normalizePage(raw, uiPage, size)
  },

  /* Learning Paths */
  async listLearningPaths(params: { status?: PublishStatus | ''; uiPage?: number; size?: number } = {}): Promise<NormalizedPage<TeacherLearningPathDto>> {
    const { page, size } = toBackendPageParams(params.uiPage ?? 1, params.size ?? 20)
    const raw = await http.get<SpringDataPage<TeacherLearningPathDto>>('/teacher/learning-paths', {
      status: params.status || undefined,
      page,
      size,
    })
    return normalizePage(raw, params.uiPage ?? 1, size)
  },

  createLearningPath(payload: { title: string; description?: string }) {
    return http.post<TeacherLearningPathDto>('/teacher/learning-paths', payload)
  },

  addCourseToPath(pathId: string, courseId: string) {
    return http.post<TeacherLearningPathDto>(`/teacher/learning-paths/${pathId}/courses`, { courseId })
  },

  removeCourseFromPath(pathId: string, courseId: string) {
    return http.del<TeacherLearningPathDto>(`/teacher/learning-paths/${pathId}/courses/${courseId}`)
  },

  reorderPathCourses(pathId: string, orderedCourseIds: string[]) {
    return http.put<TeacherLearningPathDto>(`/teacher/learning-paths/${pathId}/courses/reorder`, {
      orderedCourseIds,
    })
  },

  submitLearningPath(pathId: string, note?: string) {
    return http.post<TeacherLearningPathDto>(
      `/teacher/learning-paths/${pathId}/submit`,
      note ? { note } : {},
    )
  },

  approveLearningPath(pathId: string, note?: string) {
    return http.post<TeacherLearningPathDto>(
      `/teacher/learning-paths/${pathId}/approve`,
      note ? { note } : {},
    )
  },

  rejectLearningPath(pathId: string, note: string) {
    return http.post<TeacherLearningPathDto>(`/teacher/learning-paths/${pathId}/reject`, { note })
  },

  publishLearningPath(pathId: string) {
    return http.patch<TeacherLearningPathDto>(`/teacher/learning-paths/${pathId}/publish`, {})
  },

  directPublishLearningPath(pathId: string, note?: string) {
    return http.post<TeacherLearningPathDto>(
      `/teacher/learning-paths/${pathId}/direct-publish`,
      note ? { note } : {},
    )
  },

  archiveLearningPath(pathId: string) {
    return http.patch<TeacherLearningPathDto>(`/teacher/learning-paths/${pathId}/archive`, {})
  },

  /* Review Inbox & History (`REV-002`, `REV-003`) */
  async getReviewInbox(params: { entityType?: string; uiPage?: number; size?: number } = {}): Promise<NormalizedPage<ReviewInboxItemDto>> {
    const { page, size } = toBackendPageParams(params.uiPage ?? 1, params.size ?? 20)
    const raw = await http.get<BackendPageResponse<ReviewInboxItemDto>>('/teacher/reviews/inbox', {
      entityType: params.entityType || undefined,
      page,
      size,
    })
    return normalizePage(raw, params.uiPage ?? 1, size)
  },

  getReviewHistory(entityType: string, entityId: string) {
    return http.get<ReviewHistoryEntryDto[]>(
      `/teacher/reviews/entities/${encodeURIComponent(entityType)}/${entityId}/history`,
    )
  },

  /* Question Bank & Question Groups (`ASM-001`, `ASM-002`, Wave 06 `ISS-06`) */
  async listQuestions(params: {
    type?: QuestionType | ''
    difficulty?: QuestionDifficulty | ''
    status?: QuestionStatus | ''
    topic?: string
    q?: string
    groupId?: string | ''
    uiPage?: number
    size?: number
  } = {}): Promise<NormalizedPage<TeacherQuestionDto>> {
    const { page, size } = toBackendPageParams(params.uiPage ?? 1, params.size ?? 20)
    const raw = await http.get<BackendPageResponse<TeacherQuestionDto>>('/teacher/questions', {
      type: params.type || undefined,
      difficulty: params.difficulty || undefined,
      status: params.status || undefined,
      topic: params.topic?.trim() || undefined,
      q: params.q?.trim() || undefined,
      groupId: params.groupId || undefined,
      page,
      size,
    })
    return normalizePage(raw, params.uiPage ?? 1, size)
  },

  async listQuestionGroups(params: {
    status?: QuestionStatus | ''
    tag?: string
    q?: string
    uiPage?: number
    size?: number
  } = {}): Promise<NormalizedPage<TeacherQuestionGroupDto>> {
    const { page, size } = toBackendPageParams(params.uiPage ?? 1, params.size ?? 20)
    const raw = await http.get<BackendPageResponse<TeacherQuestionGroupDto>>('/teacher/question-groups', {
      status: params.status || undefined,
      tag: params.tag?.trim() || undefined,
      q: params.q?.trim() || undefined,
      page,
      size,
    })
    return normalizePage(raw, params.uiPage ?? 1, size)
  },

  getQuestionGroup(groupId: string) {
    return http.get<TeacherQuestionGroupDto>(`/teacher/question-groups/${groupId}`)
  },

  createQuestionGroup(payload: CreateQuestionGroupPayload) {
    return http.post<TeacherQuestionGroupDto>('/teacher/question-groups', payload)
  },

  updateQuestionGroup(groupId: string, payload: UpdateQuestionGroupPayload) {
    return http.put<TeacherQuestionGroupDto>(`/teacher/question-groups/${groupId}`, payload)
  },

  archiveQuestionGroup(groupId: string, archiveQuestions = false) {
    return http.patch<TeacherQuestionGroupDto>(
      `/teacher/question-groups/${groupId}/archive`,
      {},
      { query: { archiveQuestions } },
    )
  },

  restoreQuestionGroup(groupId: string) {
    return http.patch<TeacherQuestionGroupDto>(`/teacher/question-groups/${groupId}/restore`, {})
  },

  getExtractionCapabilities() {
    return http.get<ExtractionCapabilitiesDto>('/teacher/questions/extract/capabilities')
  },

  extractQuestionsToStaging(params: {
    files?: File[]
    rawText?: string
    preferredType?: QuestionType | ''
  }) {
    const fd = new FormData()
    if (params.files && params.files.length > 0) {
      for (const file of params.files) {
        fd.append('files', file)
      }
    }
    if (params.rawText && params.rawText.trim()) {
      fd.append('rawText', params.rawText)
    }
    if (params.preferredType) {
      fd.append('preferredType', params.preferredType)
    }
    return http.post<ExtractionResultDto>('/teacher/questions/extract', fd)
  },

  batchCreateQuestions(payload: BatchCreateQuestionsPayload, idempotencyKey?: string) {
    const key = idempotencyKey || payload.idempotencyKey
    return http.post<BatchCreateQuestionsResponseDto>(
      '/teacher/questions/batch',
      payload,
      key ? { headers: { 'Idempotency-Key': key } } : undefined,
    )
  },

  createQuestion(payload: CreateQuestionPayload) {
    return http.post<TeacherQuestionDto>('/teacher/questions', payload)
  },

  uploadQuestionImage(file: File) {
    const fd = new FormData()
    fd.append('file', file)
    return http.post<QuestionImageUploadDto>('/teacher/questions/images', fd)
  },

  archiveQuestion(questionId: string) {
    return http.patch<TeacherQuestionDto>(`/teacher/questions/${questionId}/archive`, {})
  },

  restoreQuestion(questionId: string) {
    return http.patch<TeacherQuestionDto>(`/teacher/questions/${questionId}/restore`, {})
  },

  /* Teacher Assessments (`ASM-003`..`ASM-007`) */
  async listAssessments(params: {
    courseId?: string
    lessonId?: string
    kind?: AssessmentKind | ''
    status?: PublishStatus | ''
    uiPage?: number
    size?: number
  } = {}): Promise<NormalizedPage<TeacherAssessmentDto>> {
    const { page, size } = toBackendPageParams(params.uiPage ?? 1, params.size ?? 20)
    const raw = await http.get<BackendPageResponse<TeacherAssessmentDto>>('/teacher/assessments', {
      courseId: params.courseId || undefined,
      lessonId: params.lessonId || undefined,
      kind: params.kind || undefined,
      status: params.status || undefined,
      page,
      size,
    })
    return normalizePage(raw, params.uiPage ?? 1, size)
  },

  getAssessment(assessmentId: string) {
    return http.get<TeacherAssessmentDto>(`/teacher/assessments/${assessmentId}`)
  },

  createHomework(payload: CreateHomeworkPayload) {
    return http.post<TeacherAssessmentDto>('/teacher/assessments/homeworks', payload)
  },

  createExam(payload: CreateExamPayload) {
    return http.post<TeacherAssessmentDto>('/teacher/assessments/exams', payload)
  },

  updateAssessment(assessmentId: string, payload: UpdateAssessmentPayload) {
    return http.put<TeacherAssessmentDto>(`/teacher/assessments/${assessmentId}`, payload)
  },

  listExamQuestions(assessmentId: string) {
    return http.get<TeacherExamQuestionDto[]>(`/teacher/assessments/${assessmentId}/questions`)
  },

  addQuestionToExam(assessmentId: string, questionId: string, overrideMarks?: number) {
    return http.post<TeacherExamQuestionDto>(`/teacher/assessments/${assessmentId}/questions`, {
      questionId,
      overrideMarks: overrideMarks || undefined,
    })
  },

  batchAddQuestionsToExam(
    assessmentId: string,
    questions: Array<{ questionId: string; overrideMarks?: number; sortOrder?: number }>,
  ) {
    return http.post<TeacherExamQuestionDto[]>(`/teacher/assessments/${assessmentId}/questions/batch`, {
      questions,
    })
  },

  addQuestionGroupToExam(assessmentId: string, groupId: string) {
    return http.post<TeacherExamQuestionDto[]>(
      `/teacher/assessments/${assessmentId}/questions/from-group/${groupId}`,
      {},
    )
  },

  removeQuestionFromExam(assessmentId: string, examQuestionId: number) {
    return http.del<void>(`/teacher/assessments/${assessmentId}/questions/${examQuestionId}`)
  },

  submitAssessmentForReview(assessmentId: string) {
    return http.post<TeacherAssessmentDto>(`/teacher/assessments/${assessmentId}/submit-review`, {})
  },

  publishAssessment(assessmentId: string) {
    return http.post<TeacherAssessmentDto>(`/teacher/assessments/${assessmentId}/publish`, {})
  },

  rejectAssessment(assessmentId: string, reviewNote: string) {
    return http.post<TeacherAssessmentDto>(`/teacher/assessments/${assessmentId}/reject`, {
      reviewNote,
    })
  },

  releaseAssessmentResults(assessmentId: string) {
    return http.post<TeacherAssessmentDto>(`/teacher/assessments/${assessmentId}/release-results`, {})
  },

  archiveAssessment(assessmentId: string) {
    return http.patch<TeacherAssessmentDto>(`/teacher/assessments/${assessmentId}/archive`, {})
  },
}
