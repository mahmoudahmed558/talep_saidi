import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  AlertTriangle,
  BookOpen,
  CheckCircle2,
  Eye,
  Film,
  KeyRound,
  Megaphone,
  Plus,
  RefreshCw,
  RotateCcw,
  Search,
  ShieldAlert,
  ShieldCheck,
  Unlock,
  UserPlus,
  Users,
  XCircle,
} from 'lucide-react'
import {
  adminApi,
  type AdminBroadcastDto,
  type AdminCourseOversightDto,
  type AdminEnrollmentRowDto,
  type AdminMediaAssetDto,
  type AdminUserGovernanceDto,
  type BannerSeverity,
  type BroadcastAudienceType,
  type BroadcastPreviewDto,
  type InspectActivationCodeDto,
} from '@/api/admin-support-api'
import { getArabicErrorMessage } from '@/api/http'
import {
  Alert,
  Badge,
  Button,
  Card,
  EmptyState,
  ErrorState,
  Input,
  Modal,
  PageHeader,
  Pagination,
  ResponsiveDataView,
  SearchField,
  Select,
  SkeletonBlocks,
  StatCard,
  Tabs,
  Textarea,
  useToast,
} from '@/components/ui'
import { SAIDI_DICTIONARY } from '@/constants/saidi-dictionary'
import { formatDate, formatNumber, normalizeEgyptianPhone } from '@/lib/format'

const ROLE_LABELS: Record<string, string> = {
  STUDENT: 'طالب',
  TEACHER: 'أستاذ',
  MODERATOR: 'معاون',
  SUPPORT: 'دعم فني',
  SUPER_ADMIN: 'مدير أعلى',
}

const STATUS_LABELS: Record<string, string> = {
  ACTIVE: 'نشط',
  SUSPENDED: 'موقوف',
  PENDING_VERIFICATION: 'بانتظار التحقق',
  DELETED: 'محذوف',
}

const AUDIENCE_LABELS: Record<BroadcastAudienceType, string> = {
  ALL_USERS: 'جميع المستخدمين النشطين',
  ALL_STUDENTS: 'جميع الطلاب النشطين',
  STUDENTS_BY_GRADE: 'طلاب صف دراسي محدد',
  ALL_TEACHERS: 'جميع الأساتذة النشطين',
  ALL_MODERATORS: 'جميع المعاونين النشطين',
  TEACHER_SPACE_STUDENTS: 'طلاب مساحة أستاذ محدد',
}

function generateIdempotencyKey(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return `bcast-${crypto.randomUUID()}`
  }
  return `bcast-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`
}

