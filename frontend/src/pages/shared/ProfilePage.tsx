import React, { useRef, useState } from 'react'
import { Link } from 'react-router-dom'
import { Bell, Camera, Home, Shield, Trash2, UserCircle2 } from 'lucide-react'
import { authSessionApi } from '@/api/auth-api'
import { getArabicErrorMessage } from '@/api/http'
import { EGYPTIAN_GOVERNORATES, GRADE_LABELS, ROLE_LABELS } from '@/api/types'
import { roleHomePath, useAuth } from '@/auth/AuthContext'
import { Alert, Badge, Button, Card, PageHeader, useToast } from '@/components/ui'
import { SAIDI_DICTIONARY } from '@/constants/saidi-dictionary'
import { canRoleManageAvatar, resolveMediaUrl, validateImageFileClientSide } from '@/lib/media'

/* ==================== G-01: SHARED PROFILE («بطاقتك» — ISS-08 Avatar Support) ==================== */
export function ProfilePage() {
  const { user, refreshUser } = useAuth()
  const toast = useToast()
  const fileInputRef = useRef<HTMLInputElement | null>(null)
  const [uploading, setUploading] = useState(false)
  const [removing, setRemoving] = useState(false)
  const [avatarError, setAvatarError] = useState<string | null>(null)
  const [imgBroken, setImgBroken] = useState(false)

  if (!user) return null

  const govLabel =
    EGYPTIAN_GOVERNORATES.find((g) => g.code === user.governorate)?.label ?? user.governorate
  const avatarAllowed = canRoleManageAvatar(user.role)
  const resolvedAvatarUrl = avatarAllowed && !imgBroken ? resolveMediaUrl(user.avatarKey) : null

  const handleAvatarChange = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0]
    e.target.value = ''
    if (!file) return

    const errMsg = validateImageFileClientSide(file)
    if (errMsg) {
      setAvatarError(errMsg)
      toast(errMsg, 'danger')
      return
    }

    setAvatarError(null)
    setUploading(true)
    try {
      await authSessionApi.uploadAvatar(file)
      setImgBroken(false)
      await refreshUser()
      toast('تم تحديث صورتك الشخصية بنجاح.', 'success')
    } catch (err) {
      const msg = getArabicErrorMessage(err)
      setAvatarError(msg)
      toast(msg, 'danger')
    } finally {
      setUploading(false)
    }
  }

  const handleRemoveAvatar = async () => {
    setAvatarError(null)
    setRemoving(true)
    try {
      await authSessionApi.removeAvatar()
      setImgBroken(false)
      await refreshUser()
      toast('تمت إزالة الصورة الشخصية والعودة للشعار التراثي.', 'info')
    } catch (err) {
      const msg = getArabicErrorMessage(err)
      setAvatarError(msg)
      toast(msg, 'danger')
    } finally {
      setRemoving(false)
    }
  }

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
        <div className="flex flex-wrap items-center justify-between gap-4">
          <div className="flex flex-wrap items-center gap-4 min-w-0">
            {resolvedAvatarUrl ? (
              <img
                src={resolvedAvatarUrl}
                alt={user.fullName}
                onError={() => setImgBroken(true)}
                className="size-18 sm:size-20 rounded-2xl object-cover border-2 border-[var(--color-sage)] bg-[var(--color-parchment)] shrink-0"
              />
            ) : (
              <div className="grid size-16 sm:size-20 place-items-center rounded-2xl bg-[var(--color-navy)] text-[#fffaec] shrink-0">
                <UserCircle2 className="size-10" />
              </div>
            )}

            <div className="min-w-0">
              <h2 className="text-xl font-extrabold text-[var(--color-navy)] truncate">{user.fullName}</h2>
              <div className="flex flex-wrap gap-2 mt-1">
                <Badge tone="sage">{ROLE_LABELS[user.role] ?? user.role}</Badge>
                <Badge tone="success">{user.status === 'ACTIVE' ? 'حساب نشط' : user.status}</Badge>
              </div>
            </div>
          </div>

          {/* Strictly STUDENT, TEACHER, MODERATOR, SUPPORT only — SUPER_ADMIN excluded per ISS-08 */}
          {avatarAllowed && (
            <div className="flex flex-wrap items-center gap-2">
              <input
                ref={fileInputRef}
                type="file"
                accept="image/jpeg,image/png,image/webp,.jpg,.jpeg,.png,.webp"
                aria-label="رفع الصورة الشخصية"
                className="sr-only"
                onChange={(e) => void handleAvatarChange(e)}
              />
              <Button
                type="button"
                size="sm"
                variant="outline"
                loading={uploading}
                onClick={() => fileInputRef.current?.click()}
              >
                <Camera className="size-4" /> {user.avatarKey ? 'تغيير الصورة الشخصية' : 'رفع صورة شخصية'}
              </Button>
              {user.avatarKey && (
                <Button
                  type="button"
                  size="sm"
                  variant="ghost"
                  loading={removing}
                  onClick={() => void handleRemoveAvatar()}
                >
                  <Trash2 className="size-4 text-[var(--color-danger)]" /> حذف الصورة
                </Button>
              )}
            </div>
          )}
        </div>

        {avatarAllowed && (
          <p className="text-xs text-[var(--color-muted)]">
            الصيغ المسموحة للصورة الشخصية: JPEG و PNG و WebP فقط (حد أقصى ٥ ميجابايت، مع تنظيف البيانات الوصفية تلقائيًا).
          </p>
        )}

        {avatarError && <Alert tone="danger">{avatarError}</Alert>}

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
