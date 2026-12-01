import { useEffect, useMemo, useRef, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  AlertTriangle,
  Camera,
  CheckCircle2,
  FileText,
  FileUp,
  FolderPlus,
  Layers,
  Plus,
  Sparkles,
  Trash2,
} from 'lucide-react'
import { ApiClientError, getArabicErrorMessage } from '@/api/http'
import { QUESTION_TYPE_LABELS, type QuestionType } from '@/api/student-assessments-api'
import {
  DIFFICULTY_LABELS,
  teacherContentApi,
  type BatchCreateQuestionsPayload,
  type ExtractedQuestionDraftDto,
  type ExtractionResultDto,
  type QuestionDifficulty,
} from '@/api/teacher-content-api'
import {
  Alert,
  Badge,
  Button,
  Card,
  Input,
  Modal,
  Select,
  Tabs,
  Textarea,
  useToast,
} from '@/components/ui'
import { formatNumber } from '@/lib/format'

export interface SmartQuestionImportModalProps {
  open: boolean
  onClose: () => void
  canDraftAssessments?: boolean
  defaultGroupId?: string | null
  targetAssessmentId?: string | null
  targetAssessmentTitle?: string | null
  onSaved?: () => void
}

type SourceTab = 'MEDIA' | 'TEXT'
type DestinationMode = 'NEW_GROUP' | 'EXISTING_GROUP' | 'STANDALONE'

interface StagingOptionState {
  text: string
  correct: boolean
}

interface StagingQuestionItem {
  localId: string
  stem: string
  questionType: QuestionType
  difficulty: QuestionDifficulty
  marks: string
  topic: string
  explanation: string
  options: StagingOptionState[]
  answerOriginallyMissing: boolean
  containsMathOrEquation: boolean
  requiresExplicitReviewAck: boolean
  humanReviewed: boolean
  confidence: number
  pageNumber: number | null
  sourceFileName: string | null
  warnings: string[]
}

const SAMPLE_STRUCTURED_TEXT = `س1: ما وحدة قياس القوة في النظام الدولي للوحدات؟
أ) الجول
ب) النيوتن
ج) الوات
د) الباسكال
الإجابة: ب
التفسير: القوة تُقاس بالنيوتن (kg·m/s²).

س2: إذا كانت طاقة الحركة K = 1/2 m v^2 وتضاعفت السرعة، فماذا يحدث لطاقة الحركة؟
أ) تزداد للضعف
ب) تزداد أربع مرات
ج) تقل للنصف
د) تظل ثابتة

س3: التيار المستمر ثابت الشدة والاتجاه بمرور الزمن (صح أم خطأ)
الإجابة: صح`

function generateIdempotencyKey(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return `qbatch-${crypto.randomUUID()}`
  }
  return `qbatch-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`
}

function mapDraftToStagingItem(
  draft: ExtractedQuestionDraftDto,
  idx: number,
  defaultDiff: QuestionDifficulty,
  defaultMarks: string,
  defaultTopic: string,
): StagingQuestionItem {
  const qType = draft.questionType
  const suggestedSet = new Set(draft.suggestedCorrectIndices ?? [])
  const answerMissing = qType !== 'ESSAY' && (!draft.suggestedCorrectIndices || draft.suggestedCorrectIndices.length === 0)

  let options: StagingOptionState[] = []
  if (qType === 'TRUE_FALSE') {
    const firstChoice = draft.choices[0] ?? 'صح'
    const secondChoice = draft.choices[1] ?? 'خطأ'
    options = [
      { text: firstChoice, correct: suggestedSet.has(0) },
      { text: secondChoice, correct: suggestedSet.has(1) },
    ]
  } else if (qType !== 'ESSAY') {
    const baseChoices =
      draft.choices.length >= 2 ? draft.choices.slice(0, 6) : [...draft.choices, '', ''].slice(0, 4)
    options = baseChoices.map((text, cIdx) => ({
      text,
      correct: suggestedSet.has(cIdx),
    }))
  }

  const needsExplicitAck =
    draft.containsMathOrEquation ||
    draft.confidence < 0.8 ||
    draft.warnings.some((w) => !w.includes('لم تظهر الإجابة الصحيحة'))

  return {
    localId: `stg-${idx}-${Math.random().toString(36).slice(2, 7)}`,
    stem: draft.stem,
    questionType: qType,
    difficulty: defaultDiff,
    marks: defaultMarks,
    topic: defaultTopic,
    explanation: draft.explanation ?? '',
    options,
    answerOriginallyMissing: answerMissing,
    containsMathOrEquation: draft.containsMathOrEquation,
    requiresExplicitReviewAck: needsExplicitAck,
    humanReviewed: !needsExplicitAck,
    confidence: draft.confidence,
    pageNumber: draft.pageNumber,
    sourceFileName: draft.sourceFileName,
    warnings: draft.warnings ?? [],
  }
}

