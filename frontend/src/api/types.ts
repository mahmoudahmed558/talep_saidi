/**
 * Canonical TypeScript contracts matching Spring Boot 4.1 backend DTOs 1:1.
 */

export type Role = 'STUDENT' | 'TEACHER' | 'MODERATOR' | 'SUPER_ADMIN' | 'SUPPORT'
export type AccountStatus = 'PENDING' | 'ACTIVE' | 'SUSPENDED' | 'DELETED'
export type GradeLevel = 'SEC_1' | 'SEC_2' | 'SEC_3'

export type PublishStatus =
  | 'DRAFT'
  | 'PENDING_REVIEW'
  | 'APPROVED'
  | 'REJECTED'
  | 'PUBLISHED'
  | 'ARCHIVED'

export type LessonDeliveryType = 'VIDEO' | 'READING' | 'MIXED'

export const LESSON_DELIVERY_LABELS: Record<LessonDeliveryType, string> = {
  VIDEO: 'حصة فيديو مصوّرة',
  READING: 'درس قراءة وملازم (بدون فيديو)',
  MIXED: 'حصة مدمجة (فيديو + قراءة وملازم)',
}

/** Canonical 7 granular StaffPermission keys from `com.elsaidi.TalebSaidi.common.security.StaffPermission` (TEN-003) */
export type StaffPermission =
  | 'CONTENT_WRITE'
  | 'VIDEO_UPLOAD'
  | 'QUESTION_WRITE'
  | 'EXAM_DRAFT'
  | 'ESSAY_GRADE'
  | 'STUDENTS_VIEW'
  | 'REPORTS_VIEW'

export type PermissionBundleKey = 'CONTENT' | 'EXAM' | 'GRADING' | 'FULL'

export const GRADE_LABELS: Record<GradeLevel, string> = {
  SEC_1: 'الصف الأول الثانوي',
  SEC_2: 'الصف الثاني الثانوي',
  SEC_3: 'الصف الثالث الثانوي',
}

export const GRADE_SHORT_LABELS: Record<GradeLevel, string> = {
  SEC_1: 'أولى ثانوي',
  SEC_2: 'تانية ثانوي',
  SEC_3: 'تالتة ثانوي',
}

export const ROLE_LABELS: Record<Role, string> = {
  STUDENT: 'طالب ثانوي',
  TEACHER: 'أستاذ مالك مساحة',
  MODERATOR: 'معاون أستاذ',
  SUPER_ADMIN: 'الإدارة العليا',
  SUPPORT: 'فريق باب العون',
}

export const PUBLISH_STATUS_LABELS: Record<PublishStatus, string> = {
  DRAFT: 'مسودة',
  PENDING_REVIEW: 'بانتظار مراجعة الأستاذ',
  APPROVED: 'معتمد وجاهز للنشر',
  REJECTED: 'مرتجع للتعديل',
  PUBLISHED: 'منشور للطلاب',
  ARCHIVED: 'مؤرشف',
}

export const STAFF_PERMISSION_LABELS: Record<StaffPermission, { label: string; description: string }> = {
  CONTENT_WRITE: {
    label: 'إعداد المحتوى والدروس',
    description: 'إنشاء وتعديل مسودات الكورسات والأبواب والدروس والمرفقات.',
  },
  VIDEO_UPLOAD: {
    label: 'رفع الفيديوهات',
    description: 'طلب تذاكر رفع الفيديو المباشر وربطها بالدروس.',
  },
  QUESTION_WRITE: {
    label: 'إدارة خزانة الأسئلة',
    description: 'إضافة وتعديل وأرشفة الأسئلة داخل بنك الأسئلة.',
  },
  EXAM_DRAFT: {
    label: 'تجهيز مسودات اللجان والتكليفات',
    description: 'إنشاء وتجميع مسودات الامتحانات والواجبات وإرسالها للاعتماد.',
  },
  ESSAY_GRADE: {
    label: 'الجرد وتصحيح المقالي',
    description: 'تصحيح إجابات الطلاب المقالية وإضافة الملاحظات التربوية.',
  },
  STUDENTS_VIEW: {
    label: 'عرض كشف الطلبة',
    description: 'الاطلاع على الطلاب المشتركين في كورسات الأستاذ بأرقام مقنّعة.',
  },
  REPORTS_VIEW: {
    label: 'الاطلاع على ميزان الفصل',
    description: 'مشاهدة تقارير وإحصائيات الامتحانات وتوزيع الدرجات.',
  },
}

