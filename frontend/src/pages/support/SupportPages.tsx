import { useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { KeyRound, LockOpen, RefreshCw, ShieldCheck, Smartphone, UserCheck } from 'lucide-react'
import { supportApi } from '@/api/admin-support-api'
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
  Select,
  SkeletonBlocks,
  Textarea,
  useToast,
} from '@/components/ui'
import { SAIDI_DICTIONARY } from '@/constants/saidi-dictionary'
import { formatDate, formatNumber } from '@/lib/format'

/* ==================== SU-01: SUPPORT STUDENT SEARCH («باب العون — سجل الطلبة» — ADM-004 / TEN-007) ==================== */
export function SupportStudentsPage() {
  const [query, setQuery] = useState('')
  const [reason, setReason] = useState('التحقق من شكوى طالب عبر باب العون')
  const [submitted, setSubmitted] = useState<{ q: string; reason: string } | null>(null)

  const searchQ = useQuery({
    queryKey: ['support-students-search', submitted?.q, submitted?.reason],
    queryFn: () => supportApi.searchStudents(submitted!.q, submitted!.reason, 15),
    enabled: Boolean(submitted && submitted.reason.trim().length >= 5),
  })

  const handleSearch = (e: React.FormEvent) => {
    e.preventDefault()
    if (reason.trim().length < 5) return
    setSubmitted({ q: query.trim(), reason: reason.trim() })
  }

  return (
    <div className="space-y-6">
      <PageHeader
        title={SAIDI_DICTIONARY.support.students.title}
        subtitle={SAIDI_DICTIONARY.support.students.subtitle}
      />

      <Alert tone="info" title="حدود صلاحية باب العون (TEN-007 / SUP-001)">
        يقتصر الوصول على حسابات الطلاب فقط ببيانات مقنّعة (`Masked PII`) وسبب تشغيلي إلزامي موثق في سجل التدقيق؛ لا يمكن للدعم تعديل المحتوى أو الدرجات.
      </Alert>

      <Card tone="parchment">
        <form onSubmit={handleSearch} className="grid gap-3 sm:grid-cols-12 items-end">
          <div className="sm:col-span-5">
            <Input
              label="اسم الطالب أو رقم موبايله"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder="مثال: 01012345678 أو أحمد"
            />
          </div>
          <div className="sm:col-span-5">
            <Input
              label="السبب التشغيلي للبحث (إلزامي — ٥ أحرف على الأقل)"
              required
              value={reason}
              onChange={(e) => setReason(e.target.value)}
            />
          </div>
          <div className="sm:col-span-2">
            <Button type="submit" variant="primary" className="w-full" disabled={reason.trim().length < 5}>
              بحث مقنّع
            </Button>
          </div>
        </form>
      </Card>

      {!submitted ? (
        <EmptyState
          title="أدخل بيانات الطالب والسبب التشغيلي لبدء الفحص"
          description="تُسجَّل كافة عمليات البحث في سجل التدقيق الأمني لحماية خصوصية طلاب المنصة."
        />
      ) : searchQ.isLoading ? (
        <SkeletonBlocks rows={3} />
      ) : searchQ.isError ? (
        <ErrorState message={getArabicErrorMessage(searchQ.error)} onRetry={() => searchQ.refetch()} />
      ) : (searchQ.data?.length ?? 0) === 0 ? (
        <EmptyState title="لا توجد حسابات طلاب مطابقة" />
      ) : (
        <div className="space-y-3">
          {searchQ.data!.map((s) => (
            <Card key={s.userId} className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
              <div className="space-y-1 min-w-0">
                <div className="flex flex-wrap items-center gap-2">
                  <UserCheck className="size-4 text-[var(--color-royal)] shrink-0" />
                  <h2 className="font-extrabold text-[var(--color-navy)]">{s.fullName}</h2>
                  <span className="text-xs font-latin ltr text-[var(--color-muted)]">{s.maskedPhone}</span>
                  {s.lockedUntil && <Badge tone="danger">قفل دخول مؤقت</Badge>}
                  <Badge tone={s.activeSessionPresent ? 'success' : 'neutral'}>
                    {s.activeSessionPresent ? 'جلسة نشطة' : 'غير متصل'}
                  </Badge>
                </div>
                <p className="text-xs text-[var(--color-muted)]">
                  الأجهزة المسجلة: {formatNumber(s.activeDeviceCount)}
                  {s.governorate ? ` • ${s.governorate}` : ''}
                </p>
              </div>
              <Link to={`/support/students/${s.userId}`} className="w-full sm:w-auto shrink-0">
                <Button size="sm" variant="primary" className="w-full sm:w-auto">
                  فتح مكتب دعم الطالب
                </Button>
              </Link>
            </Card>
          ))}
        </div>
      )}
    </div>
  )
}

