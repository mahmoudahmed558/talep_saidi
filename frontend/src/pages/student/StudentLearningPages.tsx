import React, { useEffect, useMemo, useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  ArrowLeft,
  ArrowRight,
  Bell,
  BookOpen,
  CheckCircle2,
  ClipboardList,
  Clock,
  Download,
  ExternalLink,
  FileText,
  Lock,
  Play,
  Shield,
  Sparkles,
  Ticket,
} from 'lucide-react'
import { ApiClientError, getArabicErrorMessage } from '@/api/http'
import {
  resolveSignedDownloadUrl,
  studentLearningApi,
  type AttachmentDownloadTicketDto,
  type EnrollmentStatus,
  type ExamWindowState,
  type RecentAttemptResultCardDto,
} from '@/api/student-learning-api'
import { EGYPTIAN_GOVERNORATES, GRADE_LABELS, type GradeLevel } from '@/api/types'
import { useAuth } from '@/auth/AuthContext'
import { ProtectedHlsPlayer } from '@/components/media/ProtectedHlsPlayer'
import {
  Alert,
  Badge,
  Button,
  Card,
  EmptyState,
  ErrorState,
  Input,
  PageHeader,
  ProgressBar,
  SkeletonBlocks,
  StatCard,
  useToast,
} from '@/components/ui'
import { SAIDI_DICTIONARY } from '@/constants/saidi-dictionary'
import { formatDate, formatDuration, formatNumber, maskPhone } from '@/lib/format'
import { resolveMediaUrl } from '@/lib/media'

function resolveGovernorateLabel(codeOrName?: string | null): string | null {
  if (!codeOrName) return null
  const found = EGYPTIAN_GOVERNORATES.find((g) => g.code === codeOrName)
  return found ? found.label : codeOrName
}

function resolveGradeLabel(grade?: string | null): string {
  if (!grade) return 'طالب ثانوي'
  return GRADE_LABELS[grade as GradeLevel] ?? grade
}

function enrollmentBadgeMeta(status: EnrollmentStatus): {
  label: string
  tone: 'success' | 'warning' | 'danger' | 'neutral'
} {
  switch (status) {
    case 'ACTIVE':
      return { label: 'اشتراك نشط', tone: 'success' }
    case 'SUSPENDED':
      return { label: 'موقوف مؤقتًا', tone: 'warning' }
    case 'EXPIRED':
      return { label: 'منتهي الصلاحية', tone: 'danger' }
    case 'REVOKED':
      return { label: 'ملغي', tone: 'danger' }
    default:
      return { label: status, tone: 'neutral' }
  }
}

function windowBadgeMeta(state: ExamWindowState): {
  label: string
  tone: 'success' | 'warning' | 'neutral'
} {
  switch (state) {
    case 'OPEN':
      return { label: 'متاح الآن', tone: 'success' }
    case 'UPCOMING':
      return { label: 'قادم', tone: 'warning' }
    default:
      return { label: 'مغلق', tone: 'neutral' }
  }
}

/** Enforces ASM-014 result disclosure rule — never leaks unreleased scores as 0. */
function renderAttemptScoreBadge(attempt: RecentAttemptResultCardDto) {
  if (attempt.scoreReleased && attempt.finalScore !== null && attempt.finalScore !== undefined) {
    return (
      <Badge tone="success">
        {formatNumber(attempt.finalScore)} / {formatNumber(attempt.totalMarks)}
      </Badge>
    )
  }
  if (attempt.status === 'PENDING_MANUAL') {
    return <Badge tone="warning">بانتظار الجرد المقالي</Badge>
  }
  return <Badge tone="info">تُعلن وفق سياسة اللجنة</Badge>
}

function formatFileSize(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes <= 0) return 'ملف PDF'
  const kb = bytes / 1024
  if (kb < 1024) return `${formatNumber(Math.max(1, Math.round(kb)))} كيلوبايت`
  return `${formatNumber(Number((kb / 1024).toFixed(1)))} ميجابايت`
}

