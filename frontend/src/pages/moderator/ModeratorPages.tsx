import { useState } from 'react'
import { Link } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import { BookOpen, CheckSquare, ClipboardList, ShieldCheck } from 'lucide-react'
import { getArabicErrorMessage } from '@/api/http'
import { teacherContentApi } from '@/api/teacher-content-api'
import { STAFF_PERMISSION_LABELS, type StaffPermission } from '@/api/types'
import { useAuth } from '@/auth/AuthContext'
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
} from '@/components/ui'
import { SAIDI_DICTIONARY } from '@/constants/saidi-dictionary'
import { TeacherCoursesPage } from '@/pages/teacher/TeacherContentPages'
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

/* ==================== M-01: MODERATOR DASHBOARD («ديوان المعاون» — FE-009 / TEN-003 / BR-02) ==================== */
export function ModeratorDashboardPage() {
  const { user, hasPermission } = useAuth()
  const q = useQuery({
    queryKey: ['teacher-dashboard'],
    queryFn: teacherContentApi.getDashboard,
  })

  if (q.isLoading) return <SkeletonBlocks rows={4} />
  if (q.isError || !q.data) {
    return <ErrorState message={getArabicErrorMessage(q.error)} onRetry={() => q.refetch()} />
  }

  const d = q.data

  return (
    <div className="space-y-6">
      <PageHeader
        title={`${SAIDI_DICTIONARY.moderator.dashboard.title} — ${user?.fullName ?? ''}`}
        subtitle={`مرتبط بديوان: ${d.space.displayName} (${d.space.subject}) — ${SAIDI_DICTIONARY.moderator.dashboard.subtitle}`}
      />

      <Alert tone="info" title="قاعدة الاعتماد والنشر (BR-02)">
        جميع مسودات الحصص واللجان التي تجهّزها تُرفع إلى صندوق اعتماد الأستاذ المالك؛ النشر والحذف النهائي مقصوران على الأستاذ المالك وحده.
      </Alert>

      {/* Live 7-Key Permission Matrix */}
      <Card tone="parchment" className="space-y-3">
        <div className="flex items-center gap-2">
          <ShieldCheck className="size-5 text-[var(--color-navy)]" />
          <h2 className="text-base sm:text-lg font-extrabold text-[var(--color-navy)]">
            مفاتيح صلاحياتك السبعة المفعّلة حاليًا
          </h2>
        </div>

        <div className="grid gap-2.5 sm:grid-cols-2 lg:grid-cols-3">
          {ALL_SEVEN_KEYS.map((key) => {
            const granted = hasPermission(key)
            return (
              <div
                key={key}
                className={`rounded-xl border px-3.5 py-2.5 text-xs font-bold flex items-center justify-between gap-2 ${
                  granted
                    ? 'bg-white border-[var(--color-sage)] text-[var(--color-navy)]'
                    : 'bg-white/55 border-[var(--color-line)] text-[var(--color-muted)]'
                }`}
              >
                <span>{STAFF_PERMISSION_LABELS[key].label}</span>
                <Badge tone={granted ? 'success' : 'neutral'}>{granted ? 'مفعّلة' : 'غير ممنوحة'}</Badge>
              </div>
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
      <div className="flex flex-wrap gap-2.5">
        {(hasPermission('CONTENT_WRITE') || hasPermission('VIDEO_UPLOAD')) && (
          <Link to="/moderator/content">
            <Button variant="primary" size="md">
              <BookOpen className="size-4" /> {SAIDI_DICTIONARY.moderator.contentDrafts.title}
            </Button>
          </Link>
        )}
        {(hasPermission('QUESTION_WRITE') || hasPermission('EXAM_DRAFT')) && (
          <Link to="/moderator/assessments">
            <Button variant="outline" size="md">
              <ClipboardList className="size-4" /> {SAIDI_DICTIONARY.moderator.assessmentDrafts.title}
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
      </div>
    </div>
  )
}

/* ==================== M-02: MODERATOR CONTENT DRAFTS («تجهيز الحصص والمسودات» — FE-009) ==================== */
export function ModeratorContentPage() {
  return <TeacherCoursesPage isModeratorMode />
}

/* ==================== M-03: MODERATOR QUESTION BANK & EXAM DRAFTS («تجهيز الأسئلة واللجان» — FE-009) ==================== */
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
