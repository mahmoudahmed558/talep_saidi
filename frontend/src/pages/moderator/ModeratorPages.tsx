import { useState } from 'react'
import { Link } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import {
  Activity,
  BookOpen,
  CheckSquare,
  ClipboardList,
  FileQuestion,
  FolderKanban,
  GraduationCap,
  RefreshCw,
  ShieldCheck,
  Video,
} from 'lucide-react'
import { getArabicErrorMessage } from '@/api/http'
import { teacherContentApi } from '@/api/teacher-content-api'
import { STAFF_PERMISSION_LABELS, type StaffPermission } from '@/api/types'
import { useAuth } from '@/auth/AuthContext'
import { VideoLibraryWorkspace } from '@/components/media/VideoLibraryWorkspace'
import {
  Alert,
  Badge,
  Button,
  Card,
  ErrorState,
  PageHeader,
  SkeletonBlocks,
  StatCard,
  Tabs,
  useToast,
} from '@/components/ui'
import { SAIDI_DICTIONARY } from '@/constants/saidi-dictionary'
import { TeacherCoursesPage, TeacherPathsPage } from '@/pages/teacher/TeacherContentPages'
import { TeacherReportsPage, TeacherStudentsPage } from '@/pages/teacher/TeacherOpsPages'
import { TeacherExamsPage, TeacherQuestionsPage } from '@/pages/teacher/TeacherReviewAndExamsPages'

const ALL_SEVEN_KEYS: StaffPermission[] = [
  'CONTENT_WRITE',
  'VIDEO_UPLOAD',
  'QUESTION_WRITE',
  'EXAM_DRAFT',
  'ESSAY_GRADE',
  'STUDENTS_VIEW',
  'REPORTS_VIEW',
]

const PERMISSION_ROUTE_MAP: Record<StaffPermission, { to: string; ctaLabel: string }> = {
  CONTENT_WRITE: { to: '/moderator/content', ctaLabel: SAIDI_DICTIONARY.moderator.contentDrafts.title },
  VIDEO_UPLOAD: { to: '/moderator/videos', ctaLabel: SAIDI_DICTIONARY.moderator.videos.title },
  QUESTION_WRITE: { to: '/moderator/questions', ctaLabel: SAIDI_DICTIONARY.moderator.questions.title },
  EXAM_DRAFT: { to: '/moderator/exams', ctaLabel: SAIDI_DICTIONARY.moderator.exams.title },
  ESSAY_GRADE: { to: '/moderator/grading', ctaLabel: SAIDI_DICTIONARY.moderator.essayGrading.title },
  STUDENTS_VIEW: { to: '/moderator/students', ctaLabel: SAIDI_DICTIONARY.moderator.students.title },
  REPORTS_VIEW: { to: '/moderator/reports', ctaLabel: SAIDI_DICTIONARY.moderator.reports.title },
}

