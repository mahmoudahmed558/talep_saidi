import { http } from './http'
import {
  normalizePage,
  toBackendPageParams,
  type BackendPageResponse,
  type NormalizedPage,
} from './types'

/* ==================== 1. ADMIN HEALTH & EXECUTIVE COMMAND CENTER (ADM-005 / Wave 07 ISS-01) ==================== */

export interface ComponentHealthDto {
  name: string
  status: 'UP' | 'DEGRADED' | 'DOWN' | string
  responseTimeMs: number | null
  summary: string | null
  details: Record<string, unknown>
}

export interface SchedulerJobHealthDto {
  jobName: string
  status: string
  lockedAt: string | null
  lockUntil: string | null
  lockedBy: string | null
  lagSeconds: number | null
}

export interface SystemMetricsDto {
  systemCpuUsage: number | null
  processCpuUsage: number | null
  jvmUptimeSeconds: number | null
  heapUsedBytes: number | null
  heapMaxBytes: number | null
  nonHeapUsedBytes: number | null
  activeThreads: number | null
  freeDiskSpaceBytes: number | null
  totalDiskSpaceBytes: number | null
  activeDbConnections: number | null
  idleDbConnections: number | null
  maxDbConnections: number | null
}

export interface HealthDashboardDto {
  status: 'HEALTHY' | 'DEGRADED' | 'DOWN' | string
  timestamp: string
  environment: string
  components: ComponentHealthDto[]
  schedulers: SchedulerJobHealthDto[]
  metrics: SystemMetricsDto | null
}

export interface AdminBusinessKpisDto {
  totalUsers: number
  activeUsers: number
  activeStudents: number
  activeTeachers: number
  suspendedTeachers: number
  activeModerators: number
  activeSupportAgents: number
  activeSuperAdmins: number
  newUsersInPeriod: number
  publishedCourses: number
  adminSuspendedCourses: number
  totalEnrollments: number
  activeEnrollments: number
  newEnrollmentsInPeriod: number
  activationBatchesCount: number
  activationCodesTotal: number
  activationCodesRedeemed: number
  activationCodesUnused: number
  activeExamsNow: number
  inProgressAttemptsNow: number
}

export interface AdminMediaKpisDto {
  uploadingCount: number
  processingCount: number
  readyCount: number
  failedCount: number
  stalePendingCount: number
}

export interface AdminKpiDefinitionDto {
  key: string
  labelAr: string
  source: string
  definition: string
}

export interface AdminExecutiveOverviewDto {
  generatedAt: string
  cacheTtlSeconds: number
  periodDays: number
  activeDefinition: string
  businessKpis: AdminBusinessKpisDto
  mediaKpis: AdminMediaKpisDto
  kpiDefinitions: AdminKpiDefinitionDto[]
  opsHealth: HealthDashboardDto
}

/* ==================== 2. USER GOVERNANCE & PRIVILEGED PROVISIONING (Wave 07 ISS-01) ==================== */

export type GovernanceRole = 'STUDENT' | 'TEACHER' | 'MODERATOR' | 'SUPPORT' | 'SUPER_ADMIN'
export type GovernanceStatus = 'PENDING_VERIFICATION' | 'ACTIVE' | 'SUSPENDED' | 'DELETED'

export interface AdminUserGovernanceDto {
  userId: string
  fullName: string
  maskedPhone: string
  maskedEmail: string | null
  role: GovernanceRole | string
  status: GovernanceStatus | string
  hasActiveSession: boolean
  locked: boolean
  lockedUntil: string | null
  failedLoginCount: number
  phoneVerifiedAt: string | null
  createdAt: string
  updatedAt: string
}

export interface CreatePrivilegedUserPayload {
  fullName: string
  phone: string
  email?: string | null
  password: string
  role: 'SUPPORT' | 'SUPER_ADMIN'
  confirmElevatedCreation: boolean
  reason: string
}

/* ==================== 3. ADMIN TEACHER MANAGEMENT & QUOTAS (ADM-001 / ADM-003) ==================== */