export function SmartQuestionImportModal({
  open,
  onClose,
  canDraftAssessments = false,
  defaultGroupId = null,
  targetAssessmentId = null,
  targetAssessmentTitle = null,
  onSaved,
}: SmartQuestionImportModalProps) {
  const qc = useQueryClient()
  const toast = useToast()

  const cameraInputRef = useRef<HTMLInputElement | null>(null)
  const filesInputRef = useRef<HTMLInputElement | null>(null)

  const [stage, setStage] = useState<'INPUT' | 'REVIEW'>('INPUT')
  const [sourceTab, setSourceTab] = useState<SourceTab>('MEDIA')
  const [files, setFiles] = useState<File[]>([])
  const [rawText, setRawText] = useState('')
  const [preferredType, setPreferredType] = useState<QuestionType | ''>('')

  const [extractionMeta, setExtractionMeta] = useState<Omit<ExtractionResultDto, 'items'> | null>(null)
  const [stagingItems, setStagingItems] = useState<StagingQuestionItem[]>([])
  const [idempotencyKey, setIdempotencyKey] = useState<string>(() => generateIdempotencyKey())

  const [destinationMode, setDestinationMode] = useState<DestinationMode>(
    defaultGroupId ? 'EXISTING_GROUP' : 'NEW_GROUP',
  )
  const [selectedExistingGroupId, setSelectedExistingGroupId] = useState<string>(defaultGroupId ?? '')
  const [groupName, setGroupName] = useState('')
  const [groupTag, setGroupTag] = useState('')
  const [groupTopic, setGroupTopic] = useState('')
  const [defaultType, setDefaultType] = useState<QuestionType>('MCQ_SINGLE')
  const [defaultDifficulty, setDefaultDifficulty] = useState<QuestionDifficulty>('MEDIUM')
  const [defaultMarks, setDefaultMarks] = useState('2')
  const [attachAssessmentId, setAttachAssessmentId] = useState<string>(targetAssessmentId ?? '')

  useEffect(() => {
    if (!open) return
    setStage('INPUT')
    setFiles([])
    setRawText('')
    setExtractionMeta(null)
    setStagingItems([])
    setIdempotencyKey(generateIdempotencyKey())
    setDestinationMode(defaultGroupId ? 'EXISTING_GROUP' : 'NEW_GROUP')
    setSelectedExistingGroupId(defaultGroupId ?? '')
    setAttachAssessmentId(targetAssessmentId ?? '')
  }, [open, defaultGroupId, targetAssessmentId])

  const capabilitiesQ = useQuery({
    queryKey: ['question-extraction-capabilities'],
    queryFn: () => teacherContentApi.getExtractionCapabilities(),
    enabled: open,
  })

  const groupsQ = useQuery({
    queryKey: ['teacher-question-groups', 'ACTIVE'],
    queryFn: () => teacherContentApi.listQuestionGroups({ status: 'ACTIVE', size: 50 }),
    enabled: open,
  })

  const editableAssessmentsQ = useQuery({
    queryKey: ['teacher-editable-assessments-for-import'],
    queryFn: async () => {
      const page = await teacherContentApi.listAssessments({ size: 50 })
      return page.items.filter((a) => a.status === 'DRAFT' || a.status === 'REJECTED')
    },
    enabled: open && canDraftAssessments && !targetAssessmentId,
  })

  const maxFiles = capabilitiesQ.data?.maxFiles ?? 10
  const maxTotalBytes = capabilitiesQ.data?.maxTotalBytes ?? 15 * 1024 * 1024

  const handleAppendFiles = (fileList: FileList | null) => {
    if (!fileList || fileList.length === 0) return
    const incoming = Array.from(fileList)
    const merged = [...files, ...incoming]
    if (merged.length > maxFiles) {
      toast(`الحد الأقصى هو ${formatNumber(maxFiles)} ملفات في الاستخراج الواحد.`, 'danger')
      return
    }
    const totalBytes = merged.reduce((sum, f) => sum + f.size, 0)
    if (totalBytes > maxTotalBytes) {
      const mb = Math.round(maxTotalBytes / (1024 * 1024))
      toast(`إجمالي حجم الملفات يتجاوز الحد المسموح (${formatNumber(mb)} ميجابايت).`, 'danger')
      return
    }
    setFiles(merged)
  }

  const extractMut = useMutation({
    mutationFn: () =>
      teacherContentApi.extractQuestionsToStaging({
        files: files.length > 0 ? files : undefined,
        rawText: rawText.trim() || undefined,
        preferredType,
      }),
    onSuccess: (res) => {
      if (res.items.length === 0) {
        toast('لم يتم العثور على أسئلة واضحة في المدخلات؛ راجع النص أو الصورة وحاول ثانية.', 'danger')
        return
      }
      setExtractionMeta({
        providerUsed: res.providerUsed,
        visionConfigured: res.visionConfigured,
        fallbackUsed: res.fallbackUsed,
        processedFiles: res.processedFiles,
        totalPagesInspected: res.totalPagesInspected,
        globalWarnings: res.globalWarnings,
      })
      const initialItems = res.items.map((item, idx) =>
        mapDraftToStagingItem(item, idx, defaultDifficulty, defaultMarks, groupTopic),
      )
      setStagingItems(initialItems)
      setIdempotencyKey(generateIdempotencyKey())
      if (!groupName.trim()) {
        const firstSrc = res.items[0]?.sourceFileName
        setGroupName(
          firstSrc && firstSrc !== 'نص مُلصق'
            ? `مجموعة مستخرجة — ${firstSrc}`
            : `مجموعة أسئلة (${formatNumber(res.items.length)} سؤال)`,
        )
      }
      setStage('REVIEW')
      toast(
        `تم استخراج ${formatNumber(res.items.length)} سؤال في ساحة المراجعة المؤقتة — راجعها قبل الحفظ النهائي.`,
        'info',
      )
    },
    onError: (err) => {
      if (err instanceof ApiClientError && err.code === 'ASM-015') {
        setSourceTab('TEXT')
      }
      toast(getArabicErrorMessage(err), 'danger')
    },
  })

  const applyDefaultsToAll = () => {
    setStagingItems((prev) =>
      prev.map((item) => {
        const nextType = defaultType
        let nextOptions = item.options
        if (nextType === 'ESSAY') {
          nextOptions = []
        } else if (nextType === 'TRUE_FALSE' && item.questionType !== 'TRUE_FALSE') {
          nextOptions = [
            { text: 'صح', correct: false },
            { text: 'خطأ', correct: false },
          ]
        } else if (nextType !== 'TRUE_FALSE' && nextOptions.length < 2) {
          nextOptions = [
            { text: '', correct: false },
            { text: '', correct: false },
            { text: '', correct: false },
            { text: '', correct: false },
          ]
        }
        return {
          ...item,
          questionType: nextType,
          difficulty: defaultDifficulty,
          marks: defaultMarks,
          topic: groupTopic.trim() || item.topic,
          options: nextOptions,
        }
      }),
    )
    toast('تم تعميم الإعدادات الافتراضية على جميع الأسئلة مع بقاء التعديل الفردي متاحًا.', 'info')
  }

  const updateItem = (localId: string, updater: (prev: StagingQuestionItem) => StagingQuestionItem) => {
    setStagingItems((prev) => prev.map((it) => (it.localId === localId ? updater(it) : it)))
  }

  const removeItem = (localId: string) => {
    setStagingItems((prev) => prev.filter((it) => it.localId !== localId))
  }

  const reviewValidation = useMemo(() => {
    let missingPromptCount = 0
    let missingAnswerCount = 0
    let invalidOptionsCount = 0
    let unreviewedWarningCount = 0

    for (const it of stagingItems) {
      if (!it.stem.trim()) missingPromptCount++
      if (it.requiresExplicitReviewAck && !it.humanReviewed) unreviewedWarningCount++
      if (it.questionType !== 'ESSAY') {
        const nonEmptyOpts = it.options.filter((o) => o.text.trim().length > 0)
        const minOpts = 2
        if (nonEmptyOpts.length < minOpts) {
          invalidOptionsCount++
        }
        const correctCount = nonEmptyOpts.filter((o) => o.correct).length
        if (it.questionType === 'MCQ_SINGLE' || it.questionType === 'TRUE_FALSE') {
          if (correctCount !== 1) missingAnswerCount++
        } else if (it.questionType === 'MCQ_MULTI') {
          if (correctCount < 1) missingAnswerCount++
        }
      }
    }

    const groupMissing =
      (destinationMode === 'NEW_GROUP' && !groupName.trim()) ||
      (destinationMode === 'EXISTING_GROUP' && !selectedExistingGroupId)

    const canSave =
      stagingItems.length > 0 &&
      !groupMissing &&
      missingPromptCount === 0 &&
      missingAnswerCount === 0 &&
      invalidOptionsCount === 0 &&
      unreviewedWarningCount === 0

    return {
      missingPromptCount,
      missingAnswerCount,
      invalidOptionsCount,
      unreviewedWarningCount,
      groupMissing,
      canSave,
    }
  }, [stagingItems, destinationMode, groupName, selectedExistingGroupId])

  const batchSaveMut = useMutation({
    mutationFn: async () => {
      const parsedDefaultMarks = Math.max(0.5, Number(defaultMarks) || 1)
      const payload: BatchCreateQuestionsPayload = {
        idempotencyKey,
        existingGroupId: destinationMode === 'EXISTING_GROUP' ? selectedExistingGroupId : undefined,
        newGroup:
          destinationMode === 'NEW_GROUP'
            ? {
                name: groupName.trim(),
                tag: groupTag.trim() || null,
                topic: groupTopic.trim() || null,
                defaultType,
                defaultDifficulty,
                defaultMarks: parsedDefaultMarks,
              }
            : undefined,
        defaultType,
        defaultDifficulty,
        defaultMarks: parsedDefaultMarks,
        defaultTopic: groupTopic.trim() || null,
        defaultTags: groupTag.trim() ? [groupTag.trim()] : undefined,
        items: stagingItems.map((it) => {
          const itemMarks = Math.max(0.5, Number(it.marks) || parsedDefaultMarks)
          const cleanedOptions =
            it.questionType === 'ESSAY'
              ? []
              : it.options
                  .filter((o) => o.text.trim())
                  .map((o, idx) => ({
                    text: o.text.trim(),
                    correct: o.correct,
                    sortOrder: idx,
                  }))
          return {
            type: it.questionType,
            prompt: it.stem.trim(),
            marks: itemMarks,
            difficulty: it.difficulty,
            topic: it.topic.trim() || null,
            explanation: it.explanation.trim() || null,
            explanationPolicy: 'AFTER_RESULTS_RELEASE',
            options: cleanedOptions,
          }
        }),
      }

      const savedBatch = await teacherContentApi.batchCreateQuestions(payload, idempotencyKey)

      const chosenAssessmentId = targetAssessmentId || attachAssessmentId
      if (chosenAssessmentId) {
        if (savedBatch.group?.id) {
          await teacherContentApi.addQuestionGroupToExam(chosenAssessmentId, savedBatch.group.id)
        } else if (savedBatch.questions.length > 0) {
          await teacherContentApi.batchAddQuestionsToExam(
            chosenAssessmentId,
            savedBatch.questions.map((q) => ({ questionId: q.id })),
          )
        }
      }

      return { savedBatch, attachedToAssessment: Boolean(chosenAssessmentId) }
    },
    onSuccess: ({ savedBatch, attachedToAssessment }) => {
      void qc.invalidateQueries({ queryKey: ['teacher-questions'] })
      void qc.invalidateQueries({ queryKey: ['teacher-question-groups'] })
      void qc.invalidateQueries({ queryKey: ['wizard-bank-questions'] })
      if (attachedToAssessment) {
        void qc.invalidateQueries({ queryKey: ['teacher-exam-questions'] })
        void qc.invalidateQueries({ queryKey: ['teacher-assessments'] })
      }
      toast(
        attachedToAssessment
          ? `تم حفظ ${formatNumber(savedBatch.questions.length)} سؤال ذريًا وإدراجها في مسودة التقييم بنجاح.`
          : `تم اعتماد وحفظ ${formatNumber(savedBatch.questions.length)} سؤال في خزانة الأسئلة بنجاح.`,
        'success',
      )
      onSaved?.()
      onClose()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  return (
    <Modal
      open={open}
      onClose={onClose}
      title={
        stage === 'INPUT'
          ? 'المسح والاستيراد الذكي للأسئلة (كاميرا / PDF / نص)'
          : `ساحة المراجعة والاعتماد البشري (${formatNumber(stagingItems.length)} سؤال)`
      }
      maxWidthClass="sm:max-w-4xl"
      footer={
        stage === 'INPUT' ? (
          <>
            <Button variant="ghost" onClick={onClose}>
              إلغاء
            </Button>
            <Button
              variant="primary"
              loading={extractMut.isPending}
              disabled={files.length === 0 && !rawText.trim()}
              onClick={() => extractMut.mutate()}
            >
              <Sparkles className="size-4" /> بدء الاستخراج للمراجعة البشرية
            </Button>
          </>
        ) : (
          <div className="flex w-full flex-wrap items-center justify-between gap-2">
            <Button variant="outline" onClick={() => setStage('INPUT')} disabled={batchSaveMut.isPending}>
              العودة للمدخلات
            </Button>
            <div className="flex flex-wrap items-center gap-2">
              <Button variant="ghost" onClick={onClose} disabled={batchSaveMut.isPending}>
                إلغاء
              </Button>
              <Button
                variant="primary"
                loading={batchSaveMut.isPending}
                disabled={!reviewValidation.canSave}
                onClick={() => batchSaveMut.mutate()}
              >
                <CheckCircle2 className="size-4" /> اعتماد وحفظ الدفعة ذريًا ({formatNumber(stagingItems.length)})
              </Button>
            </div>
          </div>
        )
      }
    >
      {stage === 'INPUT' ? (
        <div className="space-y-4">
          {capabilitiesQ.data && !capabilitiesQ.data.visionConfigured && (
            <Alert tone="info" title="وضع الاستخراج النصي وملفات PDF النصية نشط">
              مفتاح مزود الرؤية للصور الممسوحة غير مفعّل في هذه البيئة حاليًا؛ يمكنك رفع{' '}
              <strong>ملفات PDF النصية</strong> مباشرة أو استخدام تبويب{' '}
              <strong>«لصق نص أسئلة مهيكل»</strong> بالأسفل، وسيتم تجهيز الأسئلة في ساحة المراجعة فورًا.
            </Alert>
          )}

          <Alert tone="warning" title="ضمان الدقة والخصوصية (لا حفظ تلقائي دون مراجعة)">
            لا يتم حفظ أي سؤال في الخزانة مباشرة بعد المسح؛ تُعرض جميع الأسئلة في ساحة مراجعة مؤقتة لتأكيد الصياغة
            والمعادلات وتحديد مفتاح الإجابة عند غيابه. لا تُرسل أي بيانات طلاب إلى أي مزود خارجي.
          </Alert>

          <Tabs<SourceTab>
            active={sourceTab}
            onChange={setSourceTab}
            tabs={[
              { key: 'MEDIA', label: 'رفع صور / كاميرا / PDF', badge: files.length || undefined },
              { key: 'TEXT', label: 'لصق نص أسئلة مهيكل (بديل فوري)' },
            ]}
          />

          {sourceTab === 'MEDIA' && (
            <Card tone="parchment" className="space-y-3">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div className="space-y-0.5">
                  <p className="text-sm font-extrabold text-[var(--color-navy)]">
                    صوّر ورقة الأسئلة بالكاميرا أو ارفع صورًا متعددة أو ملف PDF
                  </p>
                  <p className="text-xs text-[var(--color-muted)]">
                    الحد الأقصى: {formatNumber(maxFiles)} ملفات • {formatNumber(Math.round(maxTotalBytes / (1024 * 1024)))}{' '}
                    ميجابايت • {formatNumber(capabilitiesQ.data?.maxPdfPages ?? 20)} صفحة PDF • لا يتم الاحتفاظ بالملفات
                    المؤقتة بعد الاستخراج.
                  </p>
                </div>

                <div className="flex flex-wrap items-center gap-2">
                  <input
                    ref={cameraInputRef}
                    type="file"
                    accept="image/jpeg,image/png,image/webp"
                    capture="environment"
                    aria-label="التقاط بالكاميرا الخلفية"
                    className="sr-only"
                    onChange={(e) => {
                      handleAppendFiles(e.target.files)
                      e.target.value = ''
                    }}
                  />
                  <input
                    ref={filesInputRef}
                    type="file"
                    multiple
                    accept="image/jpeg,image/png,image/webp,application/pdf,.jpg,.jpeg,.png,.webp,.pdf"
                    aria-label="اختيار صور أو ملف PDF"
                    className="sr-only"
                    onChange={(e) => {
                      handleAppendFiles(e.target.files)
                      e.target.value = ''
                    }}
                  />
                  <Button
                    type="button"
                    size="sm"
                    variant="sage"
                    onClick={() => cameraInputRef.current?.click()}
                  >
                    <Camera className="size-4" /> التقاط بالكاميرا الخلفية
                  </Button>
                  <Button
                    type="button"
                    size="sm"
                    variant="outline"
                    onClick={() => filesInputRef.current?.click()}
                  >
                    <FileUp className="size-4" /> اختيار صور أو ملف PDF
                  </Button>
                </div>
              </div>

              {files.length > 0 && (
                <div className="space-y-1.5 pt-2">
                  {files.map((f, i) => (
                    <div
                      key={`${f.name}-${i}`}
                      className="flex items-center justify-between gap-2 rounded-xl border border-[var(--color-line)] bg-white px-3 py-2 text-xs"
                    >
                      <span className="font-bold text-[var(--color-navy)] truncate">{f.name}</span>
                      <div className="flex items-center gap-2 shrink-0">
                        <Badge tone="neutral">{formatNumber(Math.max(1, Math.round(f.size / 1024)))} ك.ب</Badge>
                        <Button
                          size="sm"
                          variant="ghost"
                          onClick={() => setFiles((prev) => prev.filter((_, idx) => idx !== i))}
                        >
                          <Trash2 className="size-3.5 text-[var(--color-danger)]" />
                        </Button>
                      </div>
                    </div>
                  ))}
                </div>
              )}
            </Card>
          )}

          {sourceTab === 'TEXT' && (
            <div className="space-y-3">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <p className="text-xs font-semibold text-[var(--color-muted)]">
                  يدعم الترقيم العربي والإنجليزي (`س1:`، `1)`)، الاختيارات (`أ)`، `ب)`، `ج)`، `د)`)، سطر `الإجابة:` الاختياري، و`التفسير:`.
                </p>
                <Button
                  type="button"
                  size="sm"
                  variant="outline"
                  onClick={() => setRawText(SAMPLE_STRUCTURED_TEXT)}
                >
                  <FileText className="size-3.5" /> إدراج نموذج تجريبي
                </Button>
              </div>
              <Textarea
                label="نص الأسئلة المراد استخراجها"
                rows={9}
                value={rawText}
                onChange={(e) => setRawText(e.target.value)}
                placeholder="الصق نص ورقة الأسئلة هنا..."
              />
            </div>
          )}

          <div className="grid gap-3 sm:grid-cols-3">
            <Select
              label="تفضيل نوع الأسئلة (اختياري)"
              value={preferredType}
              onChange={(e) => setPreferredType(e.target.value as QuestionType | '')}
            >
              <option value="">اكتشاف تلقائي ذكي</option>
              <option value="MCQ_SINGLE">{QUESTION_TYPE_LABELS.MCQ_SINGLE}</option>
              <option value="MCQ_MULTI">{QUESTION_TYPE_LABELS.MCQ_MULTI}</option>
              <option value="TRUE_FALSE">{QUESTION_TYPE_LABELS.TRUE_FALSE}</option>
              <option value="ESSAY">{QUESTION_TYPE_LABELS.ESSAY}</option>
            </Select>
            <Select
              label="الصعوبة المبدئية"
              value={defaultDifficulty}
              onChange={(e) => setDefaultDifficulty(e.target.value as QuestionDifficulty)}
            >
              <option value="EASY">{DIFFICULTY_LABELS.EASY}</option>
              <option value="MEDIUM">{DIFFICULTY_LABELS.MEDIUM}</option>
              <option value="HARD">{DIFFICULTY_LABELS.HARD}</option>
            </Select>
            <Input
              label="الدرجة المبدئية لكل سؤال"
              type="number"
              min={0.5}
              step={0.5}
              value={defaultMarks}
              onChange={(e) => setDefaultMarks(e.target.value)}
            />
          </div>
        </div>
      ) : (
        <div className="space-y-4">
          {extractionMeta && extractionMeta.globalWarnings.length > 0 && (
            <Alert tone="warning" title="تنبيهات جودة المصدر المستخرج">
              <ul className="list-disc ps-5 space-y-1">
                {extractionMeta.globalWarnings.map((w, idx) => (
                  <li key={idx}>{w}</li>
                ))}
              </ul>
            </Alert>
          )}

          {/* Group & Batch Defaults Configuration Panel */}
          <Card tone="parchment" className="space-y-3">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex items-center gap-2">
                <Layers className="size-4 text-[var(--color-navy)]" />
                <h3 className="text-sm font-extrabold text-[var(--color-navy)]">
                  وجهة الحفظ والإعدادات الافتراضية للمجموعة
                </h3>
              </div>
              <Button type="button" size="sm" variant="outline" onClick={applyDefaultsToAll}>
                تطبيق الافتراضيات على كل الأسئلة
              </Button>
            </div>

            <div className="grid gap-3 sm:grid-cols-3">
              <Select
                label="طريقة الحفظ في الخزانة"
                value={destinationMode}
                onChange={(e) => setDestinationMode(e.target.value as DestinationMode)}
              >
                <option value="NEW_GROUP">إنشاء مجموعة أسئلة جديدة</option>
                <option value="EXISTING_GROUP">الإضافة إلى مجموعة قائمة</option>
                <option value="STANDALONE">حفظ كأسئلة منفردة بدون مجموعة</option>
              </Select>

              {destinationMode === 'NEW_GROUP' && (
                <>
                  <Input
                    label="اسم مجموعة الأسئلة"
                    required
                    value={groupName}
                    onChange={(e) => setGroupName(e.target.value)}
                    placeholder="مثال: بنك الباب الأول — التيار الكهربي"
                  />
                  <Input
                    label="وسم المجموعة (Tag)"
                    value={groupTag}
                    onChange={(e) => setGroupTag(e.target.value)}
                    placeholder="مثال: ch1-physics"
                  />
                </>
              )}

              {destinationMode === 'EXISTING_GROUP' && (
                <div className="sm:col-span-2">
                  <Select
                    label="اختر المجموعة القائمة"
                    required
                    value={selectedExistingGroupId}
                    onChange={(e) => setSelectedExistingGroupId(e.target.value)}
                  >
                    <option value="">-- اختر مجموعة أسئلة نشطة --</option>
                    {(groupsQ.data?.items ?? []).map((g) => (
                      <option key={g.id} value={g.id}>
                        {g.name} ({formatNumber(g.activeQuestionCount)} سؤال نشط)
                      </option>
                    ))}
                  </Select>
                </div>
              )}
            </div>

            <div className="grid gap-3 sm:grid-cols-4">
              <Select
                label="النوع الافتراضي"
                value={defaultType}
                onChange={(e) => setDefaultType(e.target.value as QuestionType)}
              >
                <option value="MCQ_SINGLE">{QUESTION_TYPE_LABELS.MCQ_SINGLE}</option>
                <option value="MCQ_MULTI">{QUESTION_TYPE_LABELS.MCQ_MULTI}</option>
                <option value="TRUE_FALSE">{QUESTION_TYPE_LABELS.TRUE_FALSE}</option>
                <option value="ESSAY">{QUESTION_TYPE_LABELS.ESSAY}</option>
              </Select>
              <Select
                label="الصعوبة الافتراضية"
                value={defaultDifficulty}
                onChange={(e) => setDefaultDifficulty(e.target.value as QuestionDifficulty)}
              >
                <option value="EASY">{DIFFICULTY_LABELS.EASY}</option>
                <option value="MEDIUM">{DIFFICULTY_LABELS.MEDIUM}</option>
                <option value="HARD">{DIFFICULTY_LABELS.HARD}</option>
              </Select>
              <Input
                label="الدرجة الافتراضية"
                type="number"
                min={0.5}
                step={0.5}
                value={defaultMarks}
                onChange={(e) => setDefaultMarks(e.target.value)}
              />
              <Input
                label="الموضوع / الباب الافتراضي"
                value={groupTopic}
                onChange={(e) => setGroupTopic(e.target.value)}
                placeholder="اختياري"
              />
            </div>

            {targetAssessmentId ? (
              <p className="text-xs font-bold text-[var(--color-sage-dark)]">
                <FolderPlus className="inline size-3.5 me-1" /> سيتم إدراج هذه الدفعة تلقائيًا بعد حفظها في المسودة:{' '}
                <strong>{targetAssessmentTitle || 'التقييم الحالي'}</strong>.
              </p>
            ) : (
              canDraftAssessments &&
              (editableAssessmentsQ.data?.length ?? 0) > 0 && (
                <Select
                  label="إدراج الدفعة مباشرة في مسودة امتحان أو واجب بعد الحفظ (اختياري — للمسودات فقط)"
                  value={attachAssessmentId}
                  onChange={(e) => setAttachAssessmentId(e.target.value)}
                >
                  <option value="">لا، احفظ في خزانة الأسئلة فقط</option>
                  {(editableAssessmentsQ.data ?? []).map((a) => (
                    <option key={a.id} value={a.id}>
                      {a.title} ({a.kind === 'EXAM' ? 'امتحان' : 'واجب'})
                    </option>
                  ))}
                </Select>
              )
            )}
          </Card>

          {/* Blocking Validation Summary Banner */}
          {!reviewValidation.canSave && (
            <Alert tone="danger" title="يلزم استكمال المراجعة البشرية قبل الحفظ النهائي">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <ul className="list-disc ps-5 space-y-0.5 text-xs font-bold">
                  {reviewValidation.groupMissing && <li>حدد اسم المجموعة الجديدة أو اختر مجموعة قائمة.</li>}
                  {reviewValidation.missingAnswerCount > 0 && (
                    <li>
                      يوجد {formatNumber(reviewValidation.missingAnswerCount)} سؤال بدون إجابة صحيحة محددة (النظام لا
                      يخمّن الإجابات غير الموضحة بالورقة).
                    </li>
                  )}
                  {reviewValidation.unreviewedWarningCount > 0 && (
                    <li>
                      يوجد {formatNumber(reviewValidation.unreviewedWarningCount)} سؤال يحتوي على معادلة رياضية أو تنبيه
                      جودة يتطلب تأكيد مراجعتك البشرية.
                    </li>
                  )}
                  {reviewValidation.invalidOptionsCount > 0 && (
                    <li>يوجد {formatNumber(reviewValidation.invalidOptionsCount)} سؤال باختيارات ناقصة.</li>
                  )}
                  {reviewValidation.missingPromptCount > 0 && (
                    <li>يوجد {formatNumber(reviewValidation.missingPromptCount)} سؤال بنص فارغ.</li>
                  )}
                </ul>

                {reviewValidation.unreviewedWarningCount > 0 && (
                  <Button
                    type="button"
                    size="sm"
                    variant="outline"
                    onClick={() =>
                      setStagingItems((prev) => prev.map((it) => ({ ...it, humanReviewed: true })))
                    }
                  >
                    تأكيد مراجعة النصوص والمعادلات المقروءة
                  </Button>
                )}
              </div>
            </Alert>
          )}

          {/* Individual Staging Question Cards */}
          <div className="space-y-3">
            {stagingItems.map((item, idx) => {
              const nonEmptyOpts = item.options.filter((o) => o.text.trim().length > 0)
              const correctCount = nonEmptyOpts.filter((o) => o.correct).length
              const needsAnswerNow =
                item.questionType !== 'ESSAY' &&
                (item.questionType === 'MCQ_MULTI' ? correctCount < 1 : correctCount !== 1)

              return (
                <Card
                  key={item.localId}
                  className={`space-y-3 ${
                    needsAnswerNow || (item.requiresExplicitReviewAck && !item.humanReviewed)
                      ? 'border-[var(--color-warning)] bg-[var(--color-warning-bg)]/15'
                      : ''
                  }`}
                >
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div className="flex flex-wrap items-center gap-1.5">
                      <Badge tone="info" className="bg-[var(--color-navy)] text-[#fffaec]">
                        سؤال #{formatNumber(idx + 1)}
                      </Badge>
                      {item.pageNumber && (
                        <Badge tone="neutral">
                          صفحة {formatNumber(item.pageNumber)}
                          {item.sourceFileName ? ` • ${item.sourceFileName}` : ''}
                        </Badge>
                      )}
                      <Badge tone={item.confidence >= 0.8 ? 'success' : 'warning'}>
                        ثقة الاستخراج {formatNumber(Math.round(item.confidence * 100))}٪
                      </Badge>
                      {item.containsMathOrEquation && <Badge tone="warning">معادلة / رموز علمية</Badge>}
                      {needsAnswerNow && <Badge tone="danger">الإجابة الصحيحة غير محددة</Badge>}
                    </div>

                    <Button
                      type="button"
                      size="sm"
                      variant="ghost"
                      onClick={() => removeItem(item.localId)}
                    >
                      <Trash2 className="size-3.5 text-[var(--color-danger)]" /> استبعاد من الدفعة
                    </Button>
                  </div>

                  {item.warnings.length > 0 && (
                    <div className="rounded-xl border border-[var(--color-warning)]/40 bg-[var(--color-warning-bg)]/50 px-3 py-2 text-xs text-[var(--color-ink)] space-y-1">
                      {item.warnings.map((w, wIdx) => (
                        <p key={wIdx} className="flex items-center gap-1.5 font-bold">
                          <AlertTriangle className="size-3.5 text-[var(--color-warning)] shrink-0" />
                          <span>{w}</span>
                        </p>
                      ))}
                    </div>
                  )}

                  <div className="grid gap-2.5 sm:grid-cols-4">
                    <Select
                      label="نوع السؤال (استثناء فردي)"
                      value={item.questionType}
                      onChange={(e) => {
                        const nextType = e.target.value as QuestionType
                        updateItem(item.localId, (prev) => ({
                          ...prev,
                          questionType: nextType,
                          options:
                            nextType === 'ESSAY'
                              ? []
                              : nextType === 'TRUE_FALSE'
                                ? [
                                    { text: 'صح', correct: false },
                                    { text: 'خطأ', correct: false },
                                  ]
                                : prev.options.length >= 2
                                  ? prev.options
                                  : [
                                      { text: '', correct: false },
                                      { text: '', correct: false },
                                      { text: '', correct: false },
                                      { text: '', correct: false },
                                    ],
                        }))
                      }}
                    >
                      <option value="MCQ_SINGLE">{QUESTION_TYPE_LABELS.MCQ_SINGLE}</option>
                      <option value="MCQ_MULTI">{QUESTION_TYPE_LABELS.MCQ_MULTI}</option>
                      <option value="TRUE_FALSE">{QUESTION_TYPE_LABELS.TRUE_FALSE}</option>
                      <option value="ESSAY">{QUESTION_TYPE_LABELS.ESSAY}</option>
                    </Select>

                    <Select
                      label="الصعوبة"
                      value={item.difficulty}
                      onChange={(e) =>
                        updateItem(item.localId, (prev) => ({
                          ...prev,
                          difficulty: e.target.value as QuestionDifficulty,
                        }))
                      }
                    >
                      <option value="EASY">{DIFFICULTY_LABELS.EASY}</option>
                      <option value="MEDIUM">{DIFFICULTY_LABELS.MEDIUM}</option>
                      <option value="HARD">{DIFFICULTY_LABELS.HARD}</option>
                    </Select>

                    <Input
                      label="الدرجة"
                      type="number"
                      min={0.5}
                      step={0.5}
                      value={item.marks}
                      onChange={(e) =>
                        updateItem(item.localId, (prev) => ({ ...prev, marks: e.target.value }))
                      }
                    />

                    <Input
                      label="الموضوع"
                      value={item.topic}
                      onChange={(e) =>
                        updateItem(item.localId, (prev) => ({ ...prev, topic: e.target.value }))
                      }
                      placeholder="يرث افتراضي المجموعة"
                    />
                  </div>

                  <Textarea
                    label={`نص السؤال #${idx + 1}`}
                    rows={2}
                    required
                    value={item.stem}
                    onChange={(e) =>
                      updateItem(item.localId, (prev) => ({ ...prev, stem: e.target.value }))
                    }
                  />

                  {item.questionType !== 'ESSAY' && (
                    <div className="space-y-2">
                      <div className="flex items-center justify-between">
                        <p className="text-xs font-extrabold text-[var(--color-navy)]">
                          الاختيارات — حدّد الإجابة الصحيحة يدويًا:
                        </p>
                        {item.questionType !== 'TRUE_FALSE' && item.options.length < 6 && (
                          <Button
                            type="button"
                            size="sm"
                            variant="ghost"
                            onClick={() =>
                              updateItem(item.localId, (prev) => ({
                                ...prev,
                                options: [...prev.options, { text: '', correct: false }],
                              }))
                            }
                          >
                            <Plus className="size-3.5" /> إضافة اختيار
                          </Button>
                        )}
                      </div>

                      {item.options.map((opt, optIdx) => (
                        <div key={optIdx} className="flex items-center gap-2">
                          <input
                            type={item.questionType === 'MCQ_MULTI' ? 'checkbox' : 'radio'}
                            name={`correct-${item.localId}`}
                            aria-label={`تحديد الاختيار ${optIdx + 1} كإجابة صحيحة للسؤال ${idx + 1}`}
                            checked={opt.correct}
                            onChange={() =>
                              updateItem(item.localId, (prev) => ({
                                ...prev,
                                options: prev.options.map((o, i) =>
                                  prev.questionType === 'MCQ_MULTI'
                                    ? i === optIdx
                                      ? { ...o, correct: !o.correct }
                                      : o
                                    : { ...o, correct: i === optIdx },
                                ),
                              }))
                            }
                          />
                          <input
                            type="text"
                            value={opt.text}
                            readOnly={item.questionType === 'TRUE_FALSE'}
                            aria-label={`نص الاختيار ${optIdx + 1} للسؤال ${idx + 1}`}
                            onChange={(e) =>
                              updateItem(item.localId, (prev) => ({
                                ...prev,
                                options: prev.options.map((o, i) =>
                                  i === optIdx ? { ...o, text: e.target.value } : o,
                                ),
                              }))
                            }
                            placeholder={`الاختيار ${optIdx + 1}`}
                            className="flex-1 min-h-9 rounded-lg border border-[var(--color-line)] bg-white px-3 text-sm"
                          />
                        </div>
                      ))}
                    </div>
                  )}

                  <Input
                    label={
                      item.questionType === 'ESSAY'
                        ? 'نموذج الإجابة ومعيار التصحيح (اختياري)'
                        : 'الشرح النموذجي بعد النتيجة (اختياري)'
                    }
                    value={item.explanation}
                    onChange={(e) =>
                      updateItem(item.localId, (prev) => ({ ...prev, explanation: e.target.value }))
                    }
                  />

                  {item.requiresExplicitReviewAck && (
                    <label className="flex items-center gap-2 rounded-xl border border-[var(--color-line)] bg-[var(--color-parchment)]/55 px-3 py-2 text-xs font-extrabold text-[var(--color-navy)] cursor-pointer">
                      <input
                        type="checkbox"
                        checked={item.humanReviewed}
                        onChange={(e) =>
                          updateItem(item.localId, (prev) => ({
                            ...prev,
                            humanReviewed: e.target.checked,
                          }))
                        }
                      />
                      <span>راجعت النص والرموز/المعادلات في هذا السؤال وتأكدت من دقتها يدويًا</span>
                    </label>
                  )}
                </Card>
              )
            })}
          </div>
        </div>
      )}
    </Modal>
  )
}
