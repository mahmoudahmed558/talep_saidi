import React, { useMemo, useRef, useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Archive,
  ArrowDown,
  ArrowUp,
  BookOpen,
  CheckCircle2,
  ClipboardList,
  Edit3,
  ExternalLink,
  Eye,
  EyeOff,
  FileText,
  FolderKanban,
  ImagePlus,
  Layers,
  Plus,
  Rocket,
  RotateCcw,
  Send,
  Trash2,
  Upload,
  Video,
  XCircle,
} from 'lucide-react'
import { ApiClientError, getArabicErrorMessage } from '@/api/http'
import { resolveSignedDownloadUrl } from '@/api/student-learning-api'
import {
  teacherContentApi,
  type TeacherAssessmentDto,
  type TeacherCourseDto,
  type TeacherLessonDto,
} from '@/api/teacher-content-api'
import {
  GRADE_LABELS,
  LESSON_DELIVERY_LABELS,
  type GradeLevel,
  type LessonDeliveryType,
  type PublishStatus,
} from '@/api/types'
import { useAuth } from '@/auth/AuthContext'
import { AssessmentWizardModal, type LockedHomeworkContext } from '@/components/assessments/AssessmentWizardModal'
import { VideoLibraryWorkspace } from '@/components/media/VideoLibraryWorkspace'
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
  PublishBadge,
  Select,
  SkeletonBlocks,
  StatCard,
  Textarea,
  useToast,
} from '@/components/ui'
import { SAIDI_DICTIONARY } from '@/constants/saidi-dictionary'
import { egpToMinor, formatDuration, formatEGP, formatNumber, minorToEgp } from '@/lib/format'
import {
  resolveMediaUrl,
  validateImageFileClientSide,
  validatePdfFileClientSide,
} from '@/lib/media'

function formatAttachmentBytes(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes <= 0) return 'ملف PDF'
  const kb = bytes / 1024
  if (kb < 1024) return `${formatNumber(Math.max(1, Math.round(kb)))} كيلوبايت`
  return `${formatNumber(Number((kb / 1024).toFixed(1)))} ميجابايت`
}

/* ==================== T-02V: STANDALONE TEACHER VIDEO LIBRARY (`/teacher/videos` — ISS-05B) ==================== */
export function TeacherVideosPage() {
  return <VideoLibraryWorkspace />
}

/* ==================== T-01: TEACHER DASHBOARD («ديوان الأستاذ» — TEN-008 / FE-008) ==================== */
export function TeacherDashboardPage() {
  const q = useQuery({
    queryKey: ['teacher-dashboard'],
    queryFn: teacherContentApi.getDashboard,
  })

  if (q.isLoading) return <SkeletonBlocks rows={4} />
  if (q.isError || !q.data) {
    return (
      <ErrorState
        message={getArabicErrorMessage(q.error)}
        correlationId={q.error instanceof ApiClientError ? q.error.correlationId : undefined}
        onRetry={() => q.refetch()}
      />
    )
  }

  const d = q.data
  const usedVideoMin = Math.round((d.quotas.usedVideoSeconds || 0) / 60)

  return (
    <div className="space-y-6">
      <PageHeader
        title={`${SAIDI_DICTIONARY.teacher.dashboard.title} — ${d.space.displayName}`}
        subtitle={`مادة ${d.space.subject} • ${SAIDI_DICTIONARY.teacher.dashboard.subtitle}`}
        actions={
          <div className="flex flex-wrap gap-2">
            <Link to="/teacher/courses">
              <Button variant="primary" size="sm">
                <Plus className="size-4" /> {SAIDI_DICTIONARY.teacher.courses.navLabel}
              </Button>
            </Link>
            <Link to="/teacher/videos">
              <Button variant="outline" size="sm">
                <Video className="size-4" /> {SAIDI_DICTIONARY.teacher.videos.navLabel}
              </Button>
            </Link>
            <Link to="/teacher/codes">
              <Button variant="sage" size="sm">
                {SAIDI_DICTIONARY.teacher.activationCodes.navLabel}
              </Button>
            </Link>
          </div>
        }
      />

      {/* 5 Heritage KPI StatCards (2-col mobile -> 5-col desktop) */}
      <div className="grid grid-cols-2 gap-3 sm:gap-4 lg:grid-cols-5">
        <StatCard
          label="إجمالي الحصص والمقررات"
          value={d.counts.totalCourses}
          sub={`${formatNumber(d.counts.publishedCourses)} منشور للطلاب`}
          accent="navy"
        />
        <StatCard label="الطلاب النشطون" value={d.counts.activeStudents} accent="sage" />
        <StatCard label="بانتظار الاعتماد" value={d.counts.pendingReviewItemsTotal} accent="parchment" />
        <StatCard label="مقالي بانتظار الجرد" value={d.counts.pendingManualGradingAttempts} accent="charcoal" />
        <StatCard label="لجان وتكليفات منشورة" value={d.counts.publishedAssessments} accent="navy" />
      </div>

      <div className="grid gap-6 lg:grid-cols-12">
        {/* Live Workspace Quotas (`TEN-006`) */}
        <Card tone="parchment" className="lg:col-span-6 space-y-4">
          <div className="flex items-center justify-between gap-2">
            <h2 className="text-base sm:text-lg font-extrabold text-[var(--color-navy)]">
              استهلاك حدود وسعة الديوان
            </h2>
            <Link to="/teacher/settings" className="text-xs font-bold text-[var(--color-royal)] hover:underline">
              {SAIDI_DICTIONARY.teacher.settings.navLabel}
            </Link>
          </div>

          <ProgressBar
            value={(d.quotas.usedStudents / Math.max(1, d.quotas.maxStudents)) * 100}
            label={`الطلاب: ${formatNumber(d.quotas.usedStudents)} من ${formatNumber(d.quotas.maxStudents)}`}
          />
          <ProgressBar
            value={(d.quotas.usedStaff / Math.max(1, d.quotas.maxStaff)) * 100}
            label={`معاونو الديوان: ${formatNumber(d.quotas.usedStaff)} من ${formatNumber(d.quotas.maxStaff)}`}
          />
          <ProgressBar
            value={(d.quotas.usedVideoAssets / Math.max(1, d.quotas.maxVideoAssets)) * 100}
            label={`ملفات الفيديو: ${formatNumber(d.quotas.usedVideoAssets)} من ${formatNumber(d.quotas.maxVideoAssets)}`}
          />
          <ProgressBar
            value={(usedVideoMin / Math.max(1, d.quotas.maxVideoMinutes)) * 100}
            label={`دقائق البث: ${formatNumber(usedVideoMin)} من ${formatNumber(d.quotas.maxVideoMinutes)} دقيقة`}
          />
        </Card>

        {/* Quick Actions & Pending Reviews Preview */}
        <Card className="lg:col-span-6 space-y-4">
          <div className="flex items-center justify-between gap-2">
            <h2 className="text-base sm:text-lg font-extrabold text-[var(--color-navy)]">
              إجراءات سريعة وصندوق الاعتماد
            </h2>
            <Link to="/teacher/reviews" className="text-xs font-bold text-[var(--color-royal)] hover:underline">
              فتح صندوق الاعتماد ({formatNumber(d.counts.pendingReviewItemsTotal)})
            </Link>
          </div>

          <div className="flex flex-wrap gap-2">
            <Link to="/teacher/videos">
              <Button size="sm" variant="outline">
                {SAIDI_DICTIONARY.teacher.videos.navLabel}
              </Button>
            </Link>
            <Link to="/teacher/questions">
              <Button size="sm" variant="outline">
                {SAIDI_DICTIONARY.teacher.questionBank.navLabel}
              </Button>
            </Link>
            <Link to="/teacher/exams">
              <Button size="sm" variant="outline">
                {SAIDI_DICTIONARY.teacher.exams.navLabel}
              </Button>
            </Link>
            <Link to="/teacher/grading">
              <Button size="sm" variant="outline">
                {SAIDI_DICTIONARY.teacher.grading.title}
              </Button>
            </Link>
            <Link to="/teacher/reports">
              <Button size="sm" variant="outline">
                {SAIDI_DICTIONARY.teacher.reports.navLabel}
              </Button>
            </Link>
          </div>

          {d.recentPendingReviews.length === 0 ? (
            <p className="text-sm text-[var(--color-muted)] pt-2">
              لا توجد مسودات معلقة بانتظار اعتمادك حاليًا.
            </p>
          ) : (
            <div className="divide-y divide-[var(--color-line)]/60 pt-1">
              {d.recentPendingReviews.map((r) => (
                <div key={`${r.entityType}-${r.entityId}`} className="py-2.5 flex items-center justify-between gap-2 text-sm">
                  <div className="min-w-0">
                    <p className="font-bold text-[var(--color-navy)] truncate">{r.title}</p>
                    <p className="text-xs text-[var(--color-muted)] truncate">
                      {r.entityType} • مرسل من: {r.submittedByName}
                    </p>
                  </div>
                  <Badge tone="warning" className="shrink-0">
                    بانتظار الاعتماد
                  </Badge>
                </div>
              ))}
            </div>
          )}
        </Card>
      </div>

      {/* Recent Courses */}
      <Card className="space-y-3">
        <div className="flex items-center justify-between">
          <h2 className="text-base sm:text-lg font-extrabold text-[var(--color-navy)]">أحدث المقررات</h2>
          <Link to="/teacher/courses" className="text-xs font-bold text-[var(--color-royal)] hover:underline">
            عرض الكل
          </Link>
        </div>
        {d.recentCourses.length === 0 ? (
          <EmptyState
            title="لم تُنشئ أي مقرر بعد"
            description="ابدأ بإنشاء أول مقرر لطلابك وأضف الأبواب والمحاضرات والملازم."
            action={
              <Link to="/teacher/courses">
                <Button size="sm" variant="primary">
                  إنشاء مقرر جديد
                </Button>
              </Link>
            }
          />
        ) : (
          <div className="grid gap-3 md:grid-cols-2">
            {d.recentCourses.map((c) => (
              <div
                key={c.courseId}
                className="rounded-xl border border-[var(--color-line)] bg-[var(--color-surface-warm)] p-3.5 flex items-center justify-between gap-3"
              >
                <div className="min-w-0 space-y-1">
                  <div className="flex flex-wrap items-center gap-1.5">
                    <p className="font-extrabold text-sm text-[var(--color-navy)] truncate">{c.title}</p>
                    <PublishBadge status={c.status} />
                  </div>
                  <p className="text-xs text-[var(--color-muted)]">
                    {GRADE_LABELS[c.gradeLevel as GradeLevel] ?? c.gradeLevel} • {formatEGP(minorToEgp(c.priceMinor))}
                  </p>
                </div>
                <Link to={`/teacher/courses/${c.courseId}/builder`} className="shrink-0">
                  <Button size="sm" variant="outline">
                    تحضير المنهج
                  </Button>
                </Link>
              </div>
            ))}
          </div>
        )}
      </Card>
    </div>
  )
}

