import { useEffect, useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  CheckCircle2,
  ClipboardCheck,
  Edit3,
  Megaphone,
  ShieldAlert,
} from 'lucide-react'
import { gradingApi, type EssayAnswerGradingItemDto } from '@/api/grading-api'
import { ApiClientError, getArabicErrorMessage } from '@/api/http'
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
  SearchField,
  SkeletonBlocks,
  StatCard,
  Textarea,
  useToast,
} from '@/components/ui'
import { SAIDI_DICTIONARY } from '@/constants/saidi-dictionary'
import { formatDate, formatNumber } from '@/lib/format'
import { resolveMediaUrl } from '@/lib/media'

const QUEUE_PAGE_SIZE = 20

/* ==================== T-07 / M-04: MANUAL GRADING QUEUE («الجرد والتصحيح» — GRD-001 / FE-011) ==================== */
export function ManualGradingQueuePage() {
  const { user, bootstrapping, hasPermission } = useAuth()
  const [studentQuery, setStudentQuery] = useState('')
  const [appliedQuery, setAppliedQuery] = useState('')
  const [uiPage, setUiPage] = useState(1)

  const canGrade = user?.role === 'TEACHER' || hasPermission('ESSAY_GRADE')
  const basePath = user?.role === 'MODERATOR' ? '/moderator/grading' : '/teacher/grading'
  const identity =
    user?.role === 'MODERATOR' ? SAIDI_DICTIONARY.moderator.essayGrading : SAIDI_DICTIONARY.teacher.grading

  const queueQ = useQuery({
    queryKey: ['manual-grading-queue', appliedQuery, uiPage],
    queryFn: () =>
      gradingApi.listQueue({
        studentQuery: appliedQuery || undefined,
        uiPage,
        size: QUEUE_PAGE_SIZE,
      }),
    enabled: !bootstrapping && canGrade,
  })

  if (bootstrapping) return <SkeletonBlocks rows={4} />

  if (!canGrade) {
    return (
      <div className="space-y-4">
        <PageHeader title={identity.title} subtitle={identity.subtitle} />
        <Alert tone="warning" title="صلاحية الجرد المقالي غير مفعّلة لحسابك">
          يتطلب الدخول إلى طابور التصحيح المقالي تفعيل صلاحية <strong>الجرد وتصحيح المقالي (ESSAY_GRADE)</strong> من
          الأستاذ المالك.
        </Alert>
      </div>
    )
  }

  return (
    <div className="space-y-6">
      <PageHeader
        title={identity.title}
        subtitle={identity.subtitle}
        breadcrumbs={[
          {
            label:
              user?.role === 'MODERATOR'
                ? SAIDI_DICTIONARY.moderator.dashboard.title
                : SAIDI_DICTIONARY.teacher.dashboard.title,
            to: user?.role === 'MODERATOR' ? '/moderator/dashboard' : '/teacher/dashboard',
          },
          { label: identity.breadcrumbLabel },
        ]}
      />

      <div className="flex flex-col sm:flex-row gap-2.5 items-stretch sm:items-center">
        <div className="flex-1">
          <SearchField
            value={studentQuery}
            onChange={setStudentQuery}
            onSubmit={() => {
              setAppliedQuery(studentQuery.trim())
              setUiPage(1)
            }}
            placeholder="ابحث باسم الطالب أو رقم موبايله..."
          />
        </div>
        <Button
          variant="primary"
          size="md"
          onClick={() => {
            setAppliedQuery(studentQuery.trim())
            setUiPage(1)
          }}
        >
          تصفية الطابور
        </Button>
      </div>

      {queueQ.isLoading ? (
        <SkeletonBlocks rows={4} />
      ) : queueQ.isError || !queueQ.data ? (
        <ErrorState
          message={getArabicErrorMessage(queueQ.error)}
          correlationId={queueQ.error instanceof ApiClientError ? queueQ.error.correlationId : undefined}
          onRetry={() => queueQ.refetch()}
        />
      ) : queueQ.data.items.length === 0 ? (
        <EmptyState
          title="طابور الجرد المقالي خالٍ تمامًا حاليًا!"
          description="تم تصحيح جميع الأوراق المقالية المرسلة من الطلاب. ستظهر أي محاولة جديدة هنا بترتيب الأقدمية فور تسليمها."
        />
      ) : (
        <div className="space-y-3">
          {queueQ.data.items.map((item) => (
            <Card
              key={item.attemptId}
              className="flex flex-col sm:flex-row sm:items-center justify-between gap-4"
            >
              <div className="space-y-1.5 min-w-0">
                <div className="flex flex-wrap items-center gap-2">
                  <ClipboardCheck className="size-4 text-[var(--color-sage-dark)] shrink-0" />
                  <h2 className="font-extrabold text-[var(--color-navy)]">{item.studentFullName}</h2>
                  <span className="text-xs font-semibold text-[var(--color-muted)] ltr">
                    {item.studentMaskedPhone}
                  </span>
                  <Badge tone={item.pendingEssayCount > 0 ? 'warning' : 'success'}>
                    {item.pendingEssayCount > 0
                      ? `متبقي ${formatNumber(item.pendingEssayCount)} مقالي من ${formatNumber(item.totalEssayCount)}`
                      : 'مكتمل الجرد'}
                  </Badge>
                </div>

                <p className="text-xs text-[var(--color-muted)]">
                  {item.courseTitle} • <strong>{item.examTitle}</strong> • تسليم:{' '}
                  {formatDate(item.submittedAt, true)}
                </p>

                <p className="text-xs font-semibold text-[var(--color-charcoal)]">
                  الدرجة الآلية: {formatNumber(item.autoScore ?? 0)} • الإجمالي الكلي:{' '}
                  {formatNumber(item.maxScore)} درجة
                </p>
              </div>

              <Link to={`${basePath}/${item.attemptId}`} className="w-full sm:w-auto shrink-0">
                <Button size="sm" variant="primary" className="w-full sm:w-auto">
                  بدء الجرد والتصحيح
                </Button>
              </Link>
            </Card>
          ))}

          <Pagination
            page={queueQ.data.uiPage}
            pageSize={queueQ.data.size}
            total={queueQ.data.totalElements}
            onPageChange={setUiPage}
          />
        </div>
      )}
    </div>
  )
}

