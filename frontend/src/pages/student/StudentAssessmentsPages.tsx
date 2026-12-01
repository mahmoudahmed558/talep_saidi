import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { Link, useParams, useSearchParams } from 'react-router-dom'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Award,
  CheckCircle2,
  ClipboardList,
  Clock,
  FileText,
  Play,
  RotateCcw,
  Send,
  XCircle,
} from 'lucide-react'
import { ApiClientError, getArabicErrorMessage } from '@/api/http'
import {
  buildAutosavePayloadItems,
  hydrateDraftAnswers,
  isLocalAnswerPopulated,
  QUESTION_TYPE_LABELS,
  studentAssessmentsApi,
  type LocalAnswerValue,
  type QuestionType,
  type StudentExamAttemptDto,
  type StudentExamAttemptSummaryDto,
  type StudentExamResultDto,
} from '@/api/student-assessments-api'
import {
  ANSWER_REVEAL_POLICY_LABELS,
  EXAM_RESULT_POLICY_LABELS,
  SCORE_AGGREGATION_POLICY_LABELS,
  studentLearningApi,
  type AnswerRevealPolicy,
  type ExamResultPolicy,
  type RecentAttemptResultCardDto,
  type ScoreAggregationPolicy,
} from '@/api/student-learning-api'
import {
  Alert,
  Badge,
  Button,
  Card,
  EmptyState,
  ErrorState,
  Modal,
  PageHeader,
  SkeletonBlocks,
  StatCard,
  Tabs,
  Textarea,
  useToast,
} from '@/components/ui'
import { SAIDI_DICTIONARY } from '@/constants/saidi-dictionary'
import { cn, formatDate, formatNumber } from '@/lib/format'
import { resolveMediaUrl } from '@/lib/media'

function renderAttemptResultBadge(attempt: RecentAttemptResultCardDto) {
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
  return <Badge tone="info">محجوبة وفق سياسة اللجنة</Badge>
}

interface GroupedAssessmentAttempts {
  examId: string
  examTitle: string
  kind: 'EXAM' | 'HOMEWORK'
  courseId: string
  courseTitle: string
  totalMarks: number
  maxAttempts?: number
  scoreAggregationPolicy: ScoreAggregationPolicy
  officialAttempt: RecentAttemptResultCardDto
  attempts: RecentAttemptResultCardDto[]
}

/**
 * Groups flat recent attempts by `examId` and selects the canonical official attempt
 * matching backend `ScoreAggregationPolicy` (`FIRST_ATTEMPT` / `HIGHEST_SCORE` / `LATEST_ATTEMPT`).
 */
function groupAttemptsByAssessment(items: RecentAttemptResultCardDto[]): GroupedAssessmentAttempts[] {
  const map = new Map<string, RecentAttemptResultCardDto[]>()
  for (const item of items) {
    const list = map.get(item.examId) ?? []
    list.push(item)
    map.set(item.examId, list)
  }

  const groups: GroupedAssessmentAttempts[] = []
  for (const [examId, list] of map.entries()) {
    const ordered = list.slice().sort((a, b) => a.attemptNo - b.attemptNo)
    const sample = ordered[ordered.length - 1]
    const policy = (sample.scoreAggregationPolicy as ScoreAggregationPolicy | undefined) ??
      (sample.kind === 'EXAM' ? 'FIRST_ATTEMPT' : 'HIGHEST_SCORE')

    const graded = ordered.filter((a) => a.status === 'GRADED')
    const pool = graded.length > 0 ? graded : ordered
    let officialAttempt = pool[pool.length - 1]

    if (policy === 'FIRST_ATTEMPT') {
      officialAttempt = pool[0]
    } else if (policy === 'HIGHEST_SCORE') {
      officialAttempt = pool.reduce((best, cur) => {
        const bestScore = best.finalScore ?? -1
        const curScore = cur.finalScore ?? -1
        if (curScore > bestScore) return cur
        if (curScore === bestScore && cur.attemptNo > best.attemptNo) return cur
        return best
      }, pool[0])
    } else {
      officialAttempt = pool[pool.length - 1]
    }

    groups.push({
      examId,
      examTitle: sample.examTitle,
      kind: sample.kind,
      courseId: sample.courseId,
      courseTitle: sample.courseTitle,
      totalMarks: sample.totalMarks,
      maxAttempts: sample.maxAttempts,
      scoreAggregationPolicy: policy,
      officialAttempt,
      attempts: ordered,
    })
  }

  return groups
}