/* ==================== M-01: MODERATOR DASHBOARD («ديوان المعاون» — FE-009 / TEN-003 / BR-02) ==================== */
export function ModeratorDashboardPage() {
  const { user, hasPermission, refreshPermissions } = useAuth()
  const toast = useToast()
  const [refreshingPerms, setRefreshingPerms] = useState(false)

  const q = useQuery({
    queryKey: ['teacher-dashboard'],
    queryFn: teacherContentApi.getDashboard,
  })

  const handleRefreshPermissions = async () => {
    setRefreshingPerms(true)
    try {
      await refreshPermissions(true)
      await q.refetch()
      toast('تم تحديث مفاتيح صلاحياتك من الخادم بنجاح.', 'info')
    } finally {
      setRefreshingPerms(false)
    }
  }

  if (q.isLoading) return <SkeletonBlocks rows={4} />
  if (q.isError || !q.data) {
    return <ErrorState message={getArabicErrorMessage(q.error)} onRetry={() => q.refetch()} />
  }

  const d = q.data
  const grantedCount = ALL_SEVEN_KEYS.filter((k) => hasPermission(k)).length

  return (
    <div className="space-y-6">
      <PageHeader
        title={`${SAIDI_DICTIONARY.moderator.dashboard.title} — ${user?.fullName ?? ''}`}
        subtitle={`مرتبط بديوان: ${d.space.displayName} (${d.space.subject}) — ${SAIDI_DICTIONARY.moderator.dashboard.subtitle}`}
        actions={
          <Button
            variant="outline"
            size="sm"
            loading={refreshingPerms}
            onClick={() => void handleRefreshPermissions()}
          >
            <RefreshCw className="size-4" /> تحديث الصلاحيات
          </Button>
        }
      />

      <Alert tone="info" title="قاعدة الاعتماد والنشر (BR-02)">
        جميع مسودات الحصص واللجان التي تجهّزها تُرفع إلى صندوق اعتماد الأستاذ المالك؛ النشر والحذف النهائي مقصوران على الأستاذ المالك وحده.
      </Alert>

      {grantedCount === 0 && (
        <Alert tone="warning" title="لا توجد مفاتيح صلاحيات مفعّلة لحسابك حاليًا">
          لم يُفعّل الأستاذ المالك أيًا من مفاتيح الصلاحيات السبعة لحسابك بعد. تواصل مع الأستاذ المالك لتفعيل الصلاحيات المناسبة ثم اضغط على زر «تحديث الصلاحيات» بالأعلى.
        </Alert>
      )}

      {/* Live 7-Key Permission Matrix */}
      <Card tone="parchment" className="space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <ShieldCheck className="size-5 text-[var(--color-navy)]" />
            <h2 className="text-base sm:text-lg font-extrabold text-[var(--color-navy)]">
              مفاتيح صلاحياتك السبعة المفعّلة حاليًا ({grantedCount} / 7)
            </h2>
          </div>
        </div>

        <div className="grid gap-2.5 sm:grid-cols-2 lg:grid-cols-3">
          {ALL_SEVEN_KEYS.map((key) => {
            const granted = hasPermission(key)
            const route = PERMISSION_ROUTE_MAP[key]
            const content = (
              <div
                className={`rounded-xl border px-3.5 py-2.5 text-xs font-bold flex items-center justify-between gap-2 transition-colors ${
                  granted
                    ? 'bg-white border-[var(--color-sage)] text-[var(--color-navy)] hover:bg-[var(--color-parchment)]/40'
                    : 'bg-white/55 border-[var(--color-line)] text-[var(--color-muted)]'
                }`}
              >
                <span>{STAFF_PERMISSION_LABELS[key].label}</span>
                <Badge tone={granted ? 'success' : 'neutral'}>{granted ? 'مفعّلة' : 'غير ممنوحة'}</Badge>
              </div>
            )
            return granted ? (
              <Link key={key} to={route.to} className="block focus:outline-none">
                {content}
              </Link>
            ) : (
              <div key={key}>{content}</div>
            )
          })}
        </div>
      </Card>

      {/* Scoped Workspace Metrics */}
      <div className="grid grid-cols-2 gap-3 sm:grid-cols-3">
        <StatCard label="مسودات بانتظار اعتماد الأستاذ" value={d.counts.pendingReviewItemsTotal} accent="parchment" />
        <StatCard label="أوراق مقالية بانتظار الجرد" value={d.counts.pendingManualGradingAttempts} accent="sage" />
        <StatCard label="المقررات المسجلة بالديوان" value={d.counts.totalCourses} accent="navy" />
      </div>

      {/* Permission-Gated Quick Actions */}
      {grantedCount > 0 && (
        <div className="flex flex-wrap gap-2.5">
          {hasPermission('CONTENT_WRITE') && (
            <>
              <Link to="/moderator/content">
                <Button variant="primary" size="md">
                  <BookOpen className="size-4" /> {SAIDI_DICTIONARY.moderator.contentDrafts.title}
                </Button>
              </Link>
              <Link to="/moderator/paths">
                <Button variant="outline" size="md">
                  <FolderKanban className="size-4" /> {SAIDI_DICTIONARY.moderator.paths.title}
                </Button>
              </Link>
            </>
          )}
          {hasPermission('VIDEO_UPLOAD') && (
            <Link to="/moderator/videos">
              <Button variant="sage" size="md">
                <Video className="size-4" /> {SAIDI_DICTIONARY.moderator.videos.title}
              </Button>
            </Link>
          )}
          {hasPermission('QUESTION_WRITE') && (
            <Link to="/moderator/questions">
              <Button variant="outline" size="md">
                <FileQuestion className="size-4" /> {SAIDI_DICTIONARY.moderator.questions.title}
              </Button>
            </Link>
          )}
          {hasPermission('EXAM_DRAFT') && (
            <Link to="/moderator/exams">
              <Button variant="outline" size="md">
                <ClipboardList className="size-4" /> {SAIDI_DICTIONARY.moderator.exams.title}
              </Button>
            </Link>
          )}
          {hasPermission('ESSAY_GRADE') && (
            <Link to="/moderator/grading">
              <Button variant="sage" size="md">
                <CheckSquare className="size-4" /> {SAIDI_DICTIONARY.moderator.essayGrading.title}
              </Button>
            </Link>
          )}
          {hasPermission('STUDENTS_VIEW') && (
            <Link to="/moderator/students">
              <Button variant="outline" size="md">
                <GraduationCap className="size-4" /> {SAIDI_DICTIONARY.moderator.students.title}
              </Button>
            </Link>
          )}
          {hasPermission('REPORTS_VIEW') && (
            <Link to="/moderator/reports">
              <Button variant="outline" size="md">
                <Activity className="size-4" /> {SAIDI_DICTIONARY.moderator.reports.title}
              </Button>
            </Link>
          )}
        </div>
      )}
    </div>
  )
}