/* ==================== S-01: STUDENT DASHBOARD («ساحة الدار» — FE-007 / LRN-003) ==================== */
export function StudentDashboardPage() {
  const q = useQuery({
    queryKey: ['student-dashboard'],
    queryFn: () => studentLearningApi.getDashboard(50),
  })

  if (q.isLoading) return <SkeletonBlocks rows={4} />
  if (q.isError || !q.data) {
    const err = q.error
    return (
      <ErrorState
        message={getArabicErrorMessage(err)}
        correlationId={err instanceof ApiClientError ? err.correlationId : undefined}
        onRetry={() => q.refetch()}
      />
    )
  }

  const d = q.data
  const firstName = d.profile.fullName?.trim().split(/\s+/)[0] || 'بطل'
  const govLabel = resolveGovernorateLabel(d.profile.governorate)

  return (
    <div className="space-y-6">
      <PageHeader
        title={`${SAIDI_DICTIONARY.student.dashboard.title} — نورت يا ${firstName}`}
        subtitle={`${SAIDI_DICTIONARY.student.dashboard.subtitle} (${resolveGradeLabel(d.profile.gradeLevel)}${govLabel ? ` • محافظة ${govLabel}` : ''})`}
        actions={
          <Link to="/student/courses#redeem">
            <Button variant="sage" size="sm">
              <Ticket className="size-4" /> تفعيل كود جديد
            </Button>
          </Link>
        }
      />

      {/* Resume Last Lesson Hero Card (1:1 Figma Navy Heritage Card) */}
      {d.resumeLesson && (
        <Card tone="navy" className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
          <div className="space-y-1.5 min-w-0">
            <Badge tone="sage">أكمل من حيث توقفت</Badge>
            <h2 className="text-lg sm:text-xl font-extrabold text-[#f5ecd5] truncate">
              {d.resumeLesson.lessonTitle}
            </h2>
            <p className="text-xs sm:text-sm text-[#fffaec]/85 leading-relaxed">
              {d.resumeLesson.courseTitle} • {d.resumeLesson.teacherDisplayName} • توقفت عند الدقيقة{' '}
              <span className="ltr font-latin font-bold">{formatDuration(d.resumeLesson.lastPositionSec)}</span> (
              {formatNumber(d.resumeLesson.completionPercent)}٪)
            </p>
          </div>
          <Link
            to={`/student/courses/${d.resumeLesson.courseId}/lessons/${d.resumeLesson.lessonId}`}
            className="w-full sm:w-auto shrink-0"
          >
            <Button variant="secondary" size="md" className="w-full sm:w-auto">
              <Play className="size-4" /> استئناف المشاهدة الآن
            </Button>
          </Link>
        </Card>
      )}

      {/* 2x2 Mobile / 4-Column Desktop KPI Grid */}
      <div className="grid grid-cols-2 gap-3 sm:gap-4 lg:grid-cols-4">
        <StatCard
          label="حصصي النشطة"
          value={d.stats.activeCoursesCount}
          sub={`${formatNumber(d.stats.overallProgressPercent)}٪ ميزان الإنجاز العام`}
          accent="sage"
        />
        <StatCard
          label="لجان وتكليفات متاحة"
          value={d.stats.availableAssessmentsCount}
          sub="مفتوحة للأداء الآن"
          accent="navy"
        />
        <StatCard
          label="امتحانات قادمة"
          value={d.stats.upcomingExamsCount}
          sub="مجدولة في بندر الامتحانات"
          accent="parchment"
        />
        <StatCard
          label="دروس مكتملة"
          value={d.stats.completedLessonsCount}
          sub={`من أصل ${formatNumber(d.stats.totalPublishedLessonsCount)} درس منشور`}
          accent="charcoal"
        />
      </div>

      <div className="grid gap-6 lg:grid-cols-12">
        {/* Enrolled Courses Progress («حصصي وميزان المشوار») */}
        <div className="lg:col-span-7 space-y-4">
          <div className="flex items-center justify-between gap-2">
            <h2 className="text-lg font-extrabold text-[var(--color-navy)]">ميزان المشوار في حصصي</h2>
            <Link to="/student/courses" className="text-xs font-bold text-[var(--color-royal)] hover:underline">
              عرض كل {SAIDI_DICTIONARY.student.myCourses.title}
            </Link>
          </div>

          {d.courses.length === 0 ? (
            <EmptyState
              title="لسه ما اشتركتش في أي مقرر"
              description="فعّل كود الاشتراك المطبوع أو تصفّح دوار العُمد لاختيار مقررات صفك الدراسي."
              action={
                <div className="flex flex-wrap justify-center gap-2">
                  <Link to="/student/courses#redeem">
                    <Button variant="sage" size="sm">
                      <Ticket className="size-4" /> تفعيل كود اشتراك
                    </Button>
                  </Link>
                  <Link to="/courses">
                    <Button variant="outline" size="sm">
                      تصفح {SAIDI_DICTIONARY.public.catalog.title}
                    </Button>
                  </Link>
                </div>
              }
            />
          ) : (
            d.courses.map((c) => (
              <Card key={c.courseId} className="space-y-3.5">
                <div className="flex items-start justify-between gap-2">
                  <div className="min-w-0">
                    <h3 className="font-extrabold text-base sm:text-lg text-[var(--color-navy)]">{c.title}</h3>
                    <p className="text-xs font-semibold text-[var(--color-muted)]">
                      {c.teacherDisplayName} • {c.subject}
                    </p>
                  </div>
                  <Badge tone="success" className="shrink-0">
                    اشتراك نشط
                  </Badge>
                </div>

                <ProgressBar
                  value={c.completionPercent}
                  label={`ميزان المشوار (${formatNumber(c.completedLessons)} من ${formatNumber(c.totalLessons)} درس)`}
                />

                <div className="flex flex-wrap items-center justify-between gap-2 pt-1">
                  {c.expiresAt ? (
                    <span className="text-xs text-[var(--color-muted)]">
                      صالح حتى {formatDate(c.expiresAt)}
                    </span>
                  ) : (
                    <span className="text-xs text-[var(--color-muted)]">اشتراك مفتوح طوال العام الدراسي</span>
                  )}

                  <div className="flex flex-wrap items-center gap-2 ms-auto">
                    {c.resumeLessonId && (
                      <Link to={`/student/courses/${c.courseId}/lessons/${c.resumeLessonId}`}>
                        <Button size="sm" variant="sage">
                          <Play className="size-3.5" /> متابعة الحصة
                        </Button>
                      </Link>
                    )}
                    <Link to={`/student/courses/${c.courseId}`}>
                      <Button size="sm" variant="outline">
                        فتح {SAIDI_DICTIONARY.student.courseSyllabus.title}
                      </Button>
                    </Link>
                  </div>
                </div>
              </Card>
            ))
          )}
        </div>

        {/* Assessments, Recent Results & Notifications */}
        <div className="lg:col-span-5 space-y-5">
          <Card tone="parchment" className="space-y-3.5">
            <div className="flex items-center justify-between gap-2">
              <h2 className="font-extrabold text-[var(--color-navy)]">
                {SAIDI_DICTIONARY.student.examCenter.title} المتاحة الآن
              </h2>
              <Link to="/student/exams" className="text-xs font-bold text-[var(--color-royal)] hover:underline">
                كل اللجان
              </Link>
            </div>

            {d.availableAssessments.length === 0 ? (
              <p className="text-sm text-[var(--color-muted)]">
                لا توجد لجان امتحانات أو تكليفات مفتوحة في هذه اللحظة.
              </p>
            ) : (
              <div className="space-y-2.5">
                {d.availableAssessments.map((ex) => {
                  const targetUrl =
                    ex.kind === 'HOMEWORK'
                      ? `/student/courses/${ex.courseId}/homeworks/${ex.examId}`
                      : `/student/courses/${ex.courseId}/exams/${ex.examId}/attempt`
                  const ctaLabel =
                    ex.kind === 'HOMEWORK'
                      ? 'حل التكليف'
                      : ex.activeAttemptId
                        ? 'استكمال اللجنة'
                        : 'دخول اللجنة'

                  return (
                    <div
                      key={ex.examId}
                      className="rounded-xl bg-white p-3.5 border border-[var(--color-line)] flex flex-col sm:flex-row sm:items-center justify-between gap-3"
                    >
                      <div className="space-y-0.5 min-w-0">
                        <div className="flex flex-wrap items-center gap-1.5">
                          <p className="font-bold text-sm text-[var(--color-navy)]">{ex.title}</p>
                          <Badge tone={ex.kind === 'HOMEWORK' ? 'sage' : 'info'}>
                            {ex.kind === 'HOMEWORK' ? 'تكليف تطبيقي' : 'لجنة مؤقتة'}
                          </Badge>
                        </div>
                        <p className="text-xs text-[var(--color-muted)]">
                          {ex.courseTitle}
                          {ex.durationMin ? ` • ${formatNumber(ex.durationMin)} دقيقة` : ''}
                          {ex.endsAt ? ` • يغلق ${formatDate(ex.endsAt, true)}` : ''}
                        </p>
                      </div>
                      <Link to={targetUrl} className="shrink-0">
                        <Button size="sm" variant="primary" className="w-full sm:w-auto">
                          {ctaLabel}
                        </Button>
                      </Link>
                    </div>
                  )
                })}
              </div>
            )}

            {d.upcomingExams.length > 0 && (
              <div className="pt-3 border-t border-[var(--color-line)] space-y-2">
                <h3 className="text-xs font-extrabold text-[var(--color-muted)]">لجان قادمة في المواعيد</h3>
                {d.upcomingExams.map((ex) => (
                  <div key={ex.examId} className="text-xs flex items-center justify-between gap-2">
                    <span className="font-bold text-[var(--color-navy)] truncate">{ex.title}</span>
                    <span className="text-[var(--color-muted)] shrink-0">{formatDate(ex.startsAt, true)}</span>
                  </div>
                ))}
              </div>
            )}
          </Card>

          <Card className="space-y-3.5">
            <div className="flex items-center justify-between gap-2">
              <h2 className="font-extrabold text-[var(--color-navy)]">
                أحدث {SAIDI_DICTIONARY.student.results.title} والتنبيهات
              </h2>
              <Link to="/student/results" className="text-xs font-bold text-[var(--color-royal)] hover:underline">
                {SAIDI_DICTIONARY.student.results.title}
              </Link>
            </div>

            {d.recentAttempts.length === 0 ? (
              <p className="text-xs text-[var(--color-muted)]">لم تقم بتسليم أي محاولة امتحان أو تكليف بعد.</p>
            ) : (
              <div className="space-y-2">
                {d.recentAttempts.map((r) => (
                  <Link
                    key={r.attemptId}
                    to={`/student/results/${r.attemptId}?courseId=${r.courseId}&examId=${r.examId}`}
                    className="flex items-center justify-between gap-2 rounded-xl bg-[var(--color-parchment)]/55 p-3 text-sm hover:bg-[var(--color-parchment)] transition-colors"
                  >
                    <div className="min-w-0">
                      <p className="font-bold text-[var(--color-navy)] truncate">{r.examTitle}</p>
                      <p className="text-[11px] text-[var(--color-muted)] truncate">{r.courseTitle}</p>
                    </div>
                    <div className="shrink-0">{renderAttemptScoreBadge(r)}</div>
                  </Link>
                ))}
              </div>
            )}

            {d.recentNotifications.length > 0 && (
              <div className="border-t border-[var(--color-line)]/70 pt-3 space-y-2">
                <div className="flex items-center justify-between">
                  <span className="text-xs font-extrabold text-[var(--color-navy)] flex items-center gap-1">
                    <Bell className="size-3.5 text-[var(--color-sage-dark)]" /> آخر التنبيهات
                  </span>
                  <Link to="/notifications" className="text-xs font-bold text-[var(--color-royal)] hover:underline">
                    كل التنبيهات
                  </Link>
                </div>
                {d.recentNotifications.slice(0, 3).map((n) => (
                  <div
                    key={n.id}
                    className="rounded-lg bg-[var(--color-surface-warm)] px-3 py-2 text-xs text-[var(--color-muted)]"
                  >
                    <span className="font-bold text-[var(--color-charcoal)]">{n.title}: </span>
                    <span>{n.body}</span>
                  </div>
                ))}
              </div>
            )}
          </Card>
        </div>
      </div>
    </div>
  )
}

