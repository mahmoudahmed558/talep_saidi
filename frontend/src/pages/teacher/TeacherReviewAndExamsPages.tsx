import React, { useRef, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Archive,
  CheckCircle2,
  ClipboardList,
  Edit3,
  Eye,
  FileCheck2,
  FileQuestion,
  FolderPlus,
  History,
  ImagePlus,
  Layers,
  Megaphone,
  Plus,
  Rocket,
  RotateCcw,
  Send,
  Sparkles,
  Trash2,
  XCircle,
} from 'lucide-react'
import { getArabicErrorMessage } from '@/api/http'
import { QUESTION_TYPE_LABELS, type QuestionType } from '@/api/student-assessments-api'
import {
  ANSWER_REVEAL_POLICY_LABELS,
  EXAM_RESULT_POLICY_LABELS,
  SCORE_AGGREGATION_POLICY_LABELS,
  type AssessmentKind,
} from '@/api/student-learning-api'
import {
  DIFFICULTY_LABELS,
  teacherContentApi,
  type QuestionDifficulty,
  type QuestionImageUploadDto,
  type QuestionStatus,
  type ReviewInboxItemDto,
  type TeacherAssessmentDto,
} from '@/api/teacher-content-api'
import type { PublishStatus } from '@/api/types'
import { useAuth } from '@/auth/AuthContext'
import { AssessmentWizardModal } from '@/components/assessments/AssessmentWizardModal'
import { SmartQuestionImportModal } from '@/components/assessments/SmartQuestionImportModal'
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
  PublishBadge,
  SearchField,
  Select,
  SkeletonBlocks,
  Tabs,
  Textarea,
  useToast,
} from '@/components/ui'
import { SAIDI_DICTIONARY } from '@/constants/saidi-dictionary'
import { formatDate, formatNumber } from '@/lib/format'
import { resolveMediaUrl, validateImageFileClientSide } from '@/lib/media'