/* ==================== S-05B: STUDENT EXAM CENTER («بندر الامتحانات» — /student/exams) ==================== */
export function StudentExamCenterPage() {
  const [tab, setTab] = useState<'open' | 'upcoming' | 'recent'>('open')
  const q = useQuery({
    queryKey: ['student-dashboard'],
    queryFn: () => studentLearningApi.getDashboard(50),
  })

  if (q.isLoading) return <SkeletonBlocks rows={4} />
  if (q.isError || !q.data) {
    return <ErrorState message={getArabicErrorMessage(q.error)} onRetry={() => q.refetch()} />
  }

  const d = q.data

  return (
    <div className="space-y-6">
      <PageHeader
        title={SAIDI_DICTIONARY.student.examCenter.title}
        subtitle={SAIDI_DICTIONARY.student.examCenter.subtitle}
        breadcrumbs={[
          { label: SAIDI_DICTIONARY.student.dashboard.title, to: '/student/dashboard' },
          { label: SAIDI_DICTIONARY.student.examCenter.breadcrumbLabel },
        ]}
        actions={
          <Link to="/student/results">
            <Button variant="outline" size="sm">
              <Award className="size-4" /> {SAIDI_DICTIONARY.student.results.title}
            </Button>
          </Link>
        }
      />

      <Tabs
        active={tab}
        onChange={setTab}
        tabs={[
          { key: 'open', label: 'متاحة الآن للأداء', badge: d.availableAssessments.length },
          { key: 'upcoming', label: 'لجان قادمة', badge: d.upcomingExams.length },
          { key: 'recent', label: 'محاولاتي الأخيرة', badge: d.recentAttempts.length },
        ]}
      />

      {tab === 'open' &&
        (d.availableAssessments.length === 0 ? (
          <EmptyState
            title="لا توجد لجان أو تكليفات مفتوحة في هذه اللحظة"
            description="تابع مواعيد اللجان القادمة أو راجع حصصك في مجلس المادة للاستعداد للامتحان القادم."
            action={
              <Link to="/student/courses">
                <Button variant="primary" size="sm">
                  العودة إلى {SAIDI_DICTIONARY.student.myCourses.title}
                </Button>
              </Link>
            }
          />
        ) : (
          <div className="grid gap-4 md:grid-cols-2">
            {d.availableAssessments.map((ex) => {
              const targetUrl =
                ex.kind === 'HOMEWORK'
                  ? `/student/courses/${ex.courseId}/homeworks/${ex.examId}`
                  : `/student/courses/${ex.courseId}/exams/${ex.examId}/attempt`
              const btnLabel =
                ex.kind === 'HOMEWORK'
                  ? 'فتح دفتر التكليفات'
                  : ex.activeAttemptId
                    ? 'استكمال المحاولة الجارية'
                    : 'دخول ورقة الامتحان'

              return (
                <Card key={ex.examId} className="flex flex-col justify-between gap-4">
                  <div className="space-y-2.5">
                    <div className="flex items-start justify-between gap-2">
                      <div className="min-w-0">
                        <h2 className="text-base sm:text-lg font-extrabold text-[var(--color-navy)]">
                          {ex.title}
                        </h2>
                        <p className="text-xs font-semibold text-[var(--color-muted)]">{ex.courseTitle}</p>
                      </div>
                      <Badge tone={ex.kind === 'HOMEWORK' ? 'sage' : 'success'} className="shrink-0">
                        {ex.kind === 'HOMEWORK' ? 'تكليف تطبيقي' : 'لجنة مفتوحة'}
                      </Badge>
                    </div>

                    <div className="flex flex-wrap gap-3 text-xs text-[var(--color-muted)]">
                      {ex.durationMin ? (
                        <span className="inline-flex items-center gap-1">
                          <Clock className="size-3.5" /> المدة: {formatNumber(ex.durationMin)} دقيقة
                        </span>
                      ) : null}
                      <span>الدرجة الكلية: {formatNumber(ex.totalMarks)}</span>
                      <span>
                        المحاولات: {formatNumber(ex.attemptsUsed)} / {formatNumber(ex.maxAttempts)}
                      </span>
                    </div>

                    {ex.endsAt && (
                      <p className="text-xs text-[var(--color-warning)] font-bold">
                        تُغلق اللجنة: {formatDate(ex.endsAt, true)}
                      </p>
                    )}
                  </div>

                  <div className="pt-2 border-t border-[var(--color-line)]/55 flex justify-end">
                    <Link to={targetUrl} className="w-full sm:w-auto">
                      <Button variant="primary" size="sm" className="w-full sm:w-auto">
                        {ex.kind === 'HOMEWORK' ? (
                          <FileText className="size-4" />
                        ) : (
                          <Play className="size-4" />
                        )}
                        <span>{btnLabel}</span>
                      </Button>
                    </Link>
                  </div>
                </Card>
              )
            })}
          </div>
        ))}

      {tab === 'upcoming' &&
        (d.upcomingExams.length === 0 ? (
          <EmptyState title="لا توجد امتحانات مجدولة قادمة حاليًا" />
        ) : (
          <div className="space-y-3">
            {d.upcomingExams.map((ex) => (
              <Card
                key={ex.examId}
                tone="parchment"
                className="flex flex-col sm:flex-row sm:items-center justify-between gap-3"
              >
                <div className="space-y-1">
                  <div className="flex flex-wrap items-center gap-2">
                    <ClipboardList className="size-4 text-[var(--color-navy)]" />
                    <h2 className="font-extrabold text-[var(--color-navy)]">{ex.title}</h2>
                    <Badge tone="warning">قادم</Badge>
                  </div>
                  <p className="text-xs text-[var(--color-muted)]">
                    {ex.courseTitle} • الدرجة: {formatNumber(ex.totalMarks)}
                    {ex.durationMin ? ` • المدة: ${formatNumber(ex.durationMin)} دقيقة` : ''}
                  </p>
                </div>
                <div className="text-xs font-bold text-[var(--color-navy)]">
                  يبدأ في: {formatDate(ex.startsAt, true)}
                </div>
              </Card>
            ))}
          </div>
        ))}

      {tab === 'recent' &&
        (d.recentAttempts.length === 0 ? (
          <EmptyState title="لم تسلم أي محاولة امتحان أو تكليف بعد" />
        ) : (
          <div className="space-y-3">
            {groupAttemptsByAssessment(d.recentAttempts).map((group) => (
              <Card key={group.examId} className="space-y-3">
                <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
                  <div className="space-y-1">
                    <div className="flex flex-wrap items-center gap-2">
                      <h2 className="font-extrabold text-[var(--color-navy)]">{group.examTitle}</h2>
                      <Badge tone={group.kind === 'HOMEWORK' ? 'sage' : 'info'}>
                        {group.kind === 'HOMEWORK' ? 'واجب حصة' : 'لجنة امتحان'}
                      </Badge>
                      {renderAttemptResultBadge(group.officialAttempt)}
                    </div>
                    <p className="text-xs text-[var(--color-muted)]">
                      {group.courseTitle} • المحاولات المسلمة: {formatNumber(group.attempts.length)}
                      {group.maxAttempts ? ` / ${formatNumber(group.maxAttempts)}` : ''} •{' '}
                      الدرجة الرسمية: {SCORE_AGGREGATION_POLICY_LABELS[group.scoreAggregationPolicy]}
                    </p>
                  </div>
                  <Link
                    to={`/student/results/${group.officialAttempt.attemptId}?courseId=${group.courseId}&examId=${group.examId}`}
                  >
                    <Button size="sm" variant="outline">
                      عرض كشف الدرجة الرسمية
                    </Button>
                  </Link>
                </div>

                {group.attempts.length > 1 && (
                  <div className="flex flex-wrap gap-2 border-t border-[var(--color-line)]/50 pt-2">
                    {group.attempts.map((a) => (
                      <Link
                        key={a.attemptId}
                        to={`/student/results/${a.attemptId}?courseId=${a.courseId}&examId=${a.examId}`}
                        className="inline-flex items-center gap-1.5 rounded-lg border border-[var(--color-line)] bg-[var(--color-surface-warm)] px-2.5 py-1 text-xs font-bold text-[var(--color-navy)] hover:bg-[var(--color-parchment)]"
                      >
                        <span>محاولة {formatNumber(a.attemptNo)}</span>
                        {a.scoreReleased && a.finalScore !== null && a.finalScore !== undefined && (
                          <span className="text-[var(--color-sage-dark)]">
                            ({formatNumber(a.finalScore)})
                          </span>
                        )}
                        {a.attemptId === group.officialAttempt.attemptId && (
                          <Badge tone="success">الرسمية</Badge>
                        )}
                      </Link>
                    ))}
                  </div>
                )}
              </Card>
            ))}
          </div>
        ))}
    </div>
  )
}

