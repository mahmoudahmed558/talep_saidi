import { http, extractJwtString } from './http'
import type {
  AuthenticatedSessionUser,
  LoginResponseDto,
  TeacherScopeViewDto,
  UserAccountViewDto,
} from './types'
import { normalizeEgyptianPhone } from '@/lib/format'

export interface LoginPayload {
  phone: string
  password: string
}

interface TeacherSpaceBriefDto {
  space?: {
    teacherId: string
    displayName: string
    slug: string
  }
}

export function applyTeacherScopeToSessionUser(
  base: AuthenticatedSessionUser,
  scope: TeacherScopeViewDto,
): AuthenticatedSessionUser {
  base.effectiveTeacherId = scope.effectiveTeacherId
  base.isSpaceOwner = Boolean(scope.owner)
  base.permissions = Array.isArray(scope.effectivePermissions)
    ? [...scope.effectivePermissions]
    : []
  return base
}

export async function assembleSessionUser(me: UserAccountViewDto): Promise<AuthenticatedSessionUser> {
  const base: AuthenticatedSessionUser = {
    id: me.id,
    phone: me.phone,
    email: me.email,
    fullName: me.fullName,
    avatarKey: me.avatarKey ?? null,
    role: me.role,
    status: me.status,
    gradeLevel: me.studentProfile?.gradeLevel,
    governorate: me.studentProfile?.governorate,
    parentPhone: me.studentProfile?.parentPhone,
    permissions: [],
  }

  if (me.role === 'TEACHER' || me.role === 'MODERATOR') {
    try {
      const scope = await http.get<TeacherScopeViewDto>('/teacher/scope')
      applyTeacherScopeToSessionUser(base, scope)

      try {
        const dash = await http.get<TeacherSpaceBriefDto>('/teacher/dashboard', { recentLimit: 1 })
        if (dash?.space) {
          base.teacherDisplayName = dash.space.displayName
          base.teacherSlug = dash.space.slug
        }
      } catch {
        /* non-blocking space display enrichment */
      }
    } catch {
      /* fallback if teacher space is suspended or not yet bound */
    }
  }

  return base
}

export const authSessionApi = {
  async login(payload: LoginPayload): Promise<{ token: string; loginInfo: LoginResponseDto }> {
    const loginInfo = await http.post<LoginResponseDto>(
      '/auth/login',
      {
        phone: normalizeEgyptianPhone(payload.phone),
        password: payload.password,
      },
      { auth: false },
    )
    const token = extractJwtString(loginInfo.accessToken)
    if (!token) {
      throw new Error('لم يتم استلام رمز الجلسة من الخادم')
    }
    return { token, loginInfo }
  },

  async fetchMe(): Promise<AuthenticatedSessionUser> {
    const me = await http.get<UserAccountViewDto>('/auth/me')
    return assembleSessionUser(me)
  },

  async logout(): Promise<void> {
    await http.post<void>('/auth/logout', {}, { auth: true })
  },

  async uploadAvatar(file: File): Promise<UserAccountViewDto> {
    const fd = new FormData()
    fd.append('file', file)
    return http.post<UserAccountViewDto>('/account/avatar', fd)
  },

  async removeAvatar(): Promise<UserAccountViewDto> {
    return http.del<UserAccountViewDto>('/account/avatar')
  },
}
