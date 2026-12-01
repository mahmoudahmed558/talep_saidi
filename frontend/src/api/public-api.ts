import { http } from './http'
import {
  normalizePage,
  toBackendPageParams,
  type BackendPageResponse,
  type GradeLevel,
  type LessonDeliveryType,
  type NormalizedPage,
  type SpringDataPage,
} from './types'

export interface PublicCourseSummaryDto {
  id: string
  title: string
  slug: string
  description: string | null
  gradeLevel: GradeLevel
  coverKey: string | null
  priceMinor: number
  currency: string
  priceFormatted: string | null
  publishedAt: string | null
  teacherId: string
  teacherName: string
  teacherSlug: string
  subject: string
}

export interface PublicLessonSummaryDto {
  id: string
  title: string
  deliveryType?: LessonDeliveryType
  thumbnailKey?: string | null
  durationSec: number | null
  freePreview: boolean
  sortOrder: number
}

export interface PublicSectionDto {
  id: string
  title: string
  sortOrder: number
  lessons: PublicLessonSummaryDto[]
}

export interface PublicCourseDetailDto {
  id: string
  title: string
  slug: string
  description: string | null
  gradeLevel: GradeLevel
  coverKey: string | null
  priceMinor: number
  currency: string
  priceFormatted: string | null
  publishedAt: string | null
  teacherId: string
  teacherName: string
  teacherSlug: string
  subject: string
  teacherBio: string | null
  sections: PublicSectionDto[]
}

export interface PublicTeacherDirectoryItemDto {
  teacherId: string
  displayName: string
  slug: string
  subject: string
  bio: string | null
  avatarKey?: string | null
  publishedCoursesCount: number
}

export interface PublicLearningPathSummaryDto {
  id: string
  title: string
  description: string | null
  teacherId: string
  teacherName: string
  teacherSlug: string
  subject: string
  coursesCount: number
}

export interface PublicLearningPathDetailDto {
  id: string
  title: string
  description: string | null
  teacherId: string
  teacherName: string
  teacherSlug: string
  subject: string
  teacherBio: string | null
  courses: PublicCourseSummaryDto[]
  createdAt: string
}

export interface LessonPlaybackDto {
  lessonId: string
  courseId: string
  videoAssetId: string
  providerName: string
  hlsUrl: string
  expiresAt: string
  ttlSeconds: number
  durationSec: number | null
  freePreview: boolean
}

export interface CourseSearchParams {
  gradeLevel?: GradeLevel | ''
  subject?: string
  teacherId?: string
  query?: string
  uiPage?: number
  size?: number
}

export interface TeacherSearchParams {
  subject?: string
  query?: string
  uiPage?: number
  size?: number
}

export const publicApi = {
  async searchCourses(params: CourseSearchParams = {}): Promise<NormalizedPage<PublicCourseSummaryDto>> {
    const { page, size } = toBackendPageParams(params.uiPage ?? 1, params.size ?? 12)
    const raw = await http.get<SpringDataPage<PublicCourseSummaryDto>>(
      '/courses',
      {
        gradeLevel: params.gradeLevel || undefined,
        subject: params.subject?.trim() || undefined,
        teacherId: params.teacherId || undefined,
        query: params.query?.trim() || undefined,
        page,
        size,
      },
      { auth: false },
    )
    return normalizePage(raw, params.uiPage ?? 1, size)
  },

  getCourseDetail(courseId: string) {
    return http.get<PublicCourseDetailDto>(`/courses/${courseId}`, undefined, { auth: false })
  },

  requestPreviewPlayback(courseId: string, lessonId: string) {
    return http.post<LessonPlaybackDto>(`/courses/${courseId}/lessons/${lessonId}/playback`, {}, { auth: false })
  },

  async listTeachers(params: TeacherSearchParams = {}): Promise<NormalizedPage<PublicTeacherDirectoryItemDto>> {
    const { page, size } = toBackendPageParams(params.uiPage ?? 1, params.size ?? 12)
    const raw = await http.get<BackendPageResponse<PublicTeacherDirectoryItemDto>>(
      '/public/teachers',
      {
        subject: params.subject?.trim() || undefined,
        query: params.query?.trim() || undefined,
        page,
        size,
      },
      { auth: false },
    )
    return normalizePage(raw, params.uiPage ?? 1, size)
  },

  getTeacherBySlug(slug: string) {
    return http.get<PublicTeacherDirectoryItemDto>(`/public/teachers/${encodeURIComponent(slug)}`, undefined, {
      auth: false,
    })
  },

  async searchLearningPaths(teacherId?: string, uiPage = 1, pageSize = 12): Promise<NormalizedPage<PublicLearningPathSummaryDto>> {
    const { page, size } = toBackendPageParams(uiPage, pageSize)
    const raw = await http.get<SpringDataPage<PublicLearningPathSummaryDto>>(
      '/learning-paths',
      { teacherId, page, size },
      { auth: false },
    )
    return normalizePage(raw, uiPage, size)
  },

  getLearningPathDetail(pathId: string) {
    return http.get<PublicLearningPathDetailDto>(`/learning-paths/${pathId}`, undefined, { auth: false })
  },
}
