import React, { useEffect, useRef, useState } from 'react'
import { Link } from 'react-router-dom'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Activity,
  Ban,
  Camera,
  CheckCircle2,
  Copy,
  Download,
  ExternalLink,
  KeyRound,
  Plus,
  ShieldCheck,
  SlidersHorizontal,
  Trash2,
  UserCheck,
  UserPlus,
  UserX,
} from 'lucide-react'
import { authSessionApi } from '@/api/auth-api'
import { getArabicErrorMessage } from '@/api/http'
import { resolveMediaUrl, validateImageFileClientSide } from '@/lib/media'
import {
  SCORE_AGGREGATION_POLICY_LABELS,
  type EnrollmentStatus,
  type ScoreAggregationPolicy,
} from '@/api/student-learning-api'
import { teacherContentApi } from '@/api/teacher-content-api'
import {
  teacherOpsApi,
  triggerBlobDownload,
  type CreatedActivationCodeBatchDto,
  type StudentExamScoreReportItemDto,
  type TeacherCourseEnrollmentDto,
  type TeamMemberDto,
} from '@/api/teacher-ops-api'
import {
  STAFF_PERMISSION_LABELS,
  type PermissionBundleKey,
  type StaffPermission,
} from '@/api/types'
import { useAuth } from '@/auth/AuthContext'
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
  ProgressBar,
  ResponsiveDataView,
  SearchField,
  Select,
  SkeletonBlocks,
  StatCard,
  Textarea,
  useToast,
} from '@/components/ui'
import { SAIDI_DICTIONARY } from '@/constants/saidi-dictionary'
import { formatDate, formatNumber, normalizeEgyptianPhone } from '@/lib/format'

const ALL_PERMISSIONS: StaffPermission[] = [
  'CONTENT_WRITE',
  'VIDEO_UPLOAD',
  'QUESTION_WRITE',
  'EXAM_DRAFT',
  'ESSAY_GRADE',
  'STUDENTS_VIEW',
  'REPORTS_VIEW',
]

const BUNDLE_LABELS: Record<PermissionBundleKey, string> = {
  CONTENT: 'حزمة المحتوى والدروس',
  EXAM: 'حزمة الأسئلة واللجان',
  GRADING: 'حزمة الجرد والتصحيح',
  FULL: 'الحزمة الشاملة (٧ صلاحيات)',
}

