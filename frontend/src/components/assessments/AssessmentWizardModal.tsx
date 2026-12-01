import { useEffect, useMemo, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  ArrowLeft,
  ArrowRight,
  BookOpenCheck,
  CheckCircle2,
  ClipboardList,
  Clock,
  Eye,
  Layers,
  Plus,
  Rocket,
  Send,
  ShieldCheck,
  Sparkles,
  Trash2,
} from 'lucide-react'
import { getArabicErrorMessage } from '@/api/http'
import { QUESTION_TYPE_LABELS, type QuestionType } from '@/api/student-assessments-api'
import {
  ANSWER_REVEAL_POLICIES,
  ANSWER_REVEAL_POLICY_LABELS,
  EXAM_RESULT_POLICIES,
  EXAM_RESULT_POLICY_LABELS,
  SCORE_AGGREGATION_POLICIES,
  SCORE_AGGREGATION_POLICY_LABELS,
  type AnswerRevealPolicy,
  type AssessmentKind,
  type ExamResultPolicy,
  type ScoreAggregationPolicy,
} from '@/api/student-learning-api'
import {
  DIFFICULTY_LABELS,
  teacherContentApi,
  type QuestionDifficulty,
  type TeacherAssessmentDto,
} from '@/api/teacher-content-api'
import {
  Alert,
  Badge,
  Button,
  Card,
  Input,
  Modal,
  Pagination,
  PublishBadge,
  SearchField,
  Select,
  SkeletonBlocks,
  Textarea,
  useToast,
} from '@/components/ui'
import { cn, formatDate, formatNumber } from '@/lib/format'
import { resolveMediaUrl } from '@/lib/media'
import { SmartQuestionImportModal } from './SmartQuestionImportModal'

export interface LockedHomeworkContext {
  courseId: string
  courseTitle?: string
  lessonId: string
  lessonTitle?: string
}

export interface AssessmentWizardModalProps {
  open: boolean
  onClose: () => void
  isOwner: boolean
  canWriteContent: boolean
  canWriteQuestions: boolean
  initialAssessment?: TeacherAssessmentDto | null
  initialStep?: 1 | 2 | 3
  initialKind?: AssessmentKind
  lockedHomeworkContext?: LockedHomeworkContext | null
  onChanged?: () => void
}