/* ==================== S-05: HOMEWORK VIEW («دفتر التكليفات» — FE-006 / D-008) ==================== */
export function HomeworkPage() {
  const { courseId = '', homeworkId = '' } = useParams()
  const qc = useQueryClient()
  const toast = useToast()

  const [attempt, setAttempt] = useState<StudentExamAttemptDto | null>(null)
  const [result, setResult] = useState<StudentExamResultDto | null>(null)
  const [attemptHistory, setAttemptHistory] = useState<StudentExamAttemptSummaryDto[]>([])
  const [maxAllowedAttempts, setMaxAllowedAttempts] = useState<number>(1)
  const [answers, setAnswers] = useState<Record<number, LocalAnswerValue>>({})
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [confirmOpen, setConfirmOpen] = useState(false)
  const [submitting, setSubmitting] = useState(false)
  const [canRetry, setCanRetry] = useState(false)

  const seqRef = useRef(1)

  const questionTypesById = useMemo(() => {
    const map = new Map<number, QuestionType>()
    attempt?.questions.forEach((q) => map.set(q.id, q.type))
    return map
  }, [attempt?.questions])

  const viewSpecificAttemptResult = async (attemptId: string) => {
    try {
      const res = await studentAssessmentsApi.getAttemptResult(courseId, homeworkId, attemptId)
      setResult(res)
    } catch (err) {
      toast(getArabicErrorMessage(err), 'danger')
    }
  }

  const loadHomework = useCallback(
    async (forceNewAttempt = false) => {
      if (!courseId || !homeworkId) return
      setLoading(true)
      setError(null)
      try {
        if (!forceNewAttempt) {
          const existing = await studentAssessmentsApi.listAttempts(courseId, homeworkId)
          const sortedHistory = existing.slice().sort((a, b) => a.attemptNo - b.attemptNo)
          setAttemptHistory(sortedHistory)
          const active = sortedHistory.find((a) => a.status === 'IN_PROGRESS')
          if (active) {
            const full = await studentAssessmentsApi.getAttempt(courseId, homeworkId, active.attemptId)
            const { answers: hydrated, maxSeq } = hydrateDraftAnswers(full.answersDraft)
            seqRef.current = maxSeq + 1
            setAttempt(full)
            setMaxAllowedAttempts(full.maxAttempts)
            setAnswers(hydrated)
            setResult(null)
            return
          }

          if (sortedHistory.length > 0) {
            const latest = sortedHistory[sortedHistory.length - 1]
            let maxAttempts = sortedHistory.length
            try {
              const entry = await studentAssessmentsApi.enterAssessment(courseId, homeworkId)
              maxAttempts = entry.maxAttempts
            } catch {
              // Window might be closed while results remain reviewable
            }
            const res = await studentAssessmentsApi.getAttemptResult(courseId, homeworkId, latest.attemptId)
            setResult(res)
            setAttempt(null)
            setMaxAllowedAttempts(maxAttempts)
            setCanRetry(sortedHistory.length < maxAttempts)
            return
          }
        }

        const key = `hw-${courseId}-${homeworkId}-${Date.now()}`
        const started = await studentAssessmentsApi.startAttempt(courseId, homeworkId, key)
        const { answers: hydrated, maxSeq } = hydrateDraftAnswers(started.answersDraft)
        seqRef.current = maxSeq + 1
        setAttempt(started)
        setMaxAllowedAttempts(started.maxAttempts)
        setAnswers(hydrated)
        setResult(null)
      } catch (err) {
        setError(getArabicErrorMessage(err))
      } finally {
        setLoading(false)
      }
    },
    [courseId, homeworkId],
  )

  useEffect(() => {
    void loadHomework(false)
  }, [loadHomework])

  const updateAnswer = (qId: number, val: Omit<LocalAnswerValue, 'clientSeq'>) => {
    const stamped: LocalAnswerValue = { ...val, clientSeq: seqRef.current++ }
    setAnswers((prev) => ({ ...prev, [qId]: stamped }))
  }

  const handleSubmit = async () => {
    if (!attempt || submitting) return
    setSubmitting(true)
    try {
      const finalItems = buildAutosavePayloadItems(answers, questionTypesById)
      const submitted = await studentAssessmentsApi.submitAttempt(
        courseId,
        homeworkId,
        attempt.attemptId,
        finalItems,
      )
      setConfirmOpen(false)
      const res = await studentAssessmentsApi.getAttemptResult(courseId, homeworkId, submitted.attemptId)
      const updatedHistory = await studentAssessmentsApi.listAttempts(courseId, homeworkId).catch(() => [])
      setAttemptHistory(updatedHistory.slice().sort((a, b) => a.attemptNo - b.attemptNo))
      setResult(res)
      setAttempt(null)
      setMaxAllowedAttempts(attempt.maxAttempts)
      setCanRetry(submitted.attemptNo < attempt.maxAttempts)
      toast('تم تسليم التكليف بنجاح وتحديث سجل محاولاتك.', 'success')
      void qc.invalidateQueries({ queryKey: ['student-dashboard'] })
    } catch (err) {
      toast(getArabicErrorMessage(err), 'danger')
    } finally {
      setSubmitting(false)
    }
  }

  if (loading) return <SkeletonBlocks rows={3} />
  if (error) return <ErrorState message={error} onRetry={() => void loadHomework(false)} />

  // Show graded homework result + model answers & explanations (D-008)
  if (result) {
    return (
      <div className="mx-auto max-w-4xl space-y-6">
        <PageHeader
          title={`${SAIDI_DICTIONARY.student.homeworkView.title}: ${result.title}`}
          subtitle={SAIDI_DICTIONARY.student.homeworkView.subtitle}
          breadcrumbs={[
            { label: SAIDI_DICTIONARY.student.myCourses.title, to: '/student/courses' },
            { label: SAIDI_DICTIONARY.student.courseSyllabus.title, to: `/student/courses/${courseId}` },
            { label: result.title },
          ]}
          actions={
            canRetry ? (
              <Button variant="sage" size="sm" onClick={() => void loadHomework(true)}>
                <RotateCcw className="size-4" /> محاولة تدريبية جديدة
              </Button>
            ) : undefined
          }
        />

        {/* Grouped Attempt History Bar & Policy Badges */}
        <Card tone="parchment" className="space-y-2.5">
          <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
            <div className="flex flex-wrap items-center gap-1.5">
              <Badge tone="neutral">
                المحاولات المستخدمة: {formatNumber(Math.max(attemptHistory.length, result.attemptNo))} /{' '}
                {formatNumber(Math.max(maxAllowedAttempts, result.attemptNo))}
              </Badge>
              {result.scoreAggregationPolicy && (
                <Badge tone="info">
                  الدرجة الرسمية: {SCORE_AGGREGATION_POLICY_LABELS[result.scoreAggregationPolicy]}
                </Badge>
              )}
              {result.answerRevealPolicy && (
                <Badge tone="neutral">
                  نموذج الإجابة: {ANSWER_REVEAL_POLICY_LABELS[result.answerRevealPolicy]}
                </Badge>
              )}
            </div>
          </div>

          {attemptHistory.length > 1 && (
            <div className="flex flex-wrap items-center gap-2 pt-1 border-t border-[var(--color-line)]/60">
              <span className="text-xs font-extrabold text-[var(--color-navy)]">سجل محاولاتك:</span>
              {attemptHistory.map((h) => (
                <Button
                  key={h.attemptId}
                  size="sm"
                  variant={h.attemptId === result.attemptId ? 'primary' : 'outline'}
                  onClick={() => void viewSpecificAttemptResult(h.attemptId)}
                >
                  محاولة {formatNumber(h.attemptNo)}
                  {h.finalScore !== null ? ` (${formatNumber(h.finalScore)})` : ''}
                </Button>
              ))}
            </div>
          )}
        </Card>

        {result.resultsAvailable && result.finalScore !== null ? (
          <Alert
            tone="success"
            title={`نتيجة التكليف: ${formatNumber(result.finalScore)} من ${formatNumber(result.totalMarks)} (المحاولة #${formatNumber(result.attemptNo)})`}
          >
            {result.solutionsAvailable
              ? 'تم حفظ تسليمك وإتاحة الإجابات النموذجية والشرح التربوي وفق سياسة الواجب.'
              : 'تم رصد درجتك بنجاح — يظل نموذج الإجابة والشرح محجوبًا وفق سياسة كشف الحلول حتى استنفاد المحاولات أو إغلاق الواجب.'}
          </Alert>
        ) : (
          <Alert tone="info" title="تم استلام تسليمك بنجاح">
            {result.message || 'بانتظار مراجعة الأسئلة المقالية أو إعلان النتيجة من أستاذ المادة.'}
          </Alert>
        )}

        <QuestionResultsList result={result} />
      </div>
    )
  }

  if (!attempt) return null

  const answeredCount = attempt.questions.filter((q) => isLocalAnswerPopulated(answers[q.id])).length

  return (
    <div className="mx-auto max-w-4xl space-y-6">
      <PageHeader
        title={`${SAIDI_DICTIONARY.student.homeworkView.title}: ${attempt.title}`}
        subtitle={`محاولة ${formatNumber(attempt.attemptNo)} من ${formatNumber(attempt.maxAttempts)} — ${SAIDI_DICTIONARY.student.homeworkView.subtitle}`}
        breadcrumbs={[
          { label: SAIDI_DICTIONARY.student.myCourses.title, to: '/student/courses' },
          { label: SAIDI_DICTIONARY.student.courseSyllabus.title, to: `/student/courses/${courseId}` },
          { label: attempt.title },
        ]}
      />

      <div className="space-y-4">
        {attempt.questions.map((qn, idx) => {
          const picked = answers[qn.id]?.selectedOptionIds ?? []
          return (
            <Card key={qn.id} className="space-y-3">
              <div className="flex flex-wrap items-start justify-between gap-2">
                <h2 className="font-extrabold text-[var(--color-navy)] leading-relaxed">
                  س{formatNumber(idx + 1)}: {qn.text}
                </h2>
                <Badge tone="neutral">
                  {QUESTION_TYPE_LABELS[qn.type]} • {formatNumber(qn.marks)} درجة
                </Badge>
              </div>

              {resolveMediaUrl(qn.imageKey) && (
                <img
                  src={resolveMediaUrl(qn.imageKey)!}
                  alt="صورة توضيحية للسؤال"
                  className="max-h-60 rounded-xl border border-[var(--color-line)] object-contain"
                />
              )}

              {qn.type === 'ESSAY' ? (
                <Textarea
                  label="إجابتك المقالية"
                  value={answers[qn.id]?.answerText ?? ''}
                  onChange={(e) => updateAnswer(qn.id, { answerText: e.target.value })}
                  placeholder="اكتب خطوات الحل والشرح بوضوح..."
                />
              ) : (
                <div className="space-y-2">
                  {qn.options.map((opt) => {
                    const checked = picked.includes(opt.id)
                    return (
                      <label
                        key={opt.id}
                        className={cn(
                          'min-h-11 flex items-center gap-3 rounded-xl border p-3 cursor-pointer text-sm font-semibold transition-colors',
                          checked
                            ? 'border-[var(--color-royal)] bg-[var(--color-info-bg)]/45 text-[var(--color-navy)]'
                            : 'border-[var(--color-line)] bg-white hover:bg-[var(--color-parchment)]/30',
                        )}
                      >
                        <input
                          type={qn.type === 'MCQ_MULTI' ? 'checkbox' : 'radio'}
                          name={`hw-q-${qn.id}`}
                          checked={checked}
                          onChange={() => {
                            const nextIds =
                              qn.type === 'MCQ_MULTI'
                                ? checked
                                  ? picked.filter((x) => x !== opt.id)
                                  : [...picked, opt.id]
                                : [opt.id]
                            updateAnswer(qn.id, { selectedOptionIds: nextIds })
                          }}
                        />
                        <span>{opt.text}</span>
                      </label>
                    )
                  })}
                </div>
              )}
            </Card>
          )
        })}
      </div>

      <div className="flex justify-end">
        <Button size="lg" variant="primary" onClick={() => setConfirmOpen(true)}>
          <Send className="size-4" /> تسليم التكليف الآن ({formatNumber(answeredCount)} /{' '}
          {formatNumber(attempt.questions.length)})
        </Button>
      </div>

      <Modal
        open={confirmOpen}
        onClose={() => setConfirmOpen(false)}
        title="تأكيد تسليم دفتر التكليفات"
        footer={
          <>
            <Button variant="ghost" onClick={() => setConfirmOpen(false)}>
              مراجعة الإجابات
            </Button>
            <Button variant="primary" loading={submitting} onClick={() => void handleSubmit()}>
              تأكيد التسليم النهائي
            </Button>
          </>
        }
      >
        <p className="text-sm">
          أجبت على <strong>{formatNumber(answeredCount)}</strong> من إجمالي{' '}
          <strong>{formatNumber(attempt.questions.length)}</strong> أسئلة. بعد التسليم ستظهر الدرجة والشرح
          النموذجي المسموح به فورًا.
        </p>
      </Modal>
    </div>
  )
}