/* ==================== S-02: MY COURSES & ATOMIC CODE REDEMPTION («حصصي» — ENR-003) ==================== */
export function MyCoursesPage() {
  const qc = useQueryClient()
  const toast = useToast()
  const [code, setCode] = useState('')
  const [codeErr, setCodeErr] = useState<string | null>(null)
  const [redeemedResult, setRedeemedResult] = useState<{
    courseId: string
    courseTitle: string
    teacherDisplayName: string
  } | null>(null)

  const enrollmentsQ = useQuery({
    queryKey: ['student-enrollments'],
    queryFn: studentLearningApi.listEnrollments,
  })

  // Reuse cached dashboard query to display live completion progress bars without N+1 requests
  const dashboardQ = useQuery({
    queryKey: ['student-dashboard'],
    queryFn: () => studentLearningApi.getDashboard(50),
  })

  const progressByCourseId = useMemo(() => {
    const map = new Map<string, { pct: number; completed: number; total: number }>()
    dashboardQ.data?.courses.forEach((c) => {
      map.set(c.courseId, {
        pct: c.completionPercent,
        completed: c.completedLessons,
        total: c.totalLessons,
      })
    })
    return map
  }, [dashboardQ.data])

  const redeemMut = useMutation({
    mutationFn: (rawCode: string) => studentLearningApi.redeemActivationCode(rawCode),
    onSuccess: (res) => {
      // Presented as successful ONLY after atomic backend confirmation (BR-01 / ENR-003)
      setRedeemedResult({
        courseId: res.courseId,
        courseTitle: res.courseTitle,
        teacherDisplayName: res.teacherDisplayName,
      })
      setCode('')
      setCodeErr(null)
      toast(`تم تفعيل الاشتراك في «${res.courseTitle}» بنجاح!`, 'success')
      void qc.invalidateQueries({ queryKey: ['student-enrollments'] })
      void qc.invalidateQueries({ queryKey: ['student-dashboard'] })
      void qc.invalidateQueries({ queryKey: ['notifications-unread-count'] })
    },
    onError: (err) => {
      setRedeemedResult(null)
      setCodeErr(getArabicErrorMessage(err))
    },
  })

  const handleRedeemSubmit = (e: React.FormEvent) => {
    e.preventDefault()
    setRedeemedResult(null)
    const cleaned = code.trim()
    if (cleaned.length < 6) {
      setCodeErr('أدخل كود التفعيل كاملاً (٦ أحرف أو أرقام على الأقل).')
      return
    }
    setCodeErr(null)
    redeemMut.mutate(cleaned)
  }

  return (
    <div className="space-y-6">
      <PageHeader
        title={SAIDI_DICTIONARY.student.myCourses.title}
        subtitle={SAIDI_DICTIONARY.student.myCourses.subtitle}
        breadcrumbs={[
          { label: SAIDI_DICTIONARY.student.dashboard.title, to: '/student/dashboard' },
          { label: SAIDI_DICTIONARY.student.myCourses.breadcrumbLabel },
        ]}
      />

      {/* Atomic Activation Code Redemption Card (1:1 Figma Parchment Surface) */}
      <Card tone="parchment" className="space-y-4">
        <div id="redeem" className="flex items-center gap-2.5">
          <Ticket className="size-5 text-[var(--color-sage-dark)] shrink-0" />
          <h2 className="text-lg font-extrabold text-[var(--color-navy)]">تفعيل كود اشتراك مقرر جديد</h2>
        </div>
        <p className="text-sm text-[var(--color-muted)] leading-relaxed">
          أدخل كود التفعيل المطبوع على كارت الاشتراك ليتم فتح حصص المقرر وملازمه ولجانه في حسابك فور تأكيد الخادم.
        </p>

        {codeErr && <Alert tone="danger">{codeErr}</Alert>}

        {redeemedResult && (
          <Alert
            tone="success"
            title={`تم تأكيد اشتراكك في: ${redeemedResult.courseTitle}`}
            action={
              <Link to={`/student/courses/${redeemedResult.courseId}`}>
                <Button size="sm" variant="primary">
                  ادخل {SAIDI_DICTIONARY.student.courseSyllabus.title}
                </Button>
              </Link>
            }
          >
            بإشراف {redeemedResult.teacherDisplayName} — المقرر جاهز الآن في قائمة حصصك بالأسفل.
          </Alert>
        )}

        <form onSubmit={handleRedeemSubmit} className="flex flex-col sm:flex-row gap-3 items-stretch sm:items-end">
          <div className="flex-1">
            <Input
              label="كود التفعيل"
              value={code}
              onChange={(e) => setCode(e.target.value.toUpperCase())}
              placeholder="مثال: SAIDI-2026-XXXX"
              autoComplete="off"
              className="ltr font-latin uppercase font-bold tracking-wider"
            />
          </div>
          <Button type="submit" variant="sage" loading={redeemMut.isPending} className="min-h-11">
            تحقق وفعّل الكود الآن
          </Button>
        </form>
      </Card>

      {/* Enrolled Courses Grid */}
      {enrollmentsQ.isLoading ? (
        <SkeletonBlocks rows={3} />
      ) : enrollmentsQ.isError ? (
        <ErrorState
          message={getArabicErrorMessage(enrollmentsQ.error)}
          onRetry={() => enrollmentsQ.refetch()}
        />
      ) : (enrollmentsQ.data?.length ?? 0) === 0 ? (
        <EmptyState
          title="لا توجد اشتراكات مسجلة في حسابك بعد"
          description="استخدم خانة كود التفعيل بالأعلى أو تصفّح دوار العُمد لاختيار مقرر مناسب لصفك الدراسي."
          action={
            <Link to="/courses">
              <Button variant="primary" size="sm">
                تصفّح {SAIDI_DICTIONARY.public.catalog.title}
              </Button>
            </Link>
          }
        />
      ) : (
        <div className="grid gap-5 md:grid-cols-2">
          {enrollmentsQ.data!.map((enr) => {
            const badge = enrollmentBadgeMeta(enr.status)
            const prog = progressByCourseId.get(enr.courseId)

            return (
              <Card key={enr.id} className="flex flex-col justify-between gap-4">
                <div className="space-y-3">
                  <div className="flex items-start justify-between gap-3">
                    <div className="flex items-start gap-3 min-w-0">
                      <img
                        src={resolveMediaUrl(enr.courseCoverKey, '/assets/eaddf.png') ?? '/assets/eaddf.png'}
                        alt=""
                        onError={(e) => {
                          if (!e.currentTarget.src.endsWith('/assets/eaddf.png')) {
                            e.currentTarget.src = '/assets/eaddf.png'
                          }
                        }}
                        className="size-14 rounded-xl object-cover border border-[var(--color-line)] bg-[var(--color-parchment)] shrink-0"
                      />
                      <div className="min-w-0">
                        <h3 className="text-lg font-extrabold text-[var(--color-navy)]">{enr.courseTitle}</h3>
                        <p className="text-xs font-semibold text-[var(--color-muted)]">
                          {enr.teacherName} • {resolveGradeLabel(enr.courseGradeLevel)}
                        </p>
                      </div>
                    </div>
                    <Badge tone={badge.tone} className="shrink-0">
                      {badge.label}
                    </Badge>
                  </div>

                  {prog !== undefined && (
                    <ProgressBar
                      value={prog.pct}
                      label={`ميزان المشوار (${formatNumber(prog.completed)} / ${formatNumber(prog.total)} درس)`}
                    />
                  )}

                  <div className="flex flex-wrap gap-x-4 gap-y-1 text-xs text-[var(--color-muted)]">
                    <span>تاريخ الاشتراك: {formatDate(enr.startsAt)}</span>
                    {enr.expiresAt && <span>ينتهي في: {formatDate(enr.expiresAt)}</span>}
                  </div>
                </div>

                <div className="flex items-center justify-end gap-2 pt-1 border-t border-[var(--color-line)]/50">
                  {enr.status === 'ACTIVE' ? (
                    <Link to={`/student/courses/${enr.courseId}`} className="w-full sm:w-auto">
                      <Button variant="primary" size="sm" className="w-full sm:w-auto">
                        <BookOpen className="size-4" /> دخول {SAIDI_DICTIONARY.student.courseSyllabus.title}
                      </Button>
                    </Link>
                  ) : (
                    <span className="text-xs font-semibold text-[var(--color-muted)]">
                      أدخل كود تجديد بالأعلى أو تواصل مع ديوان الأستاذ لإعادة التفعيل
                    </span>
                  )}
                </div>
              </Card>
            )
          })}
        </div>
      )}
    </div>
  )
}

