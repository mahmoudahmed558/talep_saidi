import { Link } from 'react-router-dom'
import { Bell, Home, Shield, UserCircle2 } from 'lucide-react'
import { EGYPTIAN_GOVERNORATES, GRADE_LABELS, ROLE_LABELS } from '@/api/types'
import { roleHomePath, useAuth } from '@/auth/AuthContext'
import { Badge, Button, Card, PageHeader } from '@/components/ui'
import { SAIDI_DICTIONARY } from '@/constants/saidi-dictionary'

/* ==================== G-01: SHARED PROFILE («بطاقتك») ==================== */
export function ProfilePage() {
  const { user } = useAuth()
  if (!user) return null

  const govLabel =
    EGYPTIAN_GOVERNORATES.find((g) => g.code === user.governorate)?.label ?? user.governorate

  return (
    <div className="mx-auto max-w-3xl space-y-6 py-2 sm:py-4">
      <PageHeader
        title={SAIDI_DICTIONARY.auth.profile.title}
        subtitle={SAIDI_DICTIONARY.auth.profile.subtitle}
        actions={
          <>
            <Link to="/settings/security">
              <Button size="sm" variant="primary">
                <Shield className="size-4" /> {SAIDI_DICTIONARY.auth.securitySettings.title}
              </Button>
            </Link>
            <Link to="/notifications">
              <Button size="sm" variant="outline">
                <Bell className="size-4" /> {SAIDI_DICTIONARY.student.notifications.title}
              </Button>
            </Link>
          </>
        }
      />

      <Card className="space-y-5">
        <div className="flex flex-wrap items-center gap-4">
          <div className="grid size-16 place-items-center rounded-2xl bg-[var(--color-navy)] text-[#fffaec] shrink-0">
            <UserCircle2 className="size-9" />
          </div>
          <div className="min-w-0">
            <h2 className="text-xl font-extrabold text-[var(--color-navy)] truncate">{user.fullName}</h2>
            <div className="flex flex-wrap gap-2 mt-1">
              <Badge tone="sage">{ROLE_LABELS[user.role] ?? user.role}</Badge>
              <Badge tone="success">{user.status === 'ACTIVE' ? 'حساب نشط' : user.status}</Badge>
            </div>
          </div>
        </div>

        <dl className="grid gap-4 sm:grid-cols-2 pt-4 border-t border-[var(--color-line)] text-sm">
          <div>
            <dt className="text-xs text-[var(--color-muted)]">رقم الموبايل</dt>
            <dd className="font-bold ltr text-right">{user.phone}</dd>
          </div>
          {user.email && (
            <div>
              <dt className="text-xs text-[var(--color-muted)]">البريد الإلكتروني</dt>
              <dd className="font-bold ltr text-right break-all">{user.email}</dd>
            </div>
          )}
          {user.gradeLevel && (
            <div>
              <dt className="text-xs text-[var(--color-muted)]">الصف الدراسي</dt>
              <dd className="font-bold">{GRADE_LABELS[user.gradeLevel]}</dd>
            </div>
          )}
          {govLabel && (
            <div>
              <dt className="text-xs text-[var(--color-muted)]">المحافظة</dt>
              <dd className="font-bold">{govLabel}</dd>
            </div>
          )}
          {user.teacherDisplayName && (
            <div>
              <dt className="text-xs text-[var(--color-muted)]">ديوان الأستاذ المرتبط</dt>
              <dd className="font-bold">{user.teacherDisplayName}</dd>
            </div>
          )}
        </dl>

        <div className="pt-2">
          <Link to={roleHomePath(user.role)}>
            <Button variant="secondary" size="sm">
              <Home className="size-4" /> العودة إلى ساحتك الرئيسية
            </Button>
          </Link>
        </div>
      </Card>
    </div>
  )
}