/* ==================== S-07: RESULTS LIST & ATTEMPT REVIEW («كشف الدرجات» — FE-011 / ASM-014) ==================== */
export function ResultsListPage() {
  const [kindTab, setKindTab] = useState<'ALL' | 'EXAM' | 'HOMEWORK'>('ALL')
  const q = useQuery({
    queryKey: ['student-dashboard'],
    queryFn: () => studentLearningApi.getDashboard(50),
  })

  const grouped = useMemo(() => {
    const items = q.data?.recentAttempts ?? []
    const scoped = kindTab === 'ALL' ? items : items.filter((item) => item.kind === kindTab)
    return groupAttemptsByAssessment(scoped)
  }, [q.data?.recentAttempts, kindTab])

  const allGroupsCount = useMemo(
    () => groupAttemptsByAssessment(q.data?.recentAttempts ?? []).length,
    [q.data?.recentAttempts],
  )

  return (
    <div className="space-y-6">
      <PageHeader
        title={SAIDI_DICTIONARY.student.results.title}
        subtitle={SAIDI_DICTIONARY.student.results.subtitle}
        breadcrumbs={[
          { label: SAIDI_DICTIONARY.student.dashboard.title, to: '/student/dashboard' },
          { label: SAIDI_DICTIONARY.student.results.breadcrumbLabel },
        ]}
      />

      <Tabs
        active={kindTab}
        onChange={setKindTab}
        tabs={[
          { key: 'ALL', label: 'كل التقييمات', badge: allGroupsCount },
          { key: 'EXAM', label: 'لجان الامتحانات' },
          { key: 'HOMEWORK', label: 'واجبات الحصص' },
        ]}
      />

      {q.isLoading ? (
        <SkeletonBlocks rows={3} />
      ) : q.isError ? (
        <ErrorState message={getArabicErrorMessage(q.error)} onRetry={() => q.refetch()} />
      ) : grouped.length === 0 ? (
        <EmptyState
          title="لا توجد محاولات مسجلة في هذا القسم بعد"
          description="بعد تسليم أي امتحان أو تكليف ستظهر نتيجتك وملاحظات أستاذك هنا مباشرة."
          action={
            <Link to="/student/exams">
              <Button size="sm" variant="primary">
                الانتقال إلى {SAIDI_DICTIONARY.student.examCenter.title}
              </Button>
            </Link>
          }
        />
      ) : (
        <div className="space-y-3">
          {grouped.map((group) => {
            const official = group.officialAttempt
            return (
              <Card key={group.examId} className="space-y-3">
                <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
                  <div className="space-y-1 min-w-0">
                    <div className="flex flex-wrap items-center gap-2">
                      <Award className="size-5 text-[var(--color-sage)] shrink-0" />
                      <h2 className="font-extrabold text-[var(--color-navy)]">{group.examTitle}</h2>
                      <Badge tone={group.kind === 'HOMEWORK' ? 'sage' : 'info'}>
                        {group.kind === 'HOMEWORK' ? 'واجب حصة' : 'لجنة امتحان'}
                      </Badge>
                      {renderAttemptResultBadge(official)}
                    </div>
                    <p className="text-xs text-[var(--color-muted)]">
                      {group.courseTitle} • المحاولات: {formatNumber(group.attempts.length)}
                      {group.maxAttempts ? ` / ${formatNumber(group.maxAttempts)}` : ''} •{' '}
                      الدرجة الرسمية: {SCORE_AGGREGATION_POLICY_LABELS[group.scoreAggregationPolicy]} • آخر تسليم:{' '}
                      {formatDate(group.attempts[group.attempts.length - 1].submittedAt, true)}
                    </p>
                  </div>

                  <div className="flex items-center justify-between sm:justify-end gap-3 shrink-0">
                    {official.scoreReleased && official.finalScore !== null && official.finalScore !== undefined && (
                      <div className="text-left">
                        <span className="block text-[11px] font-bold text-[var(--color-muted)]">الدرجة الرسمية</span>
                        <span className="text-xl font-extrabold text-[var(--color-navy)]">
                          {formatNumber(official.finalScore)} / {formatNumber(group.totalMarks)}
                        </span>
                      </div>
                    )}
                    <Link
                      to={`/student/results/${official.attemptId}?courseId=${group.courseId}&examId=${group.examId}`}
                    >
                      <Button size="sm" variant="outline">
                        مراجعة المحاولة الرسمية
                      </Button>
                    </Link>
                  </div>
                </div>

                {group.attempts.length > 1 && (
                  <div className="border-t border-[var(--color-line)]/55 pt-2.5 space-y-1.5">
                    <p className="text-xs font-extrabold text-[var(--color-navy)]">
                      تفاصيل جميع محاولاتك ({formatNumber(group.attempts.length)}):
                    </p>
                    <div className="flex flex-wrap gap-2">
                      {group.attempts.map((a) => (
                        <Link
                          key={a.attemptId}
                          to={`/student/results/${a.attemptId}?courseId=${a.courseId}&examId=${a.examId}`}
                          className="inline-flex items-center gap-1.5 rounded-xl border border-[var(--color-line)] bg-[var(--color-surface-warm)] px-3 py-1.5 text-xs font-bold text-[var(--color-navy)] hover:bg-[var(--color-parchment)]"
                        >
                          <span>محاولة {formatNumber(a.attemptNo)}</span>
                          <span>•</span>
                          <span>
                            {a.scoreReleased && a.finalScore !== null && a.finalScore !== undefined
                              ? `${formatNumber(a.finalScore)} / ${formatNumber(a.totalMarks)}`
                              : a.status === 'PENDING_MANUAL'
                                ? 'مقالي معلق'
                                : 'محجوبة'}
                          </span>
                          {a.attemptId === official.attemptId && <Badge tone="success">الرسمية</Badge>}
                        </Link>
                      ))}
                    </div>
                  </div>
                )}
              </Card>
            )
          })}
        </div>
      )}
    </div>
  )
}