/* ==================== S-03: STUDENT COURSE CURRICULUM («مجلس المادة» — FE-005) ==================== */
export function StudentCourseCurriculumPage() {
  const { courseId = '' } = useParams()

  const syllabusQ = useQuery({
    queryKey: ['student-course-syllabus', courseId],
    queryFn: () => studentLearningApi.getCourseSyllabus(courseId),
    enabled: Boolean(courseId),
  })

  const progressQ = useQuery({
    queryKey: ['student-course-progress', courseId],
    queryFn: () => studentLearningApi.getCourseProgress(courseId),
    enabled: Boolean(courseId),
  })

  const assessmentsQ = useQuery({
    queryKey: ['student-course-assessments', courseId],
    queryFn: () => studentLearningApi.listCourseAssessments(courseId),
    enabled: Boolean(courseId),
  })

  const lessonProgressMap = useMemo(() => {
    const map = new Map<
      string,
      {
        completed: boolean
        pct: number
        lastPositionSec: number
        viewsUsed: number
        maxViews: number | null
      }
    >()
    progressQ.data?.lessons.forEach((lp) => {
      map.set(lp.lessonId, {
        completed: lp.completed || lp.status === 'COMPLETED',
        pct: lp.completionPercent,
        lastPositionSec: lp.lastPositionSec,
        viewsUsed: lp.viewsUsed,
        maxViews: lp.maxViews,
      })
    })
    return map
  }, [progressQ.data])

  const homeworksByLessonId = useMemo(() => {
    const map = new Map<string, Array<{ id: string; title: string }>>()
    assessmentsQ.data?.forEach((a) => {
      if (a.kind === 'HOMEWORK' && a.lessonId) {
        const list = map.get(a.lessonId) ?? []
        list.push({ id: a.id, title: a.title })
        map.set(a.lessonId, list)
      }
    })
    return map
  }, [assessmentsQ.data])

  const courseExams = useMemo(
    () => (assessmentsQ.data ?? []).filter((a) => a.kind === 'EXAM' || !a.lessonId),
    [assessmentsQ.data],
  )

  if (syllabusQ.isLoading) return <SkeletonBlocks rows={4} />
  if (syllabusQ.isError || !syllabusQ.data) {
    return (
      <ErrorState
        message={getArabicErrorMessage(syllabusQ.error)}
        onRetry={() => syllabusQ.refetch()}
      />
    )
  }

  const c = syllabusQ.data
  const overallPct = progressQ.data?.courseCompletionPercent ?? 0
  const resumeLessonId = progressQ.data?.resumeLessonId

  return (
    <div className="space-y-6">
      <PageHeader
        title={`${SAIDI_DICTIONARY.student.courseSyllabus.title}: ${c.title}`}
        subtitle={`بإشراف ${c.teacherName} (${c.teacherSubject}) — ${SAIDI_DICTIONARY.student.courseSyllabus.subtitle}`}
        breadcrumbs={[
          { label: SAIDI_DICTIONARY.student.dashboard.title, to: '/student/dashboard' },
          { label: SAIDI_DICTIONARY.student.myCourses.title, to: '/student/courses' },
          { label: c.title },
        ]}
        actions={
          resumeLessonId ? (
            <Link to={`/student/courses/${c.courseId}/lessons/${resumeLessonId}`}>
              <Button variant="sage" size="sm">
                <Play className="size-4" /> أكمل آخر حصة توقفت عندها
              </Button>
            </Link>
          ) : undefined
        }
      />

      {/* Overall Course Progress Card */}
      <Card tone="parchment" className="space-y-3">
        <ProgressBar value={overallPct} label="ميزان إتمامك لمنهج المقرر" />
        {progressQ.data && (
          <div className="flex flex-wrap gap-4 text-xs font-semibold text-[var(--color-muted)]">
            <span>دروس مكتملة: {formatNumber(progressQ.data.completedLessons)}</span>
            <span>جاري مذاكرتها: {formatNumber(progressQ.data.inProgressLessons)}</span>
            <span>إجمالي الدروس: {formatNumber(progressQ.data.totalLessons)}</span>
            {c.enrollmentExpiresAt && <span>صلاحية الاشتراك حتى: {formatDate(c.enrollmentExpiresAt)}</span>}
          </div>
        )}
      </Card>

      <div className="grid gap-6 lg:grid-cols-12">
        {/* Curriculum Sections & Lessons */}
        <div className="lg:col-span-8 space-y-4">
          {c.sections.length === 0 ? (
            <EmptyState
              title="لم تُنشر دروس في هذا المقرر بعد"
              description="يقوم ديوان الأستاذ حاليًا بتجهيز الحصص والملازم، وستظهر هنا فور اعتمادها."
            />
          ) : (
            c.sections.map((sec, idx) => (
              <Card key={sec.id} className="space-y-3">
                <h2 className="font-extrabold text-base sm:text-lg text-[var(--color-navy)] border-b border-[var(--color-line)] pb-2.5">
                  الباب {formatNumber(idx + 1)}: {sec.title}
                </h2>

                <ul className="divide-y divide-[var(--color-line)]/55">
                  {sec.lessons.map((lesson) => {
                    const lp = lessonProgressMap.get(lesson.id)
                    const isCompleted = Boolean(lp?.completed)
                    const isLocked = Boolean(lesson.locked)
                    const lessonHomeworks = homeworksByLessonId.get(lesson.id) ?? []
                    const thumbUrl = resolveMediaUrl(lesson.thumbnailKey)
                    const isReading = lesson.deliveryType === 'READING'

                    return (
                      <li
                        key={lesson.id}
                        className="py-3.5 flex flex-col sm:flex-row sm:items-center justify-between gap-3"
                      >
                        <div className="space-y-1 min-w-0">
                          <div className="flex flex-wrap items-center gap-2">
                            {thumbUrl ? (
                              <img
                                src={thumbUrl}
                                alt=""
                                className="size-9 rounded-lg object-cover border border-[var(--color-line)] shrink-0"
                              />
                            ) : isCompleted ? (
                              <CheckCircle2 className="size-5 text-[var(--color-success)] shrink-0" />
                            ) : isLocked ? (
                              <Lock className="size-4 text-[var(--color-muted)] shrink-0" />
                            ) : isReading ? (
                              <BookOpen className="size-4 text-[var(--color-sage-dark)] shrink-0" />
                            ) : (
                              <Play className="size-4 text-[var(--color-royal)] shrink-0" />
                            )}

                            <span className="font-bold text-sm sm:text-base text-[var(--color-ink)]">
                              {lesson.title}
                            </span>

                            {isReading && <Badge tone="sage">درس قراءة وملازم</Badge>}

                            <Badge tone={isCompleted ? 'success' : isLocked ? 'neutral' : 'info'}>
                              {isCompleted
                                ? 'مكتمل'
                                : isLocked
                                  ? 'مغلق بالتتابع'
                                  : lp && lp.pct > 0
                                    ? `جاري • ${formatNumber(lp.pct)}٪`
                                    : 'متاح للمشاهدة'}
                            </Badge>
                          </div>

                          <div className="flex flex-wrap items-center gap-3 ps-6 text-xs text-[var(--color-muted)]">
                            {lesson.durationSec ? (
                              <span className="inline-flex items-center gap-1">
                                <Clock className="size-3.5" /> {formatDuration(lesson.durationSec)}
                              </span>
                            ) : null}
                            {lp?.maxViews ? (
                              <span>
                                المشاهدات: {formatNumber(lp.viewsUsed)} / {formatNumber(lp.maxViews)}
                              </span>
                            ) : null}
                            {isLocked && (
                              <span>أكمل ٦٠٪ من الدرس السابق لفتح هذه الحصة تلقائيًا</span>
                            )}
                          </div>
                        </div>

                        {!isLocked && (
                          <div className="flex flex-wrap items-center gap-2 ps-6 sm:ps-0 shrink-0">
                            {lessonHomeworks.map((hw) => (
                              <Link key={hw.id} to={`/student/courses/${c.courseId}/homeworks/${hw.id}`}>
                                <Button size="sm" variant="sage">
                                  <FileText className="size-3.5" /> {SAIDI_DICTIONARY.student.homeworkView.title}
                                </Button>
                              </Link>
                            ))}
                            <Link to={`/student/courses/${c.courseId}/lessons/${lesson.id}`}>
                              <Button size="sm" variant="primary">
                                دخول {SAIDI_DICTIONARY.student.lessonPlayer.title}
                              </Button>
                            </Link>
                          </div>
                        )}
                      </li>
                    )
                  })}
                </ul>
              </Card>
            ))
          )}
        </div>

        {/* Course Assessments Sidebar («بندر امتحانات وتكليفات المادة») */}
        <aside className="lg:col-span-4 space-y-4">
          <Card className="space-y-3.5">
            <div className="flex items-center gap-2">
              <ClipboardList className="size-5 text-[var(--color-navy)] shrink-0" />
              <h2 className="font-extrabold text-[var(--color-navy)]">لجان وتكليفات المقرر</h2>
            </div>

            {courseExams.length === 0 ? (
              <p className="text-sm text-[var(--color-muted)]">
                لا توجد لجان امتحانات منشورة لهذا المقرر حاليًا.
              </p>
            ) : (
              <div className="space-y-3">
                {courseExams.map((ex) => {
                  const win = windowBadgeMeta(ex.windowState)
                  const targetUrl =
                    ex.kind === 'HOMEWORK'
                      ? `/student/courses/${c.courseId}/homeworks/${ex.id}`
                      : `/student/courses/${c.courseId}/exams/${ex.id}/attempt`

                  return (
                    <div key={ex.id} className="rounded-xl border border-[var(--color-line)] bg-[var(--color-surface-warm)] p-3.5 space-y-2">
                      <div className="flex items-start justify-between gap-2">
                        <span className="font-bold text-sm text-[var(--color-navy)]">{ex.title}</span>
                        <Badge tone={win.tone} className="shrink-0">
                          {win.label}
                        </Badge>
                      </div>

                      <p className="text-xs text-[var(--color-muted)] leading-relaxed">
                        الدرجة الكلية: {formatNumber(ex.totalMarks)}
                        {ex.durationMin ? ` • المدة: ${formatNumber(ex.durationMin)} دقيقة` : ''}
                      </p>

                      {(ex.startsAt || ex.endsAt) && (
                        <p className="text-[11px] text-[var(--color-muted)]">
                          {ex.startsAt ? `يبدأ: ${formatDate(ex.startsAt, true)}` : ''}
                          {ex.endsAt ? ` • يغلق: ${formatDate(ex.endsAt, true)}` : ''}
                        </p>
                      )}

                      {ex.windowState === 'OPEN' && (
                        <Link to={targetUrl} className="block pt-1">
                          <Button size="sm" variant="primary" className="w-full">
                            {ex.kind === 'HOMEWORK' ? 'فتح دفتر التكليفات' : 'دخول ورقة الامتحان'}
                          </Button>
                        </Link>
                      )}
                    </div>
                  )
                })}
              </div>
            )}
          </Card>
        </aside>
      </div>
    </div>
  )
}