/* ==================== M-02: MODERATOR CONTENT DRAFTS («تجهيز الحصص والمسودات» — CONTENT_WRITE) ==================== */
export function ModeratorContentPage() {
  return <TeacherCoursesPage isModeratorMode />
}

/* ==================== M-02B: MODERATOR LEARNING PATHS («مسودات المسارات» — CONTENT_WRITE) ==================== */
export function ModeratorPathsPage() {
  return <TeacherPathsPage isModeratorMode />
}

/* ==================== M-02C: MODERATOR VIDEO LIBRARY & UPLOAD («مكتبة الفيديوهات والرفع» — VIDEO_UPLOAD) ==================== */
export function ModeratorVideosPage() {
  return <VideoLibraryWorkspace isModeratorMode />
}

/* ==================== M-03A: MODERATOR QUESTION BANK («خزانة الأسئلة» — QUESTION_WRITE) ==================== */
export function ModeratorQuestionsPage() {
  return <TeacherQuestionsPage isModeratorMode />
}

/* ==================== M-03B: MODERATOR EXAMS & HOMEWORKS («مسودات اللجان والتكليفات» — EXAM_DRAFT) ==================== */
export function ModeratorExamsPage() {
  return <TeacherExamsPage isModeratorMode />
}

/* ==================== M-03: LEGACY COMBINED ASSESSMENTS ROUTE (Backwards-Compatible Alias) ==================== */
export function ModeratorAssessmentsPage() {
  const { hasPermission } = useAuth()
  const canQuestions = hasPermission('QUESTION_WRITE')
  const canExams = hasPermission('EXAM_DRAFT')
  const [tab, setTab] = useState<'questions' | 'exams'>(canQuestions ? 'questions' : 'exams')

  if (!canQuestions && !canExams) {
    return (
      <div className="space-y-4">
        <PageHeader
          title={SAIDI_DICTIONARY.moderator.assessmentDrafts.title}
          subtitle={SAIDI_DICTIONARY.moderator.assessmentDrafts.subtitle}
        />
        <Alert tone="warning" title="لا توجد صلاحية مفعّلة لهذا القسم">
          يتطلب الدخول هنا تفعيل صلاحية <strong>خزانة الأسئلة (QUESTION_WRITE)</strong> أو{' '}
          <strong>تجهيز مسودات اللجان (EXAM_DRAFT)</strong>.
        </Alert>
      </div>
    )
  }

  return (
    <div className="space-y-6">
      <PageHeader
        title={SAIDI_DICTIONARY.moderator.assessmentDrafts.title}
        subtitle={SAIDI_DICTIONARY.moderator.assessmentDrafts.subtitle}
        breadcrumbs={[
          { label: SAIDI_DICTIONARY.moderator.dashboard.title, to: '/moderator/dashboard' },
          { label: SAIDI_DICTIONARY.moderator.assessmentDrafts.breadcrumbLabel },
        ]}
      />

      {canQuestions && canExams && (
        <Tabs
          active={tab}
          onChange={setTab}
          tabs={[
            { key: 'questions', label: SAIDI_DICTIONARY.teacher.questionBank.title },
            { key: 'exams', label: 'مسودات اللجان والتكليفات' },
          ]}
        />
      )}

      {tab === 'questions' && canQuestions ? (
        <TeacherQuestionsPage isModeratorMode />
      ) : (
        <TeacherExamsPage isModeratorMode />
      )}
    </div>
  )
}

/* ==================== M-05: MODERATOR STUDENTS ROSTER (Read-Only — STUDENTS_VIEW) ==================== */
export function ModeratorStudentsPage() {
  return <TeacherStudentsPage isModeratorMode />
}

/* ==================== M-06: MODERATOR REPORTS & ANALYTICS (Read-Only — REPORTS_VIEW) ==================== */
export function ModeratorReportsPage() {
  return <TeacherReportsPage isModeratorMode />
}
