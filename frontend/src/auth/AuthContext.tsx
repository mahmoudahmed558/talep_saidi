import React, { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react'
import { Navigate, Outlet, useLocation, useNavigate } from 'react-router-dom'
import { authSessionApi } from '@/api/auth-api'
import {
  refreshSession,
  setAccessToken,
  setDeviceBlockedHandler,
  setSessionExpiredHandler,
} from '@/api/http'
import type { AuthenticatedSessionUser, Role, StaffPermission } from '@/api/types'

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
  hasPermission: (permission: StaffPermission) => boolean
}

const AuthContext = createContext<AuthContextValue | null>(null)

export function AuthProvider({ children }: { children: React.ReactNode }) {
  const [user, setUser] = useState<AuthenticatedSessionUser | null>(null)
  const [bootstrapping, setBootstrapping] = useState(true)
  const navigate = useNavigate()

  useEffect(() => {
    setSessionExpiredHandler(() => {
      setUser(null)
      setAccessToken(null)
      navigate('/session-expired', { replace: true })
    })
    setDeviceBlockedHandler(() => {
      navigate('/device-blocked', { replace: true })
    })
    return () => {
      setSessionExpiredHandler(null)
      setDeviceBlockedHandler(null)
    }
  }, [navigate])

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
    () => ({ user, bootstrapping, login, logout, refreshUser, hasPermission }),
    [user, bootstrapping, login, logout, refreshUser, hasPermission],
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