export interface AdminTeacherRowDto {
  userId: string
  fullName: string
  maskedPhone: string
  email: string | null
  displayName: string
  slug: string
  subject: string
  bio: string | null
  status: 'ACTIVE' | 'SUSPENDED' | string
  maxStudents: number
  maxStaff: number
  maxVideoAssets: number
  maxVideoMinutes: number
  usedStudents?: number
  usedStaff?: number
  usedVideoAssets?: number
  usedVideoMinutes?: number
  createdAt: string
}

export interface OnboardTeacherPayload {
  phone: string
  email?: string | null
  password: string
  fullName: string
  slug: string
  subject: string
  bio?: string | null
  maxStudents: number
  maxStaff: number
  maxVideoAssets: number
  maxVideoMinutes: number
}

export interface UpdateTeacherQuotasPayload {
  maxStudents: number
  maxStaff: number
  maxVideoAssets: number
  maxVideoMinutes: number
  reason: string
}

/* ==================== 4. GLOBAL COURSE OVERSIGHT (Wave 07 ISS-01) ==================== */

export interface AdminCourseOversightDto {
  courseId: string
  teacherId: string
  teacherDisplayName: string
  title: string
  slug: string
  gradeLevel: string
  status: string
  adminSuspended: boolean
  adminSuspendedAt: string | null
  adminSuspendReason: string | null
  lessonsCount: number
  activeEnrollmentsCount: number
  createdAt: string
  updatedAt: string
}

/* ==================== 5. ENROLLMENTS & ACTIVATION CODES OVERSIGHT (Wave 07 ISS-01) ==================== */

export interface AdminActivationBatchDto {
  batchId: string
  teacherId: string
  teacherDisplayName: string
  courseId: string
  courseTitle: string
  quantity: number
  redeemedCount: number
  unusedCount: number
  revokedCount: number
  note: string | null
  expiresAt: string | null
  createdAt: string
}

export interface InspectActivationCodeDto {
  found: boolean
  status: string
  hashFingerprintPrefix: string
  batchId: string | null
  teacherId: string | null
  teacherDisplayName: string | null
  courseId: string | null
  courseTitle: string | null
  maskedRedeemerPhone: string | null
  usedAt: string | null
  expiresAt: string | null
}

export interface AdminEnrollmentRowDto {
  enrollmentId: string
  studentId: string
  studentName: string
  maskedStudentPhone: string
  courseId: string
  courseTitle: string
  teacherId: string
  teacherDisplayName: string
  source: string
  status: string
  startsAt: string | null
  expiresAt: string | null
  statusReason: string | null
  updatedAt: string
}

export interface ExceptionalGrantEnrollmentPayload {
  studentId: string
  courseId: string
  expiresAt?: string | null
  reason: string
}

/* ==================== 6. BROADCASTS & SYSTEM BANNERS (Wave 07 ISS-01) ==================== */

export type BroadcastAudienceType =
  | 'ALL_USERS'
  | 'ALL_STUDENTS'
  | 'STUDENTS_BY_GRADE'
  | 'ALL_TEACHERS'
  | 'ALL_MODERATORS'
  | 'TEACHER_SPACE_STUDENTS'

export type BannerSeverity = 'INFO' | 'WARNING' | 'CRITICAL'

export interface BroadcastPreviewDto {
  audienceType: BroadcastAudienceType
  targetGrade: string | null
  targetTeacherId: string | null
  recipientCount: number
  audienceLabelAr: string
}

export interface CreateBroadcastPayload {
  idempotencyKey?: string
  title: string
  body: string
  audienceType: BroadcastAudienceType
  targetGrade?: string | null
  targetTeacherId?: string | null
  showAsBanner: boolean
  bannerSeverity: BannerSeverity
  scheduledAt?: string | null
  expiresAt?: string | null
  reason: string
}