/** Egyptian governorates ordered with Upper Egypt priority per D-007 */
export const EGYPTIAN_GOVERNORATES: readonly { code: string; label: string; isUpperEgypt: boolean }[] = [
  { code: 'ASWAN', label: 'أسوان', isUpperEgypt: true },
  { code: 'LUXOR', label: 'الأقصر', isUpperEgypt: true },
  { code: 'QENA', label: 'قنا', isUpperEgypt: true },
  { code: 'SOHAG', label: 'سوهاج', isUpperEgypt: true },
  { code: 'ASSIUT', label: 'أسيوط', isUpperEgypt: true },
  { code: 'MINYA', label: 'المنيا', isUpperEgypt: true },
  { code: 'BENI_SUEF', label: 'بني سويف', isUpperEgypt: true },
  { code: 'FAYOUM', label: 'الفيوم', isUpperEgypt: true },
  { code: 'NEW_VALLEY', label: 'الوادي الجديد', isUpperEgypt: true },
  { code: 'RED_SEA', label: 'البحر الأحمر', isUpperEgypt: true },
  { code: 'CAIRO', label: 'القاهرة', isUpperEgypt: false },
  { code: 'GIZA', label: 'الجيزة', isUpperEgypt: false },
  { code: 'ALEXANDRIA', label: 'الإسكندرية', isUpperEgypt: false },
  { code: 'QALYUBIA', label: 'القليوبية', isUpperEgypt: false },
  { code: 'SHARQIA', label: 'الشرقية', isUpperEgypt: false },
  { code: 'DAKAHLIA', label: 'الدقهلية', isUpperEgypt: false },
  { code: 'BEHEIRA', label: 'البحيرة', isUpperEgypt: false },
  { code: 'GHARBIA', label: 'الغربية', isUpperEgypt: false },
  { code: 'MONUFIA', label: 'المنوفية', isUpperEgypt: false },
  { code: 'KAFR_EL_SHEIKH', label: 'كفر الشيخ', isUpperEgypt: false },
  { code: 'DAMIETTA', label: 'دمياط', isUpperEgypt: false },
  { code: 'PORT_SAID', label: 'بورسعيد', isUpperEgypt: false },
  { code: 'ISMAILIA', label: 'الإسماعيلية', isUpperEgypt: false },
  { code: 'SUEZ', label: 'السويس', isUpperEgypt: false },
  { code: 'MATROUH', label: 'مطروح', isUpperEgypt: false },
  { code: 'NORTH_SINAI', label: 'شمال سيناء', isUpperEgypt: false },
  { code: 'SOUTH_SINAI', label: 'جنوب سيناء', isUpperEgypt: false },
] as const

/* ==================== Standard Backend Envelopes ==================== */

export interface ApiResponseEnvelope<T> {
  success: boolean
  message?: string
  data: T
  timestamp?: string
}

export interface ApiErrorEnvelope {
  status?: number
  code?: string
  message?: string
  path?: string
  correlationId?: string
  fieldErrors?: Record<string, string>
  validationErrors?: Record<string, string>
  retryAfterSeconds?: number
  timestamp?: string
}

/** Matches `com.elsaidi.TalebSaidi.common.api.PageResponse<T>` (0-based `page`) */
export interface BackendPageResponse<T> {
  items: T[]
  page: number
  size: number
  totalElements: number
  totalPages: number
  first: boolean
  last: boolean
}

/** Matches Spring Data `Page<T>` where returned directly */
export interface SpringDataPage<T> {
  content: T[]
  number: number
  size: number
  totalElements: number
  totalPages: number
  first?: boolean
  last?: boolean
}