/* ==================== T-02A: TEACHER COURSES MANAGEMENT («إدارة الحصص» — CAT-001 / ISS-08 / ISS-11.2) ==================== */
export function TeacherCoursesPage({ isModeratorMode = false }: { isModeratorMode?: boolean }) {
  const { user, hasPermission } = useAuth()
  const qc = useQueryClient()
  const toast = useToast()

  const isOwner = !isModeratorMode && user?.role === 'TEACHER'
  const canWrite = isOwner || hasPermission('CONTENT_WRITE')

  const [statusFilter, setStatusFilter] = useState<PublishStatus | ''>('')
  const [gradeFilter, setGradeFilter] = useState<GradeLevel | ''>('')
  const [uiPage, setUiPage] = useState(1)

  const [formOpen, setFormOpen] = useState(false)
  const [editing, setEditing] = useState<TeacherCourseDto | null>(null)
  const [title, setTitle] = useState('')
  const [description, setDescription] = useState('')
  const [gradeLevel, setGradeLevel] = useState<GradeLevel>('SEC_3')
  const [priceEgp, setPriceEgp] = useState('150')

  const [rejectTarget, setRejectTarget] = useState<TeacherCourseDto | null>(null)
  const [rejectNote, setRejectNote] = useState('')

  const coverInputRef = useRef<HTMLInputElement | null>(null)
  const [coverTargetCourseId, setCoverTargetCourseId] = useState<string | null>(null)
  const [uploadingCoverId, setUploadingCoverId] = useState<string | null>(null)

  const coursesQ = useQuery({
    queryKey: ['teacher-courses', statusFilter, gradeFilter, uiPage],
    queryFn: () =>
      teacherContentApi.listCourses({
        status: statusFilter,
        gradeLevel: gradeFilter,
        uiPage,
        size: 12,
      }),
    enabled: canWrite,
  })

  const refreshCourses = () => {
    void qc.invalidateQueries({ queryKey: ['teacher-courses'] })
    void qc.invalidateQueries({ queryKey: ['teacher-dashboard'] })
    void qc.invalidateQueries({ queryKey: ['teacher-review-inbox'] })
  }

  const saveMut = useMutation({
    mutationFn: () => {
      const minor = egpToMinor(Number(priceEgp) || 0)
      if (editing) {
        return teacherContentApi.updateCourse(editing.id, {
          title: title.trim(),
          slug: editing.slug,
          description: description.trim() || undefined,
          gradeLevel,
          coverKey: editing.coverKey ?? undefined,
          priceMinor: minor,
          version: editing.version,
        })
      }
      return teacherContentApi.createCourse({
        title: title.trim(),
        description: description.trim() || undefined,
        gradeLevel,
        priceMinor: minor,
      })
    },
    onSuccess: () => {
      setFormOpen(false)
      setEditing(null)
      toast(editing ? 'تم تحديث بيانات المقرر بنجاح.' : 'تم إنشاء مسودة المقرر بنجاح.', 'success')
      refreshCourses()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const actionMut = useMutation({
    mutationFn: async (params: {
      action: 'submit' | 'approve' | 'publish' | 'direct-publish' | 'archive' | 'restore'
      course: TeacherCourseDto
    }) => {
      switch (params.action) {
        case 'submit':
          return teacherContentApi.submitCourse(params.course.id)
        case 'approve':
          return teacherContentApi.approveCourse(params.course.id)
        case 'publish':
          return teacherContentApi.publishCourse(params.course.id)
        case 'direct-publish':
          return teacherContentApi.directPublishCourse(params.course.id)
        case 'archive':
          return teacherContentApi.archiveCourse(params.course.id)
        case 'restore':
          return teacherContentApi.restoreCourse(params.course.id)
      }
    },
    onSuccess: (_, vars) => {
      toast(
        vars.action === 'direct-publish'
          ? 'تم اعتماد المقرر ونشره للطلاب مباشرة وتوثيق سجل المراجعة!'
          : 'تم تنفيذ الإجراء وتحديث حالة المقرر.',
        'success',
      )
      refreshCourses()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const rejectMut = useMutation({
    mutationFn: () => teacherContentApi.rejectCourse(rejectTarget!.id, rejectNote.trim()),
    onSuccess: () => {
      setRejectTarget(null)
      setRejectNote('')
      toast('تم رد المقرر للتعديل مع تسجيل سبب الرفض.', 'info')
      refreshCourses()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const handleCourseCoverFile = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0]
    e.target.value = ''
    const targetId = coverTargetCourseId
    setCoverTargetCourseId(null)
    if (!file || !targetId) return

    const invalidMsg = validateImageFileClientSide(file)
    if (invalidMsg) {
      toast(invalidMsg, 'danger')
      return
    }
    setUploadingCoverId(targetId)
    try {
      await teacherContentApi.uploadCourseCover(targetId, file)
      toast('تم رفع وتحديث غلاف المقرر بنجاح.', 'success')
      refreshCourses()
    } catch (err) {
      toast(getArabicErrorMessage(err), 'danger')
    } finally {
      setUploadingCoverId(null)
    }
  }

  const openCreate = () => {
    setEditing(null)
    setTitle('')
    setDescription('')
    setGradeLevel('SEC_3')
    setPriceEgp('150')
    setFormOpen(true)
  }

  const openEdit = (c: TeacherCourseDto) => {
    setEditing(c)
    setTitle(c.title)
    setDescription(c.description ?? '')
    setGradeLevel(c.gradeLevel)
    setPriceEgp(String(minorToEgp(c.priceMinor)))
    setFormOpen(true)
  }

  if (!canWrite) {
    return (
      <Alert tone="warning" title="صلاحية إعداد المحتوى غير مفعّلة">
        لا تملك صلاحية <strong>إعداد المحتوى والدروس (CONTENT_WRITE)</strong> حاليًا.
      </Alert>
    )
  }

  return (
    <div className="space-y-6">
      <input
        ref={coverInputRef}
        type="file"
        accept="image/jpeg,image/png,image/webp,.jpg,.jpeg,.png,.webp"
        aria-label="رفع غلاف المقرر"
        className="sr-only"
        onChange={(e) => void handleCourseCoverFile(e)}
      />

      <PageHeader
        title={isModeratorMode ? SAIDI_DICTIONARY.moderator.contentDrafts.title : SAIDI_DICTIONARY.teacher.courses.title}
        subtitle={
          isModeratorMode
            ? SAIDI_DICTIONARY.moderator.contentDrafts.subtitle
            : SAIDI_DICTIONARY.teacher.courses.subtitle
        }
        actions={
          <Button variant="primary" size="sm" onClick={openCreate}>
            <Plus className="size-4" /> إنشاء مقرر جديد
          </Button>
        }
      />

      {isModeratorMode && (
        <Alert tone="info" title="ضابط المراجعة والنشر (BR-02)">
          يمكنك إنشاء وتعديل مسودات المقررات والدروس ورفع الأغلفة وإرسالها للمراجعة، بينما يقتصر الاعتماد والنشر والحذف على الأستاذ المالك فقط.
        </Alert>
      )}

      {/* Filters */}
      <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
        <Select
          label="حالة النشر"
          value={statusFilter}
          onChange={(e) => {
            setStatusFilter(e.target.value as PublishStatus | '')
            setUiPage(1)
          }}
        >
          <option value="">كل الحالات</option>
          <option value="DRAFT">مسودة</option>
          <option value="PENDING_REVIEW">بانتظار المراجعة</option>
          <option value="APPROVED">معتمد</option>
          <option value="PUBLISHED">منشور</option>
          <option value="REJECTED">مرتجع للتعديل</option>
          <option value="ARCHIVED">مؤرشف</option>
        </Select>

        <Select
          label="الصف الدراسي"
          value={gradeFilter}
          onChange={(e) => {
            setGradeFilter(e.target.value as GradeLevel | '')
            setUiPage(1)
          }}
        >
          <option value="">كل الصفوف</option>
          <option value="SEC_1">{GRADE_LABELS.SEC_1}</option>
          <option value="SEC_2">{GRADE_LABELS.SEC_2}</option>
          <option value="SEC_3">{GRADE_LABELS.SEC_3}</option>
        </Select>
      </div>

      {coursesQ.isLoading ? (
        <SkeletonBlocks rows={4} />
      ) : coursesQ.isError || !coursesQ.data ? (
        <ErrorState message={getArabicErrorMessage(coursesQ.error)} onRetry={() => coursesQ.refetch()} />
      ) : coursesQ.data.items.length === 0 ? (
        <EmptyState
          title="لا توجد مقررات مطابقة"
          description="أنشئ مقررًا جديدًا أو عدّل خيارات الفلترة لعرض باقي المقررات."
          action={
            <Button size="sm" variant="primary" onClick={openCreate}>
              <Plus className="size-4" /> إنشاء مقرر جديد
            </Button>
          }
        />
      ) : (
        <div className="space-y-4">
          <div className="grid gap-4 md:grid-cols-2">
            {coursesQ.data.items.map((c) => {
              const editable = c.status === 'DRAFT' || c.status === 'REJECTED'
              const canUploadCover = editable || isOwner
              const builderPath = isModeratorMode
                ? `/moderator/content/${c.id}/builder`
                : `/teacher/courses/${c.id}/builder`
              const coverSrc = resolveMediaUrl(c.coverKey, '/assets/eaddf.png') ?? '/assets/eaddf.png'

              return (
                <Card key={c.id} className="flex flex-col justify-between gap-4">
                  <div className="space-y-2.5">
                    <div className="flex items-start justify-between gap-3">
                      <div className="flex items-start gap-3 min-w-0">
                        <img
                          src={coverSrc}
                          alt=""
                          onError={(e) => {
                            if (!e.currentTarget.src.endsWith('/assets/eaddf.png')) {
                              e.currentTarget.src = '/assets/eaddf.png'
                            }
                          }}
                          className="size-15 rounded-xl object-cover border border-[var(--color-line)] bg-[var(--color-parchment)] shrink-0"
                        />
                        <div className="min-w-0">
                          <h2 className="text-base sm:text-lg font-extrabold text-[var(--color-navy)]">{c.title}</h2>
                          <p className="text-xs font-semibold text-[var(--color-muted)]">
                            {GRADE_LABELS[c.gradeLevel]} • {formatEGP(minorToEgp(c.priceMinor))}
                          </p>
                        </div>
                      </div>
                      <PublishBadge status={c.status} />
                    </div>

                    {c.description && (
                      <p className="text-xs sm:text-sm text-[var(--color-muted)] line-clamp-2">{c.description}</p>
                    )}

                    {c.status === 'REJECTED' && c.reviewNote && (
                      <Alert tone="danger" title="سبب الرد للتعديل">
                        {c.reviewNote}
                      </Alert>
                    )}
                  </div>

                  <div className="flex flex-wrap items-center gap-2 pt-2 border-t border-[var(--color-line)]/55">
                    <Link to={builderPath}>
                      <Button size="sm" variant="primary">
                        <Layers className="size-4" /> تحضير المنهج
                      </Button>
                    </Link>

                    {canUploadCover && c.status !== 'ARCHIVED' && (
                      <Button
                        size="sm"
                        variant="outline"
                        loading={uploadingCoverId === c.id}
                        onClick={() => {
                          setCoverTargetCourseId(c.id)
                          coverInputRef.current?.click()
                        }}
                      >
                        <ImagePlus className="size-3.5" /> غلاف المقرر
                      </Button>
                    )}

                    {editable && (
                      <>
                        <Button size="sm" variant="outline" onClick={() => openEdit(c)}>
                          تعديل
                        </Button>
                        {!isOwner && (
                          <Button
                            size="sm"
                            variant="sage"
                            loading={actionMut.isPending}
                            onClick={() => actionMut.mutate({ action: 'submit', course: c })}
                          >
                            <Send className="size-3.5" /> إرسال للمراجعة
                          </Button>
                        )}
                      </>
                    )}

                    {isOwner &&
                      (c.status === 'DRAFT' || c.status === 'REJECTED' || c.status === 'PENDING_REVIEW') && (
                        <Button
                          size="sm"
                          variant="sage"
                          loading={actionMut.isPending}
                          onClick={() => actionMut.mutate({ action: 'direct-publish', course: c })}
                        >
                          <Rocket className="size-3.5" /> اعتماد ونشر مباشر
                        </Button>
                      )}

                    {isOwner && c.status === 'PENDING_REVIEW' && (
                      <Button
                        size="sm"
                        variant="danger"
                        onClick={() => {
                          setRejectTarget(c)
                          setRejectNote('')
                        }}
                      >
                        <XCircle className="size-3.5" /> رد للتعديل
                      </Button>
                    )}

                    {isOwner && c.status === 'APPROVED' && (
                      <Button
                        size="sm"
                        variant="sage"
                        loading={actionMut.isPending}
                        onClick={() => actionMut.mutate({ action: 'publish', course: c })}
                      >
                        نشر للطلاب الآن
                      </Button>
                    )}

                    {isOwner && c.status !== 'ARCHIVED' && (
                      <Button
                        size="sm"
                        variant="ghost"
                        onClick={() => actionMut.mutate({ action: 'archive', course: c })}
                      >
                        <Archive className="size-3.5" /> أرشفة
                      </Button>
                    )}

                    {isOwner && c.status === 'ARCHIVED' && (
                      <Button
                        size="sm"
                        variant="outline"
                        onClick={() => actionMut.mutate({ action: 'restore', course: c })}
                      >
                        <RotateCcw className="size-3.5" /> استعادة كمسودة
                      </Button>
                    )}
                  </div>
                </Card>
              )
            })}
          </div>

          <Pagination
            page={coursesQ.data.uiPage}
            pageSize={coursesQ.data.size}
            total={coursesQ.data.totalElements}
            onPageChange={setUiPage}
          />
        </div>
      )}

      {/* Create / Edit Course Bottom-Sheet Modal */}
      <Modal
        open={formOpen}
        onClose={() => setFormOpen(false)}
        title={editing ? `تعديل المقرر: ${editing.title}` : 'إنشاء مقرر دراسي جديد'}
        footer={
          <>
            <Button variant="ghost" onClick={() => setFormOpen(false)}>
              إلغاء
            </Button>
            <Button
              variant="primary"
              loading={saveMut.isPending}
              disabled={!title.trim()}
              onClick={() => saveMut.mutate()}
            >
              {editing ? 'حفظ التعديلات' : 'إنشاء المسودة'}
            </Button>
          </>
        }
      >
        <div className="space-y-4">
          <Input
            label="عنوان المقرر"
            required
            value={title}
            onChange={(e) => setTitle(e.target.value)}
            placeholder="مثال: الفيزياء — الكهرباء التيارية للثانوية العامة"
          />
          <div className="grid gap-3 sm:grid-cols-2">
            <Select label="الصف الدراسي" value={gradeLevel} onChange={(e) => setGradeLevel(e.target.value as GradeLevel)}>
              <option value="SEC_1">{GRADE_LABELS.SEC_1}</option>
              <option value="SEC_2">{GRADE_LABELS.SEC_2}</option>
              <option value="SEC_3">{GRADE_LABELS.SEC_3}</option>
            </Select>
            <Input
              label="السعر بالجنيه المصري (0 للمجاني)"
              type="number"
              min={0}
              value={priceEgp}
              onChange={(e) => setPriceEgp(e.target.value)}
            />
          </div>
          <Textarea
            label="وصف المقرر وأهدافه"
            value={description}
            onChange={(e) => setDescription(e.target.value)}
            placeholder="اشرح للطلاب محتوى المقرر وعدد الحصص والملازم..."
          />
        </div>
      </Modal>

      {/* Reject Course Modal (Mandatory Note) */}
      <Modal
        open={Boolean(rejectTarget)}
        onClose={() => setRejectTarget(null)}
        title="رد المقرر للتعديل (سبب إلزامي)"
        footer={
          <>
            <Button variant="ghost" onClick={() => setRejectTarget(null)}>
              إلغاء
            </Button>
            <Button
              variant="danger"
              loading={rejectMut.isPending}
              disabled={rejectNote.trim().length < 3}
              onClick={() => rejectMut.mutate()}
            >
              تأكيد الرد للتعديل
            </Button>
          </>
        }
      >
        <Textarea
          label="سبب الرد والمطلوب تعديله"
          required
          value={rejectNote}
          onChange={(e) => setRejectNote(e.target.value)}
          placeholder="مثال: يرجى مراجعة وصف المقرر وتحديث سعر الاشتراك..."
        />
      </Modal>
    </div>
  )
}

/* ==================== T-02B: CURRICULUM BUILDER («تحضير المنهج» — ISS-05B / ISS-08 / ISS-11.2 / ISS-11.3) ==================== */
export function CourseBuilderPage({ isModeratorMode = false }: { isModeratorMode?: boolean }) {
  const { courseId = '' } = useParams()
  const { user, hasPermission } = useAuth()
  const qc = useQueryClient()
  const toast = useToast()

  const isOwner = !isModeratorMode && user?.role === 'TEACHER'
  const canWrite = isOwner || hasPermission('CONTENT_WRITE')
  const canDraftExam = isOwner || hasPermission('EXAM_DRAFT')
  const canWriteQuestions = isOwner || hasPermission('QUESTION_WRITE')
  const canUploadVideo = isOwner || hasPermission('VIDEO_UPLOAD')
  const videoLibraryPath = isModeratorMode ? '/moderator/videos' : '/teacher/videos'

  // Lesson-level Homework Wizard Modal (`Wave 05 — ISS-07A-2 Section D`)
  const [hwWizardOpen, setHwWizardOpen] = useState(false)
  const [hwWizardTarget, setHwWizardTarget] = useState<TeacherAssessmentDto | null>(null)
  const [hwWizardContext, setHwWizardContext] = useState<LockedHomeworkContext | null>(null)

  const [newSectionTitle, setNewSectionTitle] = useState('')

  // Add / Edit Lesson Modal State
  const [lessonModalSecId, setLessonModalSecId] = useState<string | null>(null)
  const [editingLesson, setEditingLesson] = useState<TeacherLessonDto | null>(null)
  const [lessonTitle, setLessonTitle] = useState('')
  const [lessonDesc, setLessonDesc] = useState('')
  const [lessonDeliveryType, setLessonDeliveryType] = useState<LessonDeliveryType>('VIDEO')
  const [lessonContentText, setLessonContentText] = useState('')
  const [lessonFreePreview, setLessonFreePreview] = useState(false)
  const [lessonMaxViews, setLessonMaxViews] = useState('')
  const [lessonVideoAssetId, setLessonVideoAssetId] = useState('')

  // Lesson Thumbnail Upload
  const thumbInputRef = useRef<HTMLInputElement | null>(null)
  const [thumbLessonId, setThumbLessonId] = useState<string | null>(null)
  const [uploadingThumbId, setUploadingThumbId] = useState<string | null>(null)

  // Multipart PDF Attachment Modal (`ISS-05B`)
  const [attLesson, setAttLesson] = useState<TeacherLessonDto | null>(null)
  const [attTitle, setAttTitle] = useState('')
  const [attFile, setAttFile] = useState<File | null>(null)
  const [attErr, setAttErr] = useState<string | null>(null)
  const pdfInputRef = useRef<HTMLInputElement | null>(null)

  const courseQ = useQuery({
    queryKey: ['teacher-course-single', courseId],
    queryFn: () => teacherContentApi.getCourse(courseId),
    enabled: Boolean(courseId) && canWrite,
  })
  const sectionsQ = useQuery({
    queryKey: ['teacher-course-sections', courseId],
    queryFn: () => teacherContentApi.listSections(courseId),
    enabled: Boolean(courseId) && canWrite,
  })
  const lessonsQ = useQuery({
    queryKey: ['teacher-course-lessons', courseId],
    queryFn: () => teacherContentApi.listLessons(courseId),
    enabled: Boolean(courseId) && canWrite,
  })
  const videosQ = useQuery({
    queryKey: ['teacher-videos'],
    queryFn: () => teacherContentApi.listVideos(1, 50),
    enabled: canWrite || canUploadVideo,
  })
  const courseHomeworksQ = useQuery({
    queryKey: ['course-builder-homeworks', courseId],
    queryFn: () =>
      teacherContentApi.listAssessments({ courseId, kind: 'HOMEWORK', uiPage: 1, size: 100 }),
    enabled: Boolean(courseId) && canDraftExam,
  })

  const homeworksByLessonId = useMemo(() => {
    const map = new Map<string, TeacherAssessmentDto>()
    ;(courseHomeworksQ.data?.items ?? []).forEach((hw) => {
      if (!hw.lessonId || hw.status === 'ARCHIVED') return
      const existing = map.get(hw.lessonId)
      if (!existing || (existing.status !== 'PUBLISHED' && hw.status === 'PUBLISHED')) {
        map.set(hw.lessonId, hw)
      }
    })
    return map
  }, [courseHomeworksQ.data])

  const refreshBuilder = () => {
    void qc.invalidateQueries({ queryKey: ['teacher-course-sections', courseId] })
    void qc.invalidateQueries({ queryKey: ['teacher-course-lessons', courseId] })
    void qc.invalidateQueries({ queryKey: ['course-builder-homeworks', courseId] })
    void qc.invalidateQueries({ queryKey: ['teacher-videos'] })
    void qc.invalidateQueries({ queryKey: ['teacher-review-inbox'] })
  }

  const closeLessonModal = () => {
    setLessonModalSecId(null)
    setEditingLesson(null)
    setLessonTitle('')
    setLessonDesc('')
    setLessonDeliveryType('VIDEO')
    setLessonContentText('')
    setLessonFreePreview(false)
    setLessonMaxViews('')
    setLessonVideoAssetId('')
  }

  const openAddLessonModal = (sectionId: string) => {
    closeLessonModal()
    setLessonModalSecId(sectionId)
  }

  const openEditLessonModal = (lesson: TeacherLessonDto) => {
    setLessonModalSecId(lesson.sectionId)
    setEditingLesson(lesson)
    setLessonTitle(lesson.title)
    setLessonDesc(lesson.description ?? '')
    setLessonDeliveryType(lesson.deliveryType ?? 'VIDEO')
    setLessonContentText(lesson.contentText ?? '')
    setLessonFreePreview(lesson.freePreview)
    setLessonMaxViews(lesson.maxViews ? String(lesson.maxViews) : '')
    setLessonVideoAssetId(lesson.videoAssetId ?? '')
  }

  const createSectionMut = useMutation({
    mutationFn: () => teacherContentApi.createSection(courseId, newSectionTitle.trim()),
    onSuccess: () => {
      setNewSectionTitle('')
      toast('تم إضافة الباب الجديد إلى المنهج.', 'success')
      refreshBuilder()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const reorderSecMut = useMutation({
    mutationFn: (ids: string[]) => teacherContentApi.reorderSections(courseId, ids),
    onSuccess: () => refreshBuilder(),
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const toggleSecVisMut = useMutation({
    mutationFn: ({ id, hidden }: { id: string; hidden: boolean }) =>
      teacherContentApi.toggleSectionVisibility(courseId, id, hidden),
    onSuccess: () => {
      toast('تم تحديث ظهور الباب للطلاب.', 'info')
      refreshBuilder()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const saveLessonMut = useMutation({
    mutationFn: () => {
      const effectiveVideoId =
        lessonDeliveryType === 'READING' ? null : lessonVideoAssetId.trim() || null
      const effectiveContentText =
        lessonDeliveryType === 'VIDEO' ? null : lessonContentText.trim() || null
      const effectiveMaxViews =
        lessonDeliveryType === 'READING' || !lessonMaxViews.trim()
          ? null
          : Number(lessonMaxViews)

      if (editingLesson) {
        return teacherContentApi.updateLesson(courseId, editingLesson.id, {
          title: lessonTitle.trim(),
          description: lessonDesc.trim() || undefined,
          deliveryType: lessonDeliveryType,
          contentText: effectiveContentText,
          clearContentText: !effectiveContentText,
          freePreview: lessonFreePreview,
          maxViews: effectiveMaxViews,
          clearMaxViews: effectiveMaxViews === null,
          videoAssetId: effectiveVideoId,
          clearVideoAsset: effectiveVideoId === null,
          version: editingLesson.version,
        })
      }

      return teacherContentApi.createLesson(courseId, lessonModalSecId!, {
        title: lessonTitle.trim(),
        description: lessonDesc.trim() || undefined,
        deliveryType: lessonDeliveryType,
        contentText: effectiveContentText,
        freePreview: lessonFreePreview,
        maxViews: effectiveMaxViews,
        videoAssetId: effectiveVideoId,
      })
    },
    onSuccess: () => {
      const wasEdit = Boolean(editingLesson)
      closeLessonModal()
      toast(wasEdit ? 'تم تحديث بيانات الحصة بنجاح.' : 'تم إنشاء مسودة الحصة بنجاح.', 'success')
      refreshBuilder()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const lessonActionMut = useMutation({
    mutationFn: (params: {
      action: 'submit' | 'approve' | 'publish' | 'direct-publish' | 'delete'
      lessonId: string
    }) => {
      switch (params.action) {
        case 'submit':
          return teacherContentApi.submitLesson(courseId, params.lessonId)
        case 'approve':
          return teacherContentApi.approveLesson(courseId, params.lessonId)
        case 'publish':
          return teacherContentApi.publishLesson(courseId, params.lessonId)
        case 'direct-publish':
          return teacherContentApi.directPublishLesson(courseId, params.lessonId)
        case 'delete':
          return teacherContentApi.softDeleteLesson(courseId, params.lessonId)
      }
    },
    onSuccess: (_, vars) => {
      toast(
        vars.action === 'direct-publish'
          ? 'تم اعتماد الحصة ونشرها للطلاب مباشرة بعد التحقق من كافة المتطلبات!'
          : 'تم تحديث حالة الحصة بنجاح.',
        'success',
      )
      refreshBuilder()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const uploadPdfMut = useMutation({
    mutationFn: () => {
      if (!attLesson || !attFile) throw new Error('اختر ملف PDF أولاً')
      return teacherContentApi.uploadLessonPdfAttachment(
        courseId,
        attLesson.id,
        attFile,
        attTitle.trim() || undefined,
      )
    },
    onSuccess: (created) => {
      setAttFile(null)
      setAttTitle('')
      setAttErr(null)
      setAttLesson((prev) =>
        prev ? { ...prev, attachments: [...(prev.attachments ?? []), created] } : null,
      )
      toast('تم رفع ملف PDF والتحقق من توقيعه وحفظه في المساحة المحمية بنجاح.', 'success')
      refreshBuilder()
    },
    onError: (err) => {
      const msg = getArabicErrorMessage(err)
      setAttErr(msg)
      toast(msg, 'danger')
    },
  })

  const removePdfMut = useMutation({
    mutationFn: ({ lessonId, attachmentId }: { lessonId: string; attachmentId: string }) =>
      teacherContentApi.removeLessonAttachment(courseId, lessonId, attachmentId),
    onSuccess: (_, vars) => {
      setAttLesson((prev) =>
        prev
          ? {
              ...prev,
              attachments: (prev.attachments ?? []).filter((a) => a.id !== vars.attachmentId),
            }
          : null,
      )
      toast('تمت إزالة الملزمة من الحصة.', 'info')
      refreshBuilder()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const handlePreviewTeacherAttachment = async (lessonId: string, attachmentId: string) => {
    try {
      const ticket = await teacherContentApi.mintTeacherAttachmentTicket(
        courseId,
        lessonId,
        attachmentId,
      )
      window.open(resolveSignedDownloadUrl(ticket.downloadUrl), '_blank', 'noopener,noreferrer')
    } catch (err) {
      toast(getArabicErrorMessage(err), 'danger')
    }
  }

  const handleLessonThumbnailFile = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0]
    e.target.value = ''
    const targetLessonId = thumbLessonId
    setThumbLessonId(null)
    if (!file || !targetLessonId) return

    const invalid = validateImageFileClientSide(file)
    if (invalid) {
      toast(invalid, 'danger')
      return
    }
    setUploadingThumbId(targetLessonId)
    try {
      await teacherContentApi.uploadLessonThumbnail(courseId, targetLessonId, file)
      toast('تم رفع الصورة المصغرة للحصة بنجاح.', 'success')
      refreshBuilder()
    } catch (err) {
      toast(getArabicErrorMessage(err), 'danger')
    } finally {
      setUploadingThumbId(null)
    }
  }

  const lessonsBySection = useMemo(() => {
    const map = new Map<string, TeacherLessonDto[]>()
    ;(lessonsQ.data ?? []).forEach((l) => {
      const arr = map.get(l.sectionId) ?? []
      arr.push(l)
      map.set(l.sectionId, arr)
    })
    map.forEach((arr) => arr.sort((a, b) => a.sortOrder - b.sortOrder))
    return map
  }, [lessonsQ.data])

  if (!canWrite) {
    return (
      <div className="space-y-4">
        <PageHeader
          title={SAIDI_DICTIONARY.teacher.curriculumBuilder.title}
          subtitle={SAIDI_DICTIONARY.teacher.curriculumBuilder.subtitle}
        />
        <Alert tone="warning" title="صلاحية إعداد المحتوى غير مفعّلة">
          يتطلب تحضير المنهج وإدارة الأبواب والحصص تفعيل صلاحية <strong>إعداد المحتوى والدروس (CONTENT_WRITE)</strong> من الأستاذ المالك.
        </Alert>
      </div>
    )
  }

  if (courseQ.isLoading || sectionsQ.isLoading) return <SkeletonBlocks rows={4} />
  if (courseQ.isError || !courseQ.data) {
    return <ErrorState message={getArabicErrorMessage(courseQ.error)} onRetry={() => courseQ.refetch()} />
  }

  const course = courseQ.data
  const sections = (sectionsQ.data ?? []).slice().sort((a, b) => a.sortOrder - b.sortOrder)

  const moveSection = (idx: number, dir: -1 | 1) => {
    const target = idx + dir
    if (target < 0 || target >= sections.length) return
    const copy = sections.map((s) => s.id)
    ;[copy[idx], copy[target]] = [copy[target], copy[idx]]
    reorderSecMut.mutate(copy)
  }

  return (
    <div className="space-y-6">
      <input
        ref={thumbInputRef}
        type="file"
        accept="image/jpeg,image/png,image/webp,.jpg,.jpeg,.png,.webp"
        aria-label="رفع صورة مصغرة للحصة"
        className="sr-only"
        onChange={(e) => void handleLessonThumbnailFile(e)}
      />

      <PageHeader
        title={`${SAIDI_DICTIONARY.teacher.curriculumBuilder.title}: ${course.title}`}
        subtitle={SAIDI_DICTIONARY.teacher.curriculumBuilder.subtitle}
        breadcrumbs={[
          {
            label: isModeratorMode ? SAIDI_DICTIONARY.moderator.contentDrafts.navLabel : SAIDI_DICTIONARY.teacher.courses.navLabel,
            to: isModeratorMode ? '/moderator/content' : '/teacher/courses',
          },
          { label: course.title },
        ]}
        actions={
          canUploadVideo ? (
            <Link to={videoLibraryPath}>
              <Button variant="sage" size="sm">
                <Video className="size-4" /> مكتبة الفيديوهات والرفع المباشر
              </Button>
            </Link>
          ) : undefined
        }
      />

      {/* Add Section Bar */}
      <Card tone="parchment">
        <form
          onSubmit={(e) => {
            e.preventDefault()
            if (newSectionTitle.trim()) createSectionMut.mutate()
          }}
          className="flex flex-col sm:flex-row gap-3 items-stretch sm:items-end"
        >
          <div className="flex-1">
            <Input
              label="إضافة باب / قسم جديد للمنهج"
              value={newSectionTitle}
              onChange={(e) => setNewSectionTitle(e.target.value)}
              placeholder="مثال: الباب الأول — التيار الكهربي وقانون أوم"
            />
          </div>
          <Button type="submit" variant="primary" loading={createSectionMut.isPending} disabled={!newSectionTitle.trim()}>
            <Plus className="size-4" /> إضافة الباب
          </Button>
        </form>
      </Card>

      {/* Sections & Lessons Tree */}
      {sections.length === 0 ? (
        <EmptyState
          title="لا توجد أبواب في هذا المقرر بعد"
          description="أضف أول باب بالأعلى ثم ابدأ برفع الحصص والملازم المحمية."
        />
      ) : (
        <div className="space-y-4">
          {sections.map((sec, idx) => {
            const secLessons = lessonsBySection.get(sec.id) ?? []
            return (
              <Card key={sec.id} className="space-y-4">
                <div className="flex flex-wrap items-center justify-between gap-2 border-b border-[var(--color-line)] pb-3">
                  <div className="flex flex-wrap items-center gap-2">
                    <h2 className="font-extrabold text-base sm:text-lg text-[var(--color-navy)]">
                      الباب {formatNumber(idx + 1)}: {sec.title}
                    </h2>
                    {sec.hidden && <Badge tone="neutral">مخفي عن الطلاب</Badge>}
                  </div>

                  <div className="flex flex-wrap items-center gap-1.5">
                    <Button size="sm" variant="ghost" disabled={idx === 0} onClick={() => moveSection(idx, -1)} aria-label="نقل الباب لأعلى">
                      <ArrowUp className="size-4" />
                    </Button>
                    <Button
                      size="sm"
                      variant="ghost"
                      disabled={idx === sections.length - 1}
                      onClick={() => moveSection(idx, 1)}
                      aria-label="نقل الباب لأسفل"
                    >
                      <ArrowDown className="size-4" />
                    </Button>
                    <Button
                      size="sm"
                      variant="outline"
                      onClick={() => toggleSecVisMut.mutate({ id: sec.id, hidden: !sec.hidden })}
                    >
                      {sec.hidden ? <Eye className="size-3.5" /> : <EyeOff className="size-3.5" />}
                      <span>{sec.hidden ? 'إظهار' : 'إخفاء'}</span>
                    </Button>
                    <Button size="sm" variant="primary" onClick={() => openAddLessonModal(sec.id)}>
                      <Plus className="size-3.5" /> إضافة حصة
                    </Button>
                  </div>
                </div>

                {secLessons.length === 0 ? (
                  <p className="text-xs text-[var(--color-muted)]">لا توجد حصص داخل هذا الباب بعد.</p>
                ) : (
                  <ul className="divide-y divide-[var(--color-line)]/55">
                    {secLessons.map((lesson) => {
                      const lessonEditable = lesson.status === 'DRAFT' || lesson.status === 'REJECTED'
                      const thumbUrl = resolveMediaUrl(lesson.thumbnailKey)
                      const delivery = lesson.deliveryType ?? 'VIDEO'
                      const linkedHomework = homeworksByLessonId.get(lesson.id) ?? null

                      return (
                        <li key={lesson.id} className="py-3.5 flex flex-col sm:flex-row sm:items-center justify-between gap-3">
                          <div className="flex items-start gap-3 min-w-0">
                            {thumbUrl ? (
                              <img
                                src={thumbUrl}
                                alt=""
                                className="size-12 rounded-xl object-cover border border-[var(--color-line)] bg-[var(--color-parchment)] shrink-0"
                              />
                            ) : null}

                            <div className="space-y-1 min-w-0">
                              <div className="flex flex-wrap items-center gap-2">
                                {delivery === 'READING' ? (
                                  <BookOpen className="size-4 text-[var(--color-sage-dark)] shrink-0" />
                                ) : (
                                  <Video className="size-4 text-[var(--color-royal)] shrink-0" />
                                )}
                                <span className="font-bold text-sm text-[var(--color-navy)]">{lesson.title}</span>
                                <PublishBadge status={lesson.status} />
                                {delivery !== 'VIDEO' && (
                                  <Badge tone="info">{LESSON_DELIVERY_LABELS[delivery]}</Badge>
                                )}
                                {lesson.freePreview && <Badge tone="sage">معاينة مجانية</Badge>}
                                {lesson.videoStatus && (
                                  <Badge
                                    tone={
                                      lesson.videoStatus === 'READY'
                                        ? 'success'
                                        : lesson.videoStatus === 'FAILED'
                                          ? 'danger'
                                          : 'warning'
                                    }
                                  >
                                    فيديو: {lesson.videoStatus}
                                  </Badge>
                                )}
                              </div>

                              <div className="flex flex-wrap gap-3 text-xs text-[var(--color-muted)] ps-6">
                                {lesson.videoDurationSec ? (
                                  <span>المدة: {formatDuration(lesson.videoDurationSec)}</span>
                                ) : null}
                                <span>الملازم: {formatNumber(lesson.attachments?.length ?? 0)}</span>
                                {linkedHomework && (
                                  <span className="font-bold text-[var(--color-sage-dark)]">
                                    • واجب الحصة: {linkedHomework.title} ({formatNumber(linkedHomework.questionCount ?? 0)} سؤال)
                                  </span>
                                )}
                                {lesson.maxViews ? (
                                  <span>حد المشاهدات: {formatNumber(lesson.maxViews)}</span>
                                ) : null}
                              </div>

                              {lesson.status === 'REJECTED' && lesson.reviewNote && (
                                <p className="text-xs font-semibold text-[var(--color-danger)] ps-6">
                                  سبب الرد: {lesson.reviewNote}
                                </p>
                              )}
                            </div>
                          </div>

                          <div className="flex flex-wrap items-center gap-1.5 shrink-0">
                            <Button
                              size="sm"
                              variant="outline"
                              onClick={() => {
                                setAttLesson(lesson)
                                setAttFile(null)
                                setAttTitle('')
                                setAttErr(null)
                              }}
                            >
                              <FileText className="size-3.5" /> الملازم ({formatNumber(lesson.attachments?.length ?? 0)})
                            </Button>

                            {canDraftExam && (
                              <Button
                                size="sm"
                                variant={linkedHomework ? 'sage' : 'outline'}
                                onClick={() => {
                                  setHwWizardTarget(linkedHomework)
                                  setHwWizardContext({
                                    courseId: course.id,
                                    courseTitle: course.title,
                                    lessonId: lesson.id,
                                    lessonTitle: lesson.title,
                                  })
                                  setHwWizardOpen(true)
                                }}
                              >
                                <ClipboardList className="size-3.5" />{' '}
                                {linkedHomework
                                  ? linkedHomework.status === 'PUBLISHED'
                                    ? 'معاينة واجب الحصة'
                                    : 'تعديل واجب الحصة'
                                  : 'إنشاء واجب الحصة'}
                              </Button>
                            )}

                            {lessonEditable && (
                              <>
                                <Button
                                  size="sm"
                                  variant="outline"
                                  loading={uploadingThumbId === lesson.id}
                                  onClick={() => {
                                    setThumbLessonId(lesson.id)
                                    thumbInputRef.current?.click()
                                  }}
                                >
                                  <ImagePlus className="size-3.5" /> صورة مصغرة
                                </Button>

                                <Button size="sm" variant="outline" onClick={() => openEditLessonModal(lesson)}>
                                  <Edit3 className="size-3.5" /> تعديل
                                </Button>

                                {!isOwner && (
                                  <Button
                                    size="sm"
                                    variant="sage"
                                    loading={lessonActionMut.isPending}
                                    onClick={() => lessonActionMut.mutate({ action: 'submit', lessonId: lesson.id })}
                                  >
                                    <Send className="size-3.5" /> إرسال للمراجعة
                                  </Button>
                                )}
                              </>
                            )}

                            {isOwner &&
                              (lesson.status === 'DRAFT' ||
                                lesson.status === 'REJECTED' ||
                                lesson.status === 'PENDING_REVIEW') && (
                                <Button
                                  size="sm"
                                  variant="sage"
                                  loading={lessonActionMut.isPending}
                                  onClick={() =>
                                    lessonActionMut.mutate({ action: 'direct-publish', lessonId: lesson.id })
                                  }
                                >
                                  <Rocket className="size-3.5" /> اعتماد ونشر مباشر
                                </Button>
                              )}

                            {isOwner && lesson.status === 'APPROVED' && (
                              <Button
                                size="sm"
                                variant="primary"
                                loading={lessonActionMut.isPending}
                                onClick={() => lessonActionMut.mutate({ action: 'publish', lessonId: lesson.id })}
                              >
                                نشر الحصة
                              </Button>
                            )}

                            {isOwner && (
                              <Button
                                size="sm"
                                variant="ghost"
                                aria-label="أرشفة الحصة"
                                onClick={() => lessonActionMut.mutate({ action: 'delete', lessonId: lesson.id })}
                              >
                                <Trash2 className="size-3.5 text-[var(--color-danger)]" />
                              </Button>
                            )}
                          </div>
                        </li>
                      )
                    })}
                  </ul>
                )}
              </Card>
            )
          })}
        </div>
      )}

      {/* Add / Edit Lesson Modal (`LessonDeliveryType`: VIDEO | READING | MIXED) */}
      <Modal
        open={Boolean(lessonModalSecId)}
        onClose={closeLessonModal}
        title={editingLesson ? `تعديل الحصة: ${editingLesson.title}` : 'إضافة حصة جديدة للمنهج'}
        maxWidthClass="sm:max-w-2xl"
        footer={
          <>
            <Button variant="ghost" onClick={closeLessonModal}>
              إلغاء
            </Button>
            <Button
              variant="primary"
              loading={saveLessonMut.isPending}
              disabled={!lessonTitle.trim()}
              onClick={() => saveLessonMut.mutate()}
            >
              {editingLesson ? 'حفظ التعديلات' : 'إنشاء الحصة'}
            </Button>
          </>
        }
      >
        <div className="space-y-4">
          <Input
            label="عنوان الحصة"
            required
            value={lessonTitle}
            onChange={(e) => setLessonTitle(e.target.value)}
            placeholder="مثال: شرح قانون كيرشوف الثاني مع حل مسائل"
          />

          <Select
            label="نوع تقديم الحصة (Lesson Delivery Type)"
            value={lessonDeliveryType}
            onChange={(e) => setLessonDeliveryType(e.target.value as LessonDeliveryType)}
          >
            <option value="VIDEO">{LESSON_DELIVERY_LABELS.VIDEO}</option>
            <option value="READING">{LESSON_DELIVERY_LABELS.READING}</option>
            <option value="MIXED">{LESSON_DELIVERY_LABELS.MIXED}</option>
          </Select>

          <Textarea
            label="ملخص الحصة القصير"
            value={lessonDesc}
            onChange={(e) => setLessonDesc(e.target.value)}
            rows={2}
          />

          {lessonDeliveryType !== 'READING' && (
            <div className="space-y-2">
              <Select
                label="ربط بفيديو من مكتبة الديوان (يجب أن يكون READY قبل النشر)"
                value={lessonVideoAssetId}
                onChange={(e) => setLessonVideoAssetId(e.target.value)}
              >
                <option value="">اختر فيديو من مكتبة الديوان...</option>
                {(videosQ.data?.items ?? []).map((v) => (
                  <option key={v.id} value={v.id}>
                    {v.title} ({v.status === 'READY' ? `جاهز • ${formatDuration(v.durationSec)}` : v.status})
                  </option>
                ))}
              </Select>
              {canUploadVideo && (
                <p className="text-xs text-[var(--color-muted)]">
                  لم ترفع الفيديو بعد؟ افتح{' '}
                  <Link to={videoLibraryPath} className="font-bold text-[var(--color-royal)] hover:underline">
                    مكتبة الفيديوهات
                  </Link>{' '}
                  لرفع ملف MP4 أو WebM وفحصه خادميًا.
                </p>
              )}
            </div>
          )}

          {(lessonDeliveryType === 'READING' || lessonDeliveryType === 'MIXED') && (
            <Textarea
              label={
                lessonDeliveryType === 'READING'
                  ? 'النص التعليمي لدرس القراءة (يتطلب نصًا هنا أو رفع ملزمة PDF واحدة على الأقل قبل النشر)'
                  : 'المحتوى النصي المصاحب للفيديو (إلزامي للحصة المدمجة أو أرفق ملزمة PDF)'
              }
              rows={5}
              value={lessonContentText}
              onChange={(e) => setLessonContentText(e.target.value)}
              placeholder="اكتب الشرح النصي، القوانين، أو خطوات المراجعة لدرس القراءة..."
            />
          )}

          <div className="grid gap-3 sm:grid-cols-2 items-center">
            {lessonDeliveryType !== 'READING' && (
              <Input
                label="حد المشاهدات للفيديو (اختياري)"
                type="number"
                min={1}
                value={lessonMaxViews}
                onChange={(e) => setLessonMaxViews(e.target.value)}
                placeholder="مثال: 5"
              />
            )}
            <label className="flex items-center gap-2 pt-3 text-sm font-bold text-[var(--color-navy)] cursor-pointer">
              <input
                type="checkbox"
                checked={lessonFreePreview}
                onChange={(e) => setLessonFreePreview(e.target.checked)}
              />
              <span>إتاحة الحصة كمعاينة مجانية للزوار</span>
            </label>
          </div>
        </div>
      </Modal>

      {/* Multipart PDF Attachment Modal (`ISS-05B` — Replaces manual `fileKey` input) */}
      <Modal
        open={Boolean(attLesson)}
        onClose={() => setAttLesson(null)}
        title={`ملازم وملفات PDF الخاصة بالحصة: ${attLesson?.title ?? ''}`}
        maxWidthClass="sm:max-w-xl"
        footer={
          <>
            <Button variant="ghost" onClick={() => setAttLesson(null)}>
              إغلاق
            </Button>
            {(attLesson?.status === 'DRAFT' || attLesson?.status === 'REJECTED') && (
              <Button
                variant="primary"
                loading={uploadPdfMut.isPending}
                disabled={!attFile}
                onClick={() => uploadPdfMut.mutate()}
              >
                <Upload className="size-4" /> رفع وحفظ الملزمة (PDF)
              </Button>
            )}
          </>
        }
      >
        <div className="space-y-4">
          {/* Existing Attachments List */}
          <div className="space-y-2">
            <h3 className="text-xs font-extrabold text-[var(--color-navy)]">
              الملازم المرفقة حاليًا ({formatNumber(attLesson?.attachments?.length ?? 0)})
            </h3>
            {(attLesson?.attachments?.length ?? 0) === 0 ? (
              <p className="text-xs text-[var(--color-muted)]">لا توجد ملازم مرفوعة لهذه الحصة بعد.</p>
            ) : (
              <ul className="space-y-2">
                {attLesson!.attachments.map((att) => (
                  <li
                    key={att.id}
                    className="rounded-xl border border-[var(--color-line)] bg-[var(--color-surface-warm)] px-3 py-2.5 flex items-center justify-between gap-2 text-xs"
                  >
                    <div className="min-w-0">
                      <p className="font-bold text-[var(--color-navy)] truncate">{att.fileName}</p>
                      <p className="text-[var(--color-muted)]">{formatAttachmentBytes(att.sizeBytes)}</p>
                    </div>
                    <div className="flex items-center gap-1.5 shrink-0">
                      <Button
                        size="sm"
                        variant="outline"
                        onClick={() => void handlePreviewTeacherAttachment(attLesson!.id, att.id)}
                      >
                        <ExternalLink className="size-3.5" /> معاينة
                      </Button>
                      {(attLesson!.status === 'DRAFT' || attLesson!.status === 'REJECTED') && (
                        <Button
                          size="sm"
                          variant="ghost"
                          loading={removePdfMut.isPending}
                          onClick={() =>
                            removePdfMut.mutate({ lessonId: attLesson!.id, attachmentId: att.id })
                          }
                        >
                          <Trash2 className="size-3.5 text-[var(--color-danger)]" />
                        </Button>
                      )}
                    </div>
                  </li>
                ))}
              </ul>
            )}
          </div>

          {/* Upload New PDF (allowed on DRAFT or REJECTED lessons) */}
          {(attLesson?.status === 'DRAFT' || attLesson?.status === 'REJECTED') && (
            <div className="border-t border-[var(--color-line)] pt-4 space-y-3">
              <Input
                label="عنوان الملزمة الظاهر للطلاب (اختياري — يُؤخذ اسم الملف تلقائيًا عند تركه فارغًا)"
                value={attTitle}
                onChange={(e) => setAttTitle(e.target.value)}
                placeholder="مثال: ملزمة قانون أوم المسائل المحلولة"
              />

              <div className="rounded-xl border-2 border-dashed border-[var(--color-line)] bg-[var(--color-parchment)]/40 p-4 text-center space-y-2">
                <input
                  ref={pdfInputRef}
                  type="file"
                  accept="application/pdf,.pdf"
                  aria-label="اختيار ملف ملزمة PDF"
                  className="sr-only"
                  onChange={(e) => {
                    const picked = e.target.files?.[0]
                    e.target.value = ''
                    if (!picked) return
                    const invalid = validatePdfFileClientSide(picked)
                    if (invalid) {
                      setAttFile(null)
                      setAttErr(invalid)
                      return
                    }
                    setAttErr(null)
                    setAttFile(picked)
                  }}
                />
                <FileText className="size-7 mx-auto text-[var(--color-navy)]" />
                <p className="text-xs font-bold text-[var(--color-navy)]">
                  اختر ملف PDF من جهازك (حتى ٢٥ ميجابايت — يتم فحص توقيع PDF والتخزين الخاص خادميًا)
                </p>
                <Button
                  type="button"
                  size="sm"
                  variant="outline"
                  onClick={() => pdfInputRef.current?.click()}
                >
                  اختيار ملف PDF
                </Button>
                {attFile && (
                  <p className="text-xs font-semibold text-[var(--color-sage-dark)] pt-1">
                    الملف المختار: {attFile.name} ({formatAttachmentBytes(attFile.size)})
                  </p>
                )}
              </div>

              {attErr && <Alert tone="danger">{attErr}</Alert>}
            </div>
          )}
        </div>
      </Modal>

      {/* Lesson-Level Homework Creation / Editing Wizard (`Wave 05 — ISS-07A-2 Section D`) */}
      <AssessmentWizardModal
        open={hwWizardOpen}
        onClose={() => setHwWizardOpen(false)}
        isOwner={isOwner}
        canWriteContent={canWrite}
        canWriteQuestions={canWriteQuestions}
        initialAssessment={hwWizardTarget}
        initialStep={hwWizardTarget ? (hwWizardTarget.status === 'PUBLISHED' ? 3 : 2) : 1}
        initialKind="HOMEWORK"
        lockedHomeworkContext={hwWizardContext}
        onChanged={refreshBuilder}
      />
    </div>
  )
}

/* ==================== T-03: LEARNING PATHS («المسارات التعليمية» — CAT-004 / ISS-11.2) ==================== */
export function TeacherPathsPage({ isModeratorMode = false }: { isModeratorMode?: boolean }) {
  const { user, hasPermission } = useAuth()
  const qc = useQueryClient()
  const toast = useToast()
  const isOwner = !isModeratorMode && user?.role === 'TEACHER'
  const canWrite = isOwner || hasPermission('CONTENT_WRITE')

  const [open, setOpen] = useState(false)
  const [title, setTitle] = useState('')
  const [description, setDescription] = useState('')
  const [selectedCourseByPath, setSelectedCourseByPath] = useState<Record<string, string>>({})

  const pathsQ = useQuery({
    queryKey: ['teacher-paths'],
    queryFn: () => teacherContentApi.listLearningPaths({ uiPage: 1, size: 30 }),
    enabled: canWrite,
  })
  const coursesQ = useQuery({
    queryKey: ['teacher-courses', '', '', 1],
    queryFn: () => teacherContentApi.listCourses({ uiPage: 1, size: 50 }),
    enabled: canWrite,
  })

  const refresh = () => void qc.invalidateQueries({ queryKey: ['teacher-paths'] })

  const createMut = useMutation({
    mutationFn: () =>
      teacherContentApi.createLearningPath({
        title: title.trim(),
        description: description.trim() || undefined,
      }),
    onSuccess: () => {
      setOpen(false)
      setTitle('')
      setDescription('')
      toast('تم إنشاء مسودة المسار التعليمي بنجاح.', 'success')
      refresh()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const addCourseMut = useMutation({
    mutationFn: ({ pathId, courseId }: { pathId: string; courseId: string }) =>
      teacherContentApi.addCourseToPath(pathId, courseId),
    onSuccess: () => {
      toast('تمت إضافة المقرر إلى المسار.', 'success')
      refresh()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const removeCourseMut = useMutation({
    mutationFn: ({ pathId, courseId }: { pathId: string; courseId: string }) =>
      teacherContentApi.removeCourseFromPath(pathId, courseId),
    onSuccess: () => {
      toast('تمت إزالة المقرر من المسار.', 'info')
      refresh()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const workflowMut = useMutation({
    mutationFn: ({
      pathId,
      action,
    }: {
      pathId: string
      action: 'submit' | 'approve' | 'publish' | 'direct-publish' | 'archive'
    }) => {
      if (action === 'submit') return teacherContentApi.submitLearningPath(pathId)
      if (action === 'approve') return teacherContentApi.approveLearningPath(pathId)
      if (action === 'publish') return teacherContentApi.publishLearningPath(pathId)
      if (action === 'direct-publish') return teacherContentApi.directPublishLearningPath(pathId)
      return teacherContentApi.archiveLearningPath(pathId)
    },
    onSuccess: (_, vars) => {
      toast(
        vars.action === 'direct-publish'
          ? 'تم اعتماد المسار التعليمي ونشره للطلاب مباشرة!'
          : 'تم تحديث حالة المسار التعليمي.',
        'success',
      )
      refresh()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  if (!canWrite) {
    return (
      <div className="space-y-4">
        <PageHeader
          title={isModeratorMode ? SAIDI_DICTIONARY.moderator.paths.title : SAIDI_DICTIONARY.teacher.paths.title}
          subtitle={isModeratorMode ? SAIDI_DICTIONARY.moderator.paths.subtitle : SAIDI_DICTIONARY.teacher.paths.subtitle}
        />
        <Alert tone="warning" title="صلاحية إعداد المحتوى غير مفعّلة">
          يتطلب الدخول إلى مسودات المسارات التعليمية تفعيل صلاحية <strong>إعداد المحتوى والدروس (CONTENT_WRITE)</strong> من الأستاذ المالك.
        </Alert>
      </div>
    )
  }

  return (
    <div className="space-y-6">
      <PageHeader
        title={isModeratorMode ? SAIDI_DICTIONARY.moderator.paths.title : SAIDI_DICTIONARY.teacher.paths.title}
        subtitle={isModeratorMode ? SAIDI_DICTIONARY.moderator.paths.subtitle : SAIDI_DICTIONARY.teacher.paths.subtitle}
        actions={
          <Button variant="primary" size="sm" onClick={() => setOpen(true)}>
            <Plus className="size-4" /> إنشاء مسار جديد
          </Button>
        }
      />

      {pathsQ.isLoading ? (
        <SkeletonBlocks rows={3} />
      ) : pathsQ.isError || !pathsQ.data ? (
        <ErrorState message={getArabicErrorMessage(pathsQ.error)} onRetry={() => pathsQ.refetch()} />
      ) : pathsQ.data.items.length === 0 ? (
        <EmptyState
          title="لا توجد مسارات تعليمية بعد"
          description="جمّع مقرراتك المترابطة في «مشوار علمي» مرتّب ليظهر لطلابك على صفحة سيرتك العامة."
          action={
            <Button size="sm" variant="primary" onClick={() => setOpen(true)}>
              إنشاء أول مسار
            </Button>
          }
        />
      ) : (
        <div className="space-y-4">
          {pathsQ.data.items.map((p) => (
            <Card key={p.id} className="space-y-4">
              <div className="flex flex-wrap items-start justify-between gap-2">
                <div className="space-y-1">
                  <div className="flex items-center gap-2">
                    <FolderKanban className="size-5 text-[var(--color-sage-dark)] shrink-0" />
                    <h2 className="text-lg font-extrabold text-[var(--color-navy)]">{p.title}</h2>
                    <PublishBadge status={p.status} />
                  </div>
                  {p.description && <p className="text-xs sm:text-sm text-[var(--color-muted)]">{p.description}</p>}
                </div>

                <div className="flex flex-wrap gap-2">
                  {(p.status === 'DRAFT' || p.status === 'REJECTED') && !isOwner && (
                    <Button size="sm" variant="sage" onClick={() => workflowMut.mutate({ pathId: p.id, action: 'submit' })}>
                      إرسال للمراجعة
                    </Button>
                  )}
                  {isOwner &&
                    (p.status === 'DRAFT' || p.status === 'REJECTED' || p.status === 'PENDING_REVIEW') && (
                      <Button
                        size="sm"
                        variant="sage"
                        loading={workflowMut.isPending}
                        onClick={() => workflowMut.mutate({ pathId: p.id, action: 'direct-publish' })}
                      >
                        <CheckCircle2 className="size-3.5" /> اعتماد ونشر مباشر
                      </Button>
                    )}
                  {isOwner && p.status === 'APPROVED' && (
                    <Button size="sm" variant="primary" onClick={() => workflowMut.mutate({ pathId: p.id, action: 'publish' })}>
                      نشر المسار
                    </Button>
                  )}
                  {isOwner && p.status !== 'ARCHIVED' && (
                    <Button size="sm" variant="ghost" onClick={() => workflowMut.mutate({ pathId: p.id, action: 'archive' })}>
                      أرشفة
                    </Button>
                  )}
                </div>
              </div>

              {/* Attached Courses */}
              <div className="space-y-2">
                {p.courses.length === 0 ? (
                  <p className="text-xs text-[var(--color-muted)]">لا توجد مقررات مضافة لهذا المسار بعد.</p>
                ) : (
                  p.courses.map((c, idx) => (
                    <div
                      key={c.courseId}
                      className="rounded-xl bg-[var(--color-parchment)]/55 border border-[var(--color-line)]/70 px-3.5 py-2.5 flex items-center justify-between gap-2 text-sm"
                    >
                      <div className="flex items-center gap-2 min-w-0">
                        <BookOpen className="size-4 text-[var(--color-navy)] shrink-0" />
                        <span className="font-bold text-[var(--color-navy)] truncate">
                          {formatNumber(idx + 1)}. {c.title}
                        </span>
                      </div>
                      <Button
                        size="sm"
                        variant="ghost"
                        onClick={() => removeCourseMut.mutate({ pathId: p.id, courseId: c.courseId })}
                      >
                        إزالة
                      </Button>
                    </div>
                  ))
                )}
              </div>

              {/* Add course to path */}
              <div className="flex flex-col sm:flex-row gap-2 items-stretch sm:items-end pt-2 border-t border-[var(--color-line)]/55">
                <div className="flex-1">
                  <Select
                    label="إضافة مقرر إلى المسار"
                    value={selectedCourseByPath[p.id] ?? ''}
                    onChange={(e) => setSelectedCourseByPath((prev) => ({ ...prev, [p.id]: e.target.value }))}
                  >
                    <option value="">اختر مقررًا من ديوانك...</option>
                    {(coursesQ.data?.items ?? []).map((c) => (
                      <option key={c.id} value={c.id}>
                        {c.title}
                      </option>
                    ))}
                  </Select>
                </div>
                <Button
                  size="md"
                  variant="outline"
                  disabled={!selectedCourseByPath[p.id]}
                  onClick={() =>
                    addCourseMut.mutate({ pathId: p.id, courseId: selectedCourseByPath[p.id] })
                  }
                >
                  إضافة للمسار
                </Button>
              </div>
            </Card>
          ))}
        </div>
      )}

      <Modal
        open={open}
        onClose={() => setOpen(false)}
        title="إنشاء مسار تعليمي جديد"
        footer={
          <>
            <Button variant="ghost" onClick={() => setOpen(false)}>
              إلغاء
            </Button>
            <Button
              variant="primary"
              loading={createMut.isPending}
              disabled={!title.trim()}
              onClick={() => createMut.mutate()}
            >
              حفظ المسار
            </Button>
          </>
        }
      >
        <div className="space-y-4">
          <Input
            label="عنوان المسار التعليمي"
            required
            value={title}
            onChange={(e) => setTitle(e.target.value)}
            placeholder="مثال: مسار الفيزياء الشامل — تالتة ثانوي"
          />
          <Textarea
            label="وصف المسار"
            value={description}
            onChange={(e) => setDescription(e.target.value)}
          />
        </div>
      </Modal>
    </div>
  )
}