/* ==================== T-07B / M-04B: ATTEMPT GRADING WORKBENCH (GRD-002, GRD-003, GRD-004) ==================== */
export function ManualGradingDetailPage() {
  const { attemptId = '' } = useParams()
  const { user, bootstrapping, hasPermission } = useAuth()
  const qc = useQueryClient()
  const toast = useToast()

  const canGrade = user?.role === 'TEACHER' || hasPermission('ESSAY_GRADE')
  const basePath = user?.role === 'MODERATOR' ? '/moderator/grading' : '/teacher/grading'

  const detailQ = useQuery({
    queryKey: ['manual-grading-attempt', attemptId],
    queryFn: () => gradingApi.getAttemptDetail(attemptId),
    enabled: Boolean(attemptId && !bootstrapping && canGrade),
  })

  const [drafts, setDrafts] = useState<Record<number, { score: string; feedback: string }>>({})
  const [formErr, setFormErr] = useState<string | null>(null)

  // Audited Adjustment Modal State (`GRD-004` / `BR-12`)
  const [adjustTarget, setAdjustTarget] = useState<EssayAnswerGradingItemDto | null>(null)
  const [adjustScore, setAdjustScore] = useState('')
  const [adjustFeedback, setAdjustFeedback] = useState('')
  const [adjustReason, setAdjustReason] = useState('')
  const [adjustErr, setAdjustErr] = useState<string | null>(null)

  useEffect(() => {
    if (!detailQ.data) return
    const next: Record<number, { score: string; feedback: string }> = {}
    detailQ.data.essayAnswers.forEach((e) => {
      next[e.examQuestionId] = {
        score: e.awardedScore !== null && e.awardedScore !== undefined ? String(e.awardedScore) : '',
        feedback: e.feedback ?? '',
      }
    })
    setDrafts(next)
  }, [detailQ.data])

  const batchGradeMut = useMutation({
    mutationFn: () => {
      const d = detailQ.data!
      const pendingItems = d.essayAnswers.filter((e) => e.pending)
      const items = pendingItems.map((e) => {
        const raw = drafts[e.examQuestionId]?.score ?? ''
        const numeric = Number(raw)
        if (raw.trim() === '' || !Number.isFinite(numeric) || numeric < 0 || numeric > e.maxMarks) {
          throw new Error(`يرجى إدخال درجة صالحة بين 0 و ${e.maxMarks} للسؤال: ${e.questionText.slice(0, 40)}`)
        }
        return {
          examQuestionId: e.examQuestionId,
          score: numeric,
          feedback: drafts[e.examQuestionId]?.feedback?.trim() || undefined,
        }
      })
      return gradingApi.gradeEssaysBatch(attemptId, {
        items,
        expectedVersion: d.scoreVersion,
      })
    },
    onSuccess: (res) => {
      setFormErr(null)
      toast(
        res.attemptStatus === 'GRADED'
          ? `تم رصد جميع درجات المقالي وحساب الدرجة النهائية (${formatNumber(res.finalScore ?? 0)} / ${formatNumber(res.maxScore)})!`
          : 'تم حفظ درجات الأسئلة المقالية المحددة بنجاح.',
        'success',
      )
      void qc.invalidateQueries({ queryKey: ['manual-grading-attempt', attemptId] })
      void qc.invalidateQueries({ queryKey: ['manual-grading-queue'] })
    },
    onError: (err) => {
      setFormErr(err instanceof ApiClientError ? getArabicErrorMessage(err) : (err as Error).message)
    },
  })

  const adjustMut = useMutation({
    mutationFn: () => {
      if (!adjustTarget || !detailQ.data) throw new Error('لا يوجد سؤال محدد للتعديل')
      const numeric = Number(adjustScore)
      if (!Number.isFinite(numeric) || numeric < 0 || numeric > adjustTarget.maxMarks) {
        throw new Error(`الدرجة الجديدة يجب أن تكون بين 0 و ${adjustTarget.maxMarks}.`)
      }
      const cleanReason = adjustReason.trim()
      if (cleanReason.length < 5) {
        throw new Error('يجب كتابة سبب تعديل الدرجة (٥ أحرف على الأقل) لحفظه في سجل التدقيق (BR-12).')
      }
      return gradingApi.adjustScore(attemptId, adjustTarget.examQuestionId, {
        newScore: numeric,
        reason: cleanReason,
        feedback: adjustFeedback.trim() || undefined,
        expectedVersion: detailQ.data.scoreVersion,
      })
    },
    onSuccess: (res) => {
      setAdjustErr(null)
      setAdjustTarget(null)
      setAdjustReason('')
      toast(
        `تم تعديل الدرجة وتوثيق السبب في سجل التدقيق (الدرجة النهائية: ${formatNumber(res.finalScore ?? 0)} / ${formatNumber(res.maxScore)}).`,
        'success',
      )
      void qc.invalidateQueries({ queryKey: ['manual-grading-attempt', attemptId] })
      void qc.invalidateQueries({ queryKey: ['manual-grading-queue'] })
    },
    onError: (err) => {
      setAdjustErr(err instanceof ApiClientError ? getArabicErrorMessage(err) : (err as Error).message)
    },
  })

  const releaseMut = useMutation({
    mutationFn: (examId: string) => gradingApi.releaseAssessmentResults(examId),
    onSuccess: () => {
      toast('تم إعلان نتائج الامتحان وإتاحتها للطلاب بنجاح!', 'success')
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  if (bootstrapping) return <SkeletonBlocks rows={4} />

  if (!canGrade) {
    return (
      <Alert tone="warning" title="صلاحية الجرد المقالي غير ممنوحة">
        لا تملك صلاحية الوصول لورقة التصحيح المقالي هذه.
      </Alert>
    )
  }

  if (detailQ.isLoading) return <SkeletonBlocks rows={4} />
  if (detailQ.isError || !detailQ.data) {
    return <ErrorState message={getArabicErrorMessage(detailQ.error)} onRetry={() => detailQ.refetch()} />
  }

  const d = detailQ.data
  const hasPendingEssays = d.essayAnswers.some((e) => e.pending)

  const openAdjustModal = (item: EssayAnswerGradingItemDto) => {
    setAdjustTarget(item)
    setAdjustScore(item.awardedScore !== null && item.awardedScore !== undefined ? String(item.awardedScore) : '0')
    setAdjustFeedback(item.feedback ?? '')
    setAdjustReason('')
    setAdjustErr(null)
  }

  return (
    <div className="mx-auto max-w-4xl space-y-6">
      <PageHeader
        title={`جرد ورقة الطالب: ${d.studentFullName}`}
        subtitle={`${d.courseTitle} • ${d.examTitle} • رقم الطالب: ${d.studentMaskedPhone}`}
        breadcrumbs={[
          { label: SAIDI_DICTIONARY.teacher.grading.title, to: basePath },
          { label: d.studentFullName },
        ]}
        actions={
          user?.role === 'TEACHER' && d.status === 'GRADED' ? (
            <Button
              variant="sage"
              size="sm"
              loading={releaseMut.isPending}
              onClick={() => releaseMut.mutate(d.examId)}
            >
              <Megaphone className="size-4" /> إعلان نتائج هذا الامتحان للطلاب
            </Button>
          ) : undefined
        }
      />

      {/* Live Authoritative Score Breakdown */}
      <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
        <StatCard
          label="التصحيح الآلي"
          value={`${formatNumber(d.autoScore ?? 0)} / ${formatNumber(d.autoMaxScore ?? 0)}`}
          accent="parchment"
        />
        <StatCard
          label="المقالي المرصود"
          value={`${formatNumber(d.manualScore ?? 0)} / ${formatNumber(d.manualMaxScore ?? 0)}`}
          accent="sage"
        />
        <StatCard
          label="المجموع النهائي"
          value={
            d.finalScore !== null && d.finalScore !== undefined
              ? `${formatNumber(d.finalScore)} / ${formatNumber(d.maxScore)}`
              : 'قيد الاستكمال'
          }
          accent="navy"
        />
        <StatCard
          label="حالة الورقة"
          value={d.status === 'GRADED' ? 'مرصودة' : `متبقي ${formatNumber(d.pendingEssayCount)}`}
          accent="charcoal"
        />
      </div>

      {formErr && <Alert tone="danger">{formErr}</Alert>}

      {/* Essay Answers Workbench */}
      <div className="space-y-4">
        {d.essayAnswers.map((item, idx) => {
          const draft = drafts[item.examQuestionId] ?? { score: '', feedback: '' }
          return (
            <Card key={item.examQuestionId} className="space-y-4">
              <div className="flex flex-wrap items-start justify-between gap-2">
                <div className="space-y-1">
                  <h2 className="font-extrabold text-[var(--color-navy)] leading-relaxed">
                    سؤال مقالي {formatNumber(idx + 1)}: {item.questionText}
                  </h2>
                  {!item.pending && item.gradedByName && (
                    <p className="text-xs text-[var(--color-muted)]">
                      تم الرصد بواسطة {item.gradedByName} • {formatDate(item.gradedAt, true)}
                    </p>
                  )}
                </div>

                <div className="flex items-center gap-2 shrink-0">
                  <Badge tone="sage">الحد الأقصى: {formatNumber(item.maxMarks)} درجات</Badge>
                  <Badge tone={item.pending ? 'warning' : 'success'}>
                    {item.pending ? 'بانتظار الجرد' : `${formatNumber(item.awardedScore ?? 0)} / ${formatNumber(item.maxMarks)}`}
                  </Badge>
                </div>
              </div>

              {/* Question Image if attached */}
              {resolveMediaUrl(item.questionImageKey) && (
                <img
                  src={resolveMediaUrl(item.questionImageKey)!}
                  alt="صورة السؤال المقالي"
                  className="max-h-60 rounded-xl border border-[var(--color-line)] object-contain"
                />
              )}

              {/* Student Response */}
              <div className="rounded-xl bg-[var(--color-parchment)]/65 border border-[var(--color-line)]/70 p-4 text-sm space-y-1">
                <p className="text-xs font-extrabold text-[var(--color-navy)]">إجابة الطالب:</p>
                <p className="leading-relaxed text-[var(--color-charcoal)] whitespace-pre-wrap">
                  {item.hasStudentResponse && item.studentAnswerText
                    ? item.studentAnswerText
                    : 'لم يكتب الطالب إجابة لهذا السؤال.'}
                </p>
              </div>

              {/* Model Answer Rubric (for Teacher / Moderator reference) */}
              {item.modelAnswerRubric && (
                <div className="rounded-xl bg-[var(--color-info-bg)]/55 border border-[var(--color-info)]/25 p-3.5 text-xs sm:text-sm space-y-1">
                  <p className="font-extrabold text-[var(--color-navy)]">نموذج الإجابة ومعيار التوزيع:</p>
                  <p className="text-[var(--color-charcoal)] leading-relaxed">{item.modelAnswerRubric}</p>
                </div>
              )}

              {item.pending ? (
                <div className="grid gap-3.5 sm:grid-cols-3">
                  <Input
                    label={`الدرجة المستحقة (0 - ${item.maxMarks})`}
                    type="number"
                    min={0}
                    max={item.maxMarks}
                    step="0.5"
                    value={draft.score}
                    onChange={(e) =>
                      setDrafts((prev) => ({
                        ...prev,
                        [item.examQuestionId]: { ...draft, score: e.target.value },
                      }))
                    }
                    placeholder={`0 - ${item.maxMarks}`}
                  />
                  <div className="sm:col-span-2">
                    <Input
                      label="ملاحظات وتوجيهات للطالب (اختياري)"
                      value={draft.feedback}
                      onChange={(e) =>
                        setDrafts((prev) => ({
                          ...prev,
                          [item.examQuestionId]: { ...draft, feedback: e.target.value },
                        }))
                      }
                      placeholder="وضّح للطالب نقاط القوة أو الخطوة الناقصة..."
                    />
                  </div>
                </div>
              ) : (
                <div className="flex flex-wrap items-center justify-between gap-3 pt-2 border-t border-[var(--color-line)]/60 text-sm">
                  <div className="text-xs text-[var(--color-muted)]">
                    {item.feedback ? (
                      <span>
                        <strong>ملاحظة المصحح:</strong> {item.feedback}
                      </span>
                    ) : (
                      <span>لم تُضف ملاحظة نصية.</span>
                    )}
                  </div>
                  {user?.role === 'TEACHER' && (
                    <Button size="sm" variant="outline" onClick={() => openAdjustModal(item)}>
                      <Edit3 className="size-3.5" /> تعديل الدرجة بسبب موثق (BR-12)
                    </Button>
                  )}
                </div>
              )}
            </Card>
          )
        })}
      </div>

      {/* Atomic Batch Submit CTA for Pending Essays */}
      {hasPendingEssays && (
        <div className="flex flex-wrap justify-end gap-2 pt-2">
          <Button
            variant="sage"
            size="lg"
            loading={batchGradeMut.isPending}
            onClick={() => batchGradeMut.mutate()}
          >
            <CheckCircle2 className="size-4" /> اعتماد درجات المقالي وحساب المجموع النهائي
          </Button>
        </div>
      )}

      {/* Audited Score Adjustment Bottom-Sheet Modal (`GRD-004` / `BR-12`) */}
      <Modal
        open={Boolean(adjustTarget)}
        onClose={() => setAdjustTarget(null)}
        title="تعديل درجة مرصودة بسبب موثق (سجل التدقيق)"
        footer={
          <>
            <Button variant="ghost" onClick={() => setAdjustTarget(null)}>
              إلغاء
            </Button>
            <Button variant="primary" loading={adjustMut.isPending} onClick={() => adjustMut.mutate()}>
              حفظ التعديل وتوثيقه
            </Button>
          </>
        }
      >
        {adjustTarget && (
          <div className="space-y-4">
            <Alert tone="warning" title="قيد تدقيق إلزامي (BR-12)">
              سيُسجَّل التعديل بالقيمة السابقة ({formatNumber(adjustTarget.awardedScore ?? 0)}) والقيمة الجديدة
              والسبب في دفتر التدقيق الأمني غير القابل للحذف (`audit_log`) مع إشعار الطالب تلقائيًا.
            </Alert>

            {adjustErr && <Alert tone="danger">{adjustErr}</Alert>}

            <Input
              label={`الدرجة الجديدة (0 - ${adjustTarget.maxMarks})`}
              type="number"
              min={0}
              max={adjustTarget.maxMarks}
              step="0.5"
              required
              value={adjustScore}
              onChange={(e) => setAdjustScore(e.target.value)}
            />

            <Textarea
              label="سبب تعديل الدرجة (إلزامي — ٥ أحرف على الأقل)"
              required
              value={adjustReason}
              onChange={(e) => setAdjustReason(e.target.value)}
              placeholder="مثال: مراجعة تظلم الطالب واحتساب خطوة القانون الثاني..."
            />

            <Input
              label="تحديث ملاحظة الطالب (اختياري)"
              value={adjustFeedback}
              onChange={(e) => setAdjustFeedback(e.target.value)}
            />
          </div>
        )}
      </Modal>

      {!hasPendingEssays && d.status === 'GRADED' && (
        <Alert tone="success" title="تم رصد جميع أسئلة هذه المحاولة بنجاح">
          <span className="inline-flex items-center gap-1.5">
            <ShieldAlert className="size-4 shrink-0" /> يمكنك تعديل أي درجة مقالية عبر زر «تعديل الدرجة بسبب
            موثق» وسيتم حفظ سجل التعديل تلقائيًا.
          </span>
        </Alert>
      )}
    </div>
  )
}