/* ==================== SU-02: SUPPORT STUDENT DETAIL & DEVICE/LOCKOUT RESET (ADM-004) ==================== */
export function SupportStudentDetailPage() {
  const { studentId = '' } = useParams()
  const qc = useQueryClient()
  const toast = useToast()

  const auditReason = 'فحص حالة جهاز وجلسات الطالب استجابة لطلب دعم'

  const summaryQ = useQuery({
    queryKey: ['support-student-summary', studentId],
    queryFn: () => supportApi.getStudentSummary(studentId, auditReason),
    enabled: Boolean(studentId),
  })

  const sessionQ = useQuery({
    queryKey: ['support-student-session', studentId],
    queryFn: () => supportApi.getStudentSession(studentId, auditReason),
    enabled: Boolean(studentId),
  })

  const [modalKind, setModalKind] = useState<'device' | 'unlock' | 'otp' | null>(null)
  const [reason, setReason] = useState('')
  const [otpPurpose, setOtpPurpose] = useState<'REGISTER' | 'RESET_PASSWORD'>('REGISTER')

  const actionMut = useMutation({
    mutationFn: async () => {
      if (modalKind === 'device') return supportApi.resetStudentDevices(studentId, reason)
      if (modalKind === 'unlock') return supportApi.unlockStudent(studentId, reason)
      return supportApi.resendStudentOtp(studentId, otpPurpose, reason)
    },
    onSuccess: () => {
      setModalKind(null)
      setReason('')
      toast('تم تنفيذ إجراء الدعم الفني وتوثيقه في سجل التدقيق بنجاح.', 'success')
      void qc.invalidateQueries({ queryKey: ['support-student-summary', studentId] })
      void qc.invalidateQueries({ queryKey: ['support-student-session', studentId] })
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  if (summaryQ.isLoading || sessionQ.isLoading) return <SkeletonBlocks rows={3} />
  if (summaryQ.isError || !summaryQ.data) {
    return <ErrorState message={getArabicErrorMessage(summaryQ.error)} onRetry={() => summaryQ.refetch()} />
  }

  const s = summaryQ.data
  const sess = sessionQ.data

  return (
    <div className="mx-auto max-w-4xl space-y-6">
      <PageHeader
        title={`مكتب دعم الطالب: ${s.fullName}`}
        subtitle={`الهاتف المقنّع: ${s.maskedPhone} • المعرف: ${s.userId}`}
        breadcrumbs={[
          { label: SAIDI_DICTIONARY.support.students.navLabel, to: '/support/students' },
          { label: s.fullName },
        ]}
      />

      <div className="grid gap-6 md:grid-cols-2">
        <Card className="space-y-3">
          <div className="flex items-center gap-2">
            <Smartphone className="size-5 text-[var(--color-royal)]" />
            <h2 className="font-extrabold text-[var(--color-navy)]">الأجهزة والجلسة النشطة (D-021)</h2>
          </div>
          <p className="text-sm">
            الأجهزة المرتبطة حاليًا: <strong>{formatNumber(sess?.activeDevicesCount ?? s.activeDeviceCount)}</strong>
          </p>
          <p className="text-sm">
            جلسة نشطة: <strong>{(sess?.hasActiveSession ?? s.activeSessionPresent) ? 'نعم' : 'لا'}</strong>
          </p>
          <Button
            variant="primary"
            size="sm"
            onClick={() => {
              setModalKind('device')
              setReason('')
            }}
          >
            <RefreshCw className="size-4" /> فك ارتباط الجهاز وإنهاء الجلسات
          </Button>
        </Card>

        <Card tone="parchment" className="space-y-3">
          <div className="flex items-center gap-2">
            <ShieldCheck className="size-5 text-[var(--color-navy)]" />
            <h2 className="font-extrabold text-[var(--color-navy)]">حالة القفل وإعادة إرسال الـ OTP</h2>
          </div>
          <p className="text-sm">
            محاولات دخول فاشلة: <strong>{formatNumber(sess?.failedLoginCount ?? 0)}</strong>
          </p>
          <p className="text-sm">
            الحساب مقفول مؤقتًا: <strong>{sess?.isLocked ? `نعم حتى ${formatDate(sess.lockedUntil, true)}` : 'لا'}</strong>
          </p>
          <div className="flex flex-wrap gap-2">
            <Button
              variant="outline"
              size="sm"
              onClick={() => {
                setModalKind('unlock')
                setReason('')
              }}
            >
              <LockOpen className="size-4" /> فك قفل الحساب
            </Button>
            <Button
              variant="sage"
              size="sm"
              onClick={() => {
                setModalKind('otp')
                setReason('')
              }}
            >
              <KeyRound className="size-4" /> إعادة إرسال OTP
            </Button>
          </div>
        </Card>
      </div>

      <Modal
        open={Boolean(modalKind)}
        onClose={() => setModalKind(null)}
        title="تأكيد عملية باب العون وتوثيق السبب"
        footer={
          <>
            <Button variant="ghost" onClick={() => setModalKind(null)}>
              إلغاء
            </Button>
            <Button
              variant="primary"
              loading={actionMut.isPending}
              disabled={reason.trim().length < 5}
              onClick={() => actionMut.mutate()}
            >
              تأكيد وتنفيذ العملية
            </Button>
          </>
        }
      >
        <div className="space-y-3.5">
          {modalKind === 'otp' && (
            <Select
              label="غرض رمز التحقق"
              value={otpPurpose}
              onChange={(e) => setOtpPurpose(e.target.value as 'REGISTER' | 'RESET_PASSWORD')}
            >
              <option value="REGISTER">تفعيل تسجيل حساب جديد (REGISTER)</option>
              <option value="RESET_PASSWORD">استعادة كلمة المرور (RESET_PASSWORD)</option>
            </Select>
          )}
          <Textarea
            label="السبب التشغيلي الإلزامي (٥ أحرف على الأقل)"
            required
            value={reason}
            onChange={(e) => setReason(e.target.value)}
            placeholder="مثال: تم التحقق من هوية الطالب هاتفيًا بعد تغيير جهازه..."
          />
        </div>
      </Modal>
    </div>
  )
}

/* ==================== SU-03: SUPPORT DIAGNOSTICS («تشخيص الجلسات والأكواد» — READ-ONLY) ==================== */
export function SupportDiagnosticsPage() {
  const [studentId, setStudentId] = useState('')
  const [reason, setReason] = useState('تشخيص فني لشكوى دخول طالب عبر باب العون')
  const [lookup, setLookup] = useState<{ id: string; reason: string } | null>(null)

  const diagQ = useQuery({
    queryKey: ['support-diagnostics-session', lookup?.id, lookup?.reason],
    queryFn: () => supportApi.getStudentSession(lookup!.id, lookup!.reason),
    enabled: Boolean(lookup?.id && lookup.reason.length >= 5),
  })

  return (
    <div className="mx-auto max-w-4xl space-y-6">
      <PageHeader
        title={SAIDI_DICTIONARY.support.diagnostics.title}
        subtitle={SAIDI_DICTIONARY.support.diagnostics.subtitle}
      />

      <Card tone="parchment">
        <form
          onSubmit={(e) => {
            e.preventDefault()
            if (studentId.trim() && reason.trim().length >= 5) {
              setLookup({ id: studentId.trim(), reason: reason.trim() })
            }
          }}
          className="grid gap-3 sm:grid-cols-12 items-end"
        >
          <div className="sm:col-span-5">
            <Input
              label="معرّف الطالب (UUID)"
              required
              value={studentId}
              onChange={(e) => setStudentId(e.target.value)}
              className="ltr"
            />
          </div>
          <div className="sm:col-span-5">
            <Input
              label="سبب الفحص (إلزامي — ٥ أحرف على الأقل)"
              required
              value={reason}
              onChange={(e) => setReason(e.target.value)}
            />
          </div>
          <div className="sm:col-span-2">
            <Button type="submit" variant="primary" className="w-full">
              فحص الجلسة
            </Button>
          </div>
        </form>
      </Card>

      {diagQ.isLoading ? (
        <SkeletonBlocks rows={2} />
      ) : diagQ.isError ? (
        <ErrorState message={getArabicErrorMessage(diagQ.error)} />
      ) : diagQ.data ? (
        <Card className="space-y-2.5 text-sm">
          <div className="flex items-center justify-between">
            <h2 className="font-extrabold text-[var(--color-navy)]">نتيجة تشخيص جلسة الطالب (بيانات مقنّعة)</h2>
            <Badge tone={diagQ.data.isLocked ? 'danger' : 'success'}>
              {diagQ.data.isLocked ? 'مقفول مؤقتًا' : 'سليم'}
            </Badge>
          </div>
          <p>الهاتف المقنّع: <strong className="ltr">{diagQ.data.maskedPhone}</strong></p>
          <p>جلسة نشطة: <strong>{diagQ.data.hasActiveSession ? 'نعم' : 'لا'}</strong></p>
          <p>الأجهزة المسجلة: <strong>{formatNumber(diagQ.data.activeDevicesCount)}</strong></p>
          <p>محاولات الدخول الفاشلة: <strong>{formatNumber(diagQ.data.failedLoginCount)}</strong></p>
          <div className="pt-2">
            <Link to={`/support/students/${diagQ.data.studentId}`}>
              <Button size="sm" variant="outline">
                الانتقال لمكتب الإجراءات لهذا الطالب
              </Button>
            </Link>
          </div>
        </Card>
      ) : null}
    </div>
  )
}
