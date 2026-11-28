import React, { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from 'react'
import { Navigate, Outlet, useLocation, useNavigate } from 'react-router-dom'
import { applyTeacherScopeToSessionUser, authSessionApi } from '@/api/auth-api'
import {
  http,
  refreshSession,
  setAccessToken,
  setDeviceBlockedHandler,
  setPermissionDeniedHandler,
  setSessionExpiredHandler,
} from '@/api/http'
import type { AuthenticatedSessionUser, Role, StaffPermission, TeacherScopeViewDto } from '@/api/types'

export function roleHomePath(role?: Role): string {
  switch (role) {
    case 'STUDENT':
      return '/student/dashboard'
    case 'TEACHER':
      return '/teacher/dashboard'
    case 'MODERATOR':
      return '/moderator/dashboard'
    case 'SUPER_ADMIN':
      return '/admin/dashboard'
    case 'SUPPORT':
      return '/support/students'
    default:
      return '/'
  }
}

interface AuthContextValue {
  user: AuthenticatedSessionUser | null
  bootstrapping: boolean
  login: (phone: string, password: string) => Promise<AuthenticatedSessionUser>
  logout: () => Promise<void>
  refreshUser: () => Promise<void>
  refreshPermissions: (force?: boolean) => Promise<void>
  hasPermission: (permission: StaffPermission) => boolean
}

const AuthContext = createContext<AuthContextValue | null>(null)
const SCOPE_REFRESH_MIN_INTERVAL_MS = 2000

export function AuthProvider({ children }: { children: React.ReactNode }) {
  const [user, setUser] = useState<AuthenticatedSessionUser | null>(null)
  const [bootstrapping, setBootstrapping] = useState(true)
  const lastScopeRefreshRef = useRef(0)
  const userRoleRef = useRef<Role | undefined>(undefined)
  const navigate = useNavigate()

  useEffect(() => {
    userRoleRef.current = user?.role
  }, [user?.role])

  const refreshPermissions = useCallback(async (force = false) => {
    const role = userRoleRef.current
    if (role !== 'MODERATOR' && role !== 'TEACHER') return
    const now = Date.now()
    if (!force && now - lastScopeRefreshRef.current < SCOPE_REFRESH_MIN_INTERVAL_MS) return
    lastScopeRefreshRef.current = now
    try {
      const scope = await http.get<TeacherScopeViewDto>('/teacher/scope')
      setUser((prev) => {
        if (!prev || (prev.role !== 'MODERATOR' && prev.role !== 'TEACHER')) return prev
        return applyTeacherScopeToSessionUser({ ...prev }, scope)
      })
    } catch {
      /* keep current session; 401 handled globally */
    }
  }, [])

  useEffect(() => {
    setSessionExpiredHandler(() => {
      setUser(null)
      setAccessToken(null)
      navigate('/session-expired', { replace: true })
    })
    setDeviceBlockedHandler(() => {
      navigate('/device-blocked', { replace: true })
    })
    setPermissionDeniedHandler(() => {
      void refreshPermissions(true)
    })
    return () => {
      setSessionExpiredHandler(null)
      setDeviceBlockedHandler(null)
      setPermissionDeniedHandler(null)
    }
  }, [navigate, refreshPermissions])

  useEffect(() => {
    if (user?.role !== 'MODERATOR') return
    const handleVisibility = () => {
      if (document.visibilityState === 'visible') {
        void refreshPermissions()
      }
    }
    const handleFocus = () => {
      void refreshPermissions()
    }
    document.addEventListener('visibilitychange', handleVisibility)
    window.addEventListener('focus', handleFocus)
    return () => {
      document.removeEventListener('visibilitychange', handleVisibility)
      window.removeEventListener('focus', handleFocus)
    }
  }, [user?.role, refreshPermissions])

  useEffect(() => {
    let mounted = true
    ;(async () => {
      const refreshed = await refreshSession()
      if (refreshed) {
        try {
          const sessionUser = await authSessionApi.fetchMe()
          if (mounted) setUser(sessionUser)
        } catch {
          setAccessToken(null)
        }
      }
      if (mounted) setBootstrapping(false)
    })()
    return () => {
      mounted = false
    }
  }, [])

  const login = useCallback(async (phone: string, password: string) => {
    const { token } = await authSessionApi.login({ phone, password })
    setAccessToken(token)
    const sessionUser = await authSessionApi.fetchMe()
    setUser(sessionUser)
    return sessionUser
  }, [])

  const logout = useCallback(async () => {
    try {
      await authSessionApi.logout()
    } catch {
      /* always clear local state even if network fails */
    }
    setAccessToken(null)
    setUser(null)
  }, [])

  const refreshUser = useCallback(async () => {
    const sessionUser = await authSessionApi.fetchMe()
    setUser(sessionUser)
  }, [])

  const hasPermission = useCallback(
    (permission: StaffPermission) => {
      if (!user) return false
      if (user.role === 'TEACHER' || user.role === 'SUPER_ADMIN') return true
      return user.permissions.includes(permission)
    },
    [user],
  )

  const value = useMemo(
    () => ({ user, bootstrapping, login, logout, refreshUser, refreshPermissions, hasPermission }),
    [user, bootstrapping, login, logout, refreshUser, refreshPermissions, hasPermission],
  )

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext)
  if (!ctx) throw new Error('useAuth must be used inside AuthProvider')
  return ctx
}

export function RequireAuth() {
  const { user, bootstrapping } = useAuth()
  const location = useLocation()

  if (bootstrapping) {
    return (
      <div className="min-h-[60dvh] flex flex-col items-center justify-center gap-3 px-4 text-center">
        <img src="/assets/8459e.png" alt="" width={56} height={56} className="size-14 animate-pulse object-contain" />
        <p className="text-sm font-bold text-[var(--color-navy)]">جاري فتح باب الدار والتحقق من جلستك...</p>
      </div>
    )
  }

  if (!user) {
    return <Navigate to="/login" state={{ from: location.pathname + location.search }} replace />
  }

  return <Outlet />
}

export function RequireRole({ allow }: { allow: Role[] }) {
  const { user, bootstrapping } = useAuth()
  const location = useLocation()

  if (bootstrapping) {
    return (
      <div className="min-h-[60dvh] flex flex-col items-center justify-center gap-3 px-4 text-center">
        <img src="/assets/8459e.png" alt="" width={56} height={56} className="size-14 animate-pulse object-contain" />
        <p className="text-sm font-bold text-[var(--color-navy)]">جاري التحقق من صلاحيات الديوان...</p>
      </div>
    )
  }

  if (!user) {
    return <Navigate to="/login" state={{ from: location.pathname + location.search }} replace />
  }

  if (!allow.includes(user.role)) {
    return <Navigate to="/forbidden" state={{ attempted: location.pathname }} replace />
  }

  return <Outlet />
}

export function PermissionGate({
  permission,
  fallback = null,
  children,
}: {
  permission: StaffPermission
  fallback?: React.ReactNode
  children: React.ReactNode
}) {
  const { hasPermission } = useAuth()
  return hasPermission(permission) ? <>{children}</> : <>{fallback}</>
}