export interface AdminBroadcastDto {
  id: string
  idempotencyKey: string
  title: string
  body: string
  audienceType: BroadcastAudienceType
  targetGrade: string | null
  targetTeacherId: string | null
  showAsBanner: boolean
  bannerSeverity: BannerSeverity
  status: string
  scheduledAt: string | null
  expiresAt: string | null
  estimatedRecipients: number
  deliveredCount: number
  failedCount: number
  retryCount: number
  lastError: string | null
  reason: string
  createdBy: string
  createdAt: string
  completedAt: string | null
  cancelledBy: string | null
  cancelledAt: string | null
  idempotentReplay: boolean
}

export interface PublicSystemBannerDto {
  id: string
  title: string
  body: string
  severity: BannerSeverity
  audienceType: BroadcastAudienceType
  targetGrade: string | null
  expiresAt: string | null
  createdAt: string
}

/* ==================== 7. MEDIA PIPELINE MONITOR (Wave 07 ISS-01) ==================== */

export interface AdminMediaAssetDto {
  assetId: string
  teacherId: string
  teacherDisplayName: string
  title: string
  provider: string
  status: string
  durationSec: number | null
  failureReason: string | null
  ageMinutes: number
  stale: boolean
  createdAt: string
  updatedAt: string
}

/* ==================== 8. PLATFORM SETTINGS & LOOKUPS (ADM-002) ==================== */

export type LookupCategory = 'GRADE_LEVEL' | 'SUBJECT' | 'GOVERNORATE' | string

export interface PlatformSettingDto {
  key: string
  value: string
  valueType: string
  description: string | null
  isPublic: boolean
  version: number
  updatedBy: string | null
  updatedAt: string | null
}

export interface PlatformLookupDto {
  id: number
  category?: LookupCategory
  code: string
  nameAr: string
  nameEn: string | null
  sortOrder: number
  active: boolean
  metadata: string | null
}

/* ==================== 9. APPEND-ONLY AUDIT LOGS (AUD-001 / AUD-002) ==================== */

export interface AuditLogEntryDto {
  id: number
  actorId: string | null
  actorRole: string | null
  action: string
  entityType: string | null
  entityId: string | null
  ip: string | null
  meta: Record<string, unknown> | null
  createdAt: string
}

/* ==================== 10. OTP SECURITY CONTROLS & CIRCUIT BREAKER (AD-05) ==================== */

export interface OtpSecurityControlsDto {
  rateLimitingEnabled: boolean
  circuitBreakerOpen: boolean
  otpPerPhonePerHour: number
  otpPerIpPerHour: number
  otpGlobalDailyCap: number
  currentGlobalDailyCount: number
  circuitBreakerUpdatedAt: string | null
  circuitBreakerUpdatedBy: string | null
  circuitBreakerReason: string | null
}

/* ==================== 11. SUPPORT OPERATIONS (ADM-004 / TEN-007) ==================== */

export interface SupportStudentSummaryDto {
  userId: string
  fullName: string
  maskedPhone: string
  governorate: string | null
  status?: string
  phoneVerifiedAt: string | null
  activeSessionPresent: boolean
  activeDeviceCount: number
  lockedUntil: string | null
  createdAt: string
}

export interface SupportStudentSessionDto {
  studentId: string
  maskedPhone: string
  hasActiveSession: boolean
  activeDevicesCount: number
  failedLoginCount: number
  isLocked: boolean
  lockedUntil: string | null
}

export const publicBannersApi = {
  listActiveBanners() {
    return http.get<PublicSystemBannerDto[]>('/public/banners', undefined, { auth: false })
  },
}