function QuestionResultsList({ result }: { result: StudentExamResultDto }) {
  if (!result.questions || result.questions.length === 0) return null
  const solutionsVisible = result.resultsAvailable && result.solutionsAvailable === true

  return (
    <div className="space-y-4">
      {result.questions.map((qn, idx) => {
        const selectedSet = new Set(qn.selectedOptionIds ?? [])
        return (
          <Card key={qn.examQuestionId} className="space-y-3 text-sm">
            <div className="flex flex-wrap items-start justify-between gap-2">
              <h3 className="font-extrabold text-[var(--color-navy)] leading-relaxed">
                س{formatNumber(idx + 1)}: {qn.text}
              </h3>
              <div className="flex items-center gap-1.5 shrink-0">
                {solutionsVisible && qn.correct === true && <CheckCircle2 className="size-4 text-[var(--color-success)]" />}
                {solutionsVisible && qn.correct === false && <XCircle className="size-4 text-[var(--color-danger)]" />}
                <Badge tone={solutionsVisible && qn.correct === true ? 'success' : solutionsVisible && qn.correct === false ? 'danger' : 'neutral'}>
                  {solutionsVisible && qn.awardedScore !== null && qn.awardedScore !== undefined
                    ? `${formatNumber(qn.awardedScore)} / ${formatNumber(qn.marks)}`
                    : `${formatNumber(qn.marks)} درجات`}
                </Badge>
              </div>
            </div>

            {resolveMediaUrl(qn.imageKey) && (
              <img
                src={resolveMediaUrl(qn.imageKey)!}
                alt="صورة توضيحية للسؤال"
                className="max-h-60 rounded-xl border border-[var(--color-line)] object-contain"
              />
            )}

            {qn.type === 'ESSAY' ? (
              <div className="rounded-xl bg-[var(--color-surface-warm)] border border-[var(--color-line)]/70 p-3">
                <p className="text-xs font-bold text-[var(--color-muted)] mb-1">إجابتك المقالية:</p>
                <p className="leading-relaxed">{qn.answerText || 'لم تُكتب إجابة.'}</p>
              </div>
            ) : (
              <div className="space-y-1.5">
                {qn.options.map((opt) => {
                  const picked = selectedSet.has(opt.id)
                  const isCorrect = solutionsVisible && opt.correct === true
                  return (
                    <div
                      key={opt.id}
                      className={cn(
                        'rounded-xl border px-3 py-2 flex items-center justify-between gap-2 text-xs sm:text-sm font-semibold',
                        isCorrect
                          ? 'border-[var(--color-success)] bg-[var(--color-success-bg)]/55 text-[var(--color-success)]'
                          : picked
                            ? 'border-[var(--color-royal)] bg-[var(--color-info-bg)]/45 text-[var(--color-navy)]'
                            : 'border-[var(--color-line)]/70 bg-white text-[var(--color-charcoal)]',
                      )}
                    >
                      <span>{opt.text}</span>
                      <div className="flex items-center gap-1.5 shrink-0">
                        {picked && <Badge tone="info">إجابتك</Badge>}
                        {isCorrect && <Badge tone="success">الإجابة الصحيحة</Badge>}
                      </div>
                    </div>
                  )
                })}
              </div>
            )}

            {qn.feedback && (
              <div className="rounded-xl bg-[var(--color-info-bg)]/60 border border-[var(--color-info)]/25 p-3 text-xs sm:text-sm text-[var(--color-navy)]">
                <strong>ملاحظة الأستاذ:</strong> {qn.feedback}
              </div>
            )}

            {solutionsVisible && qn.explanation && (
              <div className="rounded-xl bg-[var(--color-parchment)] p-3 text-xs sm:text-sm text-[var(--color-navy)]">
                <strong>الشرح النموذجي:</strong> {qn.explanation}
              </div>
            )}
          </Card>
        )
      })}
    </div>
  )
}