function toDatetimeLocalValue(iso: string | null | undefined): string {
  if (!iso) return ''
  const d = new Date(iso)
  if (Number.isNaN(d.getTime())) return ''
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`
}

function defaultFutureDatetimeLocal(hoursAhead: number): string {
  const d = new Date(Date.now() + hoursAhead * 3_600_000)
  d.setSeconds(0, 0)
  return toDatetimeLocalValue(d.toISOString())
}

export function AssessmentWizardModal({
  open,
  onClose,
  isOwner,
  canWriteContent,
  canWriteQuestions,
  initialAssessment = null,
  initialStep = 1,
  initialKind = 'EXAM',
  lockedHomeworkContext = null,
  onChanged,
}: AssessmentWizardModalProps) {
  const qc = useQueryClient()
  const toast = useToast()

  // Wizard state
  const [step, setStep] = useState<1 | 2 | 3>(1)
  const [assessment, setAssessment] = useState<TeacherAssessmentDto | null>(null)

  // Step 1 form state
  const [kind, setKind] = useState<AssessmentKind>('EXAM')
  const [courseId, setCourseId] = useState('')
  const [lessonId, setLessonId] = useState('')
  const [title, setTitle] = useState('')
  const [instructions, setInstructions] = useState('')
  const [startsAt, setStartsAt] = useState('')
  const [endsAt, setEndsAt] = useState('')
  const [durationMin, setDurationMin] = useState('30')
  const [maxAttempts, setMaxAttempts] = useState('1')
  const [resultPolicy, setResultPolicy] = useState<ExamResultPolicy>('AFTER_CLOSE')
  const [answerRevealPolicy, setAnswerRevealPolicy] = useState<AnswerRevealPolicy>('AFTER_CLOSE')
  const [scoreAggregationPolicy, setScoreAggregationPolicy] =
    useState<ScoreAggregationPolicy>('FIRST_ATTEMPT')
  const [shuffleQuestions, setShuffleQuestions] = useState(true)
  const [shuffleOptions, setShuffleOptions] = useState(false)

  // Step 2 Question Bank filter, pagination & multi-select state
  const [bankSearch, setBankSearch] = useState('')
  const [bankType, setBankType] = useState<QuestionType | ''>('')
  const [bankDifficulty, setBankDifficulty] = useState<QuestionDifficulty | ''>('')
  const [bankTopic, setBankTopic] = useState('')
  const [bankPage, setBankPage] = useState(1)
  const [selectedQuestionIds, setSelectedQuestionIds] = useState<string[]>([])

  // Step 2 Inline Quick Question Creation (Section F)
  const [quickOpen, setQuickOpen] = useState(false)
  const [quickType, setQuickType] = useState<QuestionType>('MCQ_SINGLE')
  const [quickPrompt, setQuickPrompt] = useState('')
  const [quickMarks, setQuickMarks] = useState('2')
  const [quickDifficulty, setQuickDifficulty] = useState<QuestionDifficulty>('MEDIUM')
  const [quickTopic, setQuickTopic] = useState('')
  const [quickExplanation, setQuickExplanation] = useState('')
  const [quickOptions, setQuickOptions] = useState([
    { text: '', correct: true },
    { text: '', correct: false },
    { text: '', correct: false },
    { text: '', correct: false },
  ])

  const isFrozen = Boolean(
    assessment && (assessment.status === 'PUBLISHED' || assessment.status === 'ARCHIVED'),
  )
  const isEditable = !assessment || assessment.status === 'DRAFT' || assessment.status === 'REJECTED'

  // Hydrate wizard whenever modal opens or initialAssessment changes
  useEffect(() => {
    if (!open) return
    setSelectedQuestionIds([])
    setBankSearch('')
    setBankType('')
    setBankDifficulty('')
    setBankTopic('')
    setBankPage(1)
    setQuickOpen(false)

    if (initialAssessment) {
      setAssessment(initialAssessment)
      setKind(initialAssessment.kind)
      setCourseId(initialAssessment.courseId)
      setLessonId(initialAssessment.lessonId ?? '')
      setTitle(initialAssessment.title)
      setInstructions(initialAssessment.instructions ?? '')
      setStartsAt(toDatetimeLocalValue(initialAssessment.startsAt))
      setEndsAt(toDatetimeLocalValue(initialAssessment.endsAt))
      setDurationMin(initialAssessment.durationMin ? String(initialAssessment.durationMin) : '')
      setMaxAttempts(String(initialAssessment.maxAttempts))
      setResultPolicy(initialAssessment.resultPolicy)
      setAnswerRevealPolicy(
        initialAssessment.answerRevealPolicy ??
          (initialAssessment.resultPolicy === 'MANUAL'
            ? 'AFTER_RELEASE'
            : initialAssessment.resultPolicy === 'AFTER_CLOSE'
              ? 'AFTER_CLOSE'
              : 'AFTER_ALL_ATTEMPTS'),
      )
      setScoreAggregationPolicy(
        initialAssessment.scoreAggregationPolicy ??
          (initialAssessment.kind === 'EXAM' ? 'FIRST_ATTEMPT' : 'HIGHEST_SCORE'),
      )
      setShuffleQuestions(initialAssessment.shuffleQuestions)
      setShuffleOptions(Boolean(initialAssessment.shuffleOptions))
      setStep(
        initialAssessment.status === 'PUBLISHED' || initialAssessment.status === 'ARCHIVED'
          ? 3
          : initialStep,
      )
    } else {
      const targetKind: AssessmentKind = lockedHomeworkContext ? 'HOMEWORK' : initialKind
      setAssessment(null)
      setKind(targetKind)
      setCourseId(lockedHomeworkContext?.courseId ?? '')
      setLessonId(lockedHomeworkContext?.lessonId ?? '')
      setTitle(
        lockedHomeworkContext?.lessonTitle
          ? `واجب حصة: ${lockedHomeworkContext.lessonTitle}`
          : '',
      )
      setInstructions('')
      if (targetKind === 'EXAM') {
        setStartsAt(defaultFutureDatetimeLocal(1))
        setEndsAt(defaultFutureDatetimeLocal(3))
        setDurationMin('45')
        setMaxAttempts('1')
        setResultPolicy('AFTER_CLOSE')
        setAnswerRevealPolicy('AFTER_CLOSE')
        setScoreAggregationPolicy('FIRST_ATTEMPT')
        setShuffleQuestions(true)
      } else {
        setStartsAt('')
        setEndsAt('')
        setDurationMin('')
        setMaxAttempts('3')
        setResultPolicy('IMMEDIATE')
        setAnswerRevealPolicy('AFTER_ALL_ATTEMPTS')
        setScoreAggregationPolicy('HIGHEST_SCORE')
        setShuffleQuestions(false)
      }
      setShuffleOptions(false)
      setStep(1)
    }
  }, [open, initialAssessment, initialStep, initialKind, lockedHomeworkContext])

  const applyKindDefaults = (nextKind: AssessmentKind) => {
    setKind(nextKind)
    if (nextKind === 'EXAM') {
      if (!startsAt) setStartsAt(defaultFutureDatetimeLocal(1))
      if (!endsAt) setEndsAt(defaultFutureDatetimeLocal(3))
      if (!durationMin) setDurationMin('45')
      setMaxAttempts('1')
      setResultPolicy('AFTER_CLOSE')
      setAnswerRevealPolicy('AFTER_CLOSE')
      setScoreAggregationPolicy('FIRST_ATTEMPT')
      setShuffleQuestions(true)
    } else {
      setStartsAt('')
      setEndsAt('')
      setDurationMin('')
      setMaxAttempts('3')
      setResultPolicy('IMMEDIATE')
      setAnswerRevealPolicy('AFTER_ALL_ATTEMPTS')
      setScoreAggregationPolicy('HIGHEST_SCORE')
      setShuffleQuestions(false)
    }
  }

  const coursesQ = useQuery({
    queryKey: ['teacher-courses', '', '', 1],
    queryFn: () => teacherContentApi.listCourses({ uiPage: 1, size: 50 }),
    enabled: open && !lockedHomeworkContext && (isOwner || canWriteContent),
  })

  const lessonsQ = useQuery({
    queryKey: ['teacher-course-lessons', courseId],
    queryFn: () => teacherContentApi.listLessons(courseId),
    enabled:
      open &&
      Boolean(courseId) &&
      kind === 'HOMEWORK' &&
      !lockedHomeworkContext &&
      (isOwner || canWriteContent),
  })

  const examQuestionsQ = useQuery({
    queryKey: ['teacher-exam-questions', assessment?.id],
    queryFn: () => teacherContentApi.listExamQuestions(assessment!.id),
    enabled: open && Boolean(assessment?.id),
  })

  const [selectedGroupToImport, setSelectedGroupToImport] = useState('')
  const [wizardSmartImportOpen, setWizardSmartImportOpen] = useState(false)

  const wizardGroupsQ = useQuery({
    queryKey: ['teacher-question-groups', 'ACTIVE'],
    queryFn: () => teacherContentApi.listQuestionGroups({ status: 'ACTIVE', size: 50 }),
    enabled: open && step === 2 && Boolean(assessment?.id) && isEditable && (isOwner || canWriteQuestions),
  })

  const bankQuestionsQ = useQuery({
    queryKey: [
      'wizard-bank-questions',
      bankSearch,
      bankType,
      bankDifficulty,
      bankTopic,
      bankPage,
    ],
    queryFn: () =>
      teacherContentApi.listQuestions({
        status: 'ACTIVE',
        q: bankSearch,
        type: bankType,
        difficulty: bankDifficulty,
        topic: bankTopic,
        uiPage: bankPage,
        size: 10,
      }),
    enabled: open && step === 2 && Boolean(assessment?.id) && isEditable,
  })

  const attachedQuestions = examQuestionsQ.data ?? []
  const attachedSourceIds = useMemo(
    () =>
      new Set(
        attachedQuestions
          .map((q) => q.sourceQuestionId)
          .filter((id): id is string => Boolean(id)),
      ),
    [attachedQuestions],
  )

  const liveTotalMarks = useMemo(() => {
    if (attachedQuestions.length > 0) {
      return attachedQuestions.reduce((acc, q) => acc + Number(q.marks || 0), 0)
    }
    return assessment?.totalMarks ?? 0
  }, [attachedQuestions, assessment?.totalMarks])

  const notifyRefresh = () => {
    void qc.invalidateQueries({ queryKey: ['teacher-assessments'] })
    void qc.invalidateQueries({ queryKey: ['course-builder-homeworks'] })
    void qc.invalidateQueries({ queryKey: ['teacher-review-inbox'] })
    void qc.invalidateQueries({ queryKey: ['teacher-dashboard'] })
    onChanged?.()
  }

  const needsDueDateForHomework =
    kind === 'HOMEWORK' &&
    (resultPolicy === 'AFTER_CLOSE' || answerRevealPolicy === 'AFTER_CLOSE')

  const step1InvalidReason = useMemo(() => {
    if (!courseId) return 'اختر المقرر أولًا.'
    if (kind === 'HOMEWORK' && !lessonId) return 'الواجب يجب ربطه بحصة واحدة داخل المقرر.'
    if (!title.trim()) return 'أدخل عنوان التقييم.'
    const attemptsNum = Number(maxAttempts)
    if (!Number.isFinite(attemptsNum) || attemptsNum < 1 || attemptsNum > 20) {
      return 'عدد المحاولات يجب أن يكون بين ١ و ٢٠.'
    }
    if (kind === 'EXAM') {
      if (!startsAt || !endsAt) return 'لجنة الامتحان تتطلب موعد فتح وموعد إغلاق.'
      const s = new Date(startsAt).getTime()
      const e = new Date(endsAt).getTime()
      if (Number.isNaN(s) || Number.isNaN(e) || e <= s) {
        return 'موعد الإغلاق يجب أن يكون بعد موعد الفتح.'
      }
      const dur = Number(durationMin)
      if (!Number.isFinite(dur) || dur < 1) return 'أدخل مدة اللجنة بالدقائق.'
      const windowMinutes = Math.floor((e - s) / 60_000)
      if (dur > windowMinutes) {
        return `مدة اللجنة (${dur} دقيقة) تتجاوز نافذة الفتح (${windowMinutes} دقيقة).`
      }
    } else if (needsDueDateForHomework && !endsAt) {
      return 'سياسة «بعد الإغلاق» تتطلب تحديد آخر موعد لتسليم الواجب.'
    }
    return null
  }, [courseId, kind, lessonId, title, maxAttempts, startsAt, endsAt, durationMin, needsDueDateForHomework])

  const saveStep1Mut = useMutation({
    mutationFn: async () => {
      const parsedAttempts = Math.max(1, Math.min(20, Number(maxAttempts) || 1))
      const parsedDuration = durationMin.trim() ? Number(durationMin) : null
      const startsIso = startsAt ? new Date(startsAt).toISOString() : null
      const endsIso = endsAt ? new Date(endsAt).toISOString() : null

      if (assessment) {
        return teacherContentApi.updateAssessment(assessment.id, {
          lessonId: kind === 'HOMEWORK' ? lessonId : null,
          title: title.trim(),
          instructions: instructions.trim() || null,
          startsAt: startsIso,
          endsAt: endsIso,
          durationMin: parsedDuration,
          maxAttempts: parsedAttempts,
          resultPolicy,
          answerRevealPolicy,
          scoreAggregationPolicy,
          shuffleQuestions,
          shuffleOptions,
          expectedVersion: assessment.version,
        })
      }

      if (kind === 'HOMEWORK') {
        return teacherContentApi.createHomework({
          courseId,
          lessonId,
          title: title.trim(),
          instructions: instructions.trim() || undefined,
          dueAt: endsIso,
          durationMin: parsedDuration,
          maxAttempts: parsedAttempts,
          resultPolicy,
          answerRevealPolicy,
          scoreAggregationPolicy,
          shuffleQuestions,
          shuffleOptions,
        })
      }

      return teacherContentApi.createExam({
        courseId,
        title: title.trim(),
        instructions: instructions.trim() || undefined,
        startsAt: startsIso!,
        endsAt: endsIso!,
        durationMin: parsedDuration || 30,
        maxAttempts: parsedAttempts,
        resultPolicy,
        answerRevealPolicy,
        scoreAggregationPolicy,
        shuffleQuestions,
        shuffleOptions,
      })
    },
    onSuccess: (saved) => {
      const isNew = !assessment
      setAssessment(saved)
      setStep(2)
      toast(
        isNew
          ? 'تم حفظ المسودة — اختر الأسئلة الآن لإكمال الورقة.'
          : 'تم تحديث إعدادات المسودة بنجاح.',
        'success',
      )
      notifyRefresh()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const batchAddMut = useMutation({
    mutationFn: async (ids: string[]) => {
      const items = ids.map((questionId) => ({ questionId }))
      return teacherContentApi.batchAddQuestionsToExam(assessment!.id, items)
    },
    onSuccess: (added) => {
      setSelectedQuestionIds([])
      toast(
        added.length > 0
          ? `تمت إضافة ${formatNumber(added.length)} سؤال دفعة واحدة وتحديث الدرجة الكلية.`
          : 'الأسئلة المحددة مضافة بالفعل إلى هذه الورقة.',
        'success',
      )
      void qc.invalidateQueries({ queryKey: ['teacher-exam-questions', assessment?.id] })
      notifyRefresh()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const importGroupMut = useMutation({
    mutationFn: (groupId: string) => teacherContentApi.addQuestionGroupToExam(assessment!.id, groupId),
    onSuccess: (added) => {
      setSelectedGroupToImport('')
      toast(
        added.length > 0
          ? `تم إدراج ${formatNumber(added.length)} سؤال من المجموعة وتحديث الدرجة الكلية.`
          : 'جميع أسئلة هذه المجموعة مضافة بالفعل إلى الورقة.',
        'success',
      )
      void qc.invalidateQueries({ queryKey: ['teacher-exam-questions', assessment?.id] })
      notifyRefresh()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const removeQuestionMut = useMutation({
    mutationFn: (examQuestionId: number) =>
      teacherContentApi.removeQuestionFromExam(assessment!.id, examQuestionId),
    onSuccess: () => {
      toast('تمت إزالة السؤال وتحديث مجموع الدرجات.', 'info')
      void qc.invalidateQueries({ queryKey: ['teacher-exam-questions', assessment?.id] })
      notifyRefresh()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const quickCreateAndAddMut = useMutation({
    mutationFn: async () => {
      const created = await teacherContentApi.createQuestion({
        type: quickType,
        prompt: quickPrompt.trim(),
        marks: Math.max(0.5, Number(quickMarks) || 1),
        difficulty: quickDifficulty,
        topic: quickTopic.trim() || null,
        explanation: quickExplanation.trim() || null,
        explanationPolicy: 'AFTER_RESULTS_RELEASE',
        options:
          quickType === 'ESSAY'
            ? undefined
            : quickType === 'TRUE_FALSE'
              ? [
                  { text: 'صح', correct: Boolean(quickOptions[0]?.correct), sortOrder: 0 },
                  { text: 'خطأ', correct: !quickOptions[0]?.correct, sortOrder: 1 },
                ]
              : quickOptions
                  .filter((o) => o.text.trim())
                  .map((o, idx) => ({ text: o.text.trim(), correct: o.correct, sortOrder: idx })),
      })
      await teacherContentApi.addQuestionToExam(assessment!.id, created.id)
      return created
    },
    onSuccess: () => {
      setQuickPrompt('')
      setQuickExplanation('')
      setQuickOptions([
        { text: '', correct: true },
        { text: '', correct: false },
        { text: '', correct: false },
        { text: '', correct: false },
      ])
      setQuickOpen(false)
      toast('تم إنشاء السؤال في الخزانة وإضافته فورًا إلى الورقة.', 'success')
      void qc.invalidateQueries({ queryKey: ['teacher-exam-questions', assessment?.id] })
      void qc.invalidateQueries({ queryKey: ['wizard-bank-questions'] })
      void qc.invalidateQueries({ queryKey: ['teacher-questions'] })
      notifyRefresh()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const finalizeMut = useMutation({
    mutationFn: (mode: 'publish' | 'submit') =>
      mode === 'publish'
        ? teacherContentApi.publishAssessment(assessment!.id)
        : teacherContentApi.submitAssessmentForReview(assessment!.id),
    onSuccess: (updated, mode) => {
      setAssessment(updated)
      toast(
        mode === 'publish'
          ? 'تم اعتماد ونشر الورقة وتجميد نسخة الأسئلة نهائيًا (BR-07).'
          : 'تم إرسال المسودة إلى الأستاذ المالك للاعتماد والنشر.',
        'success',
      )
      notifyRefresh()
      onClose()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const toggleSelectBankQuestion = (id: string) => {
    setSelectedQuestionIds((prev) =>
      prev.includes(id) ? prev.filter((x) => x !== id) : [...prev, id],
    )
  }

  const quickCanSubmit = useMemo(() => {
    if (!quickPrompt.trim()) return false
    if (quickType === 'ESSAY' || quickType === 'TRUE_FALSE') return true
    const filled = quickOptions.filter((o) => o.text.trim().length > 0)
    return filled.length >= 2 && filled.some((o) => o.correct)
  }, [quickPrompt, quickType, quickOptions])

  const selectedCourseTitle =
    lockedHomeworkContext?.courseTitle ||
    assessment?.courseTitle ||
    coursesQ.data?.items.find((c) => c.id === courseId)?.title ||
    ''
  const selectedLessonTitle =
    lockedHomeworkContext?.lessonTitle ||
    assessment?.lessonTitle ||
    lessonsQ.data?.find((l) => l.id === lessonId)?.title ||
    ''

  const modalTitle = isFrozen
    ? `معاينة الورقة المجمدة: ${assessment?.title ?? ''}`
    : assessment
      ? `تجهيز ${assessment.kind === 'HOMEWORK' ? 'واجب الحصة' : 'لجنة الامتحان'}: ${assessment.title}`
      : lockedHomeworkContext
        ? 'إنشاء واجب الحصة الجديد'
        : 'معالج إنشاء لجنة امتحان أو واجب حصة'

  return (
    <Modal
      open={open}
      onClose={onClose}
      title={modalTitle}
      maxWidthClass="sm:max-w-4xl"
      footer={
        <div className="flex w-full flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            {step > 1 && !isFrozen && (
              <Button
                variant="outline"
                size="sm"
                onClick={() => setStep((prev) => (prev === 3 ? 2 : 1))}
              >
                <ArrowRight className="size-4" /> الخطوة السابقة
              </Button>
            )}
            <Button variant="ghost" size="sm" onClick={onClose}>
              {isFrozen ? 'إغلاق' : 'حفظ كمسودة وإغلاق'}
            </Button>
          </div>

          <div className="flex flex-wrap items-center gap-2">
            {step === 1 && isEditable && (
              <Button
                variant="primary"
                loading={saveStep1Mut.isPending}
                disabled={Boolean(step1InvalidReason)}
                onClick={() => saveStep1Mut.mutate()}
              >
                <span>{assessment ? 'حفظ التعديلات والانتقال للأسئلة' : 'حفظ المسودة والانتقال لاختيار الأسئلة'}</span>
                <ArrowLeft className="size-4" />
              </Button>
            )}

            {step === 2 && (
              <Button
                variant="primary"
                disabled={attachedQuestions.length === 0}
                onClick={() => setStep(3)}
              >
                <Eye className="size-4" />
                <span>التالي: معاينة ورقة الطالب ({formatNumber(attachedQuestions.length)} سؤال)</span>
              </Button>
            )}

            {step === 3 && assessment && !isFrozen && (
              <>
                {isOwner ? (
                  <Button
                    variant="sage"
                    loading={finalizeMut.isPending}
                    disabled={attachedQuestions.length === 0}
                    onClick={() => finalizeMut.mutate('publish')}
                  >
                    <Rocket className="size-4" /> اعتماد ونشر وتجميد الورقة الآن
                  </Button>
                ) : (
                  <Button
                    variant="sage"
                    loading={finalizeMut.isPending}
                    disabled={attachedQuestions.length === 0 || assessment.status === 'PENDING_REVIEW'}
                    onClick={() => finalizeMut.mutate('submit')}
                  >
                    <Send className="size-4" /> إرسال لاعتماد الأستاذ
                  </Button>
                )}
              </>
            )}
          </div>
        </div>
      }
    >
      <div className="space-y-5">
        {/* 3-Step Visual Stepper */}
        <ol className="grid grid-cols-3 gap-2" aria-label="خطوات تجهيز التقييم">
          {[
            { num: 1 as const, label: '١. الإعدادات والسياسات' },
            { num: 2 as const, label: '٢. اختيار الأسئلة' },
            { num: 3 as const, label: '٣. المعاينة والنشر' },
          ].map((s) => {
            const active = step === s.num
            const canClick =
              !isFrozen && (s.num === 1 || Boolean(assessment?.id)) && (s.num !== 3 || attachedQuestions.length > 0)
            return (
              <li key={s.num}>
                <button
                  type="button"
                  disabled={!canClick}
                  onClick={() => canClick && setStep(s.num)}
                  className={cn(
                    'w-full rounded-xl border px-3 py-2 text-xs sm:text-sm font-extrabold transition-colors text-center',
                    active
                      ? 'border-[var(--color-navy)] bg-[var(--color-navy)] text-white'
                      : canClick
                        ? 'border-[var(--color-line)] bg-[var(--color-parchment)]/55 text-[var(--color-navy)] hover:bg-[var(--color-parchment)]'
                        : 'border-[var(--color-line)]/50 bg-slate-50 text-[var(--color-muted)] opacity-65 cursor-not-allowed',
                  )}
                >
                  {s.label}
                </button>
              </li>
            )
          })}
        </ol>

        {/* ==================== STEP 1: SETTINGS & SEPARATED POLICIES ==================== */}
        {step === 1 && (
          <div className="space-y-4">
            {/* Kind selector (locked when editing or bound to a specific lesson) */}
            {!assessment && !lockedHomeworkContext && (
              <div className="grid gap-3 sm:grid-cols-2">
                <button
                  type="button"
                  onClick={() => applyKindDefaults('EXAM')}
                  className={cn(
                    'rounded-2xl border p-4 text-right transition-all space-y-1',
                    kind === 'EXAM'
                      ? 'border-[var(--color-navy)] bg-[var(--color-info-bg)]/50 ring-2 ring-[var(--color-navy)]/15'
                      : 'border-[var(--color-line)] bg-white hover:bg-[var(--color-surface-warm)]',
                  )}
                >
                  <div className="flex items-center justify-between">
                    <span className="font-extrabold text-[var(--color-navy)] flex items-center gap-2">
                      <ClipboardList className="size-4" /> لجنة امتحان مجدولة
                    </span>
                    <Badge tone="info">EXAM</Badge>
                  </div>
                  <p className="text-xs text-[var(--color-muted)]">
                    مرتبطة بالمقرر بموعد فتح وإغلاق ومدة محددة، وافتراضيًا محاولة واحدة وكشف بعد الإغلاق.
                  </p>
                </button>

                <button
                  type="button"
                  onClick={() => applyKindDefaults('HOMEWORK')}
                  className={cn(
                    'rounded-2xl border p-4 text-right transition-all space-y-1',
                    kind === 'HOMEWORK'
                      ? 'border-[var(--color-sage-dark)] bg-[var(--color-success-bg)]/45 ring-2 ring-[var(--color-sage-dark)]/15'
                      : 'border-[var(--color-line)] bg-white hover:bg-[var(--color-surface-warm)]',
                  )}
                >
                  <div className="flex items-center justify-between">
                    <span className="font-extrabold text-[var(--color-navy)] flex items-center gap-2">
                      <BookOpenCheck className="size-4" /> واجب حصة تطبيقي
                    </span>
                    <Badge tone="sage">HOMEWORK</Badge>
                  </div>
                  <p className="text-xs text-[var(--color-muted)]">
                    مرتبط بحصة واحدة مع موعد تسليم اختياري وتكرار تدريبي آمن دون تسريب نموذج الإجابة مبكرًا.
                  </p>
                </button>
              </div>
            )}

            {lockedHomeworkContext ? (
              <Alert tone="info" title="ربط مباشر بحصة محددة">
                سيتم ربط هذا الواجب تلقائيًا بالحصة{' '}
                <strong>{lockedHomeworkContext.lessonTitle || lockedHomeworkContext.lessonId}</strong> داخل المقرر{' '}
                <strong>{lockedHomeworkContext.courseTitle || lockedHomeworkContext.courseId}</strong>.
              </Alert>
            ) : (
              <div className="grid gap-3 sm:grid-cols-2">
                <Select
                  label="المقرر الدراسي"
                  value={courseId}
                  disabled={Boolean(assessment)}
                  onChange={(e) => {
                    setCourseId(e.target.value)
                    setLessonId('')
                  }}
                >
                  <option value="">اختر المقرر...</option>
                  {(coursesQ.data?.items ?? []).map((c) => (
                    <option key={c.id} value={c.id}>
                      {c.title}
                    </option>
                  ))}
                </Select>

                {kind === 'HOMEWORK' && (
                  <Select
                    label="الحصة المرتبطة بالواجب (إلزامي)"
                    value={lessonId}
                    onChange={(e) => setLessonId(e.target.value)}
                  >
                    <option value="">اختر الحصة...</option>
                    {(lessonsQ.data ?? []).map((l) => (
                      <option key={l.id} value={l.id}>
                        {l.title}
                      </option>
                    ))}
                  </Select>
                )}
              </div>
            )}

            <Input
              label={kind === 'HOMEWORK' ? 'عنوان واجب الحصة' : 'عنوان لجنة الامتحان'}
              required
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              placeholder={
                kind === 'HOMEWORK'
                  ? 'مثال: واجب الحصة الثالثة — مسائل قانون أوم'
                  : 'مثال: امتحان الفصل الأول الشامل'
              }
            />

            <Textarea
              label="تعليمات الطالب قبل البدء (اختياري)"
              value={instructions}
              onChange={(e) => setInstructions(e.target.value)}
              placeholder="مثال: راجع وحدات القياس جيدًا قبل التسليم، والوقت يُحتسب من لحظة الدخول."
            />

            {/* Timing & Attempts */}
            {kind === 'EXAM' ? (
              <div className="grid gap-3 sm:grid-cols-4">
                <Input
                  label="موعد فتح اللجنة"
                  type="datetime-local"
                  required
                  value={startsAt}
                  onChange={(e) => setStartsAt(e.target.value)}
                />
                <Input
                  label="موعد إغلاق اللجنة"
                  type="datetime-local"
                  required
                  value={endsAt}
                  onChange={(e) => setEndsAt(e.target.value)}
                />
                <Input
                  label="المدة (دقيقة)"
                  type="number"
                  min={1}
                  max={600}
                  required
                  value={durationMin}
                  onChange={(e) => setDurationMin(e.target.value)}
                />
                <Input
                  label="عدد المحاولات"
                  type="number"
                  min={1}
                  max={20}
                  required
                  value={maxAttempts}
                  onChange={(e) => setMaxAttempts(e.target.value)}
                />
              </div>
            ) : (
              <div className="grid gap-3 sm:grid-cols-3">
                <Input
                  label={needsDueDateForHomework ? 'آخر موعد للتسليم (إلزامي)' : 'آخر موعد للتسليم (اختياري)'}
                  type="datetime-local"
                  required={needsDueDateForHomework}
                  value={endsAt}
                  onChange={(e) => setEndsAt(e.target.value)}
                />
                <Input
                  label="مدة مؤقتة اختيارية (دقيقة)"
                  type="number"
                  min={1}
                  max={600}
                  value={durationMin}
                  onChange={(e) => setDurationMin(e.target.value)}
                  placeholder="مفتوح بدون مؤقت"
                />
                <Input
                  label="عدد المحاولات المسموحة"
                  type="number"
                  min={1}
                  max={20}
                  required
                  value={maxAttempts}
                  onChange={(e) => setMaxAttempts(e.target.value)}
                />
              </div>
            )}

            {/* 3 Independent Policies Box */}
            <Card tone="parchment" className="space-y-3">
              <div className="flex items-center gap-2">
                <ShieldCheck className="size-4 text-[var(--color-navy)]" />
                <h3 className="text-sm font-extrabold text-[var(--color-navy)]">
                  سياسات التقييم المنفصلة (النزاهة والدرجة الرسمية)
                </h3>
              </div>

              <div className="grid gap-3 sm:grid-cols-3">
                <Select
                  label="١. توقيت ظهور الدرجة"
                  value={resultPolicy}
                  onChange={(e) => setResultPolicy(e.target.value as ExamResultPolicy)}
                >
                  {EXAM_RESULT_POLICIES.map((p) => (
                    <option key={p} value={p}>
                      {EXAM_RESULT_POLICY_LABELS[p]}
                    </option>
                  ))}
                </Select>

                <Select
                  label="٢. توقيت كشف الحل النموذجي"
                  value={answerRevealPolicy}
                  onChange={(e) => setAnswerRevealPolicy(e.target.value as AnswerRevealPolicy)}
                >
                  {ANSWER_REVEAL_POLICIES.map((p) => (
                    <option key={p} value={p}>
                      {ANSWER_REVEAL_POLICY_LABELS[p]}
                    </option>
                  ))}
                </Select>

                <Select
                  label="٣. احتساب الدرجة الرسمية"
                  value={scoreAggregationPolicy}
                  onChange={(e) =>
                    setScoreAggregationPolicy(e.target.value as ScoreAggregationPolicy)
                  }
                >
                  {SCORE_AGGREGATION_POLICIES.map((p) => (
                    <option key={p} value={p}>
                      {SCORE_AGGREGATION_POLICY_LABELS[p]}
                    </option>
                  ))}
                </Select>
              </div>

              <div className="flex flex-wrap gap-4 pt-1 text-xs font-bold text-[var(--color-navy)]">
                <label className="inline-flex items-center gap-2 cursor-pointer">
                  <input
                    type="checkbox"
                    checked={shuffleQuestions}
                    onChange={(e) => setShuffleQuestions(e.target.checked)}
                  />
                  <span>خلط ترتيب الأسئلة لكل طالب</span>
                </label>
                <label className="inline-flex items-center gap-2 cursor-pointer">
                  <input
                    type="checkbox"
                    checked={shuffleOptions}
                    onChange={(e) => setShuffleOptions(e.target.checked)}
                  />
                  <span>خلط ترتيب الاختيارات</span>
                </label>
              </div>
            </Card>

            {step1InvalidReason && (
              <p className="text-xs font-bold text-[var(--color-warning)]">{step1InvalidReason}</p>
            )}
          </div>
        )}

        {/* ==================== STEP 2: PAGINATED MULTI-SELECT QUESTION PICKER + QUICK ADD ==================== */}
        {step === 2 && assessment && (
          <div className="space-y-4">
            {/* Summary Strip */}
            <div className="flex flex-wrap items-center justify-between gap-2 rounded-2xl border border-[var(--color-line)] bg-[var(--color-parchment)]/55 px-4 py-3">
              <div className="flex flex-wrap items-center gap-2 text-xs sm:text-sm font-extrabold text-[var(--color-navy)]">
                <span>الأسئلة المجمّعة: {formatNumber(attachedQuestions.length)}</span>
                <span>•</span>
                <span>إجمالي الدرجات: {formatNumber(liveTotalMarks)} درجة</span>
              </div>
              {(isOwner || canWriteQuestions) && isEditable && (
                <div className="flex flex-wrap items-center gap-2">
                  <Button
                    type="button"
                    size="sm"
                    variant="outline"
                    onClick={() => setWizardSmartImportOpen(true)}
                  >
                    <Sparkles className="size-3.5" /> استيراد ذكي بالمسح / النص
                  </Button>
                  <Button
                    type="button"
                    size="sm"
                    variant={quickOpen ? 'outline' : 'sage'}
                    onClick={() => setQuickOpen((v) => !v)}
                  >
                    <Plus className="size-3.5" />{' '}
                    {quickOpen ? 'إغلاق نموذج السؤال السريع' : 'إنشاء سؤال جديد وإضافته فورًا'}
                  </Button>
                </div>
              )}
            </div>

            {/* One-Click Question Group Import Bar (Wave 06 ISS-06) */}
            {(isOwner || canWriteQuestions) &&
              isEditable &&
              (wizardGroupsQ.data?.items.length ?? 0) > 0 && (
                <div className="flex flex-wrap items-end gap-2.5 rounded-2xl border border-[var(--color-line)] bg-white p-3.5">
                  <div className="flex-1 min-w-[220px]">
                    <Select
                      label="إدراج مجموعة أسئلة كاملة دفعة واحدة"
                      value={selectedGroupToImport}
                      onChange={(e) => setSelectedGroupToImport(e.target.value)}
                    >
                      <option value="">-- اختر مجموعة أسئلة نشطة --</option>
                      {(wizardGroupsQ.data?.items ?? []).map((g) => (
                        <option key={g.id} value={g.id}>
                          {g.name} ({formatNumber(g.activeQuestionCount)} سؤال •{' '}
                          {QUESTION_TYPE_LABELS[g.defaultType]})
                        </option>
                      ))}
                    </Select>
                  </div>
                  <Button
                    type="button"
                    size="sm"
                    variant="primary"
                    loading={importGroupMut.isPending}
                    disabled={!selectedGroupToImport}
                    onClick={() => importGroupMut.mutate(selectedGroupToImport)}
                  >
                    <Layers className="size-4" /> إدراج المجموعة في الورقة
                  </Button>
                </div>
              )}

            {/* Inline Quick-Create Question Form (Section F) */}
            {quickOpen && isEditable && (
              <Card tone="parchment" className="space-y-3 border-[var(--color-sage-dark)]/40">
                <h3 className="text-sm font-extrabold text-[var(--color-navy)]">
                  إضافة سؤال جديد إلى الخزانة وربطه بهذه الورقة مباشرة
                </h3>
                <div className="grid gap-3 sm:grid-cols-3">
                  <Select
                    label="نوع السؤال"
                    value={quickType}
                    onChange={(e) => setQuickType(e.target.value as QuestionType)}
                  >
                    <option value="MCQ_SINGLE">{QUESTION_TYPE_LABELS.MCQ_SINGLE}</option>
                    <option value="MCQ_MULTI">{QUESTION_TYPE_LABELS.MCQ_MULTI}</option>
                    <option value="TRUE_FALSE">{QUESTION_TYPE_LABELS.TRUE_FALSE}</option>
                    <option value="ESSAY">{QUESTION_TYPE_LABELS.ESSAY}</option>
                  </Select>
                  <Input
                    label="الدرجة"
                    type="number"
                    min={0.5}
                    step={0.5}
                    value={quickMarks}
                    onChange={(e) => setQuickMarks(e.target.value)}
                  />
                  <Select
                    label="الصعوبة"
                    value={quickDifficulty}
                    onChange={(e) => setQuickDifficulty(e.target.value as QuestionDifficulty)}
                  >
                    <option value="EASY">{DIFFICULTY_LABELS.EASY}</option>
                    <option value="MEDIUM">{DIFFICULTY_LABELS.MEDIUM}</option>
                    <option value="HARD">{DIFFICULTY_LABELS.HARD}</option>
                  </Select>
                </div>

                <Textarea
                  label="نص السؤال"
                  required
                  value={quickPrompt}
                  onChange={(e) => setQuickPrompt(e.target.value)}
                  placeholder="اكتب نص السؤال بوضوح..."
                />

                <Input
                  label="الموضوع / الباب (اختياري)"
                  value={quickTopic}
                  onChange={(e) => setQuickTopic(e.target.value)}
                  placeholder="مثال: قانون كيرشوف"
                />

                {quickType === 'TRUE_FALSE' && (
                  <Select
                    label="الإجابة الصحيحة"
                    value={quickOptions[0]?.correct ? 'TRUE' : 'FALSE'}
                    onChange={(e) =>
                      setQuickOptions([
                        { text: 'صح', correct: e.target.value === 'TRUE' },
                        { text: 'خطأ', correct: e.target.value === 'FALSE' },
                      ])
                    }
                  >
                    <option value="TRUE">صح</option>
                    <option value="FALSE">خطأ</option>
                  </Select>
                )}

                {(quickType === 'MCQ_SINGLE' || quickType === 'MCQ_MULTI') && (
                  <div className="space-y-2">
                    <p className="text-xs font-extrabold text-[var(--color-navy)]">
                      الاختيارات (حدّد الصحيح):
                    </p>
                    {quickOptions.map((opt, idx) => (
                      <div key={idx} className="flex items-center gap-2">
                        <input
                          type={quickType === 'MCQ_MULTI' ? 'checkbox' : 'radio'}
                          name="quick-correct-opt"
                          checked={opt.correct}
                          onChange={() =>
                            setQuickOptions((prev) =>
                              prev.map((o, i) =>
                                quickType === 'MCQ_MULTI'
                                  ? i === idx
                                    ? { ...o, correct: !o.correct }
                                    : o
                                  : { ...o, correct: i === idx },
                              ),
                            )
                          }
                        />
                        <input
                          type="text"
                          value={opt.text}
                          onChange={(e) =>
                            setQuickOptions((prev) =>
                              prev.map((o, i) => (i === idx ? { ...o, text: e.target.value } : o)),
                            )
                          }
                          placeholder={`الاختيار ${idx + 1}`}
                          className="flex-1 min-h-9 rounded-lg border border-[var(--color-line)] bg-white px-3 text-sm"
                        />
                      </div>
                    ))}
                  </div>
                )}

                <Input
                  label="الشرح النموذجي (اختياري)"
                  value={quickExplanation}
                  onChange={(e) => setQuickExplanation(e.target.value)}
                />

                <div className="flex justify-end gap-2">
                  <Button size="sm" variant="ghost" onClick={() => setQuickOpen(false)}>
                    إلغاء
                  </Button>
                  <Button
                    size="sm"
                    variant="primary"
                    loading={quickCreateAndAddMut.isPending}
                    disabled={!quickCanSubmit}
                    onClick={() => quickCreateAndAddMut.mutate()}
                  >
                    حفظ السؤال وإضافته للورقة
                  </Button>
                </div>
              </Card>
            )}

            {/* Paginated Searchable Question Bank Picker */}
            {isEditable && (
              <div className="space-y-3 rounded-2xl border border-[var(--color-line)] bg-white p-4">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <h3 className="text-sm font-extrabold text-[var(--color-navy)]">
                    خزانة الأسئلة — حدّد أكثر من سؤال وأضفهم دفعة واحدة
                  </h3>
                  <Button
                    size="sm"
                    variant="primary"
                    loading={batchAddMut.isPending}
                    disabled={selectedQuestionIds.length === 0}
                    onClick={() => batchAddMut.mutate(selectedQuestionIds)}
                  >
                    <CheckCircle2 className="size-4" /> إضافة المحدد دفعة واحدة (
                    {formatNumber(selectedQuestionIds.length)})
                  </Button>
                </div>

                <div className="grid gap-2.5 sm:grid-cols-4 items-end">
                  <SearchField
                    value={bankSearch}
                    onChange={(v) => {
                      setBankSearch(v)
                      setBankPage(1)
                    }}
                    placeholder="ابحث في نص السؤال..."
                  />
                  <Select
                    label="النوع"
                    value={bankType}
                    onChange={(e) => {
                      setBankType(e.target.value as QuestionType | '')
                      setBankPage(1)
                    }}
                  >
                    <option value="">كل الأنواع</option>
                    <option value="MCQ_SINGLE">{QUESTION_TYPE_LABELS.MCQ_SINGLE}</option>
                    <option value="MCQ_MULTI">{QUESTION_TYPE_LABELS.MCQ_MULTI}</option>
                    <option value="TRUE_FALSE">{QUESTION_TYPE_LABELS.TRUE_FALSE}</option>
                    <option value="ESSAY">{QUESTION_TYPE_LABELS.ESSAY}</option>
                  </Select>
                  <Select
                    label="الصعوبة"
                    value={bankDifficulty}
                    onChange={(e) => {
                      setBankDifficulty(e.target.value as QuestionDifficulty | '')
                      setBankPage(1)
                    }}
                  >
                    <option value="">كل المستويات</option>
                    <option value="EASY">{DIFFICULTY_LABELS.EASY}</option>
                    <option value="MEDIUM">{DIFFICULTY_LABELS.MEDIUM}</option>
                    <option value="HARD">{DIFFICULTY_LABELS.HARD}</option>
                  </Select>
                  <Input
                    label="الموضوع"
                    value={bankTopic}
                    onChange={(e) => {
                      setBankTopic(e.target.value)
                      setBankPage(1)
                    }}
                    placeholder="الموضوع / الباب..."
                  />
                </div>

                {bankQuestionsQ.isLoading ? (
                  <SkeletonBlocks rows={3} />
                ) : (bankQuestionsQ.data?.items.length ?? 0) === 0 ? (
                  <p className="text-xs text-center text-[var(--color-muted)] py-4">
                    لا توجد أسئلة مطابقة للبحث في الخزانة حاليًا.
                  </p>
                ) : (
                  <div className="space-y-2">
                    {bankQuestionsQ.data!.items.map((bq) => {
                      const alreadyAdded = attachedSourceIds.has(bq.id)
                      const checked = selectedQuestionIds.includes(bq.id)
                      return (
                        <label
                          key={bq.id}
                          className={cn(
                            'flex items-start gap-3 rounded-xl border p-3 text-sm transition-colors',
                            alreadyAdded
                              ? 'border-[var(--color-line)]/60 bg-slate-50/80 opacity-75 cursor-not-allowed'
                              : checked
                                ? 'border-[var(--color-navy)] bg-[var(--color-info-bg)]/40 cursor-pointer'
                                : 'border-[var(--color-line)] bg-white hover:bg-[var(--color-surface-warm)] cursor-pointer',
                          )}
                        >
                          <input
                            type="checkbox"
                            className="mt-1"
                            disabled={alreadyAdded}
                            checked={alreadyAdded || checked}
                            onChange={() => !alreadyAdded && toggleSelectBankQuestion(bq.id)}
                          />
                          <div className="min-w-0 flex-1 space-y-1">
                            <p className="font-bold text-[var(--color-navy)] leading-snug">
                              {bq.prompt}
                            </p>
                            <div className="flex flex-wrap items-center gap-1.5 text-xs text-[var(--color-muted)]">
                              <Badge tone="neutral">{QUESTION_TYPE_LABELS[bq.type]}</Badge>
                              <Badge tone="info">{DIFFICULTY_LABELS[bq.difficulty]}</Badge>
                              <span>{formatNumber(bq.marks)} درجة</span>
                              {bq.topic && <span>• {bq.topic}</span>}
                              {alreadyAdded && <Badge tone="success">مضاف بالفعل</Badge>}
                            </div>
                          </div>
                        </label>
                      )
                    })}

                    <Pagination
                      page={bankQuestionsQ.data!.uiPage}
                      pageSize={bankQuestionsQ.data!.size}
                      total={bankQuestionsQ.data!.totalElements}
                      onPageChange={setBankPage}
                    />
                  </div>
                )}
              </div>
            )}

            {/* Attached Questions List */}
            <div className="space-y-2">
              <h3 className="text-sm font-extrabold text-[var(--color-navy)]">
                الأسئلة المضافة للورقة ({formatNumber(attachedQuestions.length)})
              </h3>
              {examQuestionsQ.isLoading ? (
                <SkeletonBlocks rows={2} />
              ) : attachedQuestions.length === 0 ? (
                <Alert tone="warning" title="الورقة فارغة حاليًا">
                  أضف سؤالًا واحدًا على الأقل من خزانة الأسئلة أو عبر الإنشاء السريع قبل المعاينة والنشر.
                </Alert>
              ) : (
                <ul className="space-y-2">
                  {attachedQuestions.map((eq, idx) => (
                    <li
                      key={eq.id}
                      className="rounded-xl border border-[var(--color-line)] bg-[var(--color-surface-warm)] p-3 flex items-center justify-between gap-2 text-sm"
                    >
                      <div className="min-w-0">
                        <p className="font-bold text-[var(--color-navy)]">
                          س{formatNumber(idx + 1)}: {eq.text}
                        </p>
                        <p className="text-xs text-[var(--color-muted)]">
                          {QUESTION_TYPE_LABELS[eq.type]} • {formatNumber(eq.marks)} درجة
                        </p>
                      </div>
                      {isEditable && (
                        <Button
                          size="sm"
                          variant="ghost"
                          aria-label="إزالة السؤال"
                          onClick={() => removeQuestionMut.mutate(eq.id)}
                        >
                          <Trash2 className="size-4 text-[var(--color-danger)]" />
                        </Button>
                      )}
                    </li>
                  ))}
                </ul>
              )}
            </div>
          </div>
        )}

        {/* ==================== STEP 3: STUDENT PAPER PREVIEW & PUBLISH ==================== */}
        {step === 3 && assessment && (
          <div className="space-y-4">
            {isFrozen && (
              <Alert tone="info" title="نسخة الأسئلة مجمدة نهائيًا (BR-07)">
                لا يمكن تعديل إعدادات أو أسئلة هذه الورقة بعد النشر لحماية عدالة محاولات الطلاب.
              </Alert>
            )}

            {!isFrozen && attachedQuestions.length === 0 && (
              <Alert tone="danger" title="لا يمكن النشر بدون أسئلة">
                ارجع إلى الخطوة الثانية وأضف سؤالًا واحدًا على الأقل لتتمكن من النشر أو الإرسال للاعتماد.
              </Alert>
            )}

            {/* Paper Header Preview */}
            <Card tone="parchment" className="space-y-3">
              <div className="flex flex-wrap items-start justify-between gap-2">
                <div className="space-y-1">
                  <div className="flex flex-wrap items-center gap-2">
                    <Badge tone={assessment.kind === 'HOMEWORK' ? 'sage' : 'info'}>
                      {assessment.kind === 'HOMEWORK' ? 'واجب حصة' : 'لجنة امتحان'}
                    </Badge>
                    <PublishBadge status={assessment.status} />
                  </div>
                  <h3 className="text-lg font-extrabold text-[var(--color-navy)]">
                    {assessment.title}
                  </h3>
                  <p className="text-xs text-[var(--color-muted)]">
                    {selectedCourseTitle && <span>المقرر: {selectedCourseTitle}</span>}
                    {selectedLessonTitle && <span> • الحصة: {selectedLessonTitle}</span>}
                  </p>
                </div>

                <div className="text-left space-y-1 text-xs font-extrabold text-[var(--color-navy)]">
                  <div>عدد الأسئلة: {formatNumber(attachedQuestions.length)}</div>
                  <div>الدرجة الكلية: {formatNumber(liveTotalMarks)} درجة</div>
                  <div>المحاولات: {formatNumber(assessment.maxAttempts)}</div>
                </div>
              </div>

              <div className="flex flex-wrap gap-2 text-xs">
                {assessment.durationMin && (
                  <Badge tone="neutral">
                    <Clock className="size-3 inline me-1" />
                    المدة: {formatNumber(assessment.durationMin)} دقيقة
                  </Badge>
                )}
                {assessment.startsAt && (
                  <Badge tone="neutral">يبدأ: {formatDate(assessment.startsAt, true)}</Badge>
                )}
                {assessment.endsAt && (
                  <Badge tone="warning">
                    {assessment.kind === 'HOMEWORK' ? 'آخر موعد:' : 'يُغلق:'}{' '}
                    {formatDate(assessment.endsAt, true)}
                  </Badge>
                )}
              </div>

              <div className="grid gap-2 sm:grid-cols-3 text-xs pt-2 border-t border-[var(--color-line)]/60">
                <div>
                  <span className="text-[var(--color-muted)] block">ظهور الدرجة:</span>
                  <strong className="text-[var(--color-navy)]">
                    {EXAM_RESULT_POLICY_LABELS[assessment.resultPolicy]}
                  </strong>
                </div>
                <div>
                  <span className="text-[var(--color-muted)] block">كشف نموذج الإجابة:</span>
                  <strong className="text-[var(--color-navy)]">
                    {
                      ANSWER_REVEAL_POLICY_LABELS[
                        assessment.answerRevealPolicy ?? 'AFTER_ALL_ATTEMPTS'
                      ]
                    }
                  </strong>
                </div>
                <div>
                  <span className="text-[var(--color-muted)] block">الدرجة الرسمية:</span>
                  <strong className="text-[var(--color-navy)]">
                    {
                      SCORE_AGGREGATION_POLICY_LABELS[
                        assessment.scoreAggregationPolicy ??
                          (assessment.kind === 'EXAM' ? 'FIRST_ATTEMPT' : 'HIGHEST_SCORE')
                      ]
                    }
                  </strong>
                </div>
              </div>

              {assessment.instructions && (
                <div className="rounded-xl bg-white/80 border border-[var(--color-line)] p-3 text-xs text-[var(--color-navy)]">
                  <strong>تعليمات الطالب:</strong> {assessment.instructions}
                </div>
              )}
            </Card>

            {/* Student Paper Questions Preview */}
            <div className="space-y-3">
              <h4 className="text-sm font-extrabold text-[var(--color-navy)]">
                معاينة ورقة الأسئلة كما سيراها الطالب
              </h4>
              {attachedQuestions.map((qn, idx) => (
                <Card key={qn.id} className="space-y-2.5 text-sm">
                  <div className="flex items-start justify-between gap-2">
                    <p className="font-extrabold text-[var(--color-navy)] leading-relaxed">
                      س{formatNumber(idx + 1)}: {qn.text}
                    </p>
                    <Badge tone="neutral" className="shrink-0">
                      {QUESTION_TYPE_LABELS[qn.type]} • {formatNumber(qn.marks)} د
                    </Badge>
                  </div>
                  {resolveMediaUrl(qn.imageUrl ?? qn.imageKey) && (
                    <img
                      src={resolveMediaUrl(qn.imageUrl ?? qn.imageKey)!}
                      alt="صورة السؤال"
                      className="max-h-44 rounded-xl border border-[var(--color-line)] object-contain"
                    />
                  )}
                  {qn.type === 'ESSAY' ? (
                    <div className="rounded-xl border border-dashed border-[var(--color-line)] bg-[var(--color-surface-warm)] p-2.5 text-xs text-[var(--color-muted)]">
                      مساحة إجابة مقالية للطالب (تُصحّح يدويًا في قسم الجرد المقالي).
                    </div>
                  ) : (
                    <ul className="space-y-1.5">
                      {qn.options.map((opt) => (
                        <li
                          key={opt.id}
                          className={cn(
                            'rounded-xl border px-3 py-1.5 text-xs font-semibold flex items-center justify-between',
                            opt.correct
                              ? 'border-[var(--color-success)] bg-[var(--color-success-bg)]/45 text-[var(--color-success)]'
                              : 'border-[var(--color-line)]/70 bg-white text-[var(--color-charcoal)]',
                          )}
                        >
                          <span>{opt.text}</span>
                          {opt.correct && <Badge tone="success">الإجابة الصحيحة</Badge>}
                        </li>
                      ))}
                    </ul>
                  )}
                </Card>
              ))}
            </div>
          </div>
        )}

        {assessment && isEditable && (isOwner || canWriteQuestions) && (
          <SmartQuestionImportModal
            open={wizardSmartImportOpen}
            onClose={() => setWizardSmartImportOpen(false)}
            canDraftAssessments
            targetAssessmentId={assessment.id}
            targetAssessmentTitle={assessment.title}
            onSaved={() => {
              void qc.invalidateQueries({ queryKey: ['teacher-exam-questions', assessment.id] })
              notifyRefresh()
            }}
          />
        )}
      </div>
    </Modal>
  )
}