export const adminApi = {
  /* --- Module 1: Executive + Ops Command Center --- */
  getExecutiveOverview(periodDays = 30, refresh = false) {
    return http.get<AdminExecutiveOverviewDto>('/admin/overview', { periodDays, refresh })
  },

  getHealthDashboard() {
    return http.get<HealthDashboardDto>('/admin/health/dashboard')
  },

  /* --- Module 2: User Governance --- */
  async listUsers(params: {
    role?: string
    status?: string
    query?: string
    uiPage?: number
    size?: number
  } = {}): Promise<NormalizedPage<AdminUserGovernanceDto>> {
    const { page, size } = toBackendPageParams(params.uiPage ?? 1, params.size ?? 20)
    const raw = await http.get<BackendPageResponse<AdminUserGovernanceDto>>('/admin/users', {
      role: params.role || undefined,
      status: params.status || undefined,
      q: params.query?.trim() || undefined,
      page,
      size,
    })
    return normalizePage(raw, params.uiPage ?? 1, size)
  },

  createPrivilegedUser(payload: CreatePrivilegedUserPayload) {
    return http.post<AdminUserGovernanceDto>('/admin/users/privileged', payload)
  },

  suspendUser(userId: string, reason: string) {
    return http.patch<AdminUserGovernanceDto>(`/admin/users/${userId}/suspend`, { reason })
  },

  activateUser(userId: string, reason: string) {
    return http.patch<AdminUserGovernanceDto>(`/admin/users/${userId}/activate`, { reason })
  },

  unlockUser(userId: string, reason: string) {
    return http.post<AdminUserGovernanceDto>(`/admin/users/${userId}/unlock`, { reason })
  },

  /* --- Module 3: Teacher Spaces & Live Quotas --- */
  async listTeachers(params: { status?: string; query?: string; uiPage?: number; size?: number } = {}): Promise<NormalizedPage<AdminTeacherRowDto>> {
    const { page, size } = toBackendPageParams(params.uiPage ?? 1, params.size ?? 20)
    const raw = await http.get<BackendPageResponse<AdminTeacherRowDto>>('/admin/teachers', {
      status: params.status || undefined,
      query: params.query?.trim() || undefined,
      page,
      size,
    })
    return normalizePage(raw, params.uiPage ?? 1, size)
  },

  onboardTeacher(payload: OnboardTeacherPayload) {
    return http.post<unknown>('/admin/teachers/onboard', payload)
  },

  updateTeacherQuotas(teacherId: string, payload: UpdateTeacherQuotasPayload) {
    return http.put<unknown>(`/admin/teachers/${teacherId}/quotas`, payload)
  },

  suspendTeacher(teacherId: string, reason: string) {
    return http.patch<unknown>(`/admin/teachers/${teacherId}/suspend`, { reason })
  },

  activateTeacher(teacherId: string) {
    return http.patch<unknown>(`/admin/teachers/${teacherId}/activate`, {})
  },

  /* --- Module 4: Global Course Oversight --- */
  async listGlobalCourses(params: {
    status?: string
    adminSuspended?: boolean | ''
    teacherId?: string
    query?: string
    uiPage?: number
    size?: number
  } = {}): Promise<NormalizedPage<AdminCourseOversightDto>> {
    const { page, size } = toBackendPageParams(params.uiPage ?? 1, params.size ?? 20)
    const raw = await http.get<BackendPageResponse<AdminCourseOversightDto>>('/admin/courses', {
      status: params.status || undefined,
      adminSuspended: params.adminSuspended === '' ? undefined : params.adminSuspended,
      teacherId: params.teacherId || undefined,
      q: params.query?.trim() || undefined,
      page,
      size,
    })
    return normalizePage(raw, params.uiPage ?? 1, size)
  },

  emergencySuspendCourse(courseId: string, reason: string) {
    return http.post<AdminCourseOversightDto>(`/admin/courses/${courseId}/emergency-suspend`, { reason })
  },

  restoreSuspendedCourse(courseId: string, reason: string) {
    return http.post<AdminCourseOversightDto>(`/admin/courses/${courseId}/restore-suspension`, { reason })
  },

  /* --- Module 5: Enrollments & Activation Codes --- */
  async listActivationBatches(params: {
    teacherId?: string
    courseId?: string
    uiPage?: number
    size?: number
  } = {}): Promise<NormalizedPage<AdminActivationBatchDto>> {
    const { page, size } = toBackendPageParams(params.uiPage ?? 1, params.size ?? 20)
    const raw = await http.get<BackendPageResponse<AdminActivationBatchDto>>('/admin/activation-codes/batches', {
      teacherId: params.teacherId || undefined,
      courseId: params.courseId || undefined,
      page,
      size,
    })
    return normalizePage(raw, params.uiPage ?? 1, size)
  },

  inspectActivationCode(rawCode: string, reason: string) {
    return http.post<InspectActivationCodeDto>('/admin/activation-codes/inspect', { rawCode, reason })
  },

  async listGlobalEnrollments(params: {
    status?: string
    teacherId?: string
    courseId?: string
    query?: string
    uiPage?: number
    size?: number
  } = {}): Promise<NormalizedPage<AdminEnrollmentRowDto>> {
    const { page, size } = toBackendPageParams(params.uiPage ?? 1, params.size ?? 20)
    const raw = await http.get<BackendPageResponse<AdminEnrollmentRowDto>>('/admin/enrollments', {
      status: params.status || undefined,
      teacherId: params.teacherId || undefined,
      courseId: params.courseId || undefined,
      q: params.query?.trim() || undefined,
      page,
      size,
    })
    return normalizePage(raw, params.uiPage ?? 1, size)
  },

  exceptionalGrantEnrollment(payload: ExceptionalGrantEnrollmentPayload) {
    return http.post<AdminEnrollmentRowDto>('/admin/enrollments/exceptional-grant', payload)
  },

  exceptionalRevokeEnrollment(enrollmentId: string, reason: string) {
    return http.post<AdminEnrollmentRowDto>(`/admin/enrollments/${enrollmentId}/exceptional-revoke`, { reason })
  },

  /* --- Module 6: Broadcast Campaigns & System Banners --- */
  previewBroadcast(payload: {
    audienceType: BroadcastAudienceType
    targetGrade?: string | null
    targetTeacherId?: string | null
  }) {
    return http.post<BroadcastPreviewDto>('/admin/broadcasts/preview', payload)
  },

  createBroadcast(payload: CreateBroadcastPayload, idempotencyKey: string) {
    return http.post<AdminBroadcastDto>('/admin/broadcasts', payload, {
      headers: { 'Idempotency-Key': idempotencyKey },
    })
  },

  async listBroadcasts(params: { uiPage?: number; size?: number } = {}): Promise<NormalizedPage<AdminBroadcastDto>> {
    const { page, size } = toBackendPageParams(params.uiPage ?? 1, params.size ?? 20)
    const raw = await http.get<BackendPageResponse<AdminBroadcastDto>>('/admin/broadcasts', { page, size })
    return normalizePage(raw, params.uiPage ?? 1, size)
  },

  cancelBroadcast(broadcastId: string, reason: string) {
    return http.post<AdminBroadcastDto>(`/admin/broadcasts/${broadcastId}/cancel`, { reason })
  },

  retryBroadcast(broadcastId: string, reason: string) {
    return http.post<AdminBroadcastDto>(`/admin/broadcasts/${broadcastId}/retry`, { reason })
  },

  /* --- Module 7: Media Monitor --- */
  getMediaSummary() {
    return http.get<AdminMediaKpisDto>('/admin/media/summary')
  },

  async listMediaVideos(params: {
    status?: string
    staleOnly?: boolean
    query?: string
    uiPage?: number
    size?: number
  } = {}): Promise<NormalizedPage<AdminMediaAssetDto>> {
    const { page, size } = toBackendPageParams(params.uiPage ?? 1, params.size ?? 20)
    const raw = await http.get<BackendPageResponse<AdminMediaAssetDto>>('/admin/media/videos', {
      status: params.status || undefined,
      staleOnly: params.staleOnly ? true : undefined,
      q: params.query?.trim() || undefined,
      page,
      size,
    })
    return normalizePage(raw, params.uiPage ?? 1, size)
  },

  reconcileMediaVideo(assetId: string, reason: string) {
    return http.post<AdminMediaAssetDto>(`/admin/media/videos/${assetId}/reconcile`, { reason })
  },

  /* --- Module 8 & 9: Settings, Lookups & Audit Logs --- */
  listSettings() {
    return http.get<PlatformSettingDto[]>('/admin/settings')
  },

  updateSetting(key: string, payload: { value: string; expectedVersion: number; reason: string }) {
    return http.put<PlatformSettingDto>(`/admin/settings/${encodeURIComponent(key)}`, payload)
  },

  listLookups(category?: LookupCategory) {
    return http.get<PlatformLookupDto[]>('/admin/lookups', { category: category || undefined })
  },

  createLookup(payload: {
    category: LookupCategory
    code: string
    nameAr: string
    nameEn?: string
    sortOrder: number
    active: boolean
  }) {
    return http.post<PlatformLookupDto>('/admin/lookups', payload)
  },

  updateLookup(
    id: number,
    payload: {
      nameAr: string
      nameEn?: string | null
      sortOrder: number
      active: boolean
      metadata?: string | null
    },
  ) {
    return http.put<PlatformLookupDto>(`/admin/lookups/${id}`, payload)
  },

  deleteLookup(id: number) {
    return http.del<void>(`/admin/lookups/${id}`)
  },

  async listAuditLogs(params: {
    actorId?: string
    action?: string
    entityType?: string
    entityId?: string
    correlationId?: string
    from?: string
    to?: string
    uiPage?: number
    size?: number
  } = {}): Promise<NormalizedPage<AuditLogEntryDto>> {
    const { page, size } = toBackendPageParams(params.uiPage ?? 1, params.size ?? 20)
    const raw = await http.get<BackendPageResponse<AuditLogEntryDto>>('/admin/audit-logs', {
      actorId: params.actorId?.trim() || undefined,
      action: params.action?.trim() || undefined,
      entityType: params.entityType?.trim() || undefined,
      entityId: params.entityId?.trim() || undefined,
      correlationId: params.correlationId?.trim() || undefined,
      from: params.from || undefined,
      to: params.to || undefined,
      page,
      size,
    })
    return normalizePage(raw, params.uiPage ?? 1, size)
  },

  exportAuditLogsCsv(params: {
    actorId?: string
    action?: string
    entityType?: string
    entityId?: string
    correlationId?: string
    from?: string
    to?: string
  } = {}) {
    return http.blob('/admin/audit-logs/export', {
      actorId: params.actorId?.trim() || undefined,
      action: params.action?.trim() || undefined,
      entityType: params.entityType?.trim() || undefined,
      entityId: params.entityId?.trim() || undefined,
      correlationId: params.correlationId?.trim() || undefined,
      from: params.from || undefined,
      to: params.to || undefined,
    })
  },

  getOtpControls() {
    return http.get<OtpSecurityControlsDto>('/admin/security/otp-controls')
  },

  updateOtpCircuitBreaker(open: boolean, reason: string) {
    return http.put<OtpSecurityControlsDto>('/admin/security/otp-controls/circuit-breaker', {
      open,
      reason,
    })
  },
}

export const supportApi = {
  searchStudents(query: string, reason: string, limit = 15) {
    return http.get<SupportStudentSummaryDto[]>('/support/students/search', {
      query: query.trim() || undefined,
      reason: reason.trim(),
      limit,
    })
  },

  getStudentSummary(studentId: string, reason: string) {
    return http.get<SupportStudentSummaryDto>(`/support/students/${studentId}`, {
      reason: reason.trim(),
    })
  },

  getStudentSession(studentId: string, reason: string) {
    return http.get<SupportStudentSessionDto>(`/support/students/${studentId}/session`, {
      reason: reason.trim(),
    })
  },

  unlockStudent(studentId: string, reason: string) {
    return http.post<SupportStudentSummaryDto>(`/support/students/${studentId}/unlock`, {
      reason: reason.trim(),
    })
  },

  resetStudentDevices(studentId: string, reason: string) {
    return http.post<unknown>(`/support/students/${studentId}/devices/reset`, {
      reason: reason.trim(),
    })
  },

  resendStudentOtp(studentId: string, purpose: 'REGISTER' | 'RESET_PASSWORD', reason: string) {
    return http.post<unknown>(`/support/students/${studentId}/otp/resend`, {
      purpose,
      reason: reason.trim(),
    })
  },
}