export function ResultDetailPage() {
  const { attemptId = '' } = useParams()
  const [searchParams] = useSearchParams()
  const queryCourseId = searchParams.get('courseId') || ''
  const queryExamId = searchParams.get('examId') || ''

  // Fallback resolution when navigating directly to `/student/results/:attemptId` without query params
  const dashboardFallbackQ = useQuery({
    queryKey: ['student-dashboard'],
    queryFn: () => studentLearningApi.getDashboard(50),
    enabled: !queryCourseId || !queryExamId,
  })

  const resolvedContext = useMemo(() => {
    if (queryCourseId && queryExamId) {
      return { courseId: queryCourseId, examId: queryExamId }
    }
    const found = dashboardFallbackQ.data?.recentAttempts.find((a) => a.attemptId === attemptId)
    return found ? { courseId: found.courseId, examId: found.examId } : null
  }, [attemptId, dashboardFallbackQ.data, queryCourseId, queryExamId])

  const resultQ = useQuery({
    queryKey: ['student-attempt-result', resolvedContext?.courseId, resolvedContext?.examId, attemptId],
    queryFn: () =>
      studentAssessmentsApi.getAttemptResult(
        resolvedContext!.courseId,
        resolvedContext!.examId,
        attemptId,
      ),
    enabled: Boolean(resolvedContext?.courseId && resolvedContext?.examId && attemptId),
  })

  if ((!resolvedContext && dashboardFallbackQ.isLoading) || resultQ.isLoading) {
    return <SkeletonBlocks rows={4} />
  }

  if (!resolvedContext) {
    return (
      <ErrorState
        message="تعذّر تحديد بيانات الامتحان المرتبط بهذه المحاولة. ارجع إلى كشف الدرجات وافتح المحاولة من هناك."
      />
    )
  }

  if (resultQ.isError || !resultQ.data) {
    const err = resultQ.error
    return (
      <ErrorState
        message={getArabicErrorMessage(err)}
        correlationId={err instanceof ApiClientError ? err.correlationId : undefined}
        onRetry={() => resultQ.refetch()}
      />
    )
  }

  const r = resultQ.data

  return (
    <div className="mx-auto max-w-4xl space-y-6">
      <PageHeader
        title={`مراجعة محاولة: ${r.title}`}
        subtitle={`تاريخ التسليم: ${formatDate(r.submittedAt, true)} • محاولة رقم ${formatNumber(r.attemptNo)}`}
        breadcrumbs={[
          { label: SAIDI_DICTIONARY.student.results.title, to: '/student/results' },
          { label: r.title },
        ]}
      />

      {/* Separated Policies Transparency Strip */}
      <div className="flex flex-wrap gap-2">
        <Badge tone="neutral">
          ظهور الدرجة: {EXAM_RESULT_POLICY_LABELS[r.resultPolicy as ExamResultPolicy] ?? r.resultPolicy}
        </Badge>
        {r.answerRevealPolicy && (
          <Badge tone="neutral">
            كشف الحلول: {ANSWER_REVEAL_POLICY_LABELS[r.answerRevealPolicy as AnswerRevealPolicy] ?? r.answerRevealPolicy}
          </Badge>
        )}
        {r.scoreAggregationPolicy && (
          <Badge tone="info">
            الدرجة الرسمية: {SCORE_AGGREGATION_POLICY_LABELS[r.scoreAggregationPolicy as ScoreAggregationPolicy] ?? r.scoreAggregationPolicy}
          </Badge>
        )}
      </div>

      {/* Strict ASM-014 Score Disclosure KPIs */}
      <div className="grid gap-3.5 sm:grid-cols-3">
        <StatCard
          label="درجة التصحيح الآلي"
          value={
            r.resultsAvailable && r.autoScore !== null && r.autoScore !== undefined
              ? r.autoScore
              : 'محجوبة حاليًا'
          }
          accent="parchment"
        />
        <StatCard
          label="درجة الأسئلة المقالية"
          value={
            r.status === 'PENDING_MANUAL'
              ? 'قيد الجرد المقالي'
              : r.resultsAvailable && r.manualScore !== null && r.manualScore !== undefined
                ? r.manualScore
                : '—'
          }
          accent="sage"
        />
        <StatCard
          label="الدرجة النهائية"
          value={
            r.resultsAvailable && r.finalScore !== null && r.finalScore !== undefined
              ? `${formatNumber(r.finalScore)} / ${formatNumber(r.totalMarks)}`
              : 'لم تُعلن بعد'
          }
          accent="navy"
        />
      </div>

      {!r.resultsAvailable && (
        <Alert tone="warning" title="الدرجة والإجابات النموذجية غير معروضة حاليًا">
          {r.message ||
            'تُعرض الدرجة النهائية والإجابات الصحيحة والشرح فقط عند تحقق سياسة إعلان نتائج اللجنة واكتمال التصحيح المقالي.'}
        </Alert>
      )}

      {r.resultsAvailable && !r.solutionsAvailable && (
        <Alert tone="warning" title="تم رصد درجتك — نموذج الإجابة محجوب لحين انتهاء المحاولات">
          حفاظًا على نزاهة التقييم وتكافؤ الفرص، تُعرض اختياراتك ودرجتك الإجمالية الآن، وتُتاح الإجابات النموذجية والشرح التفصيلي فور إتمام محاولاتك المتاحة أو إغلاق موعد التقييم.
        </Alert>
      )}

      {r.resultsAvailable && r.solutionsAvailable && r.message && (
        <Alert tone="info" title="ملخص النتيجة">
          {r.message}
        </Alert>
      )}

      <QuestionResultsList result={r} />
    </div>
  )
}