/* ==================== MODULE 2: USER GOVERNANCE & PRIVILEGED PROVISIONING ==================== */
export function AdminUsersPage() {
  const qc = useQueryClient()
  const toast = useToast()

  const [roleFilter, setRoleFilter] = useState('')
  const [statusFilter, setStatusFilter] = useState('')
  const [query, setQuery] = useState('')
  const [uiPage, setUiPage] = useState(1)

  const [createOpen, setCreateOpen] = useState(false)
  const [createForm, setCreateForm] = useState({
    fullName: '',
    phone: '',
    email: '',
    password: '',
    role: 'SUPPORT' as 'SUPPORT' | 'SUPER_ADMIN',
    confirmElevatedCreation: false,
    reason: '',
  })

  const [actionModal, setActionModal] = useState<{
    kind: 'suspend' | 'activate' | 'unlock'
    user: AdminUserGovernanceDto
    reason: string
  } | null>(null)

  const usersQ = useQuery({
    queryKey: ['admin-governance-users', roleFilter, statusFilter, query, uiPage],
    queryFn: () => adminApi.listUsers({ role: roleFilter, status: statusFilter, query, uiPage, size: 20 }),
  })

  const refresh = () => void qc.invalidateQueries({ queryKey: ['admin-governance-users'] })

  const createMut = useMutation({
    mutationFn: () =>
      adminApi.createPrivilegedUser({
        fullName: createForm.fullName.trim(),
        phone: normalizeEgyptianPhone(createForm.phone),
        email: createForm.email.trim() || null,
        password: createForm.password,
        role: createForm.role,
        confirmElevatedCreation: createForm.confirmElevatedCreation,
        reason: createForm.reason.trim(),
      }),
    onSuccess: (created) => {
      setCreateOpen(false)
      setCreateForm({
        fullName: '',
        phone: '',
        email: '',
        password: '',
        role: 'SUPPORT',
        confirmElevatedCreation: false,
        reason: '',
      })
      toast(`تم إنشاء الحساب الصلاحي (${ROLE_LABELS[created.role] ?? created.role}) وتوثيق القرار بنجاح.`, 'success')
      refresh()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const actionMut = useMutation({
    mutationFn: () => {
      const m = actionModal!
      if (m.kind === 'suspend') return adminApi.suspendUser(m.user.userId, m.reason.trim())
      if (m.kind === 'activate') return adminApi.activateUser(m.user.userId, m.reason.trim())
      return adminApi.unlockUser(m.user.userId, m.reason.trim())
    },
    onSuccess: () => {
      const kind = actionModal?.kind
      setActionModal(null)
      toast(
        kind === 'suspend'
          ? 'تم إيقاف الحساب وإنهاء جلساته النشطة وتدوين السبب.'
          : kind === 'activate'
            ? 'تمت إعادة تفعيل الحساب بنجاح.'
            : 'تم فك قفل الحساب وتصفير محاولات الدخول الفاشلة.',
        'success',
      )
      refresh()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  return (
    <div className="space-y-6">
      <PageHeader
        title={SAIDI_DICTIONARY.admin.users.title}
        subtitle={SAIDI_DICTIONARY.admin.users.subtitle}
        actions={
          <Button size="sm" variant="primary" onClick={() => setCreateOpen(true)}>
            <UserPlus className="size-4" /> إنشاء حساب دعم / إدارة عليا
          </Button>
        }
      />

      <Alert tone="info" title="ضوابط حماية الخصوصية وحماية آخر مدير أعلى (ADM-005)">
        تظهر أرقام الهواتف والبريد الإلكتروني بصيغة مقنّعة فقط في قوائم الحوكمة. يُمنع إيقاف أو تعطيل آخر حساب مدير أعلى نشط على المنصة تلقائيًا.
      </Alert>

      <div className="grid gap-3 sm:grid-cols-4 items-end">
        <div className="sm:col-span-2">
          <SearchField
            value={query}
            onChange={(v) => {
              setQuery(v)
              setUiPage(1)
            }}
            placeholder="ابحث بالاسم أو الهاتف أو البريد الإلكتروني..."
          />
        </div>
        <Select
          label="الدور"
          value={roleFilter}
          onChange={(e) => {
            setRoleFilter(e.target.value)
            setUiPage(1)
          }}
        >
          <option value="">كل الأدوار</option>
          <option value="STUDENT">طالب</option>
          <option value="TEACHER">أستاذ</option>
          <option value="MODERATOR">معاون</option>
          <option value="SUPPORT">دعم فني</option>
          <option value="SUPER_ADMIN">مدير أعلى</option>
        </Select>
        <Select
          label="الحالة"
          value={statusFilter}
          onChange={(e) => {
            setStatusFilter(e.target.value)
            setUiPage(1)
          }}
        >
          <option value="">كل الحالات</option>
          <option value="ACTIVE">نشط</option>
          <option value="SUSPENDED">موقوف</option>
          <option value="PENDING_VERIFICATION">بانتظار التحقق</option>
          <option value="DELETED">محذوف</option>
        </Select>
      </div>

      {usersQ.isLoading ? (
        <SkeletonBlocks rows={4} />
      ) : usersQ.isError || !usersQ.data ? (
        <ErrorState message={getArabicErrorMessage(usersQ.error)} onRetry={() => usersQ.refetch()} />
      ) : (
        <>
          <ResponsiveDataView
            items={usersQ.data.items}
            keyExtractor={(u) => u.userId}
            emptyTitle="لا توجد حسابات مطابقة للبحث"
            columns={[
              {
                key: 'name',
                header: 'المستخدم',
                render: (u) => (
                  <div>
                    <p className="font-extrabold text-[var(--color-navy)]">{u.fullName}</p>
                    <p className="text-xs text-[var(--color-muted)] ltr text-right">
                      {u.maskedPhone} {u.maskedEmail ? `• ${u.maskedEmail}` : ''}
                    </p>
                  </div>
                ),
              },
              {
                key: 'role',
                header: 'الدور',
                render: (u) => (
                  <Badge tone={u.role === 'SUPER_ADMIN' ? 'danger' : u.role === 'SUPPORT' ? 'sage' : 'neutral'}>
                    {ROLE_LABELS[u.role] ?? u.role}
                  </Badge>
                ),
              },
              {
                key: 'status',
                header: 'الحالة والأمان',
                render: (u) => (
                  <div className="flex flex-wrap gap-1">
                    <Badge tone={u.status === 'ACTIVE' ? 'success' : u.status === 'SUSPENDED' ? 'danger' : 'warning'}>
                      {STATUS_LABELS[u.status] ?? u.status}
                    </Badge>
                    {u.locked && <Badge tone="warning">مقفول</Badge>}
                    {u.hasActiveSession && <Badge tone="sage">جلسة نشطة</Badge>}
                  </div>
                ),
              },
              {
                key: 'created',
                header: 'تاريخ الإنشاء',
                render: (u) => <span className="text-xs whitespace-nowrap">{formatDate(u.createdAt, true)}</span>,
              },
              {
                key: 'actions',
                header: 'الإجراءات',
                render: (u) => (
                  <div className="flex flex-wrap gap-1.5">
                    {u.status === 'ACTIVE' && (
                      <Button
                        size="sm"
                        variant="danger"
                        onClick={() => setActionModal({ kind: 'suspend', user: u, reason: '' })}
                      >
                        إيقاف
                      </Button>
                    )}
                    {u.status === 'SUSPENDED' && (
                      <Button
                        size="sm"
                        variant="sage"
                        onClick={() => setActionModal({ kind: 'activate', user: u, reason: '' })}
                      >
                        تفعيل
                      </Button>
                    )}
                    {(u.locked || u.failedLoginCount > 0) && (
                      <Button
                        size="sm"
                        variant="outline"
                        onClick={() => setActionModal({ kind: 'unlock', user: u, reason: '' })}
                      >
                        <Unlock className="size-3.5" /> فك القفل
                      </Button>
                    )}
                  </div>
                ),
              },
            ]}
            renderMobileCard={(u) => (
              <Card className="space-y-2.5">
                <div className="flex items-start justify-between gap-2">
                  <div>
                    <p className="font-extrabold text-[var(--color-navy)]">{u.fullName}</p>
                    <p className="text-xs text-[var(--color-muted)] ltr text-right">{u.maskedPhone}</p>
                  </div>
                  <Badge tone={u.role === 'SUPER_ADMIN' ? 'danger' : 'neutral'}>{ROLE_LABELS[u.role] ?? u.role}</Badge>
                </div>
                <div className="flex flex-wrap gap-1.5">
                  <Badge tone={u.status === 'ACTIVE' ? 'success' : 'danger'}>{STATUS_LABELS[u.status] ?? u.status}</Badge>
                  {u.locked && <Badge tone="warning">مقفول</Badge>}
                </div>
                <div className="flex flex-wrap gap-2 pt-1">
                  {u.status === 'ACTIVE' && (
                    <Button size="sm" variant="danger" onClick={() => setActionModal({ kind: 'suspend', user: u, reason: '' })}>
                      إيقاف الحساب
                    </Button>
                  )}
                  {u.status === 'SUSPENDED' && (
                    <Button size="sm" variant="sage" onClick={() => setActionModal({ kind: 'activate', user: u, reason: '' })}>
                      إعادة التفعيل
                    </Button>
                  )}
                  {(u.locked || u.failedLoginCount > 0) && (
                    <Button size="sm" variant="outline" onClick={() => setActionModal({ kind: 'unlock', user: u, reason: '' })}>
                      فك القفل
                    </Button>
                  )}
                </div>
              </Card>
            )}
          />
          <Pagination
            page={usersQ.data.uiPage}
            pageSize={usersQ.data.size}
            total={usersQ.data.totalElements}
            onPageChange={setUiPage}
          />
        </>
      )}

      {/* Guarded Privileged User Creation Modal */}
      <Modal
        open={createOpen}
        onClose={() => setCreateOpen(false)}
        title="إنشاء حساب صلاحي (دعم فني / إدارة عليا)"
        maxWidthClass="sm:max-w-lg"
        footer={
          <>
            <Button variant="ghost" onClick={() => setCreateOpen(false)}>
              إلغاء
            </Button>
            <Button
              variant="primary"
              loading={createMut.isPending}
              disabled={
                !createForm.fullName.trim() ||
                !createForm.phone.trim() ||
                createForm.password.length < 10 ||
                !createForm.confirmElevatedCreation ||
                createForm.reason.trim().length < 5
              }
              onClick={() => createMut.mutate()}
            >
              تأكيد الإنشاء الصلاحي
            </Button>
          </>
        }
      >
        <div className="space-y-3.5">
          <Alert tone="warning" title="إجراء عالي الحساسية">
            إنشاء حسابات الدعم الفني أو الإدارة العليا يُوثَّق بالكامل في دفتر التدقيق الأمني ويتطلب تأكيدًا صريحًا وسببًا إداريًا.
          </Alert>
          <Select
            label="الدور الممنوح"
            value={createForm.role}
            onChange={(e) => setCreateForm({ ...createForm, role: e.target.value as 'SUPPORT' | 'SUPER_ADMIN' })}
          >
            <option value="SUPPORT">فريق الدعم الفني (SUPPORT)</option>
            <option value="SUPER_ADMIN">مدير أعلى للمنصة (SUPER_ADMIN)</option>
          </Select>
          <div className="grid gap-3 sm:grid-cols-2">
            <Input
              label="الاسم الكامل"
              required
              value={createForm.fullName}
              onChange={(e) => setCreateForm({ ...createForm, fullName: e.target.value })}
            />
            <Input
              label="رقم الموبايل المصري"
              required
              value={createForm.phone}
              onChange={(e) => setCreateForm({ ...createForm, phone: e.target.value })}
              className="ltr"
            />
          </div>
          <div className="grid gap-3 sm:grid-cols-2">
            <Input
              label="البريد الإلكتروني (اختياري)"
              type="email"
              value={createForm.email}
              onChange={(e) => setCreateForm({ ...createForm, email: e.target.value })}
              className="ltr"
            />
            <Input
              label="كلمة المرور (١٠ أحرف على الأقل)"
              type="password"
              required
              value={createForm.password}
              onChange={(e) => setCreateForm({ ...createForm, password: e.target.value })}
            />
          </div>
          <Textarea
            label="السبب الإداري للإنشاء (إلزامي — ٥ أحرف على الأقل)"
            required
            value={createForm.reason}
            onChange={(e) => setCreateForm({ ...createForm, reason: e.target.value })}
            placeholder="مثال: تعيين موظف دعم فني جديد لمناوبة الامتحانات..."
          />
          <label className="flex items-start gap-2.5 rounded-xl border border-[var(--color-line)] bg-[var(--color-parchment)]/50 p-3 text-xs font-bold text-[var(--color-navy)] cursor-pointer">
            <input
              type="checkbox"
              checked={createForm.confirmElevatedCreation}
              onChange={(e) => setCreateForm({ ...createForm, confirmElevatedCreation: e.target.checked })}
              className="mt-0.5 size-4"
            />
            <span>أُقرّ بأنني أُنشئ حسابًا ذا صلاحيات مرتفعة بعد التحقق من هوية صاحبه وأتحمّل توثيق القرار في سجل التدقيق.</span>
          </label>
        </div>
      </Modal>

      {/* Suspend / Activate / Unlock Reason Modal */}
      <Modal
        open={Boolean(actionModal)}
        onClose={() => setActionModal(null)}
        title={
          actionModal?.kind === 'suspend'
            ? `إيقاف حساب: ${actionModal.user.fullName}`
            : actionModal?.kind === 'activate'
              ? `إعادة تفعيل حساب: ${actionModal.user.fullName}`
              : `فك قفل حساب: ${actionModal?.user.fullName ?? ''}`
        }
        footer={
          <>
            <Button variant="ghost" onClick={() => setActionModal(null)}>
              إلغاء
            </Button>
            <Button
              variant={actionModal?.kind === 'suspend' ? 'danger' : 'primary'}
              loading={actionMut.isPending}
              disabled={(actionModal?.reason.trim().length ?? 0) < 5}
              onClick={() => actionMut.mutate()}
            >
              تأكيد التنفيذ وتوثيق السبب
            </Button>
          </>
        }
      >
        <Textarea
          label="السبب الإداري الإلزامي (٥ أحرف على الأقل)"
          required
          value={actionModal?.reason ?? ''}
          onChange={(e) => actionModal && setActionModal({ ...actionModal, reason: e.target.value })}
          placeholder="اكتب السبب الواضح لهذا الإجراء لتوثيقه في دفتر الحركة..."
        />
      </Modal>
    </div>
  )
}

/* ==================== MODULE 4: GLOBAL COURSE & CONTENT OVERSIGHT ==================== */
export function AdminCoursesPage() {
  const qc = useQueryClient()
  const toast = useToast()

  const [query, setQuery] = useState('')
  const [statusFilter, setStatusFilter] = useState('')
  const [suspendedFilter, setSuspendedFilter] = useState<'' | 'true' | 'false'>('')
  const [uiPage, setUiPage] = useState(1)

  const [actionModal, setActionModal] = useState<{
    mode: 'suspend' | 'restore'
    course: AdminCourseOversightDto
    reason: string
  } | null>(null)

  const coursesQ = useQuery({
    queryKey: ['admin-global-courses', statusFilter, suspendedFilter, query, uiPage],
    queryFn: () =>
      adminApi.listGlobalCourses({
        status: statusFilter,
        adminSuspended: suspendedFilter === '' ? '' : suspendedFilter === 'true',
        query,
        uiPage,
        size: 15,
      }),
  })

  const refresh = () => void qc.invalidateQueries({ queryKey: ['admin-global-courses'] })

  const actionMut = useMutation({
    mutationFn: () =>
      actionModal!.mode === 'suspend'
        ? adminApi.emergencySuspendCourse(actionModal!.course.courseId, actionModal!.reason.trim())
        : adminApi.restoreSuspendedCourse(actionModal!.course.courseId, actionModal!.reason.trim()),
    onSuccess: () => {
      const isSuspend = actionModal?.mode === 'suspend'
      setActionModal(null)
      toast(
        isSuspend
          ? 'تم تفعيل إيقاف الطوارئ للمقرر وإخفاؤه فورًا عن المتجر والطلاب مع إشعار الأستاذ.'
          : 'تم رفع إيقاف الطوارئ الإداري وإعادة المقرر لحالته السابقة.',
        isSuspend ? 'info' : 'success',
      )
      refresh()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  return (
    <div className="space-y-6">
      <PageHeader
        title={SAIDI_DICTIONARY.admin.courses.title}
        subtitle={SAIDI_DICTIONARY.admin.courses.subtitle}
      />

      <Alert tone="warning" title="إيقاف الطوارئ الإداري ≠ الأرشفة أو الحذف">
        يُخفي إيقاف الطوارئ المقرر فورًا عن الواجهة العامة والطلاب ويمنع إعادة نشره من الأستاذ لحين المراجعة الإدارية، دون حذف أي دروس أو اشتراكات أو درجات محفوظة.
      </Alert>

      <div className="grid gap-3 sm:grid-cols-4 items-end">
        <div className="sm:col-span-2">
          <SearchField
            value={query}
            onChange={(v) => {
              setQuery(v)
              setUiPage(1)
            }}
            placeholder="ابحث بعنوان المقرر أو المعرّف المختصر أو اسم الأستاذ..."
          />
        </div>
        <Select
          label="حالة المقرر"
          value={statusFilter}
          onChange={(e) => {
            setStatusFilter(e.target.value)
            setUiPage(1)
          }}
        >
          <option value="">الكل</option>
          <option value="PUBLISHED">منشور</option>
          <option value="APPROVED">معتمد</option>
          <option value="PENDING_REVIEW">قيد المراجعة</option>
          <option value="DRAFT">مسودة</option>
          <option value="ARCHIVED">مؤرشف</option>
        </Select>
        <Select
          label="إيقاف الطوارئ"
          value={suspendedFilter}
          onChange={(e) => {
            setSuspendedFilter(e.target.value as '' | 'true' | 'false')
            setUiPage(1)
          }}
        >
          <option value="">الكل</option>
          <option value="true">موقوف طوارئ فقط</option>
          <option value="false">غير موقوف إداريًا</option>
        </Select>
      </div>

      {coursesQ.isLoading ? (
        <SkeletonBlocks rows={4} />
      ) : coursesQ.isError || !coursesQ.data ? (
        <ErrorState message={getArabicErrorMessage(coursesQ.error)} onRetry={() => coursesQ.refetch()} />
      ) : coursesQ.data.items.length === 0 ? (
        <EmptyState title="لا توجد مقررات مطابقة للبحث" />
      ) : (
        <div className="space-y-3">
          {coursesQ.data.items.map((c) => (
            <Card key={c.courseId} className="space-y-3">
              <div className="flex flex-wrap items-start justify-between gap-3">
                <div className="space-y-1 min-w-0">
                  <div className="flex flex-wrap items-center gap-2">
                    <BookOpen className="size-4 text-[var(--color-navy)] shrink-0" />
                    <h2 className="text-base font-extrabold text-[var(--color-navy)]">{c.title}</h2>
                    <Badge tone={c.status === 'PUBLISHED' ? 'success' : 'neutral'}>{c.status}</Badge>
                    <Badge tone="sage">{c.gradeLevel}</Badge>
                    {c.adminSuspended && <Badge tone="danger">إيقاف طوارئ إداري</Badge>}
                  </div>
                  <p className="text-xs text-[var(--color-muted)]">
                    الأستاذ: <strong>{c.teacherDisplayName}</strong> • الدروس: {formatNumber(c.lessonsCount)} • الاشتراكات النشطة: {formatNumber(c.activeEnrollmentsCount)}
                  </p>
                  {c.adminSuspended && c.adminSuspendReason && (
                    <p className="text-xs font-bold text-[var(--color-danger)]">
                      سبب الإيقاف: {c.adminSuspendReason} ({formatDate(c.adminSuspendedAt, true)})
                    </p>
                  )}
                </div>

                <div className="flex gap-2 shrink-0">
                  {c.adminSuspended ? (
                    <Button
                      size="sm"
                      variant="sage"
                      onClick={() => setActionModal({ mode: 'restore', course: c, reason: '' })}
                    >
                      <ShieldCheck className="size-4" /> رفع إيقاف الطوارئ
                    </Button>
                  ) : (
                    <Button
                      size="sm"
                      variant="danger"
                      onClick={() => setActionModal({ mode: 'suspend', course: c, reason: '' })}
                    >
                      <ShieldAlert className="size-4" /> إيقاف طوارئ فوري
                    </Button>
                  )}
                </div>
              </div>
            </Card>
          ))}
          <Pagination
            page={coursesQ.data.uiPage}
            pageSize={coursesQ.data.size}
            total={coursesQ.data.totalElements}
            onPageChange={setUiPage}
          />
        </div>
      )}

      <Modal
        open={Boolean(actionModal)}
        onClose={() => setActionModal(null)}
        title={
          actionModal?.mode === 'suspend'
            ? `تفعيل إيقاف الطوارئ: ${actionModal.course.title}`
            : `رفع إيقاف الطوارئ: ${actionModal?.course.title ?? ''}`
        }
        footer={
          <>
            <Button variant="ghost" onClick={() => setActionModal(null)}>
              إلغاء
            </Button>
            <Button
              variant={actionModal?.mode === 'suspend' ? 'danger' : 'sage'}
              loading={actionMut.isPending}
              disabled={(actionModal?.reason.trim().length ?? 0) < 5}
              onClick={() => actionMut.mutate()}
            >
              تأكيد وتوثيق القرار
            </Button>
          </>
        }
      >
        <div className="space-y-3">
          {actionModal?.mode === 'suspend' && (
            <Alert tone="danger" title="تأثير فوري آمن">
              سيختفي المقرر من الواجهة العامة والطلاب فورًا، وسيصل تنبيه للأستاذ المالك بالسبب، مع الاحتفاظ الكامل بكل الدروس والاشتراكات.
            </Alert>
          )}
          <Textarea
            label="السبب الإداري الإلزامي (٥ أحرف على الأقل)"
            required
            value={actionModal?.reason ?? ''}
            onChange={(e) => actionModal && setActionModal({ ...actionModal, reason: e.target.value })}
            placeholder="مثال: بلاغ محتوى مخالف لحقوق النشر قيد المراجعة الإدارية..."
          />
        </div>
      </Modal>
    </div>
  )
}

/* ==================== MODULE 5: ENROLLMENTS & ACTIVATION CODES OVERSIGHT ==================== */
export function AdminEnrollmentsAndCodesPage() {
  const qc = useQueryClient()
  const toast = useToast()

  const [tab, setTab] = useState<'codes' | 'enrollments'>('codes')
  const [batchesPage, setBatchesPage] = useState(1)
  const [enrollPage, setEnrollPage] = useState(1)
  const [enrollStatus, setEnrollStatus] = useState('')
  const [enrollQuery, setEnrollQuery] = useState('')

  // Safe hash-only code inspection
  const [inspectOpen, setInspectOpen] = useState(false)
  const [inspectCode, setInspectCode] = useState('')
  const [inspectReason, setInspectReason] = useState('')
  const [inspectResult, setInspectResult] = useState<InspectActivationCodeDto | null>(null)

  // Exceptional Grant / Revoke
  const [grantOpen, setGrantOpen] = useState(false)
  const [grantForm, setGrantForm] = useState({ studentId: '', courseId: '', expiresAt: '', reason: '' })
  const [revokeModal, setRevokeModal] = useState<{ row: AdminEnrollmentRowDto; reason: string } | null>(null)

  const batchesQ = useQuery({
    queryKey: ['admin-activation-batches', batchesPage],
    queryFn: () => adminApi.listActivationBatches({ uiPage: batchesPage, size: 15 }),
    enabled: tab === 'codes',
  })

  const enrollsQ = useQuery({
    queryKey: ['admin-global-enrollments', enrollStatus, enrollQuery, enrollPage],
    queryFn: () => adminApi.listGlobalEnrollments({ status: enrollStatus, query: enrollQuery, uiPage: enrollPage, size: 15 }),
    enabled: tab === 'enrollments',
  })

  const inspectMut = useMutation({
    mutationFn: () => adminApi.inspectActivationCode(inspectCode.trim(), inspectReason.trim()),
    onSuccess: (res) => {
      setInspectResult(res)
      toast(res.found ? 'تم فحص بصمة الكود بأمان وتوثيق عملية الفحص.' : 'لم يُعثر على كود مطابق لهذه البصمة.', 'info')
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const grantMut = useMutation({
    mutationFn: () =>
      adminApi.exceptionalGrantEnrollment({
        studentId: grantForm.studentId.trim(),
        courseId: grantForm.courseId.trim(),
        expiresAt: grantForm.expiresAt ? new Date(grantForm.expiresAt).toISOString() : null,
        reason: grantForm.reason.trim(),
      }),
    onSuccess: () => {
      setGrantOpen(false)
      setGrantForm({ studentId: '', courseId: '', expiresAt: '', reason: '' })
      toast('تم تنفيذ المنح الاستثنائي للاشتراك وتوثيقه مع الحفاظ على ملكية مساحة الأستاذ.', 'success')
      void qc.invalidateQueries({ queryKey: ['admin-global-enrollments'] })
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const revokeMut = useMutation({
    mutationFn: () => adminApi.exceptionalRevokeEnrollment(revokeModal!.row.enrollmentId, revokeModal!.reason.trim()),
    onSuccess: () => {
      setRevokeModal(null)
      toast('تم سحب الاشتراك استثنائيًا وإشعار الجهات المرتبطة وتوثيق القرار.', 'info')
      void qc.invalidateQueries({ queryKey: ['admin-global-enrollments'] })
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  return (
    <div className="space-y-6">
      <PageHeader
        title={SAIDI_DICTIONARY.admin.enrollments.title}
        subtitle={SAIDI_DICTIONARY.admin.enrollments.subtitle}
        actions={
          <div className="flex flex-wrap gap-2">
            <Button
              size="sm"
              variant="outline"
              onClick={() => {
                setInspectResult(null)
                setInspectCode('')
                setInspectReason('')
                setInspectOpen(true)
              }}
            >
              <Search className="size-4" /> فحص كود بالبصمة (آمن)
            </Button>
            <Button size="sm" variant="primary" onClick={() => setGrantOpen(true)}>
              <Plus className="size-4" /> منح اشتراك استثنائي
            </Button>
          </div>
        }
      />

      <Tabs
        active={tab}
        onChange={setTab}
        tabs={[
          { key: 'codes', label: 'دفعات أكواد التفعيل (إحصاءات بدون أكواد خام)' },
          { key: 'enrollments', label: 'الاشتراكات العالمية والمنح/السحب الاستثنائي' },
        ]}
      />

      {tab === 'codes' ? (
        batchesQ.isLoading ? (
          <SkeletonBlocks rows={4} />
        ) : batchesQ.isError || !batchesQ.data ? (
          <ErrorState message={getArabicErrorMessage(batchesQ.error)} onRetry={() => batchesQ.refetch()} />
        ) : (
          <>
            <ResponsiveDataView
              items={batchesQ.data.items}
              keyExtractor={(b) => b.batchId}
              emptyTitle="لا توجد دفعات أكواد مسجلة بعد"
              columns={[
                {
                  key: 'course',
                  header: 'المقرر والأستاذ',
                  render: (b) => (
                    <div>
                      <p className="font-extrabold text-[var(--color-navy)]">{b.courseTitle}</p>
                      <p className="text-xs text-[var(--color-muted)]">{b.teacherDisplayName}</p>
                    </div>
                  ),
                },
                { key: 'qty', header: 'الكمية', render: (b) => <span className="font-bold">{formatNumber(b.quantity)}</span> },
                { key: 'used', header: 'مُفعَّل', render: (b) => <Badge tone="success">{formatNumber(b.redeemedCount)}</Badge> },
                { key: 'unused', header: 'متاح', render: (b) => <Badge tone="sage">{formatNumber(b.unusedCount)}</Badge> },
                { key: 'revoked', header: 'ملغي', render: (b) => <Badge tone="danger">{formatNumber(b.revokedCount)}</Badge> },
                { key: 'created', header: 'التاريخ', render: (b) => <span className="text-xs">{formatDate(b.createdAt, true)}</span> },
              ]}
              renderMobileCard={(b) => (
                <Card className="space-y-2">
                  <p className="font-extrabold text-[var(--color-navy)]">{b.courseTitle}</p>
                  <p className="text-xs text-[var(--color-muted)]">{b.teacherDisplayName}</p>
                  <div className="flex flex-wrap gap-1.5 text-xs">
                    <Badge tone="neutral">العدد: {formatNumber(b.quantity)}</Badge>
                    <Badge tone="success">مُفعّل: {formatNumber(b.redeemedCount)}</Badge>
                    <Badge tone="sage">متاح: {formatNumber(b.unusedCount)}</Badge>
                  </div>
                </Card>
              )}
            />
            <Pagination
              page={batchesQ.data.uiPage}
              pageSize={batchesQ.data.size}
              total={batchesQ.data.totalElements}
              onPageChange={setBatchesPage}
            />
          </>
        )
      ) : (
        <div className="space-y-4">
          <div className="grid gap-3 sm:grid-cols-3 items-end">
            <div className="sm:col-span-2">
              <SearchField
                value={enrollQuery}
                onChange={(v) => {
                  setEnrollQuery(v)
                  setEnrollPage(1)
                }}
                placeholder="ابحث باسم الطالب أو المقرر أو الأستاذ..."
              />
            </div>
            <Select
              label="حالة الاشتراك"
              value={enrollStatus}
              onChange={(e) => {
                setEnrollStatus(e.target.value)
                setEnrollPage(1)
              }}
            >
              <option value="">الكل</option>
              <option value="ACTIVE">نشط</option>
              <option value="REVOKED">مسحوب</option>
              <option value="EXPIRED">منتهي</option>
            </Select>
          </div>

          {enrollsQ.isLoading ? (
            <SkeletonBlocks rows={4} />
          ) : enrollsQ.isError || !enrollsQ.data ? (
            <ErrorState message={getArabicErrorMessage(enrollsQ.error)} onRetry={() => enrollsQ.refetch()} />
          ) : (
            <>
              <ResponsiveDataView
                items={enrollsQ.data.items}
                keyExtractor={(e) => e.enrollmentId}
                emptyTitle="لا توجد اشتراكات مطابقة"
                columns={[
                  {
                    key: 'student',
                    header: 'الطالب',
                    render: (e) => (
                      <div>
                        <p className="font-bold text-[var(--color-navy)]">{e.studentName}</p>
                        <p className="text-xs text-[var(--color-muted)] ltr text-right">{e.maskedStudentPhone}</p>
                      </div>
                    ),
                  },
                  {
                    key: 'course',
                    header: 'المقرر والأستاذ',
                    render: (e) => (
                      <div>
                        <p className="font-bold">{e.courseTitle}</p>
                        <p className="text-xs text-[var(--color-muted)]">{e.teacherDisplayName}</p>
                      </div>
                    ),
                  },
                  { key: 'source', header: 'المصدر', render: (e) => <Badge tone="neutral">{e.source}</Badge> },
                  {
                    key: 'status',
                    header: 'الحالة',
                    render: (e) => (
                      <Badge tone={e.status === 'ACTIVE' ? 'success' : e.status === 'REVOKED' ? 'danger' : 'warning'}>
                        {e.status}
                      </Badge>
                    ),
                  },
                  {
                    key: 'actions',
                    header: 'إجراء',
                    render: (e) =>
                      e.status === 'ACTIVE' ? (
                        <Button size="sm" variant="danger" onClick={() => setRevokeModal({ row: e, reason: '' })}>
                          سحب استثنائي
                        </Button>
                      ) : (
                        <span className="text-xs text-[var(--color-muted)]">—</span>
                      ),
                  },
                ]}
                renderMobileCard={(e) => (
                  <Card className="space-y-2">
                    <div className="flex items-center justify-between gap-2">
                      <p className="font-extrabold text-[var(--color-navy)]">{e.studentName}</p>
                      <Badge tone={e.status === 'ACTIVE' ? 'success' : 'danger'}>{e.status}</Badge>
                    </div>
                    <p className="text-xs text-[var(--color-muted)]">
                      {e.courseTitle} • {e.teacherDisplayName}
                    </p>
                    {e.status === 'ACTIVE' && (
                      <Button size="sm" variant="danger" onClick={() => setRevokeModal({ row: e, reason: '' })}>
                        سحب الاشتراك استثنائيًا
                      </Button>
                    )}
                  </Card>
                )}
              />
              <Pagination
                page={enrollsQ.data.uiPage}
                pageSize={enrollsQ.data.size}
                total={enrollsQ.data.totalElements}
                onPageChange={setEnrollPage}
              />
            </>
          )}
        </div>
      )}

      {/* Safe Hash-Only Code Inspection Modal */}
      <Modal
        open={inspectOpen}
        onClose={() => setInspectOpen(false)}
        title="الفحص الآمن لكود التفعيل عبر البصمة (HMAC)"
        maxWidthClass="sm:max-w-lg"
        footer={
          <>
            <Button variant="ghost" onClick={() => setInspectOpen(false)}>
              إغلاق
            </Button>
            <Button
              variant="primary"
              loading={inspectMut.isPending}
              disabled={inspectCode.trim().length < 4 || inspectReason.trim().length < 5}
              onClick={() => inspectMut.mutate()}
            >
              <KeyRound className="size-4" /> فحص البصمة الآن
            </Button>
          </>
        }
      >
        <div className="space-y-3.5">
          <Alert tone="info" title="ضمان عدم تسريب الأكواد">
            يُحتسب التوقيع المشفّر للكود على الخادم فقط ولا يُخزَّن أو يُعاد نص الكود الخام أو أي أكواد مجاورة في الدفعة مطلقًا.
          </Alert>
          <Input
            label="كود التفعيل المراد فحص حالته"
            required
            value={inspectCode}
            onChange={(e) => setInspectCode(e.target.value)}
            placeholder="مثال: TS-XXXX-XXXX"
            className="ltr"
          />
          <Textarea
            label="سبب الفحص الإداري (إلزامي — ٥ أحرف على الأقل)"
            required
            value={inspectReason}
            onChange={(e) => setInspectReason(e.target.value)}
            placeholder="مثال: تذكرة دعم #412 للتحقق من حالة كود تفعيل لطالب..."
          />
          {inspectResult && (
            <Card tone="parchment" className="space-y-1.5 text-xs">
              <div className="flex items-center justify-between">
                <strong>النتيجة:</strong>
                <Badge tone={inspectResult.found ? 'success' : 'warning'}>
                  {inspectResult.found ? inspectResult.status : 'غير موجود'}
                </Badge>
              </div>
              <p>
                <strong>بادئة البصمة:</strong> <code className="ltr">{inspectResult.hashFingerprintPrefix}</code>
              </p>
              {inspectResult.found && (
                <>
                  <p><strong>الأستاذ:</strong> {inspectResult.teacherDisplayName}</p>
                  <p><strong>المقرر:</strong> {inspectResult.courseTitle}</p>
                  {inspectResult.maskedRedeemerPhone && (
                    <p><strong>مُفعَّل بواسطة:</strong> <span className="ltr">{inspectResult.maskedRedeemerPhone}</span></p>
                  )}
                  {inspectResult.usedAt && <p><strong>تاريخ التفعيل:</strong> {formatDate(inspectResult.usedAt, true)}</p>}
                </>
              )}
            </Card>
          )}
        </div>
      </Modal>

      {/* Exceptional Grant Modal */}
      <Modal
        open={grantOpen}
        onClose={() => setGrantOpen(false)}
        title="منح اشتراك استثنائي موثّق"
        footer={
          <>
            <Button variant="ghost" onClick={() => setGrantOpen(false)}>
              إلغاء
            </Button>
            <Button
              variant="primary"
              loading={grantMut.isPending}
              disabled={!grantForm.studentId.trim() || !grantForm.courseId.trim() || grantForm.reason.trim().length < 5}
              onClick={() => grantMut.mutate()}
            >
              تأكيد المنح الاستثنائي
            </Button>
          </>
        }
      >
        <div className="space-y-3">
          <Input
            label="معرّف الطالب (Student UUID)"
            required
            value={grantForm.studentId}
            onChange={(e) => setGrantForm({ ...grantForm, studentId: e.target.value })}
            className="ltr"
          />
          <Input
            label="معرّف المقرر (Course UUID)"
            required
            value={grantForm.courseId}
            onChange={(e) => setGrantForm({ ...grantForm, courseId: e.target.value })}
            className="ltr"
          />
          <Input
            label="تاريخ انتهاء اختياري"
            type="datetime-local"
            value={grantForm.expiresAt}
            onChange={(e) => setGrantForm({ ...grantForm, expiresAt: e.target.value })}
          />
          <Textarea
            label="السبب الإداري (إلزامي — ٥ أحرف على الأقل)"
            required
            value={grantForm.reason}
            onChange={(e) => setGrantForm({ ...grantForm, reason: e.target.value })}
          />
        </div>
      </Modal>

      {/* Exceptional Revoke Modal */}
      <Modal
        open={Boolean(revokeModal)}
        onClose={() => setRevokeModal(null)}
        title={`سحب الاشتراك استثنائيًا: ${revokeModal?.row.studentName ?? ''}`}
        footer={
          <>
            <Button variant="ghost" onClick={() => setRevokeModal(null)}>
              إلغاء
            </Button>
            <Button
              variant="danger"
              loading={revokeMut.isPending}
              disabled={(revokeModal?.reason.trim().length ?? 0) < 5}
              onClick={() => revokeMut.mutate()}
            >
              تأكيد السحب وتوثيق السبب
            </Button>
          </>
        }
      >
        <Textarea
          label="سبب السحب الاستثنائي (إلزامي — ٥ أحرف على الأقل)"
          required
          value={revokeModal?.reason ?? ''}
          onChange={(e) => revokeModal && setRevokeModal({ ...revokeModal, reason: e.target.value })}
        />
      </Modal>
    </div>
  )
}

/* ==================== MODULE 6: BROADCAST CAMPAIGNS & SYSTEM BANNERS ==================== */
export function AdminBroadcastsPage() {
  const qc = useQueryClient()
  const toast = useToast()

  const [uiPage, setUiPage] = useState(1)
  const [title, setTitle] = useState('')
  const [body, setBody] = useState('')
  const [audienceType, setAudienceType] = useState<BroadcastAudienceType>('ALL_STUDENTS')
  const [targetGrade, setTargetGrade] = useState('SEC_3')
  const [targetTeacherId, setTargetTeacherId] = useState('')
  const [showAsBanner, setShowAsBanner] = useState(false)
  const [bannerSeverity, setBannerSeverity] = useState<BannerSeverity>('INFO')
  const [scheduledAt, setScheduledAt] = useState('')
  const [expiresAt, setExpiresAt] = useState('')
  const [reason, setReason] = useState('')
  const [idempotencyKey, setIdempotencyKey] = useState(() => generateIdempotencyKey())
  const [preview, setPreview] = useState<BroadcastPreviewDto | null>(null)

  const [campaignAction, setCampaignAction] = useState<{
    mode: 'cancel' | 'retry'
    row: AdminBroadcastDto
    reason: string
  } | null>(null)

  const listQ = useQuery({
    queryKey: ['admin-broadcasts', uiPage],
    queryFn: () => adminApi.listBroadcasts({ uiPage, size: 15 }),
  })

  const previewMut = useMutation({
    mutationFn: () =>
      adminApi.previewBroadcast({
        audienceType,
        targetGrade: audienceType === 'STUDENTS_BY_GRADE' ? targetGrade : null,
        targetTeacherId: audienceType === 'TEACHER_SPACE_STUDENTS' ? targetTeacherId.trim() : null,
      }),
    onSuccess: (res) => setPreview(res),
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const createMut = useMutation({
    mutationFn: () =>
      adminApi.createBroadcast(
        {
          idempotencyKey,
          title: title.trim(),
          body: body.trim(),
          audienceType,
          targetGrade: audienceType === 'STUDENTS_BY_GRADE' ? targetGrade : null,
          targetTeacherId: audienceType === 'TEACHER_SPACE_STUDENTS' ? targetTeacherId.trim() : null,
          showAsBanner,
          bannerSeverity,
          scheduledAt: scheduledAt ? new Date(scheduledAt).toISOString() : null,
          expiresAt: expiresAt ? new Date(expiresAt).toISOString() : null,
          reason: reason.trim(),
        },
        idempotencyKey,
      ),
    onSuccess: (res) => {
      toast(
        res.idempotentReplay
          ? 'تم استرجاع نفس الحملة السابقة بمفتاح عدم التكرار (لم يتم إرسال إشعارات مكررة).'
          : 'تمت جدولة الحملة بنجاح وبدأ التوصيل غير الحاجز في الخلفية.',
        'success',
      )
      setTitle('')
      setBody('')
      setReason('')
      setScheduledAt('')
      setExpiresAt('')
      setPreview(null)
      setIdempotencyKey(generateIdempotencyKey())
      void qc.invalidateQueries({ queryKey: ['admin-broadcasts'] })
      void qc.invalidateQueries({ queryKey: ['public-system-banners'] })
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const actionMut = useMutation({
    mutationFn: () =>
      campaignAction!.mode === 'cancel'
        ? adminApi.cancelBroadcast(campaignAction!.row.id, campaignAction!.reason.trim())
        : adminApi.retryBroadcast(campaignAction!.row.id, campaignAction!.reason.trim()),
    onSuccess: () => {
      const isCancel = campaignAction?.mode === 'cancel'
      setCampaignAction(null)
      toast(
        isCancel ? 'تم إلغاء الحملة وإيقاف اللافتة العامة فورًا.' : 'تمت إعادة جدولة التوصيل للمستلمين المتبقين بأمان.',
        'info',
      )
      void qc.invalidateQueries({ queryKey: ['admin-broadcasts'] })
      void qc.invalidateQueries({ queryKey: ['public-system-banners'] })
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  return (
    <div className="space-y-6">
      <PageHeader
        title={SAIDI_DICTIONARY.admin.broadcasts.title}
        subtitle={SAIDI_DICTIONARY.admin.broadcasts.subtitle}
      />

      {/* Composer Card */}
      <Card tone="parchment" className="space-y-4">
        <div className="flex items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <Megaphone className="size-5 text-[var(--color-navy)]" />
            <h2 className="text-lg font-extrabold text-[var(--color-navy)]">إنشاء حملة بث أو لافتة نظام</h2>
          </div>
          <code className="ltr text-[11px] text-[var(--color-muted)]">Key: {idempotencyKey.slice(0, 18)}…</code>
        </div>

        <div className="grid gap-3 sm:grid-cols-2">
          <Input label="عنوان التنبيه" required value={title} onChange={(e) => setTitle(e.target.value)} placeholder="مثال: موعد صيانة مجدولة للدار" />
          <Select
            label="الجمهور المستهدف"
            value={audienceType}
            onChange={(e) => {
              setAudienceType(e.target.value as BroadcastAudienceType)
              setPreview(null)
            }}
          >
            {Object.entries(AUDIENCE_LABELS).map(([k, v]) => (
              <option key={k} value={k}>
                {v}
              </option>
            ))}
          </Select>
        </div>

        {audienceType === 'STUDENTS_BY_GRADE' && (
          <Select label="الصف الدراسي المستهدف" value={targetGrade} onChange={(e) => setTargetGrade(e.target.value)}>
            <option value="SEC_1">أولى ثانوي (SEC_1)</option>
            <option value="SEC_2">تانية ثانوي (SEC_2)</option>
            <option value="SEC_3">تالتة ثانوي (SEC_3)</option>
          </Select>
        )}

        {audienceType === 'TEACHER_SPACE_STUDENTS' && (
          <Input
            label="معرّف الأستاذ المستهدف (Teacher UUID)"
            value={targetTeacherId}
            onChange={(e) => setTargetTeacherId(e.target.value)}
            className="ltr"
          />
        )}

        <Textarea label="نص الرسالة" required value={body} onChange={(e) => setBody(e.target.value)} placeholder="اكتب نص الإعلان أو التنبيه الواضح..." />

        <div className="grid gap-3 sm:grid-cols-3 items-end">
          <label className="flex items-center gap-2 rounded-xl border border-[var(--color-line)] bg-white p-3 text-xs font-bold text-[var(--color-navy)] cursor-pointer">
            <input type="checkbox" checked={showAsBanner} onChange={(e) => setShowAsBanner(e.target.checked)} className="size-4" />
            <span>عرض كـ لافتة نظام عامة</span>
          </label>
          <Select
            label="درجة الأهمية"
            value={bannerSeverity}
            onChange={(e) => setBannerSeverity(e.target.value as BannerSeverity)}
          >
            <option value="INFO">معلومة (INFO)</option>
            <option value="WARNING">تنبيه مهم (WARNING)</option>
            <option value="CRITICAL">طارئ (CRITICAL)</option>
          </Select>
          <Input label="انتهاء الصلاحية (اختياري)" type="datetime-local" value={expiresAt} onChange={(e) => setExpiresAt(e.target.value)} />
        </div>

        <div className="grid gap-3 sm:grid-cols-2">
          <Input label="توقيت جدولة اختياري (فارغ = إرسال فوري)" type="datetime-local" value={scheduledAt} onChange={(e) => setScheduledAt(e.target.value)} />
          <Input
            label="السبب الإداري (إلزامي — ٥ أحرف على الأقل)"
            required
            value={reason}
            onChange={(e) => setReason(e.target.value)}
            placeholder="مثال: إعلان موعد بدء مراجعة ليلة الامتحان"
          />
        </div>

        {preview && (
          <Alert tone="info" title="نتيجة معاينة الجمهور قبل الإرسال">
            الفئة: <strong>{preview.audienceLabelAr}</strong> — العدد المتوقع للمستلمين: <strong>{formatNumber(preview.recipientCount)}</strong> مستخدم نشط.
          </Alert>
        )}

        <div className="flex flex-wrap gap-2 justify-end">
          <Button variant="outline" loading={previewMut.isPending} onClick={() => previewMut.mutate()}>
            <Users className="size-4" /> معاينة عدد المستلمين
          </Button>
          <Button
            variant="primary"
            loading={createMut.isPending}
            disabled={!title.trim() || !body.trim() || reason.trim().length < 5}
            onClick={() => createMut.mutate()}
          >
            <Megaphone className="size-4" /> إرسال / جدولة الحملة في الخلفية
          </Button>
        </div>
      </Card>

      {/* Broadcast History */}
      {listQ.isLoading ? (
        <SkeletonBlocks rows={3} />
      ) : listQ.isError || !listQ.data ? (
        <ErrorState message={getArabicErrorMessage(listQ.error)} onRetry={() => listQ.refetch()} />
      ) : listQ.data.items.length === 0 ? (
        <EmptyState title="لم تُنشأ حملات بث بعد" />
      ) : (
        <div className="space-y-3">
          {listQ.data.items.map((b) => (
            <Card key={b.id} className="space-y-2.5">
              <div className="flex flex-wrap items-start justify-between gap-2">
                <div className="space-y-1">
                  <div className="flex flex-wrap items-center gap-2">
                    <h3 className="font-extrabold text-[var(--color-navy)]">{b.title}</h3>
                    <Badge tone={b.status === 'COMPLETED' ? 'success' : b.status === 'CANCELLED' ? 'danger' : 'warning'}>
                      {b.status}
                    </Badge>
                    {b.showAsBanner && <Badge tone="sage">لافتة ({b.bannerSeverity})</Badge>}
                  </div>
                  <p className="text-xs text-[var(--color-charcoal)]">{b.body}</p>
                  <p className="text-xs text-[var(--color-muted)]">
                    الجمهور: {AUDIENCE_LABELS[b.audienceType] ?? b.audienceType} • المتوقع: {formatNumber(b.estimatedRecipients)} • تم التوصيل: {formatNumber(b.deliveredCount)} • فشل: {formatNumber(b.failedCount)} • محاولات الإعادة: {formatNumber(b.retryCount)}
                  </p>
                </div>

                <div className="flex flex-wrap gap-2 shrink-0">
                  {b.status !== 'CANCELLED' && b.status !== 'EXPIRED' && (
                    <>
                      <Button
                        size="sm"
                        variant="outline"
                        onClick={() => setCampaignAction({ mode: 'retry', row: b, reason: '' })}
                      >
                        <RotateCcw className="size-3.5" /> إعادة المحاولة
                      </Button>
                      <Button
                        size="sm"
                        variant="danger"
                        onClick={() => setCampaignAction({ mode: 'cancel', row: b, reason: '' })}
                      >
                        <XCircle className="size-3.5" /> إلغاء
                      </Button>
                    </>
                  )}
                </div>
              </div>
            </Card>
          ))}
          <Pagination
            page={listQ.data.uiPage}
            pageSize={listQ.data.size}
            total={listQ.data.totalElements}
            onPageChange={setUiPage}
          />
        </div>
      )}

      <Modal
        open={Boolean(campaignAction)}
        onClose={() => setCampaignAction(null)}
        title={campaignAction?.mode === 'cancel' ? 'تأكيد إلغاء الحملة واللافتة' : 'تأكيد إعادة محاولة التوصيل'}
        footer={
          <>
            <Button variant="ghost" onClick={() => setCampaignAction(null)}>
              إلغاء
            </Button>
            <Button
              variant={campaignAction?.mode === 'cancel' ? 'danger' : 'primary'}
              loading={actionMut.isPending}
              disabled={(campaignAction?.reason.trim().length ?? 0) < 5}
              onClick={() => actionMut.mutate()}
            >
              تأكيد وتوثيق السبب
            </Button>
          </>
        }
      >
        <Textarea
          label="السبب الإداري (إلزامي — ٥ أحرف على الأقل)"
          required
          value={campaignAction?.reason ?? ''}
          onChange={(e) => campaignAction && setCampaignAction({ ...campaignAction, reason: e.target.value })}
        />
      </Modal>
    </div>
  )
}

/* ==================== MODULE 7: MEDIA PIPELINE MONITOR ==================== */
export function AdminMediaMonitorPage() {
  const qc = useQueryClient()
  const toast = useToast()

  const [statusFilter, setStatusFilter] = useState('')
  const [staleOnly, setStaleOnly] = useState(false)
  const [query, setQuery] = useState('')
  const [uiPage, setUiPage] = useState(1)
  const [reconcileModal, setReconcileModal] = useState<{ asset: AdminMediaAssetDto; reason: string } | null>(null)

  const summaryQ = useQuery({
    queryKey: ['admin-media-summary'],
    queryFn: adminApi.getMediaSummary,
  })

  const listQ = useQuery({
    queryKey: ['admin-media-videos', statusFilter, staleOnly, query, uiPage],
    queryFn: () => adminApi.listMediaVideos({ status: statusFilter, staleOnly, query, uiPage, size: 15 }),
  })

  const reconcileMut = useMutation({
    mutationFn: () => adminApi.reconcileMediaVideo(reconcileModal!.asset.assetId, reconcileModal!.reason.trim()),
    onSuccess: (updated) => {
      setReconcileModal(null)
      toast(`تمت مزامنة الحالة الفعلية مع مزوّد البث — الحالة الحالية: ${updated.status}`, 'success')
      void qc.invalidateQueries({ queryKey: ['admin-media-summary'] })
      void qc.invalidateQueries({ queryKey: ['admin-media-videos'] })
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const s = summaryQ.data

  return (
    <div className="space-y-6">
      <PageHeader
        title={SAIDI_DICTIONARY.admin.media.title}
        subtitle={SAIDI_DICTIONARY.admin.media.subtitle}
        actions={
          <Button
            size="sm"
            variant="outline"
            onClick={() => {
              void summaryQ.refetch()
              void listQ.refetch()
            }}
          >
            <RefreshCw className="size-4" /> تحديث المرصد
          </Button>
        }
      />

      {s && (
        <div className="grid grid-cols-2 gap-3 sm:grid-cols-5">
          <StatCard label="قيد الرفع (UPLOADING)" value={formatNumber(s.uploadingCount)} accent="navy" />
          <StatCard label="قيد المعالجة (PROCESSING)" value={formatNumber(s.processingCount)} accent="parchment" />
          <StatCard label="جاهز للبث (READY)" value={formatNumber(s.readyCount)} accent="sage" />
          <StatCard label="فشل (FAILED)" value={formatNumber(s.failedCount)} accent="charcoal" />
          <StatCard label="عالق (> ٣٠ دقيقة)" value={formatNumber(s.stalePendingCount)} accent="charcoal" />
        </div>
      )}

      <div className="grid gap-3 sm:grid-cols-4 items-end">
        <div className="sm:col-span-2">
          <SearchField
            value={query}
            onChange={(v) => {
              setQuery(v)
              setUiPage(1)
            }}
            placeholder="ابحث بعنوان الفيديو أو اسم الأستاذ..."
          />
        </div>
        <Select
          label="الحالة"
          value={statusFilter}
          onChange={(e) => {
            setStatusFilter(e.target.value)
            setUiPage(1)
          }}
        >
          <option value="">الكل</option>
          <option value="UPLOADING">UPLOADING</option>
          <option value="PROCESSING">PROCESSING</option>
          <option value="READY">READY</option>
          <option value="FAILED">FAILED</option>
        </Select>
        <label className="flex items-center gap-2 rounded-xl border border-[var(--color-line)] bg-white px-3 py-2.5 text-xs font-bold text-[var(--color-navy)] cursor-pointer">
          <input
            type="checkbox"
            checked={staleOnly}
            onChange={(e) => {
              setStaleOnly(e.target.checked)
              setUiPage(1)
            }}
            className="size-4"
          />
          <span>العالقة فقط (&gt; ٣٠ دقيقة)</span>
        </label>
      </div>

      {listQ.isLoading ? (
        <SkeletonBlocks rows={4} />
      ) : listQ.isError || !listQ.data ? (
        <ErrorState message={getArabicErrorMessage(listQ.error)} onRetry={() => listQ.refetch()} />
      ) : (
        <>
          <ResponsiveDataView
            items={listQ.data.items}
            keyExtractor={(v) => v.assetId}
            emptyTitle="لا توجد أصول فيديو مطابقة"
            columns={[
              {
                key: 'title',
                header: 'الفيديو والأستاذ',
                render: (v) => (
                  <div>
                    <div className="flex items-center gap-1.5">
                      <Film className="size-4 text-[var(--color-navy)] shrink-0" />
                      <span className="font-bold text-[var(--color-navy)]">{v.title}</span>
                    </div>
                    <p className="text-xs text-[var(--color-muted)]">{v.teacherDisplayName} • {v.provider}</p>
                  </div>
                ),
              },
              {
                key: 'status',
                header: 'الحالة',
                render: (v) => (
                  <div className="flex flex-wrap gap-1">
                    <Badge tone={v.status === 'READY' ? 'success' : v.status === 'FAILED' ? 'danger' : 'warning'}>
                      {v.status}
                    </Badge>
                    {v.stale && <Badge tone="danger">عالق ({formatNumber(v.ageMinutes)} د)</Badge>}
                  </div>
                ),
              },
              {
                key: 'age',
                header: 'العمر في الحالة',
                render: (v) => <span className="text-xs">{formatNumber(v.ageMinutes)} دقيقة</span>,
              },
              {
                key: 'reason',
                header: 'سبب الفشل',
                render: (v) => <span className="text-xs text-[var(--color-danger)]">{v.failureReason ?? '—'}</span>,
              },
              {
                key: 'actions',
                header: 'مزامنة',
                render: (v) => (
                  <Button
                    size="sm"
                    variant="outline"
                    onClick={() => setReconcileModal({ asset: v, reason: '' })}
                  >
                    <RefreshCw className="size-3.5" /> فحص المزوّد
                  </Button>
                ),
              },
            ]}
            renderMobileCard={(v) => (
              <Card className="space-y-2">
                <div className="flex items-center justify-between gap-2">
                  <p className="font-bold text-[var(--color-navy)]">{v.title}</p>
                  <Badge tone={v.status === 'READY' ? 'success' : v.status === 'FAILED' ? 'danger' : 'warning'}>{v.status}</Badge>
                </div>
                <p className="text-xs text-[var(--color-muted)]">{v.teacherDisplayName} • {formatNumber(v.ageMinutes)} دقيقة</p>
                {v.failureReason && <p className="text-xs text-[var(--color-danger)]">{v.failureReason}</p>}
                <Button size="sm" variant="outline" onClick={() => setReconcileModal({ asset: v, reason: '' })}>
                  مزامنة مع المزوّد
                </Button>
              </Card>
            )}
          />
          <Pagination
            page={listQ.data.uiPage}
            pageSize={listQ.data.size}
            total={listQ.data.totalElements}
            onPageChange={setUiPage}
          />
        </>
      )}

      <Modal
        open={Boolean(reconcileModal)}
        onClose={() => setReconcileModal(null)}
        title={`مزامنة الحالة الحقيقية للفيديو: ${reconcileModal?.asset.title ?? ''}`}
        footer={
          <>
            <Button variant="ghost" onClick={() => setReconcileModal(null)}>
              إلغاء
            </Button>
            <Button
              variant="primary"
              loading={reconcileMut.isPending}
              disabled={(reconcileModal?.reason.trim().length ?? 0) < 5}
              onClick={() => reconcileMut.mutate()}
            >
              استعلام المزوّد وتوثيق الفحص
            </Button>
          </>
        }
      >
        <div className="space-y-3">
          <Alert tone="info" title="لا يوجد تزوير للحالة">
            تستعلم هذه العملية مزوّد البث الحقيقي وتحدّث الحالة فقط وفق الاستجابة الفعلية (لا يتم تحويل أي فيديو إلى READY يدويًا أبدًا).
          </Alert>
          <Textarea
            label="السبب الإداري (إلزامي — ٥ أحرف على الأقل)"
            required
            value={reconcileModal?.reason ?? ''}
            onChange={(e) => reconcileModal && setReconcileModal({ ...reconcileModal, reason: e.target.value })}
            placeholder="مثال: الفيديو عالق في حالة PROCESSING لأكثر من ساعة..."
          />
        </div>
      </Modal>
    </div>
  )
}

export { AlertTriangle, CheckCircle2, Eye }