/* ==================== T-04: TEACHER REVIEW INBOX («مراجعة الدروس والاعتماد» — REV-001..003) ==================== */
export function TeacherReviewsPage() {
  const qc = useQueryClient()
  const toast = useToast()

  const [entityTab, setEntityTab] = useState<'ALL' | 'COURSE' | 'LESSON' | 'EXAM' | 'LEARNING_PATH'>('ALL')
  const [uiPage, setUiPage] = useState(1)

  const [rejectItem, setRejectItem] = useState<ReviewInboxItemDto | null>(null)
  const [rejectNote, setRejectNote] = useState('')
  const [historyItem, setHistoryItem] = useState<ReviewInboxItemDto | null>(null)

  const inboxQ = useQuery({
    queryKey: ['teacher-review-inbox', entityTab, uiPage],
    queryFn: () =>
      teacherContentApi.getReviewInbox({
        entityType: entityTab === 'ALL' ? undefined : entityTab,
        uiPage,
        size: 15,
      }),
  })

  const historyQ = useQuery({
    queryKey: ['teacher-review-history', historyItem?.entityType, historyItem?.entityId],
    queryFn: () => teacherContentApi.getReviewHistory(historyItem!.entityType, historyItem!.entityId),
    enabled: Boolean(historyItem),
  })

  const refreshInbox = () => {
    void qc.invalidateQueries({ queryKey: ['teacher-review-inbox'] })
    void qc.invalidateQueries({ queryKey: ['teacher-dashboard'] })
  }

  const approveMut = useMutation({
    mutationFn: async (item: ReviewInboxItemDto) => {
      const t = item.entityType.toUpperCase()
      if (t === 'COURSE') return teacherContentApi.directPublishCourse(item.entityId)
      if (t === 'LESSON' && item.parentId) return teacherContentApi.directPublishLesson(item.parentId, item.entityId)
      if (t === 'LEARNING_PATH') return teacherContentApi.directPublishLearningPath(item.entityId)
      if (t === 'EXAM') return teacherContentApi.publishAssessment(item.entityId)
      throw new Error('نوع المحتوى غير مدعوم للاعتماد المباشر')
    },
    onSuccess: (_, item) => {
      toast(
        item.entityType === 'EXAM'
          ? 'تم اعتماد ونشر اللجنة وتجميد نسخة الأسئلة بنجاح (BR-07).'
          : 'تم اعتماد المحتوى ونشره للطلاب وتوثيق سجل المراجعة بنجاح!',
        'success',
      )
      refreshInbox()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const rejectMut = useMutation({
    mutationFn: async () => {
      const item = rejectItem!
      const note = rejectNote.trim()
      const t = item.entityType.toUpperCase()
      if (t === 'COURSE') return teacherContentApi.rejectCourse(item.entityId, note)
      if (t === 'LESSON' && item.parentId) return teacherContentApi.rejectLesson(item.parentId, item.entityId, note)
      if (t === 'LEARNING_PATH') return teacherContentApi.rejectLearningPath(item.entityId, note)
      if (t === 'EXAM') return teacherContentApi.rejectAssessment(item.entityId, note)
      throw new Error('نوع المحتوى غير مدعوم')
    },
    onSuccess: () => {
      setRejectItem(null)
      setRejectNote('')
      toast('تم رد المسودة للمعاون مع توثيق سبب الرفض في سجل المراجعة.', 'info')
      refreshInbox()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  return (
    <div className="space-y-6">
      <PageHeader
        title={SAIDI_DICTIONARY.teacher.reviewInbox.title}
        subtitle={SAIDI_DICTIONARY.teacher.reviewInbox.subtitle}
        breadcrumbs={[
          { label: SAIDI_DICTIONARY.teacher.dashboard.title, to: '/teacher/dashboard' },
          { label: SAIDI_DICTIONARY.teacher.reviewInbox.breadcrumbLabel },
        ]}
      />

      <Tabs
        active={entityTab}
        onChange={(next) => {
          setEntityTab(next)
          setUiPage(1)
        }}
        tabs={[
          { key: 'ALL', label: 'كل المعلقات' },
          { key: 'COURSE', label: 'المقررات' },
          { key: 'LESSON', label: 'الحصص والدروس' },
          { key: 'EXAM', label: 'اللجان والتكليفات' },
          { key: 'LEARNING_PATH', label: 'المسارات' },
        ]}
      />

      {inboxQ.isLoading ? (
        <SkeletonBlocks rows={4} />
      ) : inboxQ.isError || !inboxQ.data ? (
        <ErrorState message={getArabicErrorMessage(inboxQ.error)} onRetry={() => inboxQ.refetch()} />
      ) : inboxQ.data.items.length === 0 ? (
        <EmptyState
          title="صندوق الاعتماد فارغ تمامًا!"
          description="لا توجد مسودات معلقة بانتظار مراجعتك في هذا التصنيف حاليًا."
        />
      ) : (
        <div className="space-y-3">
          {inboxQ.data.items.map((item) => (
            <Card
              key={`${item.entityType}-${item.entityId}`}
              className="flex flex-col sm:flex-row sm:items-center justify-between gap-4"
            >
              <div className="space-y-1.5 min-w-0">
                <div className="flex flex-wrap items-center gap-2">
                  <FileCheck2 className="size-4 text-[var(--color-sage-dark)] shrink-0" />
                  <h2 className="font-extrabold text-[var(--color-navy)]">{item.title}</h2>
                  <Badge tone="info">{item.entityType}</Badge>
                  <Badge tone="warning">بانتظار الاعتماد</Badge>
                </div>
                <p className="text-xs text-[var(--color-muted)]">
                  مرسل من: <strong>{item.submittedByName}</strong> • {formatDate(item.submittedAt, true)}
                  {item.parentTitle ? ` • ضمن: ${item.parentTitle}` : ''}
                </p>
                {item.submissionNote && (
                  <p className="text-xs text-[var(--color-charcoal)] bg-[var(--color-parchment)]/70 rounded-lg px-2.5 py-1.5">
                    ملاحظة المرسل: {item.submissionNote}
                  </p>
                )}
              </div>

              <div className="flex flex-wrap items-center gap-2 shrink-0">
                <Button size="sm" variant="ghost" onClick={() => setHistoryItem(item)}>
                  <History className="size-4" /> السجل
                </Button>
                <Button
                  size="sm"
                  variant="sage"
                  loading={approveMut.isPending}
                  onClick={() => approveMut.mutate(item)}
                >
                  <CheckCircle2 className="size-4" /> اعتماد ونشر
                </Button>
                <Button
                  size="sm"
                  variant="danger"
                  onClick={() => {
                    setRejectItem(item)
                    setRejectNote('')
                  }}
                >
                  <XCircle className="size-4" /> رد للتعديل
                </Button>
              </div>
            </Card>
          ))}

          <Pagination
            page={inboxQ.data.uiPage}
            pageSize={inboxQ.data.size}
            total={inboxQ.data.totalElements}
            onPageChange={setUiPage}
          />
        </div>
      )}

      {/* Mandatory Rejection Reason Modal (`REV-003`) */}
      <Modal
        open={Boolean(rejectItem)}
        onClose={() => setRejectItem(null)}
        title={`رد للتعديل: ${rejectItem?.title ?? ''}`}
        footer={
          <>
            <Button variant="ghost" onClick={() => setRejectItem(null)}>
              إلغاء
            </Button>
            <Button
              variant="danger"
              loading={rejectMut.isPending}
              disabled={rejectNote.trim().length < 3}
              onClick={() => rejectMut.mutate()}
            >
              تأكيد الرد وتوثيق السبب
            </Button>
          </>
        }
      >
        <div className="space-y-3">
          <Alert tone="warning">
            يُحفظ سبب الرد بشكل دائم في سجل المراجعة (`content_reviews`) ليطّلع عليه المعاون ويصحح المطلوب.
          </Alert>
          <Textarea
            label="سبب الرفض والملاحظات التوجيهية (إلزامي)"
            required
            value={rejectNote}
            onChange={(e) => setRejectNote(e.target.value)}
            placeholder="مثال: يرجى مراجعة صياغة السؤال الثالث وإرفاق ملزمة الدرس..."
          />
        </div>
      </Modal>

      {/* Review History Audit Trail Modal (`REV-003`) */}
      <Modal
        open={Boolean(historyItem)}
        onClose={() => setHistoryItem(null)}
        title={`سجل المراجعة: ${historyItem?.title ?? ''}`}
      >
        {historyQ.isLoading ? (
          <SkeletonBlocks rows={2} />
        ) : (historyQ.data?.length ?? 0) === 0 ? (
          <p className="text-sm text-[var(--color-muted)]">لا توجد أحداث سابقة مسجلة لهذا العنصر.</p>
        ) : (
          <ul className="space-y-2.5">
            {historyQ.data!.map((h) => (
              <li key={h.id} className="rounded-xl border border-[var(--color-line)] bg-[var(--color-surface-warm)] p-3 text-xs space-y-1">
                <div className="flex items-center justify-between gap-2">
                  <span className="font-extrabold text-[var(--color-navy)]">
                    {h.action} — {h.actorName}
                  </span>
                  <span className="text-[var(--color-muted)]">{formatDate(h.createdAt, true)}</span>
                </div>
                {h.note && <p className="text-[var(--color-charcoal)]">{h.note}</p>}
              </li>
            ))}
          </ul>
        )}
      </Modal>
    </div>
  )
}

/* ==================== T-05: QUESTION BANK & QUESTION GROUPS («خزانة الأسئلة ومجموعاتها» — ASM-001 / ASM-002 / Wave 06 ISS-06) ==================== */
type QuestionBankTab = 'QUESTIONS' | 'GROUPS'

export function TeacherQuestionsPage({ isModeratorMode = false }: { isModeratorMode?: boolean }) {
  const { user, hasPermission } = useAuth()
  const qc = useQueryClient()
  const toast = useToast()

  const canWrite = user?.role === 'TEACHER' || hasPermission('QUESTION_WRITE')
  const canDraftAssessments = user?.role === 'TEACHER' || hasPermission('EXAM_DRAFT')

  const [bankTab, setBankTab] = useState<QuestionBankTab>('QUESTIONS')
  const [query, setQuery] = useState('')
  const [typeFilter, setTypeFilter] = useState<QuestionType | ''>('')
  const [diffFilter, setDiffFilter] = useState<QuestionDifficulty | ''>('')
  const [statusFilter, setStatusFilter] = useState<QuestionStatus | ''>('ACTIVE')
  const [groupFilter, setGroupFilter] = useState<string>('')
  const [uiPage, setUiPage] = useState(1)

  const [groupQuery, setGroupQuery] = useState('')
  const [groupStatusFilter, setGroupStatusFilter] = useState<QuestionStatus | ''>('ACTIVE')
  const [groupPage, setGroupPage] = useState(1)

  const [createGroupOpen, setCreateGroupOpen] = useState(false)
  const [newGroupName, setNewGroupName] = useState('')
  const [newGroupTag, setNewGroupTag] = useState('')
  const [newGroupTopic, setNewGroupTopic] = useState('')
  const [newGroupType, setNewGroupType] = useState<QuestionType>('MCQ_SINGLE')
  const [newGroupDiff, setNewGroupDiff] = useState<QuestionDifficulty>('MEDIUM')
  const [newGroupMarks, setNewGroupMarks] = useState('2')

  const [smartImportOpen, setSmartImportOpen] = useState(false)
  const [smartImportGroupId, setSmartImportGroupId] = useState<string | null>(null)

  const [createOpen, setCreateOpen] = useState(false)
  const [createGroupId, setCreateGroupId] = useState<string>('')
  const [qType, setQType] = useState<QuestionType>('MCQ_SINGLE')
  const [prompt, setPrompt] = useState('')
  const [marks, setMarks] = useState('2')
  const [difficulty, setDifficulty] = useState<QuestionDifficulty>('MEDIUM')
  const [topic, setTopic] = useState('')
  const [explanation, setExplanation] = useState('')
  const [uploadedImage, setUploadedImage] = useState<QuestionImageUploadDto | null>(null)
  const [uploadingImage, setUploadingImage] = useState(false)
  const qImageInputRef = useRef<HTMLInputElement | null>(null)
  const [options, setOptions] = useState([
    { text: '', correct: true },
    { text: '', correct: false },
    { text: '', correct: false },
    { text: '', correct: false },
  ])

  const activeGroupsDropdownQ = useQuery({
    queryKey: ['teacher-question-groups', 'ACTIVE'],
    queryFn: () => teacherContentApi.listQuestionGroups({ status: 'ACTIVE', size: 100 }),
    enabled: canWrite,
  })

  const groupsPageQ = useQuery({
    queryKey: ['teacher-question-groups', 'PAGE', groupStatusFilter, groupQuery, groupPage],
    queryFn: () =>
      teacherContentApi.listQuestionGroups({
        status: groupStatusFilter,
        q: groupQuery,
        uiPage: groupPage,
        size: 12,
      }),
    enabled: canWrite && bankTab === 'GROUPS',
  })

  const questionsQ = useQuery({
    queryKey: ['teacher-questions', typeFilter, diffFilter, statusFilter, groupFilter, query, uiPage],
    queryFn: () =>
      teacherContentApi.listQuestions({
        type: typeFilter,
        difficulty: diffFilter,
        status: statusFilter,
        groupId: groupFilter,
        q: query,
        uiPage,
        size: 15,
      }),
    enabled: canWrite && bankTab === 'QUESTIONS',
  })

  const createGroupMut = useMutation({
    mutationFn: () =>
      teacherContentApi.createQuestionGroup({
        name: newGroupName.trim(),
        tag: newGroupTag.trim() || null,
        topic: newGroupTopic.trim() || null,
        defaultType: newGroupType,
        defaultDifficulty: newGroupDiff,
        defaultMarks: Math.max(0.5, Number(newGroupMarks) || 1),
      }),
    onSuccess: () => {
      setCreateGroupOpen(false)
      setNewGroupName('')
      setNewGroupTag('')
      setNewGroupTopic('')
      toast('تم إنشاء مجموعة الأسئلة بنجاح.', 'success')
      void qc.invalidateQueries({ queryKey: ['teacher-question-groups'] })
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const archiveGroupMut = useMutation({
    mutationFn: ({ id, archive }: { id: string; archive: boolean }) =>
      archive ? teacherContentApi.archiveQuestionGroup(id, false) : teacherContentApi.restoreQuestionGroup(id),
    onSuccess: () => {
      toast('تم تحديث حالة مجموعة الأسئلة.', 'info')
      void qc.invalidateQueries({ queryKey: ['teacher-question-groups'] })
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const createMut = useMutation({
    mutationFn: () => {
      const cleanedOptions =
        qType === 'ESSAY'
          ? undefined
          : qType === 'TRUE_FALSE'
            ? [
                { text: 'صح', correct: options[0]?.correct ?? true, sortOrder: 1 },
                { text: 'خطأ', correct: !(options[0]?.correct ?? true), sortOrder: 2 },
              ]
            : options
                .filter((o) => o.text.trim())
                .map((o, idx) => ({ text: o.text.trim(), correct: o.correct, sortOrder: idx + 1 }))

      return teacherContentApi.createQuestion({
        type: qType,
        prompt: prompt.trim(),
        imageKey: uploadedImage?.imageKey ?? null,
        marks: Number(marks) || 1,
        difficulty,
        topic: topic.trim() || undefined,
        explanation: explanation.trim() || undefined,
        explanationPolicy: 'AFTER_RESULTS_RELEASE',
        options: cleanedOptions,
        groupId: createGroupId || null,
      })
    },
    onSuccess: () => {
      setCreateOpen(false)
      setPrompt('')
      setExplanation('')
      setUploadedImage(null)
      toast('تمت إضافة السؤال إلى خزانة الأسئلة بنجاح.', 'success')
      void qc.invalidateQueries({ queryKey: ['teacher-questions'] })
      void qc.invalidateQueries({ queryKey: ['teacher-question-groups'] })
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const handleQuestionImageSelect = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0]
    e.target.value = ''
    if (!file) return
    const invalid = validateImageFileClientSide(file)
    if (invalid) {
      toast(invalid, 'danger')
      return
    }
    setUploadingImage(true)
    try {
      const res = await teacherContentApi.uploadQuestionImage(file)
      setUploadedImage(res)
      toast('تم رفع وتأمين صورة السؤال بنجاح.', 'success')
    } catch (err) {
      toast(getArabicErrorMessage(err), 'danger')
    } finally {
      setUploadingImage(false)
    }
  }

  const archiveMut = useMutation({
    mutationFn: ({ id, archive }: { id: string; archive: boolean }) =>
      archive ? teacherContentApi.archiveQuestion(id) : teacherContentApi.restoreQuestion(id),
    onSuccess: () => {
      toast('تم تحديث حالة السؤال في الخزانة.', 'info')
      void qc.invalidateQueries({ queryKey: ['teacher-questions'] })
      void qc.invalidateQueries({ queryKey: ['teacher-question-groups'] })
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  if (!canWrite) {
    return (
      <Alert tone="warning" title="صلاحية خزانة الأسئلة غير مفعّلة">
        لا تملك صلاحية <strong>إدارة خزانة الأسئلة (QUESTION_WRITE)</strong> حاليًا.
      </Alert>
    )
  }

  const headerActions = (
    <div className="flex flex-wrap items-center gap-2">
      <Button
        variant="sage"
        size="sm"
        onClick={() => {
          setSmartImportGroupId(groupFilter || null)
          setSmartImportOpen(true)
        }}
      >
        <Sparkles className="size-4" /> المسح والاستيراد الذكي
      </Button>
      <Button variant="outline" size="sm" onClick={() => setCreateGroupOpen(true)}>
        <FolderPlus className="size-4" /> مجموعة أسئلة جديدة
      </Button>
      <Button variant="primary" size="sm" onClick={() => setCreateOpen(true)}>
        <Plus className="size-4" /> إضافة سؤال جديد
      </Button>
    </div>
  )

  return (
    <div className="space-y-6">
      {!isModeratorMode ? (
        <PageHeader
          title={SAIDI_DICTIONARY.teacher.questionBank.title}
          subtitle={SAIDI_DICTIONARY.teacher.questionBank.subtitle}
          actions={headerActions}
        />
      ) : (
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h2 className="text-lg font-extrabold text-[var(--color-navy)]">
            {SAIDI_DICTIONARY.teacher.questionBank.title}
          </h2>
          {headerActions}
        </div>
      )}

      <Tabs<QuestionBankTab>
        active={bankTab}
        onChange={setBankTab}
        tabs={[
          { key: 'QUESTIONS', label: 'كل الأسئلة' },
          {
            key: 'GROUPS',
            label: 'مجموعات الأسئلة',
            badge: activeGroupsDropdownQ.data?.totalElements || undefined,
          },
        ]}
      />

      {bankTab === 'QUESTIONS' ? (
        <>
          <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-5 items-end">
            <SearchField value={query} onChange={setQuery} placeholder="ابحث في نص السؤال أو الموضوع..." />
            <Select
              label="المجموعة"
              value={groupFilter}
              onChange={(e) => {
                setGroupFilter(e.target.value)
                setUiPage(1)
              }}
            >
              <option value="">كل المجموعات والأسئلة</option>
              {(activeGroupsDropdownQ.data?.items ?? []).map((g) => (
                <option key={g.id} value={g.id}>
                  {g.name} ({formatNumber(g.activeQuestionCount)})
                </option>
              ))}
            </Select>
            <Select label="نوع السؤال" value={typeFilter} onChange={(e) => setTypeFilter(e.target.value as QuestionType | '')}>
              <option value="">كل الأنواع</option>
              <option value="MCQ_SINGLE">{QUESTION_TYPE_LABELS.MCQ_SINGLE}</option>
              <option value="MCQ_MULTI">{QUESTION_TYPE_LABELS.MCQ_MULTI}</option>
              <option value="TRUE_FALSE">{QUESTION_TYPE_LABELS.TRUE_FALSE}</option>
              <option value="ESSAY">{QUESTION_TYPE_LABELS.ESSAY}</option>
            </Select>
            <Select label="الصعوبة" value={diffFilter} onChange={(e) => setDiffFilter(e.target.value as QuestionDifficulty | '')}>
              <option value="">كل المستويات</option>
              <option value="EASY">{DIFFICULTY_LABELS.EASY}</option>
              <option value="MEDIUM">{DIFFICULTY_LABELS.MEDIUM}</option>
              <option value="HARD">{DIFFICULTY_LABELS.HARD}</option>
            </Select>
            <Select label="الحالة" value={statusFilter} onChange={(e) => setStatusFilter(e.target.value as QuestionStatus | '')}>
              <option value="ACTIVE">نشط</option>
              <option value="ARCHIVED">مؤرشف</option>
            </Select>
          </div>

          {questionsQ.isLoading ? (
            <SkeletonBlocks rows={4} />
          ) : questionsQ.isError || !questionsQ.data ? (
            <ErrorState message={getArabicErrorMessage(questionsQ.error)} onRetry={() => questionsQ.refetch()} />
          ) : questionsQ.data.items.length === 0 ? (
            <EmptyState
              title="لا توجد أسئلة مطابقة في الخزانة"
              action={
                <div className="flex flex-wrap justify-center gap-2">
                  <Button
                    size="sm"
                    variant="sage"
                    onClick={() => {
                      setSmartImportGroupId(groupFilter || null)
                      setSmartImportOpen(true)
                    }}
                  >
                    <Sparkles className="size-4" /> استيراد ذكي بالمسح أو النص
                  </Button>
                  <Button size="sm" variant="primary" onClick={() => setCreateOpen(true)}>
                    إضافة أول سؤال
                  </Button>
                </div>
              }
            />
          ) : (
            <div className="space-y-3">
              {questionsQ.data.items.map((q) => (
                <Card key={q.id} className="space-y-2.5">
                  <div className="flex flex-wrap items-start justify-between gap-2">
                    <div className="space-y-1 min-w-0">
                      <div className="flex flex-wrap items-center gap-1.5">
                        <FileQuestion className="size-4 text-[var(--color-royal)] shrink-0" />
                        <Badge tone="info">{QUESTION_TYPE_LABELS[q.type]}</Badge>
                        <Badge tone="sage">{DIFFICULTY_LABELS[q.difficulty] ?? q.difficulty}</Badge>
                        <Badge tone="neutral">{formatNumber(q.marks)} درجة</Badge>
                        {q.groupName && (
                          <Badge tone="info">
                            <Layers className="size-3" /> {q.groupName}
                          </Badge>
                        )}
                        {q.topic && <Badge tone="neutral">{q.topic}</Badge>}
                      </div>
                      <p className="font-extrabold text-sm sm:text-base text-[var(--color-navy)] leading-relaxed">
                        {q.prompt}
                      </p>
                      {resolveMediaUrl(q.imageUrl ?? q.imageKey) && (
                        <img
                          src={resolveMediaUrl(q.imageUrl ?? q.imageKey)!}
                          alt="صورة مرفقة بالسؤال"
                          className="mt-2 max-h-48 rounded-xl border border-[var(--color-line)] object-contain"
                        />
                      )}
                    </div>

                    <Button
                      size="sm"
                      variant="ghost"
                      onClick={() => archiveMut.mutate({ id: q.id, archive: q.status === 'ACTIVE' })}
                    >
                      {q.status === 'ACTIVE' ? (
                        <>
                          <Archive className="size-3.5" /> أرشفة
                        </>
                      ) : (
                        <>
                          <RotateCcw className="size-3.5" /> استعادة
                        </>
                      )}
                    </Button>
                  </div>

                  {q.options.length > 0 && (
                    <div className="grid gap-1.5 sm:grid-cols-2 text-xs">
                      {q.options.map((opt, idx) => (
                        <div
                          key={opt.id ?? idx}
                          className={`rounded-lg border px-2.5 py-1.5 font-semibold ${
                            opt.correct
                              ? 'border-[var(--color-success)] bg-[var(--color-success-bg)]/50 text-[var(--color-success)]'
                              : 'border-[var(--color-line)]/70 text-[var(--color-muted)]'
                          }`}
                        >
                          {opt.correct ? '✓ ' : ''}
                          {opt.text}
                        </div>
                      ))}
                    </div>
                  )}
                </Card>
              ))}

              <Pagination
                page={questionsQ.data.uiPage}
                pageSize={questionsQ.data.size}
                total={questionsQ.data.totalElements}
                onPageChange={setUiPage}
              />
            </div>
          )}
        </>
      ) : (
        <div className="space-y-4">
          <div className="grid gap-3 sm:grid-cols-2 items-end">
            <SearchField
              value={groupQuery}
              onChange={(v) => {
                setGroupQuery(v)
                setGroupPage(1)
              }}
              placeholder="ابحث في اسم المجموعة أو الوسم أو الموضوع..."
            />
            <Select
              label="حالة المجموعات"
              value={groupStatusFilter}
              onChange={(e) => {
                setGroupStatusFilter(e.target.value as QuestionStatus | '')
                setGroupPage(1)
              }}
            >
              <option value="ACTIVE">نشطة</option>
              <option value="ARCHIVED">مؤرشفة</option>
            </Select>
          </div>

          {groupsPageQ.isLoading ? (
            <SkeletonBlocks rows={3} />
          ) : groupsPageQ.isError || !groupsPageQ.data ? (
            <ErrorState message={getArabicErrorMessage(groupsPageQ.error)} onRetry={() => groupsPageQ.refetch()} />
          ) : groupsPageQ.data.items.length === 0 ? (
            <EmptyState
              title="لا توجد مجموعات أسئلة بعد"
              description="تتيح لك المجموعات توحيد النوع والصعوبة والدرجة الافتراضية وإدراج المجموعة كاملة في أي مسودة امتحان أو واجب بضغطة واحدة."
              action={
                <Button size="sm" variant="primary" onClick={() => setCreateGroupOpen(true)}>
                  <FolderPlus className="size-4" /> إنشاء أول مجموعة أسئلة
                </Button>
              }
            />
          ) : (
            <div className="space-y-3">
              {groupsPageQ.data.items.map((g) => (
                <Card key={g.id} className="flex flex-wrap items-center justify-between gap-3">
                  <div className="space-y-1 min-w-0">
                    <div className="flex flex-wrap items-center gap-1.5">
                      <Layers className="size-4 text-[var(--color-royal)]" />
                      <h3 className="text-base font-extrabold text-[var(--color-navy)]">{g.name}</h3>
                      <Badge tone="success">{formatNumber(g.activeQuestionCount)} سؤال نشط</Badge>
                      <Badge tone="info">{QUESTION_TYPE_LABELS[g.defaultType]}</Badge>
                      <Badge tone="sage">{DIFFICULTY_LABELS[g.defaultDifficulty]}</Badge>
                      <Badge tone="neutral">{formatNumber(g.defaultMarks)} درجة افتراضية</Badge>
                      {g.tag && <Badge tone="neutral">#{g.tag}</Badge>}
                      {g.topic && <Badge tone="neutral">{g.topic}</Badge>}
                    </div>
                  </div>

                  <div className="flex flex-wrap items-center gap-2">
                    <Button
                      size="sm"
                      variant="outline"
                      onClick={() => {
                        setGroupFilter(g.id)
                        setBankTab('QUESTIONS')
                      }}
                    >
                      <Eye className="size-3.5" /> عرض الأسئلة
                    </Button>
                    {g.status === 'ACTIVE' && (
                      <Button
                        size="sm"
                        variant="sage"
                        onClick={() => {
                          setSmartImportGroupId(g.id)
                          setSmartImportOpen(true)
                        }}
                      >
                        <Sparkles className="size-3.5" /> استيراد أسئلة للمجموعة
                      </Button>
                    )}
                    <Button
                      size="sm"
                      variant="ghost"
                      onClick={() => archiveGroupMut.mutate({ id: g.id, archive: g.status === 'ACTIVE' })}
                    >
                      {g.status === 'ACTIVE' ? (
                        <>
                          <Archive className="size-3.5" /> أرشفة
                        </>
                      ) : (
                        <>
                          <RotateCcw className="size-3.5" /> استعادة
                        </>
                      )}
                    </Button>
                  </div>
                </Card>
              ))}

              <Pagination
                page={groupsPageQ.data.uiPage}
                pageSize={groupsPageQ.data.size}
                total={groupsPageQ.data.totalElements}
                onPageChange={setGroupPage}
              />
            </div>
          )}
        </div>
      )}

      {/* Create Question Group Modal */}
      <Modal
        open={createGroupOpen}
        onClose={() => setCreateGroupOpen(false)}
        title="إنشاء مجموعة أسئلة جديدة"
        maxWidthClass="sm:max-w-xl"
        footer={
          <>
            <Button variant="ghost" onClick={() => setCreateGroupOpen(false)}>
              إلغاء
            </Button>
            <Button
              variant="primary"
              loading={createGroupMut.isPending}
              disabled={!newGroupName.trim()}
              onClick={() => createGroupMut.mutate()}
            >
              إنشاء المجموعة
            </Button>
          </>
        }
      >
        <div className="space-y-4">
          <Input
            label="اسم مجموعة الأسئلة"
            required
            value={newGroupName}
            onChange={(e) => setNewGroupName(e.target.value)}
            placeholder="مثال: أسئلة الفصل الثاني — التأثير المغناطيسي"
          />
          <div className="grid gap-3 sm:grid-cols-2">
            <Input
              label="وسم المجموعة (Tag)"
              value={newGroupTag}
              onChange={(e) => setNewGroupTag(e.target.value)}
              placeholder="مثال: ch2-magnetism"
            />
            <Input
              label="الموضوع / الباب"
              value={newGroupTopic}
              onChange={(e) => setNewGroupTopic(e.target.value)}
              placeholder="مثال: كثافة الفيض"
            />
          </div>
          <div className="grid gap-3 sm:grid-cols-3">
            <Select
              label="النوع الافتراضي"
              value={newGroupType}
              onChange={(e) => setNewGroupType(e.target.value as QuestionType)}
            >
              <option value="MCQ_SINGLE">{QUESTION_TYPE_LABELS.MCQ_SINGLE}</option>
              <option value="MCQ_MULTI">{QUESTION_TYPE_LABELS.MCQ_MULTI}</option>
              <option value="TRUE_FALSE">{QUESTION_TYPE_LABELS.TRUE_FALSE}</option>
              <option value="ESSAY">{QUESTION_TYPE_LABELS.ESSAY}</option>
            </Select>
            <Select
              label="الصعوبة الافتراضية"
              value={newGroupDiff}
              onChange={(e) => setNewGroupDiff(e.target.value as QuestionDifficulty)}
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
              value={newGroupMarks}
              onChange={(e) => setNewGroupMarks(e.target.value)}
            />
          </div>
        </div>
      </Modal>

      {/* Smart Question Import & Staging Review Modal */}
      <SmartQuestionImportModal
        open={smartImportOpen}
        onClose={() => setSmartImportOpen(false)}
        canDraftAssessments={canDraftAssessments}
        defaultGroupId={smartImportGroupId}
      />

      {/* Create Single Question Modal */}
      <Modal
        open={createOpen}
        onClose={() => setCreateOpen(false)}
        title="إضافة سؤال جديد إلى خزانة الأسئلة"
        maxWidthClass="sm:max-w-2xl"
        footer={
          <>
            <Button variant="ghost" onClick={() => setCreateOpen(false)}>
              إلغاء
            </Button>
            <Button
              variant="primary"
              loading={createMut.isPending}
              disabled={!prompt.trim()}
              onClick={() => createMut.mutate()}
            >
              حفظ السؤال في الخزانة
            </Button>
          </>
        }
      >
        <div className="space-y-4">
          <Select
            label="المجموعة (اختياري — يرث إعداداتها الافتراضية عند الاختيار)"
            value={createGroupId}
            onChange={(e) => {
              const gid = e.target.value
              setCreateGroupId(gid)
              const found = (activeGroupsDropdownQ.data?.items ?? []).find((g) => g.id === gid)
              if (found) {
                setQType(found.defaultType)
                setDifficulty(found.defaultDifficulty)
                setMarks(String(found.defaultMarks))
                if (found.topic && !topic.trim()) setTopic(found.topic)
              }
            }}
          >
            <option value="">بدون مجموعة (سؤال مستقل)</option>
            {(activeGroupsDropdownQ.data?.items ?? []).map((g) => (
              <option key={g.id} value={g.id}>
                {g.name}
              </option>
            ))}
          </Select>

          <div className="grid gap-3 sm:grid-cols-3">
            <Select label="نوع السؤال" value={qType} onChange={(e) => setQType(e.target.value as QuestionType)}>
              <option value="MCQ_SINGLE">{QUESTION_TYPE_LABELS.MCQ_SINGLE}</option>
              <option value="MCQ_MULTI">{QUESTION_TYPE_LABELS.MCQ_MULTI}</option>
              <option value="TRUE_FALSE">{QUESTION_TYPE_LABELS.TRUE_FALSE}</option>
              <option value="ESSAY">{QUESTION_TYPE_LABELS.ESSAY}</option>
            </Select>
            <Select label="الصعوبة" value={difficulty} onChange={(e) => setDifficulty(e.target.value as QuestionDifficulty)}>
              <option value="EASY">{DIFFICULTY_LABELS.EASY}</option>
              <option value="MEDIUM">{DIFFICULTY_LABELS.MEDIUM}</option>
              <option value="HARD">{DIFFICULTY_LABELS.HARD}</option>
            </Select>
            <Input label="الدرجة" type="number" min={0.5} step="0.5" value={marks} onChange={(e) => setMarks(e.target.value)} />
          </div>

          <Textarea label="نص السؤال" required value={prompt} onChange={(e) => setPrompt(e.target.value)} />

          <div className="rounded-xl border border-[var(--color-line)] bg-[var(--color-parchment)]/35 p-3.5 space-y-2.5">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div>
                <p className="text-xs font-extrabold text-[var(--color-navy)]">صورة توضيحية للسؤال (اختياري — وصول مقيّد وموقّع)</p>
                <p className="text-[11px] text-[var(--color-muted)]">JPEG / PNG / WebP فقط • تُحفظ في مساحة مقيدة خاصة بديوان الأستاذ.</p>
              </div>
              <div className="flex items-center gap-2">
                <input
                  ref={qImageInputRef}
                  type="file"
                  accept="image/jpeg,image/png,image/webp,.jpg,.jpeg,.png,.webp"
                  aria-label="رفع صورة للسؤال"
                  className="sr-only"
                  onChange={(e) => void handleQuestionImageSelect(e)}
                />
                <Button
                  type="button"
                  size="sm"
                  variant="outline"
                  loading={uploadingImage}
                  onClick={() => qImageInputRef.current?.click()}
                >
                  <ImagePlus className="size-4" /> {uploadedImage ? 'تغيير الصورة' : 'رفع صورة للسؤال'}
                </Button>
                {uploadedImage && (
                  <Button type="button" size="sm" variant="ghost" onClick={() => setUploadedImage(null)}>
                    <Trash2 className="size-4 text-[var(--color-danger)]" /> إزالة
                  </Button>
                )}
              </div>
            </div>

            {uploadedImage && resolveMediaUrl(uploadedImage.imageUrl) && (
              <img
                src={resolveMediaUrl(uploadedImage.imageUrl)!}
                alt="معاينة صورة السؤال"
                className="max-h-44 rounded-xl border border-[var(--color-line)] bg-white object-contain"
              />
            )}
          </div>

          <Input label="الموضوع / الباب (اختياري)" value={topic} onChange={(e) => setTopic(e.target.value)} placeholder="مثال: قانون كيرشوف" />

          {qType === 'TRUE_FALSE' && (
            <Select
              label="الإجابة الصحيحة"
              value={options[0]?.correct ? 'TRUE' : 'FALSE'}
              onChange={(e) =>
                setOptions([
                  { text: 'صح', correct: e.target.value === 'TRUE' },
                  { text: 'خطأ', correct: e.target.value === 'FALSE' },
                ])
              }
            >
              <option value="TRUE">صح</option>
              <option value="FALSE">خطأ</option>
            </Select>
          )}

          {(qType === 'MCQ_SINGLE' || qType === 'MCQ_MULTI') && (
            <div className="space-y-2">
              <p className="text-sm font-bold text-[var(--color-navy)]">الاختيارات (حدّد الإجابة الصحيحة)</p>
              {options.map((opt, idx) => (
                <div key={idx} className="flex items-center gap-2">
                  <input
                    type={qType === 'MCQ_MULTI' ? 'checkbox' : 'radio'}
                    name="correct-opt"
                    checked={opt.correct}
                    onChange={() =>
                      setOptions((prev) =>
                        prev.map((o, i) =>
                          qType === 'MCQ_MULTI'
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
                      setOptions((prev) => prev.map((o, i) => (i === idx ? { ...o, text: e.target.value } : o)))
                    }
                    placeholder={`الاختيار ${idx + 1}`}
                    className="flex-1 min-h-10 rounded-lg border border-[var(--color-line)] bg-white px-3 text-sm"
                  />
                </div>
              ))}
            </div>
          )}

          <Textarea
            label={qType === 'ESSAY' ? 'نموذج الإجابة ومعيار التصحيح (Rubric)' : 'الشرح النموذجي بعد النتيجة (اختياري)'}
            value={explanation}
            onChange={(e) => setExplanation(e.target.value)}
          />
        </div>
      </Modal>
    </div>
  )
}

/* ==================== T-06: EXAMS & HOMEWORKS MANAGER («بندر الامتحانات وتجهيز اللجان» — Wave 05 ISS-07A-2) ==================== */
type AssessmentListTab = 'ALL' | 'EXAM' | 'HOMEWORK' | 'DRAFT' | 'PENDING_REVIEW'

export function TeacherExamsPage({ isModeratorMode = false }: { isModeratorMode?: boolean }) {
  const { user, hasPermission } = useAuth()
  const qc = useQueryClient()
  const toast = useToast()

  const isOwner = !isModeratorMode && user?.role === 'TEACHER'
  const canDraft = isOwner || hasPermission('EXAM_DRAFT')
  const canWriteContent = isOwner || hasPermission('CONTENT_WRITE')
  const canWriteQuestions = isOwner || hasPermission('QUESTION_WRITE')

  const [activeTab, setActiveTab] = useState<AssessmentListTab>('ALL')
  const [uiPage, setUiPage] = useState(1)

  const [wizardOpen, setWizardOpen] = useState(false)
  const [wizardAssessment, setWizardAssessment] = useState<TeacherAssessmentDto | null>(null)
  const [wizardStep, setWizardStep] = useState<1 | 2 | 3>(1)
  const [wizardInitialKind, setWizardInitialKind] = useState<AssessmentKind>('EXAM')

  const queryKind: AssessmentKind | '' =
    activeTab === 'EXAM' || activeTab === 'HOMEWORK' ? activeTab : ''
  const queryStatus: PublishStatus | '' =
    activeTab === 'DRAFT' || activeTab === 'PENDING_REVIEW' ? activeTab : ''

  const assessmentsQ = useQuery({
    queryKey: ['teacher-assessments', activeTab, uiPage],
    queryFn: () =>
      teacherContentApi.listAssessments({
        kind: queryKind,
        status: queryStatus,
        uiPage,
        size: 15,
      }),
    enabled: canDraft,
  })

  const refresh = () => {
    void qc.invalidateQueries({ queryKey: ['teacher-assessments'] })
    void qc.invalidateQueries({ queryKey: ['teacher-review-inbox'] })
    void qc.invalidateQueries({ queryKey: ['teacher-dashboard'] })
  }

  const openCreateWizard = (defaultKind: AssessmentKind = 'EXAM') => {
    setWizardAssessment(null)
    setWizardInitialKind(defaultKind)
    setWizardStep(1)
    setWizardOpen(true)
  }

  const openExistingWizard = (ex: TeacherAssessmentDto, step: 1 | 2 | 3) => {
    setWizardAssessment(ex)
    setWizardInitialKind(ex.kind)
    setWizardStep(step)
    setWizardOpen(true)
  }

  const lifecycleMut = useMutation({
    mutationFn: ({ id, action }: { id: string; action: 'submit' | 'publish' | 'release' | 'archive' }) => {
      if (action === 'submit') return teacherContentApi.submitAssessmentForReview(id)
      if (action === 'publish') return teacherContentApi.publishAssessment(id)
      if (action === 'release') return teacherContentApi.releaseAssessmentResults(id)
      return teacherContentApi.archiveAssessment(id)
    },
    onSuccess: (_, { action }) => {
      toast(
        action === 'publish'
          ? 'تم نشر اللجنة وتجميد نسخة الأسئلة نهائيًا (BR-07).'
          : action === 'release'
            ? 'تم إعلان النتائج وإتاحتها للطلاب بنجاح.'
            : action === 'archive'
              ? 'تمت أرشفة التقييم بنجاح.'
              : 'تم إرسال المسودة إلى الأستاذ المالك للاعتماد.',
        'success',
      )
      refresh()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  if (!canDraft) {
    return (
      <Alert tone="warning" title="صلاحية تجهيز اللجان غير مفعّلة">
        لا تملك صلاحية <strong>تجهيز مسودات اللجان والتكليفات (EXAM_DRAFT)</strong> حاليًا.
      </Alert>
    )
  }

  return (
    <div className="space-y-6">
      {!isModeratorMode ? (
        <PageHeader
          title={SAIDI_DICTIONARY.teacher.exams.title}
          subtitle={SAIDI_DICTIONARY.teacher.exams.subtitle}
          actions={
            <div className="flex flex-wrap gap-2">
              <Button variant="outline" size="sm" onClick={() => openCreateWizard('HOMEWORK')}>
                <Plus className="size-4" /> واجب حصة جديد
              </Button>
              <Button variant="primary" size="sm" onClick={() => openCreateWizard('EXAM')}>
                <Plus className="size-4" /> تجهيز لجنة امتحان جديدة
              </Button>
            </div>
          }
        />
      ) : (
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h2 className="text-lg font-extrabold text-[var(--color-navy)]">مسودات اللجان وواجبات الحصص</h2>
          <Button variant="primary" size="sm" onClick={() => openCreateWizard('EXAM')}>
            <Plus className="size-4" /> تجهيز مسودة جديدة
          </Button>
        </div>
      )}

      <Tabs
        active={activeTab}
        onChange={(v) => {
          setActiveTab(v as AssessmentListTab)
          setUiPage(1)
        }}
        tabs={[
          { key: 'ALL', label: 'الكل' },
          { key: 'EXAM', label: 'لجان الامتحانات' },
          { key: 'HOMEWORK', label: 'واجبات الحصص' },
          { key: 'DRAFT', label: 'المسودات' },
          { key: 'PENDING_REVIEW', label: 'قيد المراجعة' },
        ]}
      />

      {assessmentsQ.isLoading ? (
        <SkeletonBlocks rows={4} />
      ) : assessmentsQ.isError || !assessmentsQ.data ? (
        <ErrorState message={getArabicErrorMessage(assessmentsQ.error)} onRetry={() => assessmentsQ.refetch()} />
      ) : assessmentsQ.data.items.length === 0 ? (
        <EmptyState
          title="لا توجد لجان أو واجبات في هذا التبويب حاليًا"
          description="ابدأ بإنشاء لجنة امتحان مجدولة أو واجب حصة عبر المعالج الموحد في ٣ خطوات واضحة."
          action={
            <Button
              size="sm"
              variant="primary"
              onClick={() => openCreateWizard(activeTab === 'HOMEWORK' ? 'HOMEWORK' : 'EXAM')}
            >
              إنشاء أول {activeTab === 'HOMEWORK' ? 'واجب حصة' : 'لجنة امتحان'}
            </Button>
          }
        />
      ) : (
        <div className="space-y-3">
          {assessmentsQ.data.items.map((ex) => {
            const editable = ex.status === 'DRAFT' || ex.status === 'REJECTED'
            const qCount = ex.questionCount ?? 0
            const hasQuestions = qCount > 0 || ex.totalMarks > 0
            const revealPolicy =
              ex.answerRevealPolicy ??
              (ex.resultPolicy === 'MANUAL'
                ? 'AFTER_RELEASE'
                : ex.resultPolicy === 'AFTER_CLOSE'
                  ? 'AFTER_CLOSE'
                  : 'AFTER_ALL_ATTEMPTS')
            const aggPolicy =
              ex.scoreAggregationPolicy ??
              (ex.kind === 'EXAM' ? 'FIRST_ATTEMPT' : 'HIGHEST_SCORE')

            return (
              <Card key={ex.id} className="space-y-3">
                <div className="flex flex-wrap items-start justify-between gap-3">
                  <div className="space-y-1.5 min-w-0">
                    <div className="flex flex-wrap items-center gap-2">
                      <ClipboardList className="size-4 text-[var(--color-navy)] shrink-0" />
                      <h3 className="font-extrabold text-[var(--color-navy)]">{ex.title}</h3>
                      <Badge tone={ex.kind === 'HOMEWORK' ? 'sage' : 'info'}>
                        {ex.kind === 'HOMEWORK' ? 'واجب حصة' : 'لجنة امتحان'}
                      </Badge>
                      <PublishBadge status={ex.status} />
                    </div>

                    <p className="text-xs font-bold text-[var(--color-royal)]">
                      {ex.courseTitle ? `المقرر: ${ex.courseTitle}` : ''}
                      {ex.lessonTitle ? ` • الحصة: ${ex.lessonTitle}` : ''}
                    </p>

                    <div className="flex flex-wrap gap-x-3 gap-y-1 text-xs text-[var(--color-muted)]">
                      <span>الأسئلة: {formatNumber(qCount)}</span>
                      <span>الدرجة الكلية: {formatNumber(ex.totalMarks)}</span>
                      <span>المحاولات: {formatNumber(ex.maxAttempts)}</span>
                      {ex.durationMin ? <span>المدة: {formatNumber(ex.durationMin)} دقيقة</span> : null}
                      {ex.startsAt ? <span>يبدأ: {formatDate(ex.startsAt, true)}</span> : null}
                      {ex.endsAt ? (
                        <span>
                          {ex.kind === 'HOMEWORK' ? 'آخر موعد:' : 'يُغلق:'} {formatDate(ex.endsAt, true)}
                        </span>
                      ) : null}
                    </div>

                    <div className="flex flex-wrap gap-1.5 pt-0.5">
                      <Badge tone="neutral">النتيجة: {EXAM_RESULT_POLICY_LABELS[ex.resultPolicy]}</Badge>
                      <Badge tone="info">الحلول: {ANSWER_REVEAL_POLICY_LABELS[revealPolicy]}</Badge>
                      <Badge tone="neutral">الرسمية: {SCORE_AGGREGATION_POLICY_LABELS[aggPolicy]}</Badge>
                    </div>

                    {ex.status === 'REJECTED' && ex.reviewNote && (
                      <p className="text-xs font-bold text-[var(--color-danger)]">
                        سبب الرد: {ex.reviewNote}
                      </p>
                    )}
                  </div>

                  <div className="flex flex-wrap gap-2 shrink-0">
                    {editable ? (
                      <>
                        <Button
                          size="sm"
                          variant="outline"
                          onClick={() => openExistingWizard(ex, 1)}
                        >
                          <Edit3 className="size-3.5" /> تعديل الإعدادات
                        </Button>
                        <Button
                          size="sm"
                          variant="outline"
                          onClick={() => openExistingWizard(ex, 2)}
                        >
                          الأسئلة ({formatNumber(qCount)})
                        </Button>
                        {isOwner ? (
                          <Button
                            size="sm"
                            variant="primary"
                            disabled={!hasQuestions}
                            loading={lifecycleMut.isPending}
                            onClick={() => lifecycleMut.mutate({ id: ex.id, action: 'publish' })}
                          >
                            <Rocket className="size-3.5" /> اعتماد ونشر مباشر
                          </Button>
                        ) : (
                          <Button
                            size="sm"
                            variant="sage"
                            disabled={!hasQuestions}
                            loading={lifecycleMut.isPending}
                            onClick={() => lifecycleMut.mutate({ id: ex.id, action: 'submit' })}
                          >
                            <Send className="size-3.5" /> إرسال للاعتماد
                          </Button>
                        )}
                      </>
                    ) : (
                      <Button
                        size="sm"
                        variant="outline"
                        onClick={() => openExistingWizard(ex, 3)}
                      >
                        <Eye className="size-3.5" />{' '}
                        {ex.status === 'PUBLISHED' ? 'معاينة الورقة المجمدة' : 'معاينة الورقة'}
                      </Button>
                    )}

                    {isOwner && ex.status === 'PENDING_REVIEW' && (
                      <Button
                        size="sm"
                        variant="primary"
                        loading={lifecycleMut.isPending}
                        onClick={() => lifecycleMut.mutate({ id: ex.id, action: 'publish' })}
                      >
                        نشر وتجميد الأسئلة
                      </Button>
                    )}

                    {isOwner && ex.status === 'PUBLISHED' && !ex.resultsReleasedAt && (
                      <Button
                        size="sm"
                        variant="sage"
                        loading={lifecycleMut.isPending}
                        onClick={() => lifecycleMut.mutate({ id: ex.id, action: 'release' })}
                      >
                        <Megaphone className="size-3.5" /> إعلان النتائج
                      </Button>
                    )}

                    {isOwner && ex.status !== 'ARCHIVED' && (
                      <Button
                        size="sm"
                        variant="ghost"
                        aria-label="أرشفة التقييم"
                        onClick={() => lifecycleMut.mutate({ id: ex.id, action: 'archive' })}
                      >
                        <Archive className="size-3.5" />
                      </Button>
                    )}
                  </div>
                </div>
              </Card>
            )
          })}

          <Pagination
            page={assessmentsQ.data.uiPage}
            pageSize={assessmentsQ.data.size}
            total={assessmentsQ.data.totalElements}
            onPageChange={setUiPage}
          />
        </div>
      )}

      {/* 3-Step Unified Assessment Wizard Modal */}
      <AssessmentWizardModal
        open={wizardOpen}
        onClose={() => setWizardOpen(false)}
        isOwner={isOwner}
        canWriteContent={canWriteContent}
        canWriteQuestions={canWriteQuestions}
        initialAssessment={wizardAssessment}
        initialStep={wizardStep}
        initialKind={wizardInitialKind}
        onChanged={refresh}
      />
    </div>
  )
}
