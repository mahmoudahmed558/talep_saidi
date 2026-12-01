import { useState } from 'react'
import { Link } from 'react-router-dom'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Activity,
  Database,
  Download,
  Edit3,
  Eye,
  Info,
  Plus,
  Power,
  RefreshCw,
  Server,
  Settings,
  ShieldAlert,
  SlidersHorizontal,
  Trash2,
} from 'lucide-react'
import {
  adminApi,
  type AdminTeacherRowDto,
  type AuditLogEntryDto,
  type LookupCategory,
  type PlatformLookupDto,
  type PlatformSettingDto,
} from '@/api/admin-support-api'
import { getArabicErrorMessage } from '@/api/http'
import {
  Alert,
  Badge,
  Button,
  Card,
  Drawer,
  EmptyState,
  ErrorState,
  Input,
  Modal,
  PageHeader,
  Pagination,
  ProgressBar,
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

function bytesToMb(bytes?: number | null): string {
  if (!bytes || bytes <= 0) return '0 MB'
  return `${formatNumber(Math.round(bytes / (1024 * 1024)))} MB`
}

/* ==================== AD-01: EXECUTIVE + OPS COMMAND CENTER («ديوان الإدارة ومركز القيادة» — Wave 07 ISS-01 / ADM-005) ==================== */
export function AdminHealthPage() {
  const [periodDays, setPeriodDays] = useState(30)
  const [forceRefreshTick, setForceRefreshTick] = useState(0)
  const [showDefinitions, setShowDefinitions] = useState(false)

  const overviewQ = useQuery({
    queryKey: ['admin-executive-overview', periodDays, forceRefreshTick],
    queryFn: async () => {
      try {
        const ov = await adminApi.getExecutiveOverview(periodDays, forceRefreshTick > 0)
        if (ov && ov.opsHealth) {
          return ov
        }
      } catch {
        /* fall back to legacy health endpoint */
      }
      const legacyHealth = await adminApi.getHealthDashboard()
      return {
        generatedAt: legacyHealth.timestamp,
        cacheTtlSeconds: 15,
        periodDays,
        activeDefinition: '',
        businessKpis: null,
        mediaKpis: null,
        kpiDefinitions: [],
        opsHealth: legacyHealth,
      }
    },
  })

  if (overviewQ.isLoading) return <SkeletonBlocks rows={4} />
  if (overviewQ.isError || !overviewQ.data) {
    return <ErrorState message={getArabicErrorMessage(overviewQ.error)} onRetry={() => overviewQ.refetch()} />
  }

  const overview = overviewQ.data
  const d = overview.opsHealth
  const m = d.metrics
  const b = overview.businessKpis
  const media = overview.mediaKpis
  const uptimeHours = m?.jvmUptimeSeconds ? Math.round(m.jvmUptimeSeconds / 3600) : 0

  return (
    <div className="space-y-6">
      <PageHeader
        title={SAIDI_DICTIONARY.admin.dashboard.title}
        subtitle={SAIDI_DICTIONARY.admin.dashboard.subtitle}
        actions={
          <div className="flex flex-wrap items-center gap-2">
            <select
              aria-label="الفترة الزمنية للمؤشرات"
              value={periodDays}
              onChange={(e) => setPeriodDays(Number(e.target.value))}
              className="min-h-9 rounded-xl border border-[var(--color-line)] bg-white px-2.5 text-xs font-bold text-[var(--color-navy)]"
            >
              <option value={7}>آخر ٧ أيام</option>
              <option value={30}>آخر ٣٠ يومًا</option>
              <option value={90}>آخر ٩٠ يومًا</option>
            </select>
            <Button size="sm" variant="outline" onClick={() => setForceRefreshTick((t) => t + 1)}>
              <RefreshCw className="size-4" /> تحديث فوري
            </Button>
            {overview.kpiDefinitions.length > 0 && (
              <Button size="sm" variant="ghost" onClick={() => setShowDefinitions((v) => !v)}>
                <Info className="size-4" /> تعريفات المؤشرات
              </Button>
            )}
            <Link to="/admin/users">
              <Button size="sm" variant="primary">
                {SAIDI_DICTIONARY.admin.users.navLabel}
              </Button>
            </Link>
            <Link to="/admin/security-controls">
              <Button size="sm" variant="sage">
                {SAIDI_DICTIONARY.admin.securityControls.navLabel}
              </Button>
            </Link>
          </div>
        }
      />

      {/* Executive Business & Education KPIs */}
      {b && (
        <div className="space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h2 className="text-base font-extrabold text-[var(--color-navy)]">
              مؤشرات الأعمال والتعليم الحية (آخر {formatNumber(overview.periodDays)} يومًا)
            </h2>
            <span className="text-xs text-[var(--color-muted)]">
              آخر تحديث: {formatDate(overview.generatedAt, true)} • كاش {formatNumber(overview.cacheTtlSeconds)} ثانية
            </span>
          </div>

          <div className="grid grid-cols-2 gap-3 sm:gap-4 lg:grid-cols-4">
            <StatCard
              label="المستخدمون النشطون"
              value={formatNumber(b.activeUsers)}
              sub={`إجمالي: ${formatNumber(b.totalUsers)} • جدد بالمدة: +${formatNumber(b.newUsersInPeriod)}`}
              accent="navy"
            />
            <StatCard
              label="الطلاب والأساتذة النشطون"
              value={`${formatNumber(b.activeStudents)} طالب`}
              sub={`الأساتذة: ${formatNumber(b.activeTeachers)} نشط / ${formatNumber(b.suspendedTeachers)} موقوف`}
              accent="sage"
            />
            <StatCard
              label="المقررات والاشتراكات"
              value={`${formatNumber(b.publishedCourses)} مقرر`}
              sub={`اشتراكات نشطة: ${formatNumber(b.activeEnrollments)} • موقوف طوارئ: ${formatNumber(b.adminSuspendedCourses)}`}
              accent="parchment"
            />
            <StatCard
              label="الأكواد والامتحانات الحية"
              value={`${formatNumber(b.activationCodesRedeemed)} / ${formatNumber(b.activationCodesTotal)}`}
              sub={`امتحانات نشطة: ${formatNumber(b.activeExamsNow)} • محاولات جارية: ${formatNumber(b.inProgressAttemptsNow)}`}
              accent="charcoal"
            />
          </div>

          {media && (
            <Card tone="parchment" className="flex flex-wrap items-center justify-between gap-3 py-3 text-xs font-bold">
              <div className="flex flex-wrap items-center gap-3">
                <span className="text-[var(--color-navy)] font-extrabold">خط معالجة الفيديو:</span>
                <Badge tone="success">جاهز: {formatNumber(media.readyCount)}</Badge>
                <Badge tone="warning">معالجة: {formatNumber(media.processingCount)}</Badge>
                <Badge tone="neutral">رفع: {formatNumber(media.uploadingCount)}</Badge>
                <Badge tone="danger">فشل: {formatNumber(media.failedCount)}</Badge>
                {media.stalePendingCount > 0 && (
                  <Badge tone="danger">عالق &gt; ٣٠د: {formatNumber(media.stalePendingCount)}</Badge>
                )}
              </div>
              <Link to="/admin/media" className="text-[var(--color-royal)] hover:underline">
                فتح مرصد الوسائط ←
              </Link>
            </Card>
          )}

          {showDefinitions && overview.kpiDefinitions.length > 0 && (
            <Card className="space-y-2.5 text-xs">
              <p className="font-extrabold text-[var(--color-navy)]">تعريفات ومصادر مؤشرات الأداء (KPI Dictionary)</p>
              {overview.activeDefinition && (
                <p className="text-[var(--color-muted)]">{overview.activeDefinition}</p>
              )}
              <div className="grid gap-2 sm:grid-cols-2">
                {overview.kpiDefinitions.map((def) => (
                  <div key={def.key} className="rounded-lg border border-[var(--color-line)] bg-[var(--color-surface-warm)] p-2.5">
                    <p className="font-bold text-[var(--color-navy)]">{def.labelAr}</p>
                    <p className="text-[var(--color-muted)]">{def.definition}</p>
                    <code className="ltr text-[10px] text-[var(--color-muted)]">{def.source}</code>
                  </div>
                ))}
              </div>
            </Card>
          )}
        </div>
      )}

      {/* Operational Infrastructure Health */}
      <div className="grid grid-cols-2 gap-3 sm:gap-4 lg:grid-cols-4">
        <StatCard
          label="الحالة العامة للدار"
          value={d.status}
          sub={`بيئة التشغيل: ${d.environment} • ${formatNumber(uptimeHours)} ساعة`}
          accent="sage"
        />
        <StatCard
          label="اتصالات PostgreSQL"
          value={m ? `${formatNumber(m.activeDbConnections ?? 0)} / ${formatNumber(m.maxDbConnections ?? 0)}` : '—'}
          sub={m ? `خاملة: ${formatNumber(m.idleDbConnections ?? 0)}` : undefined}
          accent="navy"
        />
        <StatCard
          label="ذاكرة JVM Heap"
          value={bytesToMb(m?.heapUsedBytes)}
          sub={m?.heapMaxBytes ? `الحد الأقصى: ${bytesToMb(m.heapMaxBytes)}` : undefined}
          accent="charcoal"
        />
        <StatCard
          label="الخيوط النشطة (Threads)"
          value={m?.activeThreads ?? 0}
          sub={m?.freeDiskSpaceBytes ? `مساحة قرص متاحة: ${bytesToMb(m.freeDiskSpaceBytes)}` : undefined}
          accent="parchment"
        />
      </div>

      {/* Infrastructure Components */}
      <div className="grid gap-6 lg:grid-cols-2">
        <Card className="space-y-3">
          <div className="flex items-center gap-2">
            <Database className="size-5 text-[var(--color-navy)]" />
            <h2 className="text-lg font-extrabold text-[var(--color-navy)]">حالة مكونات البنية التحتية</h2>
          </div>
          {d.components.map((comp) => (
            <div
              key={comp.name}
              className="rounded-xl border border-[var(--color-line)] bg-[var(--color-surface-warm)] p-3.5 flex items-center justify-between gap-2 text-sm"
            >
              <div className="min-w-0">
                <p className="font-extrabold text-[var(--color-navy)]">{comp.name}</p>
                {comp.summary && <p className="text-xs text-[var(--color-muted)]">{comp.summary}</p>}
              </div>
              <div className="flex items-center gap-2 shrink-0">
                {comp.responseTimeMs !== null && (
                  <span className="text-xs font-latin ltr text-[var(--color-muted)]">{comp.responseTimeMs}ms</span>
                )}
                <Badge tone={comp.status === 'UP' ? 'success' : comp.status === 'DEGRADED' ? 'warning' : 'danger'}>
                  {comp.status}
                </Badge>
              </div>
            </div>
          ))}
        </Card>

        <Card tone="parchment" className="space-y-3">
          <div className="flex items-center gap-2">
            <Server className="size-5 text-[var(--color-navy)]" />
            <h2 className="text-lg font-extrabold text-[var(--color-navy)]">المهام المجدولة الموزعة (ShedLock)</h2>
          </div>
          {d.schedulers.length === 0 ? (
            <p className="text-sm text-[var(--color-muted)]">لا توجد مهام مجدولة مسجلة في `shedlock` بعد.</p>
          ) : (
            d.schedulers.map((job) => (
              <div
                key={job.jobName}
                className="rounded-xl bg-white border border-[var(--color-line)] p-3.5 flex items-center justify-between gap-2 text-sm"
              >
                <div className="min-w-0">
                  <p className="font-bold text-[var(--color-navy)] ltr text-right truncate">{job.jobName}</p>
                  <p className="text-xs text-[var(--color-muted)]">
                    آخر قفل: {formatDate(job.lockedAt, true)}
                  </p>
                </div>
                <Badge tone={job.status === 'HEALTHY' || job.status === 'OK' ? 'success' : 'warning'}>
                  {job.status}
                </Badge>
              </div>
            ))
          )}
        </Card>
      </div>
    </div>
  )
}

/* ==================== AD-02: TEACHER SPACE MANAGEMENT («سجل أهل العلم» — ADM-001 / ADM-003 / BR-13) ==================== */
export function AdminTeachersPage() {
  const qc = useQueryClient()
  const toast = useToast()

  const [query, setQuery] = useState('')
  const [statusFilter, setStatusFilter] = useState('')
  const [uiPage, setUiPage] = useState(1)

  const [onboardOpen, setOnboardOpen] = useState(false)
  const [form, setForm] = useState({
    fullName: '',
    phone: '',
    email: '',
    password: '',
    slug: '',
    subject: 'الفيزياء',
    bio: '',
    maxStudents: 300,
    maxStaff: 3,
    maxVideoAssets: 100,
    maxVideoMinutes: 1500,
  })

  const [quotaModal, setQuotaModal] = useState<{
    row: AdminTeacherRowDto
    maxStudents: number
    maxStaff: number
    maxVideoAssets: number
    maxVideoMinutes: number
    reason: string
  } | null>(null)

  const [suspendModal, setSuspendModal] = useState<{ row: AdminTeacherRowDto; reason: string } | null>(null)

  const teachersQ = useQuery({
    queryKey: ['admin-teachers', statusFilter, query, uiPage],
    queryFn: () => adminApi.listTeachers({ status: statusFilter, query, uiPage, size: 15 }),
  })

  const refresh = () => void qc.invalidateQueries({ queryKey: ['admin-teachers'] })

  const onboardMut = useMutation({
    mutationFn: () =>
      adminApi.onboardTeacher({
        fullName: form.fullName.trim(),
        phone: normalizeEgyptianPhone(form.phone),
        email: form.email.trim() || null,
        password: form.password,
        slug: form.slug.trim().toLowerCase(),
        subject: form.subject.trim(),
        bio: form.bio.trim() || null,
        maxStudents: Number(form.maxStudents) || 100,
        maxStaff: Number(form.maxStaff) || 2,
        maxVideoAssets: Number(form.maxVideoAssets) || 50,
        maxVideoMinutes: Number(form.maxVideoMinutes) || 1000,
      }),
    onSuccess: () => {
      setOnboardOpen(false)
      toast('تم تأهيل حساب الأستاذ وإنشاء مساحته المستقلة ذريًا بنجاح.', 'success')
      refresh()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const quotaMut = useMutation({
    mutationFn: () =>
      adminApi.updateTeacherQuotas(quotaModal!.row.userId, {
        maxStudents: Number(quotaModal!.maxStudents),
        maxStaff: Number(quotaModal!.maxStaff),
        maxVideoAssets: Number(quotaModal!.maxVideoAssets),
        maxVideoMinutes: Number(quotaModal!.maxVideoMinutes),
        reason: quotaModal!.reason.trim(),
      }),
    onSuccess: () => {
      setQuotaModal(null)
      toast('تم تحديث حدود السعة وتوثيق السبب في سجل التدقيق.', 'success')
      refresh()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const suspendMut = useMutation({
    mutationFn: () => adminApi.suspendTeacher(suspendModal!.row.userId, suspendModal!.reason.trim()),
    onSuccess: () => {
      setSuspendModal(null)
      toast('تم إيقاف مساحة الأستاذ وإنهاء جلساته النشطة فورًا.', 'info')
      refresh()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const activateMut = useMutation({
    mutationFn: (teacherId: string) => adminApi.activateTeacher(teacherId),
    onSuccess: () => {
      toast('تمت إعادة تفعيل مساحة الأستاذ بنجاح.', 'success')
      refresh()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  return (
    <div className="space-y-6">
      <PageHeader
        title={SAIDI_DICTIONARY.admin.teachers.title}
        subtitle={SAIDI_DICTIONARY.admin.teachers.subtitle}
        actions={
          <Button size="sm" variant="primary" onClick={() => setOnboardOpen(true)}>
            <Plus className="size-4" /> تأهيل أستاذ ومساحة جديدة
          </Button>
        }
      />

      <Alert tone="info" title="حماية سجلات الطلاب والمحتوى (BR-13)">
        يُحظر الحذف النهائي لمساحات الأساتذة لحماية اشتراكات ودرجات الطلاب؛ استخدم الإيقاف الإداري بسبب موثّق بدلًا منه.
      </Alert>

      <div className="grid gap-3 sm:grid-cols-3 items-end">
        <div className="sm:col-span-2">
          <SearchField
            value={query}
            onChange={(v) => {
              setQuery(v)
              setUiPage(1)
            }}
            placeholder="ابحث باسم الأستاذ أو المادة أو المعرّف المختصر (Slug)..."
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
          <option value="ACTIVE">نشط</option>
          <option value="SUSPENDED">موقوف</option>
        </Select>
      </div>

      {teachersQ.isLoading ? (
        <SkeletonBlocks rows={4} />
      ) : teachersQ.isError || !teachersQ.data ? (
        <ErrorState message={getArabicErrorMessage(teachersQ.error)} onRetry={() => teachersQ.refetch()} />
      ) : teachersQ.data.items.length === 0 ? (
        <EmptyState title="لا توجد مساحات أساتذة مطابقة للبحث" />
      ) : (
        <div className="space-y-3">
          {teachersQ.data.items.map((t) => (
            <Card key={t.userId} className="space-y-3">
              <div className="flex flex-wrap items-start justify-between gap-2">
                <div>
                  <div className="flex flex-wrap items-center gap-2">
                    <h2 className="text-lg font-extrabold text-[var(--color-navy)]">{t.displayName}</h2>
                    <Badge tone="sage">{t.subject}</Badge>
                    <Badge tone={t.status === 'ACTIVE' ? 'success' : 'danger'}>
                      {t.status === 'ACTIVE' ? 'نشط' : 'موقوف'}
                    </Badge>
                  </div>
                  <p className="text-xs text-[var(--color-muted)]">
                    الرابط: <span className="ltr">/teachers/{t.slug}</span> • الهاتف:{' '}
                    <span className="ltr">{t.maskedPhone}</span>
                  </p>
                </div>

                <div className="flex flex-wrap gap-2">
                  <Button
                    size="sm"
                    variant="outline"
                    onClick={() =>
                      setQuotaModal({
                        row: t,
                        maxStudents: t.maxStudents,
                        maxStaff: t.maxStaff,
                        maxVideoAssets: t.maxVideoAssets,
                        maxVideoMinutes: t.maxVideoMinutes,
                        reason: '',
                      })
                    }
                  >
                    <SlidersHorizontal className="size-3.5" /> ضبط السعة والكوتة
                  </Button>
                  {t.status === 'ACTIVE' ? (
                    <Button
                      size="sm"
                      variant="danger"
                      onClick={() => setSuspendModal({ row: t, reason: '' })}
                    >
                      إيقاف المساحة
                    </Button>
                  ) : (
                    <Button
                      size="sm"
                      variant="sage"
                      loading={activateMut.isPending}
                      onClick={() => activateMut.mutate(t.userId)}
                    >
                      إعادة التفعيل
                    </Button>
                  )}
                </div>
              </div>

              <div className="grid grid-cols-2 sm:grid-cols-4 gap-2 text-xs font-bold bg-[var(--color-parchment)]/55 rounded-xl p-3">
                <span>
                  الطلاب: {formatNumber(t.usedStudents ?? 0)} / {formatNumber(t.maxStudents)}
                </span>
                <span>
                  المعاونون: {formatNumber(t.usedStaff ?? 0)} / {formatNumber(t.maxStaff)}
                </span>
                <span>
                  الفيديوهات: {formatNumber(t.usedVideoAssets ?? 0)} / {formatNumber(t.maxVideoAssets)}
                </span>
                <span>
                  الدقائق: {formatNumber(t.usedVideoMinutes ?? 0)} / {formatNumber(t.maxVideoMinutes)}
                </span>
              </div>
            </Card>
          ))}

          <Pagination
            page={teachersQ.data.uiPage}
            pageSize={teachersQ.data.size}
            total={teachersQ.data.totalElements}
            onPageChange={setUiPage}
          />
        </div>
      )}

      {/* Onboard Teacher Modal */}
      <Modal
        open={onboardOpen}
        onClose={() => setOnboardOpen(false)}
        title="تأهيل حساب ومساحة أستاذ جديد (ذريًا)"
        maxWidthClass="sm:max-w-xl"
        footer={
          <>
            <Button variant="ghost" onClick={() => setOnboardOpen(false)}>
              إلغاء
            </Button>
            <Button
              variant="primary"
              loading={onboardMut.isPending}
              disabled={!form.fullName.trim() || !form.phone.trim() || !form.slug.trim() || form.password.length < 8}
              onClick={() => onboardMut.mutate()}
            >
              تأهيل الأستاذ الآن
            </Button>
          </>
        }
      >
        <div className="space-y-3.5">
          <div className="grid gap-3 sm:grid-cols-2">
            <Input label="الاسم الكامل للأستاذ" required value={form.fullName} onChange={(e) => setForm({ ...form, fullName: e.target.value })} />
            <Input label="رقم الموبايل المصري" required value={form.phone} onChange={(e) => setForm({ ...form, phone: e.target.value })} className="ltr" />
          </div>
          <div className="grid gap-3 sm:grid-cols-2">
            <Input label="المعرّف المختصر (Slug)" required value={form.slug} onChange={(e) => setForm({ ...form, slug: e.target.value })} placeholder="ustaz-ahmed" className="ltr" />
            <Input label="المادة العلمية" required value={form.subject} onChange={(e) => setForm({ ...form, subject: e.target.value })} />
          </div>
          <Input label="كلمة المرور المبدئية (٨ أحرف وأرقام)" type="password" required value={form.password} onChange={(e) => setForm({ ...form, password: e.target.value })} />
          <div className="grid grid-cols-2 sm:grid-cols-4 gap-2">
            <Input label="الطلاب" type="number" min={1} value={form.maxStudents} onChange={(e) => setForm({ ...form, maxStudents: Number(e.target.value) })} />
            <Input label="المعاونون" type="number" min={0} value={form.maxStaff} onChange={(e) => setForm({ ...form, maxStaff: Number(e.target.value) })} />
            <Input label="الفيديوهات" type="number" min={0} value={form.maxVideoAssets} onChange={(e) => setForm({ ...form, maxVideoAssets: Number(e.target.value) })} />
            <Input label="الدقائق" type="number" min={0} value={form.maxVideoMinutes} onChange={(e) => setForm({ ...form, maxVideoMinutes: Number(e.target.value) })} />
          </div>
        </div>
      </Modal>

      {/* Update Quotas Modal (`ADM-003`) */}
      <Modal
        open={Boolean(quotaModal)}
        onClose={() => setQuotaModal(null)}
        title={`ضبط حدود سعة: ${quotaModal?.row.displayName ?? ''}`}
        footer={
          <>
            <Button variant="ghost" onClick={() => setQuotaModal(null)}>
              إلغاء
            </Button>
            <Button
              variant="primary"
              loading={quotaMut.isPending}
              disabled={(quotaModal?.reason.trim().length ?? 0) < 5}
              onClick={() => quotaMut.mutate()}
            >
              حفظ الحدود وتوثيق السبب
            </Button>
          </>
        }
      >
        {quotaModal && (
          <div className="space-y-3.5">
            <div className="grid grid-cols-2 gap-3">
              <Input label="الحد الأقصى للطلاب" type="number" min={1} value={quotaModal.maxStudents} onChange={(e) => setQuotaModal({ ...quotaModal, maxStudents: Number(e.target.value) })} />
              <Input label="الحد الأقصى للمعاونين" type="number" min={0} value={quotaModal.maxStaff} onChange={(e) => setQuotaModal({ ...quotaModal, maxStaff: Number(e.target.value) })} />
              <Input label="الحد الأقصى للفيديوهات" type="number" min={0} value={quotaModal.maxVideoAssets} onChange={(e) => setQuotaModal({ ...quotaModal, maxVideoAssets: Number(e.target.value) })} />
              <Input label="دقائق الفيديو المسموحة" type="number" min={0} value={quotaModal.maxVideoMinutes} onChange={(e) => setQuotaModal({ ...quotaModal, maxVideoMinutes: Number(e.target.value) })} />
            </div>
            <Textarea
              label="السبب الإداري (إلزامي — ٥ أحرف على الأقل)"
              required
              value={quotaModal.reason}
              onChange={(e) => setQuotaModal({ ...quotaModal, reason: e.target.value })}
              placeholder="مثال: ترقية باقة الأستاذ للترم الثاني..."
            />
          </div>
        )}
      </Modal>

      {/* Suspend Teacher Modal */}
      <Modal
        open={Boolean(suspendModal)}
        onClose={() => setSuspendModal(null)}
        title={`تأكيد إيقاف مساحة: ${suspendModal?.row.displayName ?? ''}`}
        footer={
          <>
            <Button variant="ghost" onClick={() => setSuspendModal(null)}>
              إلغاء
            </Button>
            <Button
              variant="danger"
              loading={suspendMut.isPending}
              disabled={(suspendModal?.reason.trim().length ?? 0) < 5}
              onClick={() => suspendMut.mutate()}
            >
              تأكيد الإيقاف وتوثيقه
            </Button>
          </>
        }
      >
        <Textarea
          label="سبب الإيقاف الإداري (إلزامي — ٥ أحرف على الأقل)"
          required
          value={suspendModal?.reason ?? ''}
          onChange={(e) => suspendModal && setSuspendModal({ ...suspendModal, reason: e.target.value })}
        />
      </Modal>
    </div>
  )
}

/* ==================== AD-03: PLATFORM SETTINGS & LOOKUPS («ضبط الدار وأبواب العلم» — ADM-002) ==================== */
export function AdminSettingsPage() {
  const qc = useQueryClient()
  const toast = useToast()

  const [tab, setTab] = useState<'settings' | 'lookups'>('settings')
  const [editSetting, setEditSetting] = useState<PlatformSettingDto | null>(null)
  const [settingVal, setSettingVal] = useState('')
  const [settingReason, setSettingReason] = useState('')

  const [lookupCat, setLookupCat] = useState<LookupCategory>('SUBJECT')
  const [newCode, setNewCode] = useState('')
  const [newNameAr, setNewNameAr] = useState('')
  const [editLookup, setEditLookup] = useState<{
    item: PlatformLookupDto
    nameAr: string
    nameEn: string
    sortOrder: number
    active: boolean
  } | null>(null)

  const settingsQ = useQuery({ queryKey: ['admin-platform-settings'], queryFn: adminApi.listSettings })
  const lookupsQ = useQuery({
    queryKey: ['admin-platform-lookups', lookupCat],
    queryFn: () => adminApi.listLookups(lookupCat),
    enabled: tab === 'lookups',
  })

  const saveSettingMut = useMutation({
    mutationFn: () =>
      adminApi.updateSetting(editSetting!.key, {
        value: settingVal.trim(),
        expectedVersion: editSetting!.version,
        reason: settingReason.trim() || 'تحديث إداري لإعدادات المنصة',
      }),
    onSuccess: () => {
      setEditSetting(null)
      toast('تم تحديث الإعداد وإبطال الكاش وتدوين سجل التدقيق بنجاح.', 'success')
      void qc.invalidateQueries({ queryKey: ['admin-platform-settings'] })
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const createLookupMut = useMutation({
    mutationFn: () =>
      adminApi.createLookup({
        category: lookupCat,
        code: newCode.trim().toUpperCase(),
        nameAr: newNameAr.trim(),
        sortOrder: (lookupsQ.data?.length ?? 0) + 1,
        active: true,
      }),
    onSuccess: () => {
      setNewCode('')
      setNewNameAr('')
      toast('تمت إضافة العنصر المرجعي بنجاح.', 'success')
      void qc.invalidateQueries({ queryKey: ['admin-platform-lookups'] })
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const updateLookupMut = useMutation({
    mutationFn: () =>
      adminApi.updateLookup(editLookup!.item.id, {
        nameAr: editLookup!.nameAr.trim(),
        nameEn: editLookup!.nameEn.trim() || null,
        sortOrder: Number(editLookup!.sortOrder) || 0,
        active: editLookup!.active,
        metadata: editLookup!.item.metadata,
      }),
    onSuccess: () => {
      setEditLookup(null)
      toast('تم تحديث العنصر المرجعي بنجاح.', 'success')
      void qc.invalidateQueries({ queryKey: ['admin-platform-lookups'] })
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const deleteLookupMut = useMutation({
    mutationFn: (id: number) => adminApi.deleteLookup(id),
    onSuccess: () => {
      toast('تم حذف العنصر المرجعي.', 'info')
      void qc.invalidateQueries({ queryKey: ['admin-platform-lookups'] })
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  return (
    <div className="space-y-6">
      <PageHeader
        title={SAIDI_DICTIONARY.admin.settings.title}
        subtitle={SAIDI_DICTIONARY.admin.settings.subtitle}
      />

      <Tabs
        active={tab}
        onChange={setTab}
        tabs={[
          { key: 'settings', label: 'السياسات والإعدادات المركزية' },
          { key: 'lookups', label: 'الجداول المرجعية (أبواب العلم والمحافظات)' },
        ]}
      />

      {tab === 'settings' ? (
        settingsQ.isLoading ? (
          <SkeletonBlocks rows={4} />
        ) : settingsQ.isError || !settingsQ.data ? (
          <ErrorState message={getArabicErrorMessage(settingsQ.error)} onRetry={() => settingsQ.refetch()} />
        ) : (
          <div className="space-y-3">
            {settingsQ.data.map((s) => (
              <Card key={s.key} className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
                <div className="space-y-1 min-w-0">
                  <div className="flex flex-wrap items-center gap-2">
                    <Settings className="size-4 text-[var(--color-navy)] shrink-0" />
                    <code className="ltr font-bold text-sm text-[var(--color-navy)]">{s.key}</code>
                    <Badge tone={s.isPublic ? 'sage' : 'neutral'}>{s.isPublic ? 'عام' : 'داخلي'}</Badge>
                  </div>
                  {s.description && <p className="text-xs text-[var(--color-muted)]">{s.description}</p>}
                </div>
                <div className="flex items-center gap-3 shrink-0">
                  <span className="rounded-lg bg-[var(--color-parchment)] px-3 py-1 font-bold text-sm ltr">
                    {s.value}
                  </span>
                  <Button
                    size="sm"
                    variant="outline"
                    onClick={() => {
                      setEditSetting(s)
                      setSettingVal(s.value)
                      setSettingReason('')
                    }}
                  >
                    تعديل
                  </Button>
                </div>
              </Card>
            ))}
          </div>
        )
      ) : (
        <div className="space-y-4">
          <Card tone="parchment" className="grid gap-3 sm:grid-cols-4 items-end">
            <Select label="التصنيف" value={lookupCat} onChange={(e) => setLookupCat(e.target.value)}>
              <option value="SUBJECT">المواد العلمية</option>
              <option value="GRADE_LEVEL">الصفوف الدراسية</option>
              <option value="GOVERNORATE">المحافظات</option>
            </Select>
            <Input label="الرمز (Code)" value={newCode} onChange={(e) => setNewCode(e.target.value)} placeholder="GEOLOGY" className="ltr" />
            <Input label="الاسم بالعربية" value={newNameAr} onChange={(e) => setNewNameAr(e.target.value)} placeholder="الجيولوجيا" />
            <Button
              variant="primary"
              loading={createLookupMut.isPending}
              disabled={!newCode.trim() || !newNameAr.trim()}
              onClick={() => createLookupMut.mutate()}
            >
              <Plus className="size-4" /> إضافة
            </Button>
          </Card>

          {lookupsQ.isLoading ? (
            <SkeletonBlocks rows={3} />
          ) : (
            <div className="grid gap-2.5 sm:grid-cols-2 lg:grid-cols-3">
              {(lookupsQ.data ?? []).map((item) => (
                <Card key={item.id} className="flex items-center justify-between gap-2 py-3">
                  <div>
                    <div className="flex items-center gap-1.5">
                      <p className="font-extrabold text-sm text-[var(--color-navy)]">{item.nameAr}</p>
                      {!item.active && <Badge tone="warning">معطّل</Badge>}
                    </div>
                    <p className="text-xs text-[var(--color-muted)] ltr text-right">
                      {item.code} • #{item.sortOrder}
                    </p>
                  </div>
                  <div className="flex items-center gap-1">
                    <Button
                      size="sm"
                      variant="ghost"
                      aria-label="تعديل العنصر"
                      onClick={() =>
                        setEditLookup({
                          item,
                          nameAr: item.nameAr,
                          nameEn: item.nameEn ?? '',
                          sortOrder: item.sortOrder,
                          active: item.active,
                        })
                      }
                    >
                      <Edit3 className="size-4 text-[var(--color-navy)]" />
                    </Button>
                    <Button
                      size="sm"
                      variant="ghost"
                      aria-label="حذف العنصر"
                      onClick={() => deleteLookupMut.mutate(item.id)}
                    >
                      <Trash2 className="size-4 text-[var(--color-danger)]" />
                    </Button>
                  </div>
                </Card>
              ))}
            </div>
          )}
        </div>
      )}

      <Modal
        open={Boolean(editSetting)}
        onClose={() => setEditSetting(null)}
        title={`تعديل الإعداد: ${editSetting?.key ?? ''}`}
        footer={
          <>
            <Button variant="ghost" onClick={() => setEditSetting(null)}>
              إلغاء
            </Button>
            <Button variant="primary" loading={saveSettingMut.isPending} onClick={() => saveSettingMut.mutate()}>
              حفظ وتحديث الكاش
            </Button>
          </>
        }
      >
        <div className="space-y-3.5">
          <Input label="القيمة الجديدة" required value={settingVal} onChange={(e) => setSettingVal(e.target.value)} className="ltr" />
          <Textarea label="سبب التعديل (لسجل التدقيق)" value={settingReason} onChange={(e) => setSettingReason(e.target.value)} />
        </div>
      </Modal>

      <Modal
        open={Boolean(editLookup)}
        onClose={() => setEditLookup(null)}
        title={`تعديل العنصر المرجعي: ${editLookup?.item.code ?? ''}`}
        footer={
          <>
            <Button variant="ghost" onClick={() => setEditLookup(null)}>
              إلغاء
            </Button>
            <Button
              variant="primary"
              loading={updateLookupMut.isPending}
              disabled={!editLookup?.nameAr.trim()}
              onClick={() => updateLookupMut.mutate()}
            >
              حفظ التعديلات
            </Button>
          </>
        }
      >
        {editLookup && (
          <div className="space-y-3">
            <Input
              label="الاسم بالعربية"
              required
              value={editLookup.nameAr}
              onChange={(e) => setEditLookup({ ...editLookup, nameAr: e.target.value })}
            />
            <Input
              label="الاسم بالإنجليزية (اختياري)"
              value={editLookup.nameEn}
              onChange={(e) => setEditLookup({ ...editLookup, nameEn: e.target.value })}
              className="ltr"
            />
            <Input
              label="ترتيب العرض"
              type="number"
              value={editLookup.sortOrder}
              onChange={(e) => setEditLookup({ ...editLookup, sortOrder: Number(e.target.value) })}
            />
            <label className="flex items-center gap-2 text-xs font-bold text-[var(--color-navy)] cursor-pointer">
              <input
                type="checkbox"
                checked={editLookup.active}
                onChange={(e) => setEditLookup({ ...editLookup, active: e.target.checked })}
                className="size-4"
              />
              <span>عنصر نشط (عطّله بدل الحذف إذا كان مستخدمًا في مقررات أو حسابات)</span>
            </label>
          </div>
        )}
      </Modal>
    </div>
  )
}

/* ==================== AD-04: APPEND-ONLY AUDIT LOG VIEWER («دفتر الحركة» — AUD-001 / AUD-002 / Wave 07 CSV Export) ==================== */
export function AdminAuditLogPage() {
  const toast = useToast()
  const [actorIdFilter, setActorIdFilter] = useState('')
  const [actionFilter, setActionFilter] = useState('')
  const [entityTypeFilter, setEntityTypeFilter] = useState('')
  const [correlationId, setCorrelationId] = useState('')
  const [fromDate, setFromDate] = useState('')
  const [toDate, setToDate] = useState('')
  const [uiPage, setUiPage] = useState(1)
  const [selected, setSelected] = useState<AuditLogEntryDto | null>(null)
  const [exporting, setExporting] = useState(false)

  const q = useQuery({
    queryKey: ['admin-audit-logs', actorIdFilter, actionFilter, entityTypeFilter, correlationId, fromDate, toDate, uiPage],
    queryFn: () =>
      adminApi.listAuditLogs({
        actorId: actorIdFilter,
        action: actionFilter,
        entityType: entityTypeFilter,
        correlationId,
        from: fromDate ? new Date(fromDate).toISOString() : undefined,
        to: toDate ? new Date(toDate).toISOString() : undefined,
        uiPage,
        size: 20,
      }),
  })

  const handleExportCsv = async () => {
    setExporting(true)
    try {
      const { blob, filename } = await adminApi.exportAuditLogsCsv({
        actorId: actorIdFilter,
        action: actionFilter,
        entityType: entityTypeFilter,
        correlationId,
        from: fromDate ? new Date(fromDate).toISOString() : undefined,
        to: toDate ? new Date(toDate).toISOString() : undefined,
      })
      const url = URL.createObjectURL(blob)
      const a = document.createElement('a')
      a.href = url
      a.download = filename || 'audit-logs-masked.csv'
      document.body.appendChild(a)
      a.click()
      a.remove()
      URL.revokeObjectURL(url)
      toast('تم تصدير سجل التدقيق بصيغة CSV مقنّعة وتوثيق عملية التصدير في دفتر الحركة.', 'success')
    } catch (err) {
      toast(getArabicErrorMessage(err), 'danger')
    } finally {
      setExporting(false)
    }
  }

  return (
    <div className="space-y-6">
      <PageHeader
        title={SAIDI_DICTIONARY.admin.auditLog.title}
        subtitle={SAIDI_DICTIONARY.admin.auditLog.subtitle}
        actions={
          <Button size="sm" variant="primary" loading={exporting} onClick={handleExportCsv}>
            <Download className="size-4" /> تصدير CSV مقنّع للخصوصية
          </Button>
        }
      />

      <div className="grid gap-3 sm:grid-cols-3">
        <SearchField
          value={actionFilter}
          onChange={(v) => {
            setActionFilter(v)
            setUiPage(1)
          }}
          placeholder="نوع الحدث (مثال: OTP_CIRCUIT_BREAKER_TOGGLED)"
        />
        <SearchField
          value={entityTypeFilter}
          onChange={(v) => {
            setEntityTypeFilter(v)
            setUiPage(1)
          }}
          placeholder="نوع الكيان (مثال: USER, COURSE, ADMIN_BROADCAST)"
        />
        <SearchField
          value={correlationId}
          onChange={(v) => {
            setCorrelationId(v)
            setUiPage(1)
          }}
          placeholder="تصفية برمز التتبع (X-Correlation-Id)..."
        />
      </div>

      <div className="grid gap-3 sm:grid-cols-3">
        <Input
          label="معرّف المنفّذ (Actor UUID)"
          value={actorIdFilter}
          onChange={(e) => {
            setActorIdFilter(e.target.value)
            setUiPage(1)
          }}
          placeholder="UUID..."
          className="ltr"
        />
        <Input
          label="من تاريخ"
          type="datetime-local"
          value={fromDate}
          onChange={(e) => {
            setFromDate(e.target.value)
            setUiPage(1)
          }}
        />
        <Input
          label="إلى تاريخ"
          type="datetime-local"
          value={toDate}
          onChange={(e) => {
            setToDate(e.target.value)
            setUiPage(1)
          }}
        />
      </div>

      {q.isLoading ? (
        <SkeletonBlocks rows={4} />
      ) : q.isError || !q.data ? (
        <ErrorState message={getArabicErrorMessage(q.error)} onRetry={() => q.refetch()} />
      ) : (
        <>
          <ResponsiveDataView
            items={q.data.items}
            keyExtractor={(r) => r.id}
            emptyTitle="لا توجد سجلات تدقيق مطابقة"
            columns={[
              { key: 'time', header: 'التوقيت', render: (r) => <span className="text-xs whitespace-nowrap">{formatDate(r.createdAt, true)}</span> },
              { key: 'role', header: 'الدور', render: (r) => <Badge tone="neutral">{r.actorRole ?? 'SYSTEM'}</Badge> },
              { key: 'action', header: 'الحدث', render: (r) => <code className="ltr text-xs font-bold">{r.action}</code> },
              {
                key: 'entity',
                header: 'الكيان',
                render: (r) => (
                  <span className="ltr text-xs text-[var(--color-muted)]">
                    {r.entityType ?? '—'}:{r.entityId ? r.entityId.slice(0, 8) : '—'}
                  </span>
                ),
              },
              {
                key: 'view',
                header: 'التفاصيل',
                render: (r) => (
                  <Button size="sm" variant="ghost" onClick={() => setSelected(r)}>
                    <Eye className="size-4" /> عرض
                  </Button>
                ),
              },
            ]}
            renderMobileCard={(r) => (
              <Card className="space-y-2">
                <div className="flex items-center justify-between gap-2">
                  <code className="ltr text-xs font-extrabold text-[var(--color-navy)]">{r.action}</code>
                  <Badge tone="neutral">{r.actorRole ?? 'SYSTEM'}</Badge>
                </div>
                <p className="text-xs text-[var(--color-muted)]">{formatDate(r.createdAt, true)}</p>
                <div className="flex justify-end">
                  <Button size="sm" variant="outline" onClick={() => setSelected(r)}>
                    <Eye className="size-3.5" /> فحص البيانات
                  </Button>
                </div>
              </Card>
            )}
          />

          <Pagination
            page={q.data.uiPage}
            pageSize={q.data.size}
            total={q.data.totalElements}
            onPageChange={setUiPage}
          />
        </>
      )}

      <Drawer open={Boolean(selected)} onClose={() => setSelected(null)} title="تفاصيل سجل التدقيق (للقراءة فقط)">
        {selected && (
          <div className="space-y-3 text-sm">
            <p><strong>المعرّف:</strong> <span className="ltr">{selected.id}</span></p>
            <p><strong>الدور:</strong> {selected.actorRole ?? 'SYSTEM'}</p>
            <p><strong>الحدث:</strong> <code className="ltr font-bold">{selected.action}</code></p>
            <p><strong>الكيان:</strong> <span className="ltr">{selected.entityType} / {selected.entityId}</span></p>
            <p><strong>IP:</strong> <span className="ltr">{selected.ip ?? '—'}</span></p>
            <p><strong>التوقيت:</strong> {formatDate(selected.createdAt, true)}</p>
            <pre className="rounded-xl bg-[var(--color-charcoal)] text-[#f5ecd5] p-3 text-xs ltr overflow-x-auto">
              {JSON.stringify(selected.meta ?? {}, null, 2)}
            </pre>
          </div>
        )}
      </Drawer>
    </div>
  )
}

/* ==================== AD-05: OTP SECURITY & EMERGENCY CIRCUIT BREAKER («مفاتيح الحماية والطوارئ» — Wave 0 Live!) ==================== */
export function AdminSecurityControlsPage() {
  const qc = useQueryClient()
  const toast = useToast()

  const [toggleModalOpen, setToggleModalOpen] = useState(false)
  const [reason, setReason] = useState('')

  const q = useQuery({
    queryKey: ['admin-otp-security-controls'],
    queryFn: adminApi.getOtpControls,
  })

  const toggleMut = useMutation({
    mutationFn: () => adminApi.updateOtpCircuitBreaker(!q.data!.circuitBreakerOpen, reason.trim()),
    onSuccess: (updated) => {
      setToggleModalOpen(false)
      setReason('')
      toast(
        updated.circuitBreakerOpen
          ? 'تم فتح قاطع دائرة الطوارئ وإيقاف إرسال رسائل OTP مؤقتًا وتوثيق القرار.'
          : 'تم إغلاق قاطع الطوارئ واستئناف إرسال رسائل OTP بشكل طبيعي.',
        updated.circuitBreakerOpen ? 'danger' : 'success',
      )
      void qc.invalidateQueries({ queryKey: ['admin-otp-security-controls'] })
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  if (q.isLoading) return <SkeletonBlocks rows={3} />
  if (q.isError || !q.data) {
    return <ErrorState message={getArabicErrorMessage(q.error)} onRetry={() => q.refetch()} />
  }

  const d = q.data
  const pct = Math.min(100, Math.round((d.currentGlobalDailyCount / Math.max(1, d.otpGlobalDailyCap)) * 100))

  return (
    <div className="mx-auto max-w-4xl space-y-6">
      <PageHeader
        title={SAIDI_DICTIONARY.admin.securityControls.title}
        subtitle={SAIDI_DICTIONARY.admin.securityControls.subtitle}
        actions={
          <Button
            variant={d.circuitBreakerOpen ? 'sage' : 'danger'}
            size="sm"
            onClick={() => {
              setReason('')
              setToggleModalOpen(true)
            }}
          >
            <Power className="size-4" />
            {d.circuitBreakerOpen ? 'إغلاق القاطع واستئناف الـ OTP' : 'تفعيل قاطع الطوارئ (إيقاف الـ OTP)'}
          </Button>
        }
      />

      <div className="grid gap-3.5 sm:grid-cols-3">
        <StatCard
          label="حالة قاطع دائرة الطوارئ"
          value={d.circuitBreakerOpen ? 'مفتوح (موقوف)' : 'طبيعي (مغلق)'}
          accent={d.circuitBreakerOpen ? 'charcoal' : 'sage'}
        />
        <StatCard
          label="المرسل اليوم / السقف اليومي"
          value={`${formatNumber(d.currentGlobalDailyCount)} / ${formatNumber(d.otpGlobalDailyCap)}`}
          accent="navy"
        />
        <StatCard
          label="حد الرقم / الساعة"
          value={`${formatNumber(d.otpPerPhonePerHour)} رسائل`}
          sub={`حد الـ IP: ${formatNumber(d.otpPerIpPerHour)} / ساعة`}
          accent="parchment"
        />
      </div>

      <Card tone="parchment" className="space-y-3">
        <div className="flex items-center gap-2">
          <Activity className="size-5 text-[var(--color-navy)]" />
          <h2 className="font-extrabold text-[var(--color-navy)]">استهلاك سقف رسائل التحقق اليومي</h2>
        </div>
        <ProgressBar value={pct} label={`استهلاك اليوم (${formatNumber(pct)}٪)`} />
        {d.circuitBreakerReason && (
          <Alert tone={d.circuitBreakerOpen ? 'danger' : 'info'} title="آخر قرار مسجل على قاطع الطوارئ">
            {d.circuitBreakerReason} ({formatDate(d.circuitBreakerUpdatedAt, true)})
          </Alert>
        )}
      </Card>

      <Modal
        open={toggleModalOpen}
        onClose={() => setToggleModalOpen(false)}
        title={
          d.circuitBreakerOpen
            ? 'تأكيد استئناف إرسال رسائل التحقق (OTP)'
            : 'تأكيد فتح قاطع الطوارئ وإيقاف إرسال الـ OTP'
        }
        footer={
          <>
            <Button variant="ghost" onClick={() => setToggleModalOpen(false)}>
              إلغاء
            </Button>
            <Button
              variant={d.circuitBreakerOpen ? 'sage' : 'danger'}
              loading={toggleMut.isPending}
              disabled={reason.trim().length < 5}
              onClick={() => toggleMut.mutate()}
            >
              تأكيد التنفيذ الفوري
            </Button>
          </>
        }
      >
        <div className="space-y-3">
          <Alert tone="warning" title="إجراء أمني عالي الحساسية">
            <span className="inline-flex items-center gap-1.5">
              <ShieldAlert className="size-4 shrink-0" /> يُسجّل هذا القرار فورًا في دفتر التدقيق الأمني (`OTP_CIRCUIT_BREAKER_TOGGLED`).
            </span>
          </Alert>
          <Textarea
            label="السبب الإداري الإلزامي (٥ أحرف على الأقل)"
            required
            value={reason}
            onChange={(e) => setReason(e.target.value)}
            placeholder="مثال: رصد هجوم SMS Pumping وتم إيقاف الإرسال مؤقتًا لحماية الرصيد..."
          />
        </div>
      </Modal>
    </div>
  )
}
