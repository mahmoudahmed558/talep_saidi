import { http } from './http'
import {
  normalizePage,
  toBackendPageParams,
  type BackendPageResponse,
  type NormalizedPage,
} from './types'

/* ==================== 1. ADMIN HEALTH DASHBOARD (ADM-005) ==================== */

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

/* ==================== 2. ADMIN TEACHER MANAGEMENT & QUOTAS (ADM-001 / ADM-003) ==================== */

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

/* ==================== 3. PLATFORM SETTINGS & LOOKUPS (ADM-002) ==================== */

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

/* ==================== 4. APPEND-ONLY AUDIT LOGS (AUD-001 / AUD-002) ==================== */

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

/* ==================== 5. OTP SECURITY CONTROLS & CIRCUIT BREAKER (AD-05) ==================== */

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

/* ==================== 6. SUPPORT OPERATIONS (ADM-004 / TEN-007) ==================== */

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

export const adminApi = {
  getHealthDashboard() {
    return http.get<HealthDashboardDto>('/admin/health/dashboard')
  },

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

  deleteLookup(id: number) {
    return http.del<void>(`/admin/lookups/${id}`)
  },

  async listAuditLogs(params: {
    action?: string
    entityType?: string
    correlationId?: string
    uiPage?: number
    size?: number
  } = {}): Promise<NormalizedPage<AuditLogEntryDto>> {
    const { page, size } = toBackendPageParams(params.uiPage ?? 1, params.size ?? 20)
    const raw = await http.get<BackendPageResponse<AuditLogEntryDto>>('/admin/audit-logs', {
      action: params.action?.trim() || undefined,
      entityType: params.entityType?.trim() || undefined,
      correlationId: params.correlationId?.trim() || undefined,
      page,
      size,
    })
    return normalizePage(raw, params.uiPage ?? 1, size)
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