/* ==================== T-08: ACTIVATION CODES («دفتر الأكواد» — ENR-002 / ENR-004) ==================== */
export function TeacherCodesPage() {
  const qc = useQueryClient()
  const toast = useToast()

  const [courseFilter, setCourseFilter] = useState('')
  const [uiPage, setUiPage] = useState(1)
  const [createOpen, setCreateOpen] = useState(false)
  const [courseId, setCourseId] = useState('')
  const [quantity, setQuantity] = useState('25')
  const [expiresAt, setExpiresAt] = useState('')
  const [note, setNote] = useState('')

  const [createdBatch, setCreatedBatch] = useState<CreatedActivationCodeBatchDto | null>(null)
  const [exportingKey, setExportingKey] = useState<string | null>(null)

  const batchesQ = useQuery({
    queryKey: ['teacher-code-batches', courseFilter, uiPage],
    queryFn: () => teacherOpsApi.listCodeBatches({ courseId: courseFilter || undefined, uiPage, size: 15 }),
  })

  const coursesQ = useQuery({
    queryKey: ['teacher-courses', 'PUBLISHED', '', 1],
    queryFn: () => teacherContentApi.listCourses({ status: 'PUBLISHED', uiPage: 1, size: 50 }),
  })

  const createMut = useMutation({
    mutationFn: () =>
      teacherOpsApi.createCodeBatch({
        courseId,
        quantity: Number(quantity) || 10,
        expiresAt: expiresAt ? new Date(expiresAt).toISOString() : null,
        note: note.trim() || undefined,
      }),
    onSuccess: (res) => {
      setCreateOpen(false)
      setNote('')
      setCreatedBatch(res)
      toast(`تم توليد ${formatNumber(res.quantity)} كود تفعيل بنجاح (تُعرض مرة واحدة فقط).`, 'success')
      void qc.invalidateQueries({ queryKey: ['teacher-code-batches'] })
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const handleExport = async (batchId: string, format: 'PDF' | 'CSV') => {
    const key = `${batchId}-${format}`
    setExportingKey(key)
    try {
      const { blob, filename } = await teacherOpsApi.exportCodeBatch(batchId, format)
      triggerBlobDownload(blob, filename || `activation-codes-${batchId.slice(0, 8)}.${format.toLowerCase()}`)
      toast(`تم تحميل ملف الأكواد (${format}) وإتلاف النسخة المؤقتة على الخادم بأمان.`, 'success')
    } catch (err) {
      toast(getArabicErrorMessage(err), 'danger')
    } finally {
      setExportingKey(null)
    }
  }

  return (
    <div className="space-y-6">
      <PageHeader
        title={SAIDI_DICTIONARY.teacher.activationCodes.title}
        subtitle={SAIDI_DICTIONARY.teacher.activationCodes.subtitle}
        actions={
          <Button variant="sage" size="sm" onClick={() => setCreateOpen(true)}>
            <Plus className="size-4" /> توليد دفعة أكواد جديدة
          </Button>
        }
      />

      <div className="max-w-sm">
        <Select
          label="تصفية حسب المقرر"
          value={courseFilter}
          onChange={(e) => {
            setCourseFilter(e.target.value)
            setUiPage(1)
          }}
        >
          <option value="">كل المقررات</option>
          {(coursesQ.data?.items ?? []).map((c) => (
            <option key={c.id} value={c.id}>
              {c.title}
            </option>
          ))}
        </Select>
      </div>

      {batchesQ.isLoading ? (
        <SkeletonBlocks rows={4} />
      ) : batchesQ.isError || !batchesQ.data ? (
        <ErrorState message={getArabicErrorMessage(batchesQ.error)} onRetry={() => batchesQ.refetch()} />
      ) : batchesQ.data.items.length === 0 ? (
        <EmptyState
          title="لا توجد دفعات أكواد مولّدة بعد"
          description="ولّد أول دفعة أكواد مشفرة لطلابك وصدّرها للطباعة بصيغة PDF أو CSV بأمان تام."
          action={
            <Button variant="sage" size="sm" onClick={() => setCreateOpen(true)}>
              توليد أول دفعة
            </Button>
          }
        />
      ) : (
        <div className="space-y-3">
          {batchesQ.data.items.map((b) => (
            <Card key={b.id} className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
              <div className="space-y-1.5 min-w-0">
                <div className="flex flex-wrap items-center gap-2">
                  <KeyRound className="size-4 text-[var(--color-sage-dark)] shrink-0" />
                  <h2 className="font-extrabold text-[var(--color-navy)]">{b.courseTitle}</h2>
                  <Badge tone="info">الإجمالي: {formatNumber(b.quantity)}</Badge>
                  <Badge tone="success">متاح: {formatNumber(b.newCount)}</Badge>
                  <Badge tone="neutral">مُستخدم: {formatNumber(b.usedCount)}</Badge>
                </div>
                <p className="text-xs text-[var(--color-muted)]">
                  تاريخ التوليد: {formatDate(b.createdAt, true)}
                  {b.expiresAt ? ` • تنتهي في: ${formatDate(b.expiresAt)}` : ''}
                  {b.note ? ` • ملاحظة: ${b.note}` : ''}
                </p>
              </div>

              <div className="flex flex-wrap items-center gap-2 shrink-0">
                <Button
                  size="sm"
                  variant="outline"
                  loading={exportingKey === `${b.id}-PDF`}
                  onClick={() => void handleExport(b.id, 'PDF')}
                >
                  <Download className="size-3.5" /> تصدير PDF
                </Button>
                <Button
                  size="sm"
                  variant="outline"
                  loading={exportingKey === `${b.id}-CSV`}
                  onClick={() => void handleExport(b.id, 'CSV')}
                >
                  <Download className="size-3.5" /> تصدير CSV
                </Button>
              </div>
            </Card>
          ))}

          <Pagination
            page={batchesQ.data.uiPage}
            pageSize={batchesQ.data.size}
            total={batchesQ.data.totalElements}
            onPageChange={setUiPage}
          />
        </div>
      )}

      {/* Create Batch Modal */}
      <Modal
        open={createOpen}
        onClose={() => setCreateOpen(false)}
        title="توليد دفعة أكواد تفعيل جديدة"
        footer={
          <>
            <Button variant="ghost" onClick={() => setCreateOpen(false)}>
              إلغاء
            </Button>
            <Button
              variant="sage"
              loading={createMut.isPending}
              disabled={!courseId}
              onClick={() => createMut.mutate()}
            >
              توليد الأكواد الآن
            </Button>
          </>
        }
      >
        <div className="space-y-4">
          <Select label="المقرر المنشور" required value={courseId} onChange={(e) => setCourseId(e.target.value)}>
            <option value="">اختر مقررًا منشورًا...</option>
            {(coursesQ.data?.items ?? []).map((c) => (
              <option key={c.id} value={c.id}>
                {c.title}
              </option>
            ))}
          </Select>
          <div className="grid gap-3 sm:grid-cols-2">
            <Input
              label="عدد الأكواد (1 - 500)"
              type="number"
              min={1}
              max={500}
              value={quantity}
              onChange={(e) => setQuantity(e.target.value)}
            />
            <Input
              label="تاريخ انتهاء الصلاحية (اختياري)"
              type="date"
              value={expiresAt}
              onChange={(e) => setExpiresAt(e.target.value)}
            />
          </div>
          <Input
            label="ملاحظة الدفعة (مثال: سنتر قنا — أكتوبر)"
            value={note}
            onChange={(e) => setNote(e.target.value)}
          />
        </div>
      </Modal>

      {/* One-Time Plaintext Display Modal (`ENR-002`) */}
      <Modal
        open={Boolean(createdBatch)}
        onClose={() => setCreatedBatch(null)}
        title="أكواد الدفعة الجديدة — تُعرض مرة واحدة فقط!"
        maxWidthClass="sm:max-w-2xl"
        footer={
          <>
            <Button
              variant="outline"
              onClick={async () => {
                if (!createdBatch) return
                await navigator.clipboard?.writeText(createdBatch.codes.join('\n'))
                toast('تم نسخ جميع الأكواد إلى الحافظة.', 'success')
              }}
            >
              <Copy className="size-4" /> نسخ كل الأكواد
            </Button>
            <Button variant="primary" onClick={() => setCreatedBatch(null)}>
              تم الحفظ والإغلاق
            </Button>
          </>
        }
      >
        {createdBatch && (
          <div className="space-y-3">
            <Alert tone="warning" title="تنبيه أمني مهم">
              يُخزّن الخادم بصمات مشفرة فقط للأكواد ولا يمكن عرضها كنص واضح مرة أخرى بعد إغلاق هذه النافذة (يمكنك أيضًا
              تصديرها لمرة واحدة عبر PDF/CSV خلال ١٥ دقيقة).
            </Alert>
            <div className="max-h-64 overflow-y-auto rounded-xl bg-[var(--color-charcoal)] text-[#f5ecd5] p-3.5 font-latin text-xs sm:text-sm ltr grid grid-cols-1 sm:grid-cols-2 gap-1.5">
              {createdBatch.codes.map((code) => (
                <code key={code} className="rounded bg-white/10 px-2 py-1 text-center font-bold">
                  {code}
                </code>
              ))}
            </div>
          </div>
        )}
      </Modal>
    </div>
  )
}

/* ==================== T-09: ENROLLED STUDENTS MANAGEMENT («كشف الطلبة» — ENR-005) ==================== */
export function TeacherStudentsPage({ isModeratorMode = false }: { isModeratorMode?: boolean }) {
  const { user, hasPermission } = useAuth()
  const qc = useQueryClient()
  const toast = useToast()

  const isOwner = !isModeratorMode && user?.role === 'TEACHER'
  const canView = isOwner || hasPermission('STUDENTS_VIEW')

  const [query, setQuery] = useState('')
  const [statusFilter, setStatusFilter] = useState<EnrollmentStatus | ''>('')
  const [uiPage, setUiPage] = useState(1)

  const [actionTarget, setActionTarget] = useState<{
    enr: TeacherCourseEnrollmentDto
    kind: 'suspend' | 'reactivate' | 'revoke'
  } | null>(null)
  const [actionReason, setActionReason] = useState('')

  const enrollmentsQ = useQuery({
    queryKey: ['teacher-students-enrollments', query, statusFilter, uiPage],
    queryFn: () =>
      teacherOpsApi.searchEnrollments({
        q: query,
        status: statusFilter,
        uiPage,
        size: 15,
      }),
    enabled: canView,
  })

  const actionMut = useMutation({
    mutationFn: () => {
      const { enr, kind } = actionTarget!
      const reason = actionReason.trim()
      if (kind === 'suspend') return teacherOpsApi.suspendEnrollment(enr.courseId, enr.studentId, reason)
      if (kind === 'reactivate') return teacherOpsApi.reactivateEnrollment(enr.courseId, enr.studentId, reason)
      return teacherOpsApi.revokeEnrollment(enr.courseId, enr.studentId, reason)
    },
    onSuccess: () => {
      setActionTarget(null)
      setActionReason('')
      toast('تم تنفيذ الإجراء وتحديث حالة اشتراك الطالب وتدوينه في سجل التدقيق.', 'success')
      void qc.invalidateQueries({ queryKey: ['teacher-students-enrollments'] })
      void qc.invalidateQueries({ queryKey: ['teacher-dashboard'] })
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  if (!canView) {
    return (
      <div className="space-y-4">
        <PageHeader
          title={isModeratorMode ? SAIDI_DICTIONARY.moderator.students.title : SAIDI_DICTIONARY.teacher.students.title}
          subtitle={isModeratorMode ? SAIDI_DICTIONARY.moderator.students.subtitle : SAIDI_DICTIONARY.teacher.students.subtitle}
        />
        <Alert tone="warning" title="صلاحية عرض كشف الطلبة غير مفعّلة لحسابك">
          يتطلب الاطلاع على كشف الطلبة تفعيل صلاحية <strong>عرض كشف الطلبة (STUDENTS_VIEW)</strong> من الأستاذ المالك.
        </Alert>
      </div>
    )
  }

  return (
    <div className="space-y-6">
      <PageHeader
        title={isModeratorMode ? SAIDI_DICTIONARY.moderator.students.title : SAIDI_DICTIONARY.teacher.students.title}
        subtitle={isModeratorMode ? SAIDI_DICTIONARY.moderator.students.subtitle : SAIDI_DICTIONARY.teacher.students.subtitle}
      />

      {!isOwner && (
        <Alert tone="info" title="وضع عرض فقط (STUDENTS_VIEW)">
          يمكنك متابعة كشف الطلبة وحالة اشتراكاتهم للقراءة فقط؛ إيقاف أو إلغاء أو تعديل الاشتراكات مقصور على الأستاذ المالك وحده.
        </Alert>
      )}

      <div className="grid gap-3 sm:grid-cols-3 items-end">
        <div className="sm:col-span-2">
          <SearchField
            value={query}
            onChange={(v) => {
              setQuery(v)
              setUiPage(1)
            }}
            placeholder="ابحث باسم الطالب أو رقمه..."
          />
        </div>
        <Select
          label="حالة الاشتراك"
          value={statusFilter}
          onChange={(e) => {
            setStatusFilter(e.target.value as EnrollmentStatus | '')
            setUiPage(1)
          }}
        >
          <option value="">كل الحالات</option>
          <option value="ACTIVE">نشط</option>
          <option value="SUSPENDED">موقوف</option>
          <option value="EXPIRED">منتهي</option>
          <option value="REVOKED">ملغي</option>
        </Select>
      </div>

      {enrollmentsQ.isLoading ? (
        <SkeletonBlocks rows={4} />
      ) : enrollmentsQ.isError || !enrollmentsQ.data ? (
        <ErrorState message={getArabicErrorMessage(enrollmentsQ.error)} onRetry={() => enrollmentsQ.refetch()} />
      ) : (
        <>
          <ResponsiveDataView
            items={enrollmentsQ.data.items}
            keyExtractor={(r) => r.id}
            emptyTitle="لا يوجد طلاب مطابقون للبحث"
            columns={[
              {
                key: 'student',
                header: 'الطالب',
                render: (r) => (
                  <div>
                    <p className="font-extrabold text-[var(--color-navy)]">{r.studentFullName}</p>
                    <p className="text-xs text-[var(--color-muted)] ltr text-right">{r.studentPhoneMasked}</p>
                  </div>
                ),
              },
              { key: 'course', header: 'المقرر', render: (r) => <span className="font-bold">{r.courseTitle}</span> },
              {
                key: 'status',
                header: 'الحالة',
                render: (r) => (
                  <Badge
                    tone={
                      r.status === 'ACTIVE'
                        ? 'success'
                        : r.status === 'SUSPENDED'
                          ? 'warning'
                          : 'danger'
                    }
                  >
                    {r.status}
                  </Badge>
                ),
              },
              {
                key: 'dates',
                header: 'الصلاحية',
                render: (r) => <span className="text-xs">{r.expiresAt ? formatDate(r.expiresAt) : 'مفتوح'}</span>,
              },
              ...(isOwner
                ? [
                    {
                      key: 'actions',
                      header: 'إدارة الاشتراك',
                      render: (r: TeacherCourseEnrollmentDto) => (
                        <div className="flex flex-wrap gap-1.5">
                          {r.status === 'ACTIVE' && (
                            <Button
                              size="sm"
                              variant="outline"
                              onClick={() => {
                                setActionTarget({ enr: r, kind: 'suspend' })
                                setActionReason('')
                              }}
                            >
                              إيقاف مؤقت
                            </Button>
                          )}
                          {r.status === 'SUSPENDED' && (
                            <Button
                              size="sm"
                              variant="sage"
                              onClick={() => {
                                setActionTarget({ enr: r, kind: 'reactivate' })
                                setActionReason('')
                              }}
                            >
                              إعادة تفعيل
                            </Button>
                          )}
                          {r.status !== 'REVOKED' && (
                            <Button
                              size="sm"
                              variant="danger"
                              onClick={() => {
                                setActionTarget({ enr: r, kind: 'revoke' })
                                setActionReason('')
                              }}
                            >
                              <Ban className="size-3.5" /> إلغاء
                            </Button>
                          )}
                        </div>
                      ),
                    },
                  ]
                : []),
            ]}
            renderMobileCard={(r) => (
              <Card className="space-y-3">
                <div className="flex items-start justify-between gap-2">
                  <div>
                    <p className="font-extrabold text-[var(--color-navy)]">{r.studentFullName}</p>
                    <p className="text-xs text-[var(--color-muted)] ltr text-right">{r.studentPhoneMasked}</p>
                    <p className="text-xs font-bold text-[var(--color-royal)] mt-0.5">{r.courseTitle}</p>
                  </div>
                  <Badge tone={r.status === 'ACTIVE' ? 'success' : r.status === 'SUSPENDED' ? 'warning' : 'danger'}>
                    {r.status}
                  </Badge>
                </div>
                {isOwner && (
                  <div className="flex flex-wrap gap-2 pt-2 border-t border-[var(--color-line)]/55">
                    {r.status === 'ACTIVE' && (
                      <Button size="sm" variant="outline" onClick={() => { setActionTarget({ enr: r, kind: 'suspend' }); setActionReason('') }}>
                        إيقاف مؤقت
                      </Button>
                    )}
                    {r.status === 'SUSPENDED' && (
                      <Button size="sm" variant="sage" onClick={() => { setActionTarget({ enr: r, kind: 'reactivate' }); setActionReason('') }}>
                        إعادة تفعيل
                      </Button>
                    )}
                    {r.status !== 'REVOKED' && (
                      <Button size="sm" variant="danger" onClick={() => { setActionTarget({ enr: r, kind: 'revoke' }); setActionReason('') }}>
                        إلغاء الاشتراك
                      </Button>
                    )}
                  </div>
                )}
              </Card>
            )}
          />

          <Pagination
            page={enrollmentsQ.data.uiPage}
            pageSize={enrollmentsQ.data.size}
            total={enrollmentsQ.data.totalElements}
            onPageChange={setUiPage}
          />
        </>
      )}

      {/* Mandatory Operational Reason Modal (`ENR-005`) */}
      <Modal
        open={Boolean(actionTarget)}
        onClose={() => setActionTarget(null)}
        title={
          actionTarget?.kind === 'revoke'
            ? 'إلغاء اشتراك الطالب نهائيًا ومنع البث فورًا'
            : actionTarget?.kind === 'suspend'
              ? 'إيقاف اشتراك الطالب مؤقتًا'
              : 'إعادة تفعيل اشتراك الطالب'
        }
        footer={
          <>
            <Button variant="ghost" onClick={() => setActionTarget(null)}>
              إلغاء
            </Button>
            <Button
              variant={actionTarget?.kind === 'reactivate' ? 'sage' : 'danger'}
              loading={actionMut.isPending}
              disabled={actionReason.trim().length < 3}
              onClick={() => actionMut.mutate()}
            >
              تأكيد الإجراء
            </Button>
          </>
        }
      >
        <div className="space-y-3">
          {actionTarget?.kind === 'revoke' && (
            <Alert tone="danger">
              سيتم قطع وصول الطالب للفيديوهات والملازم المحمية فورًا (`LRN-004`) وإشعاره بالقرار.
            </Alert>
          )}
          <Textarea
            label="السبب التشغيلي (إلزامي — ٣ أحرف على الأقل)"
            required
            value={actionReason}
            onChange={(e) => setActionReason(e.target.value)}
            placeholder="مثال: استجابة لطلب ولي الأمر أو مخالفة قواعد المشاركة..."
          />
        </div>
      </Modal>
    </div>
  )
}

/* ==================== T-10: STAFF & 7-KEY PERMISSIONS («معاونو الديوان» — TEN-002 / TEN-003 / TEN-005) ==================== */
export function TeacherStaffPage() {
  const qc = useQueryClient()
  const toast = useToast()

  const [inviteOpen, setInviteOpen] = useState(false)
  const [fullName, setFullName] = useState('')
  const [phone, setPhone] = useState('')
  const [tempPassword, setTempPassword] = useState('')
  const [bundle, setBundle] = useState<PermissionBundleKey>('CONTENT')

  const [permTarget, setPermTarget] = useState<TeamMemberDto | null>(null)
  const [selectedPerms, setSelectedPerms] = useState<StaffPermission[]>([])

  const teamQ = useQuery({
    queryKey: ['teacher-team'],
    queryFn: teacherOpsApi.listTeam,
  })

  const refresh = () => {
    void qc.invalidateQueries({ queryKey: ['teacher-team'] })
    void qc.invalidateQueries({ queryKey: ['teacher-dashboard'] })
  }

  const inviteMut = useMutation({
    mutationFn: () =>
      teacherOpsApi.inviteStaff({
        fullName: fullName.trim(),
        phone: normalizeEgyptianPhone(phone),
        temporaryPassword: tempPassword,
        bundle,
      }),
    onSuccess: () => {
      setInviteOpen(false)
      setFullName('')
      setPhone('')
      setTempPassword('')
      toast('تمت دعوة وإضافة المعاون إلى ديوانك بنجاح.', 'success')
      refresh()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const toggleStatusMut = useMutation({
    mutationFn: ({ id, enable }: { id: string; enable: boolean }) =>
      teacherOpsApi.toggleStaffStatus(id, enable),
    onSuccess: () => {
      toast('تم تحديث حالة عضوية المعاون.', 'info')
      refresh()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const savePermsMut = useMutation({
    mutationFn: () => teacherOpsApi.replaceStaffPermissions(permTarget!.staffUserId, selectedPerms),
    onSuccess: () => {
      setPermTarget(null)
      toast('تم تحديث مفاتيح صلاحيات المعاون وتطبيقها فورًا.', 'success')
      refresh()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const applyBundleMut = useMutation({
    mutationFn: (b: PermissionBundleKey) => teacherOpsApi.applyStaffBundle(permTarget!.staffUserId, b, false),
    onSuccess: () => {
      setPermTarget(null)
      toast('تم تطبيق حزمة الصلاحيات الجاهزة فورًا.', 'success')
      refresh()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  return (
    <div className="space-y-6">
      <PageHeader
        title={SAIDI_DICTIONARY.teacher.staff.title}
        subtitle={SAIDI_DICTIONARY.teacher.staff.subtitle}
        actions={
          <Button variant="primary" size="sm" onClick={() => setInviteOpen(true)}>
            <UserPlus className="size-4" /> إضافة معاون جديد
          </Button>
        }
      />

      <Alert tone="info" title="ضابط الأمان الدائم (BR-02 / TEN-002)">
        يرتبط كل معاون بديوان أستاذ واحد فقط، ولا تتضمن مفاتيح الصلاحيات السبعة أي صلاحية للنشر المباشر أو الحذف النهائي.
      </Alert>

      {teamQ.isLoading ? (
        <SkeletonBlocks rows={3} />
      ) : teamQ.isError || !teamQ.data ? (
        <ErrorState message={getArabicErrorMessage(teamQ.error)} onRetry={() => teamQ.refetch()} />
      ) : teamQ.data.length === 0 ? (
        <EmptyState
          title="لا يوجد معاونون مضافون في ديوانك بعد"
          description="أضف مساعدًا لتجهيز الدروس أو بنك الأسئلة أو تصحيح المقاليات مع تحكم كامل في صلاحياته."
          action={
            <Button size="sm" variant="primary" onClick={() => setInviteOpen(true)}>
              إضافة أول معاون
            </Button>
          }
        />
      ) : (
        <div className="space-y-3">
          {teamQ.data.map((m) => (
            <Card key={m.staffId} className="space-y-3">
              <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
                <div className="space-y-1">
                  <div className="flex flex-wrap items-center gap-2">
                    <ShieldCheck className="size-5 text-[var(--color-sage-dark)] shrink-0" />
                    <h2 className="font-extrabold text-[var(--color-navy)]">{m.fullName}</h2>
                    <span className="text-xs text-[var(--color-muted)] ltr">{m.maskedPhone}</span>
                    <Badge tone={m.status === 'ACTIVE' ? 'success' : 'danger'}>
                      {m.status === 'ACTIVE' ? 'نشط' : 'موقوف'}
                    </Badge>
                  </div>
                  <div className="flex flex-wrap gap-1.5 pt-1">
                    {m.permissions.length === 0 ? (
                      <span className="text-xs text-[var(--color-muted)]">بدون صلاحيات مفعّلة حاليًا</span>
                    ) : (
                      m.permissions.map((p) => (
                        <Badge key={p} tone="sage">
                          {STAFF_PERMISSION_LABELS[p]?.label ?? p}
                        </Badge>
                      ))
                    )}
                  </div>
                </div>

                <div className="flex flex-wrap items-center gap-2 shrink-0">
                  <Button
                    size="sm"
                    variant="outline"
                    onClick={() => {
                      setPermTarget(m)
                      setSelectedPerms(m.permissions)
                    }}
                  >
                    <SlidersHorizontal className="size-4" /> ضبط الصلاحيات (٧)
                  </Button>
                  <Button
                    size="sm"
                    variant={m.status === 'ACTIVE' ? 'danger' : 'sage'}
                    onClick={() =>
                      toggleStatusMut.mutate({ id: m.staffUserId, enable: m.status !== 'ACTIVE' })
                    }
                  >
                    {m.status === 'ACTIVE' ? (
                      <>
                        <UserX className="size-4" /> إيقاف
                      </>
                    ) : (
                      <>
                        <UserCheck className="size-4" /> تفعيل
                      </>
                    )}
                  </Button>
                </div>
              </div>
            </Card>
          ))}
        </div>
      )}

      {/* Invite Staff Modal */}
      <Modal
        open={inviteOpen}
        onClose={() => setInviteOpen(false)}
        title="إضافة معاون جديد إلى الديوان"
        footer={
          <>
            <Button variant="ghost" onClick={() => setInviteOpen(false)}>
              إلغاء
            </Button>
            <Button
              variant="primary"
              loading={inviteMut.isPending}
              disabled={!fullName.trim() || !phone.trim() || tempPassword.length < 8}
              onClick={() => inviteMut.mutate()}
            >
              إنشاء حساب المعاون وربطه
            </Button>
          </>
        }
      >
        <div className="space-y-4">
          <Input label="اسم المعاون الكامل" required value={fullName} onChange={(e) => setFullName(e.target.value)} />
          <Input
            label="رقم الموبايل المصري"
            required
            value={phone}
            onChange={(e) => setPhone(e.target.value)}
            placeholder="01012345678"
            className="ltr"
          />
          <Input
            label="كلمة المرور المؤقتة (٨ أحرف وأرقام على الأقل)"
            type="password"
            required
            value={tempPassword}
            onChange={(e) => setTempPassword(e.target.value)}
          />
          <Select
            label="حزمة الصلاحيات المبدئية"
            value={bundle}
            onChange={(e) => setBundle(e.target.value as PermissionBundleKey)}
          >
            {(Object.keys(BUNDLE_LABELS) as PermissionBundleKey[]).map((k) => (
              <option key={k} value={k}>
                {BUNDLE_LABELS[k]}
              </option>
            ))}
          </Select>
        </div>
      </Modal>

      {/* Edit 7 Granular Permissions Modal */}
      <Modal
        open={Boolean(permTarget)}
        onClose={() => setPermTarget(null)}
        title={`مفاتيح الصلاحيات السبعة — ${permTarget?.fullName ?? ''}`}
        maxWidthClass="sm:max-w-xl"
        footer={
          <>
            <Button variant="ghost" onClick={() => setPermTarget(null)}>
              إلغاء
            </Button>
            <Button variant="primary" loading={savePermsMut.isPending} onClick={() => savePermsMut.mutate()}>
              <CheckCircle2 className="size-4" /> حفظ الصلاحيات فورًا
            </Button>
          </>
        }
      >
        <div className="space-y-4">
          <div className="flex flex-wrap gap-1.5">
            {(Object.keys(BUNDLE_LABELS) as PermissionBundleKey[]).map((b) => (
              <Button
                key={b}
                size="sm"
                variant="outline"
                loading={applyBundleMut.isPending}
                onClick={() => applyBundleMut.mutate(b)}
              >
                {BUNDLE_LABELS[b]}
              </Button>
            ))}
          </div>

          <div className="space-y-2">
            {ALL_PERMISSIONS.map((perm) => {
              const checked = selectedPerms.includes(perm)
              const meta = STAFF_PERMISSION_LABELS[perm]
              return (
                <label
                  key={perm}
                  className="flex items-start gap-3 rounded-xl border border-[var(--color-line)] bg-white p-3 cursor-pointer"
                >
                  <input
                    type="checkbox"
                    className="mt-1"
                    checked={checked}
                    onChange={() =>
                      setSelectedPerms((prev) =>
                        checked ? prev.filter((x) => x !== perm) : [...prev, perm],
                      )
                    }
                  />
                  <div>
                    <p className="text-sm font-extrabold text-[var(--color-navy)]">{meta.label}</p>
                    <p className="text-xs text-[var(--color-muted)]">{meta.description}</p>
                  </div>
                </label>
              )
            })}
          </div>
        </div>
      </Modal>
    </div>
  )
}

/* ==================== T-11: PERFORMANCE ANALYTICS & REPORTS («ميزان الفصل» — GRD-006) ==================== */
export function TeacherReportsPage({ isModeratorMode = false }: { isModeratorMode?: boolean }) {
  const { user, hasPermission } = useAuth()
  const isOwner = !isModeratorMode && user?.role === 'TEACHER'
  const canView = isOwner || hasPermission('REPORTS_VIEW')

  const [selectedExamId, setSelectedExamId] = useState('')
  const [studentQuery, setStudentQuery] = useState('')
  const [uiPage, setUiPage] = useState(1)
  const [detailStudent, setDetailStudent] = useState<StudentExamScoreReportItemDto | null>(null)

  const examsQ = useQuery({
    queryKey: ['teacher-assessments', '', 1],
    queryFn: () => teacherContentApi.listAssessments({ uiPage: 1, size: 50 }),
    enabled: canView,
  })

  useEffect(() => {
    if (!selectedExamId && examsQ.data && examsQ.data.items.length > 0) {
      setSelectedExamId(examsQ.data.items[0].id)
    }
  }, [examsQ.data, selectedExamId])

  const summaryQ = useQuery({
    queryKey: ['teacher-report-summary', selectedExamId],
    queryFn: () => teacherOpsApi.getExamReportSummary(selectedExamId),
    enabled: canView && Boolean(selectedExamId),
  })

  const analyticsQ = useQuery({
    queryKey: ['teacher-report-questions', selectedExamId],
    queryFn: () => teacherOpsApi.getExamQuestionsAnalytics(selectedExamId),
    enabled: canView && Boolean(selectedExamId),
  })

  const studentsQ = useQuery({
    queryKey: ['teacher-report-students', selectedExamId, studentQuery, uiPage],
    queryFn: () => teacherOpsApi.getExamStudentScores(selectedExamId, { studentQuery, uiPage, size: 15 }),
    enabled: canView && Boolean(selectedExamId),
  })

  const studentAttemptsQ = useQuery({
    queryKey: ['teacher-report-student-attempts', selectedExamId, detailStudent?.studentId],
    queryFn: () => teacherOpsApi.getExamStudentAttempts(selectedExamId, detailStudent!.studentId),
    enabled: canView && Boolean(selectedExamId && detailStudent?.studentId),
  })

  const policyLabel = (raw: string | undefined) =>
    SCORE_AGGREGATION_POLICY_LABELS[(raw as ScoreAggregationPolicy) || 'HIGHEST_SCORE'] ??
    SCORE_AGGREGATION_POLICY_LABELS.HIGHEST_SCORE

  if (!canView) {
    return (
      <div className="space-y-4">
        <PageHeader
          title={isModeratorMode ? SAIDI_DICTIONARY.moderator.reports.title : SAIDI_DICTIONARY.teacher.reports.title}
          subtitle={isModeratorMode ? SAIDI_DICTIONARY.moderator.reports.subtitle : SAIDI_DICTIONARY.teacher.reports.subtitle}
        />
        <Alert tone="warning" title="صلاحية الاطلاع على ميزان الفصل غير مفعّلة لحسابك">
          يتطلب عرض تقارير الأداء وتحليل الأسئلة تفعيل صلاحية <strong>الاطلاع على ميزان الفصل (REPORTS_VIEW)</strong> من الأستاذ المالك.
        </Alert>
      </div>
    )
  }

  return (
    <div className="space-y-6">
      <PageHeader
        title={isModeratorMode ? SAIDI_DICTIONARY.moderator.reports.title : SAIDI_DICTIONARY.teacher.reports.title}
        subtitle={isModeratorMode ? SAIDI_DICTIONARY.moderator.reports.subtitle : SAIDI_DICTIONARY.teacher.reports.subtitle}
      />

      {!isOwner && (
        <Alert tone="info" title="تقارير للقراءة فقط (REPORTS_VIEW)">
          يمكنك متابعة ملخصات اللجان وتحليل الأسئلة ودرجات الطلبة للقراءة فقط دون صلاحية تعديل الدرجات أو نشر النتائج.
        </Alert>
      )}

      <div className="max-w-md">
        <Select
          label="اختر اللجنة / التكليف لعرض التحليل"
          value={selectedExamId}
          onChange={(e) => {
            setSelectedExamId(e.target.value)
            setUiPage(1)
          }}
        >
          <option value="">اختر امتحانًا...</option>
          {(examsQ.data?.items ?? []).map((ex) => (
            <option key={ex.id} value={ex.id}>
              {ex.title}
            </option>
          ))}
        </Select>
      </div>

      {!selectedExamId ? (
        <EmptyState title="اختر لجنة امتحان لعرض ميزان الفصل" />
      ) : summaryQ.isLoading ? (
        <SkeletonBlocks rows={4} />
      ) : summaryQ.isError || !summaryQ.data ? (
        <ErrorState message={getArabicErrorMessage(summaryQ.error)} onRetry={() => summaryQ.refetch()} />
      ) : (
        <div className="space-y-6">
          {/* Canonical Official Score Aggregation Policy Banner */}
          <Alert tone="info" title={`سياسة الدرجة الرسمية المعتمدة: ${policyLabel(summaryQ.data.scoreAggregationPolicy)}`}>
            يظهر كل طالب <strong>مرة واحدة فقط</strong> في متوسط اللجنة ونسبة النجاح وكشف الدرجات وفق الدرجة الرسمية، ولا تُحتسب المحاولات المقالية المعلقة كرسوب.
          </Alert>

          {/* Summary KPIs */}
          <div className="grid grid-cols-2 gap-3 sm:gap-4 lg:grid-cols-4">
            <StatCard
              label="متوسط الدرجة الرسمية"
              value={summaryQ.data.averageScore !== null ? `${formatNumber(summaryQ.data.averageScore)} / ${formatNumber(summaryQ.data.totalMarks)}` : '—'}
              accent="navy"
            />
            <StatCard
              label="نسبة النجاح"
              value={summaryQ.data.passRatePercentage !== null ? `${formatNumber(summaryQ.data.passRatePercentage)}٪` : '—'}
              sub={`ناجح: ${formatNumber(summaryQ.data.passCount)} • راسب: ${formatNumber(summaryQ.data.failCount)}`}
              accent="sage"
            />
            <StatCard
              label="أعلى / أقل درجة رسمية"
              value={`${summaryQ.data.maxScore !== null ? formatNumber(summaryQ.data.maxScore) : '—'} / ${summaryQ.data.minScore !== null ? formatNumber(summaryQ.data.minScore) : '—'}`}
              accent="parchment"
            />
            <StatCard
              label="الطلاب / إجمالي المحاولات"
              value={`${formatNumber(summaryQ.data.uniqueStudentsCount ?? summaryQ.data.completedAttempts)} / ${formatNumber(summaryQ.data.totalAttempts)}`}
              sub={`مكتمل: ${formatNumber(summaryQ.data.completedAttempts)} • مقالي معلق: ${formatNumber(summaryQ.data.pendingManualAttempts)}`}
              accent="charcoal"
            />
          </div>

          {/* Most Missed Questions Analytics */}
          <Card tone="parchment" className="space-y-3.5">
            <div className="flex items-center gap-2">
              <Activity className="size-5 text-[var(--color-navy)]" />
              <h2 className="text-lg font-extrabold text-[var(--color-navy)]">
                الأسئلة الأكثر خطأً (مرتبة حسب نسبة الخطأ)
              </h2>
            </div>
            {(analyticsQ.data?.length ?? 0) === 0 ? (
              <p className="text-sm text-[var(--color-muted)]">لا توجد إجابات كافية لتحليل الأسئلة بعد.</p>
            ) : (
              <div className="space-y-3">
                {analyticsQ.data!.slice(0, 6).map((q) => (
                  <div key={q.examQuestionId} className="rounded-xl bg-white border border-[var(--color-line)] p-3.5 space-y-2">
                    <div className="flex items-start justify-between gap-2 text-sm">
                      <p className="font-bold text-[var(--color-navy)]">{q.text}</p>
                      <Badge tone={(q.errorRatePercentage ?? 0) >= 50 ? 'danger' : 'warning'} className="shrink-0">
                        خطأ {formatNumber(q.errorRatePercentage ?? 0)}٪
                      </Badge>
                    </div>
                    <ProgressBar value={q.errorRatePercentage ?? 0} />
                  </div>
                ))}
              </div>
            )}
          </Card>

          {/* Student Scores List */}
          <div className="space-y-3">
            <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-2">
              <h2 className="text-lg font-extrabold text-[var(--color-navy)]">كشف درجات الطلاب</h2>
              <div className="sm:w-72">
                <SearchField value={studentQuery} onChange={setStudentQuery} placeholder="ابحث باسم الطالب..." />
              </div>
            </div>

            {studentsQ.data && (
              <>
                <ResponsiveDataView
                  items={studentsQ.data.items}
                  keyExtractor={(r) => r.attemptId}
                  emptyTitle="لا توجد درجات مسجلة بعد"
                  columns={[
                    {
                      key: 'name',
                      header: 'الطالب',
                      render: (r) => (
                        <div>
                          <p className="font-bold text-[var(--color-navy)]">{r.studentName}</p>
                          <p className="text-xs text-[var(--color-muted)] ltr text-right">{r.studentMaskedPhone}</p>
                        </div>
                      ),
                    },
                    {
                      key: 'score',
                      header: 'الدرجة الرسمية',
                      render: (r) => {
                        const official = r.officialScore ?? r.finalScore
                        return (
                          <div>
                            <span className="font-extrabold text-[var(--color-navy)]">
                              {official !== null && official !== undefined
                                ? `${formatNumber(official)} / ${formatNumber(r.totalMarks)}`
                                : 'قيد الجرد'}
                            </span>
                            <p className="text-[11px] text-[var(--color-muted)]">
                              محاولة #{formatNumber(r.attemptNo)}
                            </p>
                          </div>
                        )
                      },
                    },
                    {
                      key: 'breakdown',
                      header: 'الأولى / الأعلى / المحاولات',
                      render: (r) => (
                        <div className="text-xs text-[var(--color-muted)] space-y-0.5">
                          <div>
                            الأولى: <strong>{r.firstScore !== null && r.firstScore !== undefined ? formatNumber(r.firstScore) : '—'}</strong>
                            {' • '}
                            الأعلى: <strong>{r.highestScore !== null && r.highestScore !== undefined ? formatNumber(r.highestScore) : '—'}</strong>
                          </div>
                          <div>عدد المحاولات: {formatNumber(r.attemptsCount ?? 1)}</div>
                        </div>
                      ),
                    },
                    {
                      key: 'status',
                      header: 'النتيجة',
                      render: (r) => (
                        <div className="flex flex-wrap items-center gap-2">
                          <Badge tone={r.passed ? 'success' : r.status === 'PENDING_MANUAL' ? 'warning' : 'danger'}>
                            {r.status === 'PENDING_MANUAL' ? 'بانتظار المقالي' : r.passed ? 'ناجح' : 'يحتاج متابعة'}
                          </Badge>
                          <Button size="sm" variant="ghost" onClick={() => setDetailStudent(r)}>
                            تفاصيل المحاولات
                          </Button>
                        </div>
                      ),
                    },
                  ]}
                  renderMobileCard={(r) => {
                    const official = r.officialScore ?? r.finalScore
                    return (
                      <Card className="space-y-2">
                        <div className="flex items-center justify-between gap-3">
                          <div>
                            <p className="font-extrabold text-[var(--color-navy)]">{r.studentName}</p>
                            <p className="text-xs text-[var(--color-muted)] ltr text-right">{r.studentMaskedPhone}</p>
                          </div>
                          <Badge tone={r.passed ? 'success' : r.status === 'PENDING_MANUAL' ? 'warning' : 'danger'}>
                            {official !== null && official !== undefined
                              ? `${formatNumber(official)} / ${formatNumber(r.totalMarks)}`
                              : 'قيد الجرد'}
                          </Badge>
                        </div>
                        <div className="flex items-center justify-between text-xs text-[var(--color-muted)] pt-1 border-t border-[var(--color-line)]/50">
                          <span>
                            المحاولات: {formatNumber(r.attemptsCount ?? 1)} • الأولى:{' '}
                            {r.firstScore !== null && r.firstScore !== undefined ? formatNumber(r.firstScore) : '—'} • الأعلى:{' '}
                            {r.highestScore !== null && r.highestScore !== undefined ? formatNumber(r.highestScore) : '—'}
                          </span>
                          <Button size="sm" variant="ghost" onClick={() => setDetailStudent(r)}>
                            التفاصيل
                          </Button>
                        </div>
                      </Card>
                    )
                  }}
                />
                <Pagination
                  page={studentsQ.data.uiPage}
                  pageSize={studentsQ.data.size}
                  total={studentsQ.data.totalElements}
                  onPageChange={setUiPage}
                />
              </>
            )}
          </div>
        </div>
      )}

      {/* Per-Student Attempt Breakdown Modal (`Wave 05 — ISS-07A-2 Section E`) */}
      <Modal
        open={Boolean(detailStudent)}
        onClose={() => setDetailStudent(null)}
        title={`سجل محاولات الطالب: ${detailStudent?.studentName ?? ''}`}
        maxWidthClass="sm:max-w-xl"
      >
        {detailStudent && (
          <div className="space-y-3">
            <div className="flex flex-wrap gap-2 text-xs">
              <Badge tone="info">الدرجة الرسمية: {detailStudent.officialScore ?? detailStudent.finalScore ?? '—'}</Badge>
              <Badge tone="neutral">الأولى: {detailStudent.firstScore ?? '—'}</Badge>
              <Badge tone="sage">الأعلى: {detailStudent.highestScore ?? '—'}</Badge>
              <Badge tone="neutral">المحاولات: {formatNumber(detailStudent.attemptsCount ?? 1)}</Badge>
            </div>
            {studentAttemptsQ.isLoading ? (
              <SkeletonBlocks rows={2} />
            ) : (studentAttemptsQ.data?.length ?? 0) === 0 ? (
              <p className="text-sm text-[var(--color-muted)]">لا توجد تفاصيل محاولات متاحة.</p>
            ) : (
              <ul className="space-y-2">
                {studentAttemptsQ.data!.map((att) => (
                  <li
                    key={att.attemptId}
                    className="rounded-xl border border-[var(--color-line)] bg-[var(--color-surface-warm)] p-3 flex flex-wrap items-center justify-between gap-2 text-xs sm:text-sm"
                  >
                    <div className="space-y-0.5">
                      <div className="flex items-center gap-2 font-extrabold text-[var(--color-navy)]">
                        <span>المحاولة #{formatNumber(att.attemptNo)}</span>
                        {att.official && <Badge tone="success">المحاولة الرسمية</Badge>}
                        {att.status === 'PENDING_MANUAL' && <Badge tone="warning">بانتظار المقالي</Badge>}
                      </div>
                      <p className="text-xs text-[var(--color-muted)]">
                        {att.submittedAt ? `تاريخ التسليم: ${formatDate(att.submittedAt, true)}` : 'قيد التنفيذ'}
                      </p>
                    </div>
                    <div className="font-extrabold text-[var(--color-navy)]">
                      {att.finalScore !== null ? `${formatNumber(att.finalScore)} / ${formatNumber(att.totalMarks)}` : 'قيد الجرد'}
                    </div>
                  </li>
                ))}
              </ul>
            )}
          </div>
        )}
      </Modal>
    </div>
  )
}

/* ==================== T-12: TEACHER SPACE SETTINGS («إعدادات الديوان» — TEN-001 / TEN-006 / ISS-08) ==================== */
export function TeacherSettingsPage() {
  const { user, refreshUser } = useAuth()
  const qc = useQueryClient()
  const toast = useToast()
  const avatarInputRef = useRef<HTMLInputElement | null>(null)
  const [uploadingAvatar, setUploadingAvatar] = useState(false)
  const [removingAvatar, setRemovingAvatar] = useState(false)

  const profileQ = useQuery({ queryKey: ['teacher-profile'], queryFn: teacherOpsApi.getMyProfile })
  const quotasQ = useQuery({ queryKey: ['teacher-quotas'], queryFn: teacherOpsApi.getMyQuotas })

  const [displayName, setDisplayName] = useState('')
  const [subject, setSubject] = useState('')
  const [bio, setBio] = useState('')

  useEffect(() => {
    if (profileQ.data) {
      setDisplayName(profileQ.data.displayName)
      setSubject(profileQ.data.subject)
      setBio(profileQ.data.bio ?? '')
    }
  }, [profileQ.data])

  const handleAvatarUpload = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0]
    e.target.value = ''
    if (!file) return
    const invalidMsg = validateImageFileClientSide(file)
    if (invalidMsg) {
      toast(invalidMsg, 'danger')
      return
    }
    setUploadingAvatar(true)
    try {
      await authSessionApi.uploadAvatar(file)
      await refreshUser()
      await qc.invalidateQueries({ queryKey: ['teacher-profile'] })
      toast('تم تحديث صورة الأستاذ الشخصية في الديوان ودليل أهل العلم.', 'success')
    } catch (err) {
      toast(getArabicErrorMessage(err), 'danger')
    } finally {
      setUploadingAvatar(false)
    }
  }

  const handleAvatarRemove = async () => {
    setRemovingAvatar(true)
    try {
      await authSessionApi.removeAvatar()
      await refreshUser()
      await qc.invalidateQueries({ queryKey: ['teacher-profile'] })
      toast('تمت إزالة الصورة الشخصية والعودة للشعار التراثي.', 'info')
    } catch (err) {
      toast(getArabicErrorMessage(err), 'danger')
    } finally {
      setRemovingAvatar(false)
    }
  }

  const saveMut = useMutation({
    mutationFn: () =>
      teacherOpsApi.updateMyProfile({
        displayName: displayName.trim(),
        subject: subject.trim(),
        bio: bio.trim() || null,
      }),
    onSuccess: () => {
      toast('تم حفظ تحديثات سيرة الديوان العامة بنجاح.', 'success')
      void qc.invalidateQueries({ queryKey: ['teacher-profile'] })
      void qc.invalidateQueries({ queryKey: ['teacher-dashboard'] })
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  if (profileQ.isLoading) return <SkeletonBlocks rows={3} />
  if (profileQ.isError || !profileQ.data) {
    return <ErrorState message={getArabicErrorMessage(profileQ.error)} onRetry={() => profileQ.refetch()} />
  }

  const p = profileQ.data
  const activeAvatarKey = p.avatarKey ?? user?.avatarKey ?? null

  return (
    <div className="mx-auto max-w-4xl space-y-6">
      <PageHeader
        title={SAIDI_DICTIONARY.teacher.settings.title}
        subtitle={SAIDI_DICTIONARY.teacher.settings.subtitle}
        actions={
          <Link to={`/teachers/${p.slug}`}>
            <Button variant="outline" size="sm">
              <ExternalLink className="size-4" /> معاينة صفحتي في أهل العلم
            </Button>
          </Link>
        }
      />

      <Card className="space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-4 pb-4 border-b border-[var(--color-line)]">
          <div className="flex items-center gap-4">
            <img
              src={resolveMediaUrl(activeAvatarKey, '/assets/7048c.png') ?? '/assets/7048c.png'}
              alt={p.displayName}
              onError={(e) => {
                if (!e.currentTarget.src.endsWith('/assets/7048c.png')) {
                  e.currentTarget.src = '/assets/7048c.png'
                }
              }}
              className="size-20 rounded-2xl object-cover border-2 border-[var(--color-sage)] bg-[var(--color-parchment)] shrink-0"
            />
            <div>
              <h2 className="text-base sm:text-lg font-extrabold text-[var(--color-navy)]">
                صورة الأستاذ في دليل «أهل العلم»
              </h2>
              <p className="text-xs text-[var(--color-muted)]">
                تظهر صورتك الشخصية في بطاقات العرض وصفحة سيرتك العامة (JPEG / PNG / WebP حتى ٥ ميجابايت).
              </p>
            </div>
          </div>

          <div className="flex flex-wrap gap-2">
            <input
              ref={avatarInputRef}
              type="file"
              accept="image/jpeg,image/png,image/webp,.jpg,.jpeg,.png,.webp"
              aria-label="رفع صورة الأستاذ الشخصية"
              className="sr-only"
              onChange={(e) => void handleAvatarUpload(e)}
            />
            <Button
              type="button"
              size="sm"
              variant="outline"
              loading={uploadingAvatar}
              onClick={() => avatarInputRef.current?.click()}
            >
              <Camera className="size-4" /> {activeAvatarKey ? 'تغيير صورة الأستاذ' : 'رفع صورة الأستاذ'}
            </Button>
            {activeAvatarKey && (
              <Button
                type="button"
                size="sm"
                variant="ghost"
                loading={removingAvatar}
                onClick={() => void handleAvatarRemove()}
              >
                <Trash2 className="size-4 text-[var(--color-danger)]" /> حذف الصورة
              </Button>
            )}
          </div>
        </div>

        <h2 className="text-lg font-extrabold text-[var(--color-navy)]">بيانات سيرة الأستاذ العامة</h2>
        <div className="grid gap-4 sm:grid-cols-2">
          <Input label="الاسم المعروض للطلاب" required value={displayName} onChange={(e) => setDisplayName(e.target.value)} />
          <Input label="المادة / التخصص" required value={subject} onChange={(e) => setSubject(e.target.value)} />
        </div>
        <Textarea label="النبذة التعريفية والخبرات" rows={4} value={bio} onChange={(e) => setBio(e.target.value)} />
        <div className="flex justify-end">
          <Button
            variant="primary"
            loading={saveMut.isPending}
            disabled={!displayName.trim() || !subject.trim()}
            onClick={() => saveMut.mutate()}
          >
            حفظ إعدادات الديوان
          </Button>
        </div>
      </Card>

      {quotasQ.data && (
        <Card tone="parchment" className="space-y-4">
          <h2 className="text-lg font-extrabold text-[var(--color-navy)]">حدود الباقة والسعة المخصصة للديوان</h2>
          <ProgressBar
            value={(quotasQ.data.usedStudents / Math.max(1, quotasQ.data.maxStudents)) * 100}
            label={`الطلاب النشطون: ${formatNumber(quotasQ.data.usedStudents)} / ${formatNumber(quotasQ.data.maxStudents)}`}
          />
          <ProgressBar
            value={(quotasQ.data.usedStaff / Math.max(1, quotasQ.data.maxStaff)) * 100}
            label={`المعاونون: ${formatNumber(quotasQ.data.usedStaff)} / ${formatNumber(quotasQ.data.maxStaff)}`}
          />
          <ProgressBar
            value={(quotasQ.data.usedVideoAssets / Math.max(1, quotasQ.data.maxVideoAssets)) * 100}
            label={`ملفات الفيديو: ${formatNumber(quotasQ.data.usedVideoAssets)} / ${formatNumber(quotasQ.data.maxVideoAssets)}`}
          />
        </Card>
      )}
    </div>
  )
}
