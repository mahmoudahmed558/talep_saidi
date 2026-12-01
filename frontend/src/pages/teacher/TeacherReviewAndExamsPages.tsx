import React, { useRef, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Archive,
  CheckCircle2,
  ClipboardList,
  FileCheck2,
  FileQuestion,
  History,
  ImagePlus,
  Megaphone,
  Plus,
  RotateCcw,
  Send,
  Trash2,
  XCircle,
} from 'lucide-react'
import { getArabicErrorMessage } from '@/api/http'
import { QUESTION_TYPE_LABELS, type QuestionType } from '@/api/student-assessments-api'
import {
  EXAM_RESULT_POLICIES,
  EXAM_RESULT_POLICY_LABELS,
  type AssessmentKind,
  type ExamResultPolicy,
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

/* ==================== T-05: QUESTION BANK («خزانة الأسئلة» — ASM-001 / ASM-002) ==================== */
export function TeacherQuestionsPage({ isModeratorMode = false }: { isModeratorMode?: boolean }) {
  const { user, hasPermission } = useAuth()
  const qc = useQueryClient()
  const toast = useToast()

  const canWrite = user?.role === 'TEACHER' || hasPermission('QUESTION_WRITE')

  const [query, setQuery] = useState('')
  const [typeFilter, setTypeFilter] = useState<QuestionType | ''>('')
  const [diffFilter, setDiffFilter] = useState<QuestionDifficulty | ''>('')
  const [statusFilter, setStatusFilter] = useState<QuestionStatus | ''>('ACTIVE')
  const [uiPage, setUiPage] = useState(1)

  const [createOpen, setCreateOpen] = useState(false)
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

  const questionsQ = useQuery({
    queryKey: ['teacher-questions', typeFilter, diffFilter, statusFilter, query, uiPage],
    queryFn: () =>
      teacherContentApi.listQuestions({
        type: typeFilter,
        difficulty: diffFilter,
        status: statusFilter,
        q: query,
        uiPage,
        size: 15,
      }),
    enabled: canWrite,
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
      })
    },
    onSuccess: () => {
      setCreateOpen(false)
      setPrompt('')
      setExplanation('')
      setUploadedImage(null)
      toast('تمت إضافة السؤال إلى خزانة الأسئلة بنجاح.', 'success')
      void qc.invalidateQueries({ queryKey: ['teacher-questions'] })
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

  return (
    <div className="space-y-6">
      {!isModeratorMode && (
        <PageHeader
          title={SAIDI_DICTIONARY.teacher.questionBank.title}
          subtitle={SAIDI_DICTIONARY.teacher.questionBank.subtitle}
          actions={
            <Button variant="primary" size="sm" onClick={() => setCreateOpen(true)}>
              <Plus className="size-4" /> إضافة سؤال جديد
            </Button>
          }
        />
      )}

      {isModeratorMode && (
        <div className="flex items-center justify-between gap-2">
          <h2 className="text-lg font-extrabold text-[var(--color-navy)]">
            {SAIDI_DICTIONARY.teacher.questionBank.title}
          </h2>
          <Button variant="primary" size="sm" onClick={() => setCreateOpen(true)}>
            <Plus className="size-4" /> إضافة سؤال جديد
          </Button>
        </div>
      )}

      <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4 items-end">
        <SearchField value={query} onChange={setQuery} placeholder="ابحث في نص السؤال أو الموضوع..." />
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
            <Button size="sm" variant="primary" onClick={() => setCreateOpen(true)}>
              إضافة أول سؤال
            </Button>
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

      {/* Create Question Modal */}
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

/* ==================== T-06: EXAMS & HOMEWORKS MANAGER («بندر الامتحانات وتجهيز اللجان» — ASM-003..007) ==================== */
export function TeacherExamsPage({ isModeratorMode = false }: { isModeratorMode?: boolean }) {
  const { user, hasPermission } = useAuth()
  const qc = useQueryClient()
  const toast = useToast()

  const isOwner = !isModeratorMode && user?.role === 'TEACHER'
  const canDraft = isOwner || hasPermission('EXAM_DRAFT')

  const [kindFilter, setKindFilter] = useState<AssessmentKind | ''>('')
  const [uiPage, setUiPage] = useState(1)

  const [createOpen, setCreateOpen] = useState(false)
  const [createKind, setCreateKind] = useState<AssessmentKind>('EXAM')
  const [courseId, setCourseId] = useState('')
  const [lessonId, setLessonId] = useState('')
  const [title, setTitle] = useState('')
  const [durationMin, setDurationMin] = useState('30')
  const [startsAt, setStartsAt] = useState('')
  const [endsAt, setEndsAt] = useState('')
  const [resultPolicy, setResultPolicy] = useState<ExamResultPolicy>('IMMEDIATE')

  const [assembleTarget, setAssembleTarget] = useState<TeacherAssessmentDto | null>(null)
  const [selectedBankQId, setSelectedBankQId] = useState('')

  const assessmentsQ = useQuery({
    queryKey: ['teacher-assessments', kindFilter, uiPage],
    queryFn: () => teacherContentApi.listAssessments({ kind: kindFilter, uiPage, size: 15 }),
    enabled: canDraft,
  })
  const coursesQ = useQuery({
    queryKey: ['teacher-courses', '', '', 1],
    queryFn: () => teacherContentApi.listCourses({ uiPage: 1, size: 50 }),
    enabled: canDraft && (isOwner || hasPermission('CONTENT_WRITE')),
  })
  const lessonsForCourseQ = useQuery({
    queryKey: ['teacher-course-lessons', courseId],
    queryFn: () => teacherContentApi.listLessons(courseId),
    enabled: Boolean(courseId && createKind === 'HOMEWORK') && (isOwner || hasPermission('CONTENT_WRITE')),
  })
  const examQuestionsQ = useQuery({
    queryKey: ['teacher-exam-questions', assembleTarget?.id],
    queryFn: () => teacherContentApi.listExamQuestions(assembleTarget!.id),
    enabled: Boolean(assembleTarget),
  })
  const bankQuestionsQ = useQuery({
    queryKey: ['teacher-questions', '', '', 'ACTIVE', '', 1],
    queryFn: () => teacherContentApi.listQuestions({ status: 'ACTIVE', uiPage: 1, size: 50 }),
    enabled: Boolean(assembleTarget) && (isOwner || hasPermission('QUESTION_WRITE')),
  })

  const refresh = () => {
    void qc.invalidateQueries({ queryKey: ['teacher-assessments'] })
    void qc.invalidateQueries({ queryKey: ['teacher-review-inbox'] })
    void qc.invalidateQueries({ queryKey: ['teacher-dashboard'] })
  }

  const createMut = useMutation({
    mutationFn: () => {
      if (createKind === 'HOMEWORK') {
        return teacherContentApi.createHomework({
          courseId,
          lessonId,
          title: title.trim(),
          maxAttempts: 3,
          resultPolicy,
        })
      }
      return teacherContentApi.createExam({
        courseId,
        title: title.trim(),
        startsAt: new Date(startsAt).toISOString(),
        endsAt: new Date(endsAt).toISOString(),
        durationMin: Number(durationMin) || 30,
        maxAttempts: 1,
        resultPolicy,
        shuffleQuestions: true,
      })
    },
    onSuccess: () => {
      setCreateOpen(false)
      setTitle('')
      toast('تم إنشاء مسودة التقييم بنجاح. أضف الأسئلة من الخزانة ثم أرسلها للاعتماد.', 'success')
      refresh()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const addQuestionMut = useMutation({
    mutationFn: () => teacherContentApi.addQuestionToExam(assembleTarget!.id, selectedBankQId),
    onSuccess: () => {
      setSelectedBankQId('')
      toast('تمت إضافة السؤال وتحديث الدرجة الكلية تلقائيًا.', 'success')
      void qc.invalidateQueries({ queryKey: ['teacher-exam-questions', assembleTarget?.id] })
      refresh()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const removeQuestionMut = useMutation({
    mutationFn: (eqId: number) => teacherContentApi.removeQuestionFromExam(assembleTarget!.id, eqId),
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ['teacher-exam-questions', assembleTarget?.id] })
      refresh()
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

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
            : 'تم تحديث حالة اللجنة بنجاح.',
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
            <Button variant="primary" size="sm" onClick={() => setCreateOpen(true)}>
              <Plus className="size-4" /> تجهيز لجنة / تكليف جديد
            </Button>
          }
        />
      ) : (
        <div className="flex items-center justify-between gap-2">
          <h2 className="text-lg font-extrabold text-[var(--color-navy)]">مسودات اللجان والتكليفات</h2>
          <Button variant="primary" size="sm" onClick={() => setCreateOpen(true)}>
            <Plus className="size-4" /> تجهيز مسودة جديدة
          </Button>
        </div>
      )}

      <Tabs
        active={kindFilter || 'ALL'}
        onChange={(v) => {
          setKindFilter(v === 'ALL' ? '' : (v as AssessmentKind))
          setUiPage(1)
        }}
        tabs={[
          { key: 'ALL', label: 'الكل' },
          { key: 'EXAM', label: 'الامتحانات المؤقتة' },
          { key: 'HOMEWORK', label: 'دفتر التكليفات' },
        ]}
      />

      {assessmentsQ.isLoading ? (
        <SkeletonBlocks rows={4} />
      ) : assessmentsQ.isError || !assessmentsQ.data ? (
        <ErrorState message={getArabicErrorMessage(assessmentsQ.error)} onRetry={() => assessmentsQ.refetch()} />
      ) : assessmentsQ.data.items.length === 0 ? (
        <EmptyState
          title="لا توجد لجان أو تكليفات مسجلة بعد"
          action={
            <Button size="sm" variant="primary" onClick={() => setCreateOpen(true)}>
              إنشاء أول لجنة
            </Button>
          }
        />
      ) : (
        <div className="space-y-3">
          {assessmentsQ.data.items.map((ex) => {
            const editable = ex.status === 'DRAFT' || ex.status === 'REJECTED'
            return (
              <Card key={ex.id} className="space-y-3">
                <div className="flex flex-wrap items-start justify-between gap-2">
                  <div className="space-y-1 min-w-0">
                    <div className="flex flex-wrap items-center gap-2">
                      <ClipboardList className="size-4 text-[var(--color-navy)] shrink-0" />
                      <h3 className="font-extrabold text-[var(--color-navy)]">{ex.title}</h3>
                      <Badge tone={ex.kind === 'HOMEWORK' ? 'sage' : 'info'}>
                        {ex.kind === 'HOMEWORK' ? 'تكليف' : 'لجنة مؤقتة'}
                      </Badge>
                      <PublishBadge status={ex.status} />
                    </div>
                    <p className="text-xs text-[var(--color-muted)]">
                      الدرجة الكلية: {formatNumber(ex.totalMarks)}
                      {ex.durationMin ? ` • المدة: ${formatNumber(ex.durationMin)} دقيقة` : ''}
                      {ex.startsAt ? ` • يبدأ: ${formatDate(ex.startsAt, true)}` : ''}
                    </p>
                  </div>

                  <div className="flex flex-wrap gap-2">
                    <Button size="sm" variant="outline" onClick={() => setAssembleTarget(ex)}>
                      الأسئلة ({ex.status === 'PUBLISHED' ? 'مجمدة' : 'تجميع'})
                    </Button>
                    {editable && (
                      <Button
                        size="sm"
                        variant="sage"
                        onClick={() => lifecycleMut.mutate({ id: ex.id, action: 'submit' })}
                      >
                        <Send className="size-3.5" /> إرسال للاعتماد
                      </Button>
                    )}
                    {isOwner && ex.status === 'PENDING_REVIEW' && (
                      <Button
                        size="sm"
                        variant="primary"
                        onClick={() => lifecycleMut.mutate({ id: ex.id, action: 'publish' })}
                      >
                        نشر وتجميد الأسئلة
                      </Button>
                    )}
                    {isOwner && ex.status === 'PUBLISHED' && !ex.resultsReleasedAt && (
                      <Button
                        size="sm"
                        variant="sage"
                        onClick={() => lifecycleMut.mutate({ id: ex.id, action: 'release' })}
                      >
                        <Megaphone className="size-3.5" /> إعلان النتائج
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

      {/* Create Exam / Homework Modal */}
      <Modal
        open={createOpen}
        onClose={() => setCreateOpen(false)}
        title="تجهيز لجنة امتحان أو تكليف تطبيقي"
        footer={
          <>
            <Button variant="ghost" onClick={() => setCreateOpen(false)}>
              إلغاء
            </Button>
            <Button
              variant="primary"
              loading={createMut.isPending}
              disabled={!courseId || !title.trim() || (createKind === 'HOMEWORK' ? !lessonId : !startsAt || !endsAt)}
              onClick={() => createMut.mutate()}
            >
              إنشاء المسودة
            </Button>
          </>
        }
      >
        <div className="space-y-4">
          <div className="grid gap-3 sm:grid-cols-2">
            <Select label="النوع" value={createKind} onChange={(e) => setCreateKind(e.target.value as AssessmentKind)}>
              <option value="EXAM">لجنة امتحان مؤقتة</option>
              <option value="HOMEWORK">تكليف تطبيقي مرتبط بدرس</option>
            </Select>
            <Select label="المقرر" value={courseId} onChange={(e) => { setCourseId(e.target.value); setLessonId('') }}>
              <option value="">اختر المقرر...</option>
              {(coursesQ.data?.items ?? []).map((c) => (
                <option key={c.id} value={c.id}>
                  {c.title}
                </option>
              ))}
            </Select>
          </div>

          {createKind === 'HOMEWORK' && (
            <Select label="الحصة المرتبطة بالتكليف" value={lessonId} onChange={(e) => setLessonId(e.target.value)}>
              <option value="">اختر الحصة...</option>
              {(lessonsForCourseQ.data ?? []).map((l) => (
                <option key={l.id} value={l.id}>
                  {l.title}
                </option>
              ))}
            </Select>
          )}

          <Input
            label="عنوان الامتحان / التكليف"
            required
            value={title}
            onChange={(e) => setTitle(e.target.value)}
            placeholder="مثال: امتحان الفصل الأول الشامل"
          />

          {createKind === 'EXAM' && (
            <div className="grid gap-3 sm:grid-cols-3">
              <Input label="موعد الفتح" type="datetime-local" required value={startsAt} onChange={(e) => setStartsAt(e.target.value)} />
              <Input label="موعد الإغلاق" type="datetime-local" required value={endsAt} onChange={(e) => setEndsAt(e.target.value)} />
              <Input label="المدة (دقيقة)" type="number" min={5} value={durationMin} onChange={(e) => setDurationMin(e.target.value)} />
            </div>
          )}

          <Select label="سياسة كشف النتيجة (ASM-014)" value={resultPolicy} onChange={(e) => setResultPolicy(e.target.value as ExamResultPolicy)}>
            {EXAM_RESULT_POLICIES.map((p) => (
              <option key={p} value={p}>
                {EXAM_RESULT_POLICY_LABELS[p]}
              </option>
            ))}
          </Select>
        </div>
      </Modal>

      {/* Assemble Questions Modal (`ASM-005` / `ASM-006`) */}
      <Modal
        open={Boolean(assembleTarget)}
        onClose={() => setAssembleTarget(null)}
        title={`تجميع أسئلة: ${assembleTarget?.title ?? ''}`}
        maxWidthClass="sm:max-w-2xl"
      >
        {assembleTarget && (
          <div className="space-y-4">
            {assembleTarget.status === 'PUBLISHED' && (
              <Alert tone="info" title="نسخة الأسئلة مجمدة نهائيًا (BR-07)">
                لا يمكن إضافة أو حذف أسئلة بعد النشر لحماية عدالة محاولات الطلاب.
              </Alert>
            )}

            {(assembleTarget.status === 'DRAFT' || assembleTarget.status === 'REJECTED') && (
              <div className="flex flex-col sm:flex-row gap-2 items-stretch sm:items-end">
                <div className="flex-1">
                  <Select
                    label="إضافة سؤال من خزانة الأسئلة (نسخة Snapshot)"
                    value={selectedBankQId}
                    onChange={(e) => setSelectedBankQId(e.target.value)}
                  >
                    <option value="">اختر سؤالًا...</option>
                    {(bankQuestionsQ.data?.items ?? []).map((bq) => (
                      <option key={bq.id} value={bq.id}>
                        [{QUESTION_TYPE_LABELS[bq.type]}] {bq.prompt.slice(0, 70)} ({bq.marks} د)
                      </option>
                    ))}
                  </Select>
                </div>
                <Button
                  variant="primary"
                  loading={addQuestionMut.isPending}
                  disabled={!selectedBankQId}
                  onClick={() => addQuestionMut.mutate()}
                >
                  إضافة السؤال
                </Button>
              </div>
            )}

            {examQuestionsQ.isLoading ? (
              <SkeletonBlocks rows={2} />
            ) : (examQuestionsQ.data?.length ?? 0) === 0 ? (
              <p className="text-sm text-[var(--color-muted)] text-center py-4">
                لم تُضف أي أسئلة لهذه اللجنة بعد.
              </p>
            ) : (
              <ul className="space-y-2">
                {examQuestionsQ.data!.map((eq, idx) => (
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
                    {(assembleTarget.status === 'DRAFT' || assembleTarget.status === 'REJECTED') && (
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
        )}
      </Modal>
    </div>
  )
}