/* ==================== S-04: PROTECTED LESSON VIEWER («مجلس الشرح» — LRN-002 / MED-005..008) ==================== */
export function LessonViewerPage() {
  const { courseId = '', lessonId = '' } = useParams()
  const { user } = useAuth()
  const qc = useQueryClient()
  const toast = useToast()

  const [livePosSec, setLivePosSec] = useState<number>(0)
  const [liveDurationSec, setLiveDurationSec] = useState<number>(600)
  const [mintingAttId, setMintingAttId] = useState<string | null>(null)
  const [mintedTickets, setMintedTickets] = useState<Record<string, AttachmentDownloadTicketDto>>({})

  const lessonQ = useQuery({
    queryKey: ['student-lesson-detail', courseId, lessonId],
    queryFn: () => studentLearningApi.getLessonDetail(courseId, lessonId),
    enabled: Boolean(courseId && lessonId),
  })

  const progressQ = useQuery({
    queryKey: ['student-lesson-progress', courseId, lessonId],
    queryFn: () => studentLearningApi.getLessonProgress(courseId, lessonId),
    enabled: Boolean(courseId && lessonId),
  })

  const isReadingOnly = lessonQ.data?.deliveryType === 'READING' || !lessonQ.data?.videoAssetId
  const hasVideoAsset = Boolean(lessonQ.data && !isReadingOnly && lessonQ.data.videoAssetId)

  const playbackQ = useQuery({
    queryKey: ['student-lesson-playback', courseId, lessonId],
    queryFn: () => studentLearningApi.authorizePlayback(courseId, lessonId),
    enabled: Boolean(courseId && lessonId && hasVideoAsset),
    staleTime: 0,
    retry: false,
  })

  // Fallback watermark lookup if playback response omitted nested watermark
  const watermarkFallbackQ = useQuery({
    queryKey: ['student-lesson-watermark', courseId, lessonId],
    queryFn: () => studentLearningApi.getWatermark(courseId, lessonId),
    enabled: Boolean(courseId && lessonId && hasVideoAsset && playbackQ.data && !playbackQ.data.watermark),
    staleTime: 60_000,
  })

  const syllabusQ = useQuery({
    queryKey: ['student-course-syllabus', courseId],
    queryFn: () => studentLearningApi.getCourseSyllabus(courseId),
    enabled: Boolean(courseId),
  })

  const homeworksQ = useQuery({
    queryKey: ['student-lesson-homeworks', courseId, lessonId],
    queryFn: () => studentLearningApi.listLessonHomeworks(courseId, lessonId),
    enabled: Boolean(courseId && lessonId),
  })

  useEffect(() => {
    if (progressQ.data) {
      setLivePosSec(progressQ.data.lastPositionSec || 0)
    }
  }, [progressQ.data])

  useEffect(() => {
    const d = lessonQ.data?.durationSec || playbackQ.data?.durationSec || progressQ.data?.durationSec
    if (d && d > 0) setLiveDurationSec(d)
  }, [lessonQ.data?.durationSec, playbackQ.data?.durationSec, progressQ.data?.durationSec])

  // Reset per-lesson local state when switching lessons
  useEffect(() => {
    setMintedTickets({})
    setMintingAttId(null)
  }, [lessonId])

  const adjacentLessons = useMemo(() => {
    const flat: Array<{ id: string; title: string; locked: boolean }> = []
    syllabusQ.data?.sections.forEach((s) => {
      s.lessons.forEach((l) => flat.push({ id: l.id, title: l.title, locked: l.locked }))
    })
    const idx = flat.findIndex((l) => l.id === lessonId)
    return {
      prev: idx > 0 ? flat[idx - 1] : null,
      next: idx >= 0 && idx + 1 < flat.length ? flat[idx + 1] : null,
    }
  }, [syllabusQ.data, lessonId])

  const saveProgressMut = useMutation({
    mutationFn: (params: { positionSec: number; markCompleted: boolean }) =>
      studentLearningApi.updateProgress(courseId, lessonId, {
        lastPositionSec: params.positionSec,
        watchedDeltaSec: 0,
        markCompleted: params.markCompleted,
      }),
    onSuccess: () => {
      toast('تم حفظ موضع المشاهدة وتحديث ميزان تقدمك في الدرس.', 'success')
      void qc.invalidateQueries({ queryKey: ['student-lesson-progress', courseId, lessonId] })
      void qc.invalidateQueries({ queryKey: ['student-course-progress', courseId] })
      void qc.invalidateQueries({ queryKey: ['student-course-syllabus', courseId] })
      void qc.invalidateQueries({ queryKey: ['student-dashboard'] })
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const handleHeartbeat = async (payload: { positionSec: number; deltaSec: number; startSession: boolean }) => {
    await studentLearningApi.sendHeartbeat(courseId, lessonId, payload)
    void qc.invalidateQueries({ queryKey: ['student-lesson-progress', courseId, lessonId] })
    void qc.invalidateQueries({ queryKey: ['student-course-progress', courseId] })
  }

  const handleMintAttachment = async (attId: string, fileName: string) => {
    setMintingAttId(attId)
    try {
      const ticket = await studentLearningApi.mintAttachmentTicket(courseId, lessonId, attId)
      setMintedTickets((prev) => ({ ...prev, [attId]: ticket }))
      toast(
        `تم إصدار رابط موقّع لتحميل «${fileName}» صالح لمدة ${formatNumber(ticket.ttlSeconds)} ثانية.`,
        'success',
      )
    } catch (err) {
      toast(getArabicErrorMessage(err), 'danger')
    } finally {
      setMintingAttId(null)
    }
  }

  if (lessonQ.isLoading) return <SkeletonBlocks rows={3} />
  if (lessonQ.isError || !lessonQ.data) {
    return (
      <ErrorState
        message={getArabicErrorMessage(lessonQ.error)}
        onRetry={() => lessonQ.refetch()}
      />
    )
  }

  const lesson = lessonQ.data
  const progress = progressQ.data
  const activeWatermark = playbackQ.data?.watermark ?? watermarkFallbackQ.data ?? null
  const fallbackViewerLabel = user ? `${user.fullName} • ${maskPhone(user.phone)}` : undefined
  const computedPct = hasVideoAsset
    ? Math.max(
        progress?.completionPercent ?? 0,
        Math.min(100, Math.round((livePosSec / Math.max(1, liveDurationSec)) * 100)),
      )
    : progress?.completed
      ? 100
      : 0
  const isCompleted = hasVideoAsset
    ? Boolean(progress?.completed || computedPct >= 60)
    : Boolean(progress?.completed || progress?.status === 'COMPLETED')

  return (
    <div className="space-y-6">
      <PageHeader
        title={`${SAIDI_DICTIONARY.student.lessonPlayer.title}: ${lesson.title}`}
        subtitle={SAIDI_DICTIONARY.student.lessonPlayer.subtitle}
        breadcrumbs={[
          { label: SAIDI_DICTIONARY.student.myCourses.title, to: '/student/courses' },
          {
            label: syllabusQ.data?.title || SAIDI_DICTIONARY.student.courseSyllabus.title,
            to: `/student/courses/${courseId}`,
          },
          { label: lesson.title },
        ]}
        actions={
          progress?.maxViews ? (
            <Badge tone="sage">
              المشاهدات المتاحة: {formatNumber(progress.viewsUsed)} / {formatNumber(progress.maxViews)}
            </Badge>
          ) : undefined
        }
      />

      {/* Protected Video Player OR Reading Lesson Surface (ISS-11.3) */}
      {!hasVideoAsset ? (
        <Card tone="parchment" className="space-y-4 p-5 sm:p-7">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div className="flex items-center gap-2.5">
              <Sparkles className="size-6 text-[var(--color-sage-dark)] shrink-0" />
              <div>
                <h2 className="text-lg font-extrabold text-[var(--color-navy)]">درس قراءة وملازم علمية</h2>
                <p className="text-xs sm:text-sm text-[var(--color-muted)]">
                  لا يتطلب هذا الدرس مشاهدة فيديو أو شرط ٦٠٪؛ اقرأ المحتوى المعتمد والملازم المرفقة ثم أكّد إتمام الدرس.
                </p>
              </div>
            </div>
            {isCompleted ? (
              <Badge tone="success">تم إتمام درس القراءة بنجاح ✓</Badge>
            ) : (
              <Button
                variant="sage"
                size="sm"
                loading={saveProgressMut.isPending}
                onClick={() => saveProgressMut.mutate({ positionSec: 0, markCompleted: true })}
              >
                <CheckCircle2 className="size-4" /> تأكيد إتمام قراءة الدرس
              </Button>
            )}
          </div>

          {lesson.contentText && (
            <div
              data-testid="reading-lesson-content"
              className="rounded-2xl bg-white border border-[var(--color-line)] p-4 sm:p-6 text-sm sm:text-base text-[var(--color-charcoal)] leading-relaxed whitespace-pre-wrap"
            >
              {lesson.contentText}
            </div>
          )}
        </Card>
      ) : playbackQ.isLoading ? (
        <SkeletonBlocks rows={2} />
      ) : playbackQ.isError || !playbackQ.data ? (
        <ErrorState
          message={getArabicErrorMessage(playbackQ.error)}
          onRetry={() => playbackQ.refetch()}
        />
      ) : (
        <ProtectedHlsPlayer
          hlsUrl={playbackQ.data.hlsUrl}
          durationHintSec={playbackQ.data.durationSec ?? lesson.durationSec}
          initialPositionSec={progress?.lastPositionSec ?? 0}
          watermark={activeWatermark}
          fallbackViewerLabel={fallbackViewerLabel}
          savingProgress={saveProgressMut.isPending}
          onHeartbeat={handleHeartbeat}
          onSaveProgress={(pos, pct) => {
            saveProgressMut.mutate({ positionSec: pos, markCompleted: pct >= 60 })
          }}
          onRefreshSignedStream={async (resumeSec) => {
            setLivePosSec(resumeSec)
            await playbackQ.refetch()
          }}
          onPositionChange={(pos, dur) => {
            setLivePosSec(pos)
            if (dur > 0) setLiveDurationSec(dur)
          }}
        />
      )}

      {/* Lesson Details, Homework Links, Navigation & Protected PDF Attachments */}
      <div className="grid gap-6 lg:grid-cols-12">
        <Card className="lg:col-span-7 space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h2 className="text-lg font-extrabold text-[var(--color-navy)]">
              {hasVideoAsset ? 'تفاصيل الحصة وميزان المشاهدة' : 'تفاصيل درس القراءة وحالة الإتمام'}
            </h2>
            <Badge tone={isCompleted ? 'success' : 'info'}>
              {hasVideoAsset
                ? isCompleted
                  ? 'تم اجتياز شرط الـ ٦٠٪'
                  : 'شاهد ٦٠٪ لفتح الحصة التالية'
                : isCompleted
                  ? 'درس قراءة مكتمل ١٠٠٪'
                  : 'اقرأ النص أو الملزمة ثم اضغط تأكيد الإتمام'}
            </Badge>
          </div>

          {lesson.deliveryType === 'MIXED' && lesson.contentText && (
            <div
              data-testid="mixed-lesson-content"
              className="rounded-xl bg-[var(--color-surface-warm)] border border-[var(--color-line)] p-4 text-sm text-[var(--color-charcoal)] leading-relaxed whitespace-pre-wrap"
            >
              {lesson.contentText}
            </div>
          )}

          {lesson.description && (
            <p className="text-sm text-[var(--color-muted)] leading-relaxed">{lesson.description}</p>
          )}

          {hasVideoAsset && <ProgressBar value={computedPct} label="نسبة إنجاز الحصة الحالية" />}

          {/* Linked Lesson Homeworks («دفتر التكليفات») */}
          {(homeworksQ.data?.length ?? 0) > 0 && (
            <div className="rounded-xl bg-[var(--color-parchment)]/70 border border-[var(--color-line)] p-3.5 space-y-2">
              <p className="text-xs font-extrabold text-[var(--color-navy)]">
                {SAIDI_DICTIONARY.student.homeworkView.title} المرتبط بهذه الحصة:
              </p>
              <div className="flex flex-wrap gap-2">
                {homeworksQ.data!.map((hw) => (
                  <Link key={hw.id} to={`/student/courses/${courseId}/homeworks/${hw.id}`}>
                    <Button size="sm" variant="sage">
                      <FileText className="size-4" /> حل: {hw.title}
                    </Button>
                  </Link>
                ))}
              </div>
            </div>
          )}

          {/* Previous / Next Lesson Navigation */}
          <div className="flex flex-wrap items-center justify-between gap-2 pt-2 border-t border-[var(--color-line)]/60">
            {adjacentLessons.prev ? (
              <Link to={`/student/courses/${courseId}/lessons/${adjacentLessons.prev.id}`}>
                <Button variant="outline" size="sm">
                  <ArrowRight className="size-4" /> الحصة السابقة
                </Button>
              </Link>
            ) : (
              <Link to={`/student/courses/${courseId}`}>
                <Button variant="ghost" size="sm">
                  العودة إلى {SAIDI_DICTIONARY.student.courseSyllabus.title}
                </Button>
              </Link>
            )}

            {adjacentLessons.next && !adjacentLessons.next.locked && (
              <Link to={`/student/courses/${courseId}/lessons/${adjacentLessons.next.id}`}>
                <Button variant="primary" size="sm">
                  الحصة التالية <ArrowLeft className="size-4" />
                </Button>
              </Link>
            )}
          </div>
        </Card>

        {/* Protected Attachments («الزاد العلمي» — MED-008) */}
        <Card tone="parchment" className="lg:col-span-5 space-y-3.5">
          <div className="flex items-center gap-2">
            <Shield className="size-5 text-[var(--color-navy)] shrink-0" />
            <h2 className="text-lg font-extrabold text-[var(--color-navy)]">الزاد العلمي وملازم الدرس</h2>
          </div>
          <p className="text-xs text-[var(--color-muted)] leading-relaxed">
            تُحمّل الملازم وملفات PDF عبر تذاكر موقّعة قصيرة الصلاحية خاصة بحسابك لحماية المحتوى العلمي.
          </p>

          {lesson.attachments.length === 0 ? (
            <p className="text-sm text-[var(--color-muted)] py-2">
              لا توجد ملازم PDF مرفقة بهذه الحصة.
            </p>
          ) : (
            <div className="space-y-2.5">
              {lesson.attachments.map((att) => {
                const ticket = mintedTickets[att.id]
                const resolvedHref = ticket ? resolveSignedDownloadUrl(ticket.downloadUrl) : null

                return (
                  <div
                    key={att.id}
                    className="rounded-xl bg-white border border-[var(--color-line)] p-3.5 space-y-2.5"
                  >
                    <div className="flex items-center justify-between gap-2">
                      <div className="min-w-0">
                        <p className="text-sm font-bold text-[var(--color-navy)] truncate">{att.fileName}</p>
                        <p className="text-xs text-[var(--color-muted)]">{formatFileSize(att.sizeBytes)}</p>
                      </div>
                      <Button
                        size="sm"
                        variant="outline"
                        loading={mintingAttId === att.id}
                        onClick={() => handleMintAttachment(att.id, att.fileName)}
                      >
                        <Download className="size-4" /> طلب رابط موقّع
                      </Button>
                    </div>

                    {ticket && resolvedHref && (
                      <div className="rounded-lg bg-[var(--color-success-bg)]/70 border border-[var(--color-success)]/30 p-2.5 flex flex-wrap items-center justify-between gap-2 text-xs">
                        <span className="font-bold text-[var(--color-success)]">
                          التذكرة جاهزة (صالحة لمدة {formatNumber(ticket.ttlSeconds)} ثانية)
                        </span>
                        <a
                          href={resolvedHref}
                          target="_blank"
                          rel="noopener noreferrer"
                          download={ticket.fileName}
                          className="inline-flex items-center gap-1 rounded-lg bg-[var(--color-success)] px-3 py-1.5 font-bold text-white hover:opacity-90"
                        >
                          <ExternalLink className="size-3.5" /> فتح وتحميل الملزمة
                        </a>
                      </div>
                    )}
                  </div>
                )
              })}
            </div>
          )}
        </Card>
      </div>
    </div>
  )
}