export interface NormalizedPage<T> {
  items: T[]
  /** 1-based page number for UI pagination controls & URL `?page=1` */
  uiPage: number
  /** 0-based page index used by Spring Boot */
  backendPage: number
  size: number
  totalElements: number
  totalPages: number
  isFirst: boolean
  isLast: boolean
}

/** Converts 1-based UI page to 0-based Spring Boot query parameters (`page`, `size`). */
export function toBackendPageParams(uiPage = 1, size = 20): { page: number; size: number } {
  return {
    page: Math.max(0, Math.floor(uiPage) - 1),
    size: Math.max(1, Math.min(100, Math.floor(size))),
  }
}

/** Normalizes either `PageResponse<T>` (`items`) or Spring `Page<T>` (`content`) into a uniform `NormalizedPage<T>`. */
export function normalizePage<T>(
  raw: BackendPageResponse<T> | SpringDataPage<T> | T[] | null | undefined,
  fallbackUiPage = 1,
  fallbackSize = 20,
): NormalizedPage<T> {
  if (!raw) {
    return {
      items: [],
      uiPage: Math.max(1, fallbackUiPage),
      backendPage: Math.max(0, fallbackUiPage - 1),
      size: fallbackSize,
      totalElements: 0,
      totalPages: 0,
      isFirst: true,
      isLast: true,
    }
  }
  if (Array.isArray(raw)) {
    return {
      items: raw,
      uiPage: 1,
      backendPage: 0,
      size: raw.length || fallbackSize,
      totalElements: raw.length,
      totalPages: raw.length > 0 ? 1 : 0,
      isFirst: true,
      isLast: true,
    }
  }
  if ('items' in raw && Array.isArray(raw.items)) {
    return {
      items: raw.items,
      uiPage: raw.page + 1,
      backendPage: raw.page,
      size: raw.size,
      totalElements: raw.totalElements,
      totalPages: raw.totalPages,
      isFirst: raw.first,
      isLast: raw.last,
    }
  }
  if ('content' in raw && Array.isArray(raw.content)) {
    return {
      items: raw.content,
      uiPage: raw.number + 1,
      backendPage: raw.number,
      size: raw.size,
      totalElements: raw.totalElements,
      totalPages: raw.totalPages,
      isFirst: raw.first ?? raw.number === 0,
      isLast: raw.last ?? raw.number + 1 >= raw.totalPages,
    }
  }
  return {
    items: [],
    uiPage: Math.max(1, fallbackUiPage),
    backendPage: Math.max(0, fallbackUiPage - 1),
    size: fallbackSize,
    totalElements: 0,
    totalPages: 0,
    isFirst: true,
    isLast: true,
  }
}

/* ==================== Auth & Session DTOs ==================== */

export interface AccessTokenViewDto {
  accessToken: string
  tokenType: string
  expiresInSeconds: number
  expiresAt: string
}

export interface LoginResponseDto {
  userId: string
  sessionId: string
  phone: string
  maskedPhone: string
  fullName: string
  role: Role
  status: AccountStatus
  loginAt: string
  accessToken: AccessTokenViewDto
}

export interface RefreshResponseDto {
  userId: string
  sessionId: string
  accessToken: AccessTokenViewDto
}

export interface UserAccountViewDto {
  id: string
  phone: string
  email: string | null
  fullName: string
  avatarKey?: string | null
  role: Role
  status: AccountStatus
  phoneVerifiedAt: string | null
  createdAt: string
  updatedAt: string
  studentProfile?: {
    gradeLevel: GradeLevel
    governorate: string
    parentPhone: string | null
  } | null
}

export interface TeacherScopeViewDto {
  effectiveTeacherId: string
  actorUserId: string
  actorRole: Role
  owner: boolean
  effectivePermissions: StaffPermission[]
}

export interface AuthenticatedSessionUser {
  id: string
  phone: string
  email: string | null
  fullName: string
  avatarKey?: string | null
  role: Role
  status: AccountStatus
  gradeLevel?: GradeLevel
  governorate?: string
  parentPhone?: string | null
  effectiveTeacherId?: string
  teacherDisplayName?: string
  teacherSlug?: string
  isSpaceOwner?: boolean
  permissions: StaffPermission[]
}
