import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import {
  AlertTriangle,
  Bookmark,
  CheckCircle2,
  CloudOff,
  LayoutGrid,
  Loader2,
  Send,
  ShieldCheck,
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
} from '@/api/student-assessments-api'
import {
  Alert,
  Badge,
  Button,
  Card,
  ErrorState,
  Modal,
  SkeletonBlocks,
  Textarea,
  useToast,
} from '@/components/ui'
import { SAIDI_DICTIONARY } from '@/constants/saidi-dictionary'
import { cn, formatDuration, formatNumber } from '@/lib/format'
import { resolveMediaUrl } from '@/lib/media'

type SaveState = 'IDLE' | 'SAVING' | 'SAVED' | 'QUEUED' | 'FAILED'

const queueStorageKey = (attemptId: string) => `ts.exam.pending.v2.${attemptId}`
const idempotencyKeyStorage = (courseId: string, examId: string) => `ts.exam.startkey.${courseId}.${examId}`

function getOrCreateStartIdempotencyKey(courseId: string, examId: string): string {
  const storageKey = idempotencyKeyStorage(courseId, examId)
  try {
    const existing = sessionStorage.getItem(storageKey)
    if (existing) return existing
    const fresh =
      typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
        ? crypto.randomUUID()
        : `start-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`
    sessionStorage.setItem(storageKey, fresh)
    return fresh
  } catch {
    return `start-${Date.now()}`
  }
}

function clearStartIdempotencyKey(courseId: string, examId: string): void {
  try {
    sessionStorage.removeItem(idempotencyKeyStorage(courseId, examId))
  } catch {
    /* ignore */
  }
}

function readPendingQueue(attemptId: string): Record<number, LocalAnswerValue> {
  try {
    const raw = sessionStorage.getItem(queueStorageKey(attemptId))
    if (!raw) return {}
    const parsed = JSON.parse(raw) as Record<string, LocalAnswerValue>
    const out: Record<number, LocalAnswerValue> = {}
    for (const [k, v] of Object.entries(parsed)) {
      const id = Number(k)
      if (Number.isFinite(id) && v && typeof v === 'object') out[id] = v
    }
    return out
  } catch {
    return {}
  }
}

function writePendingQueue(attemptId: string, q: Record<number, LocalAnswerValue>): void {
  try {
    if (Object.keys(q).length === 0) sessionStorage.removeItem(queueStorageKey(attemptId))
    else sessionStorage.setItem(queueStorageKey(attemptId), JSON.stringify(q))
  } catch {
    /* ignore */
  }
}

/* ==================== S-06: TIMED EXAM RUNNER («ورقة الامتحان» — ASM-011 / FE-006 / D-014) ==================== */
export function ExamRunnerPage() {
  const { courseId = '', examId = '' } = useParams()
  const navigate = useNavigate()
  const toast = useToast()

  const [attempt, setAttempt] = useState<StudentExamAttemptDto | null>(null)
  const [loadErr, setLoadErr] = useState<string | null>(null)
  const [loading, setLoading] = useState(true)

  // Server-authoritative UTC clock offset: serverNowMs = Date.now() + clockOffsetMs
  const clockOffsetRef = useRef<number>(0)
  const deadlineMsRef = useRef<number>(0)
  const seqRef = useRef<number>(1)
  const essayDebounceRef = useRef<number | null>(null)
  const autoSubmittedRef = useRef(false)
  const pendingQueueRef = useRef<Record<number, LocalAnswerValue>>({})
  const answersRef = useRef<Record<number, LocalAnswerValue>>({})

  const [remainingSec, setRemainingSec] = useState<number>(0)
  const [autosaveIntervalSec, setAutosaveIntervalSec] = useState<number>(25)

  const [answers, setAnswers] = useState<Record<number, LocalAnswerValue>>({})
  const [pendingQueue, setPendingQueue] = useState<Record<number, LocalAnswerValue>>({})
  const [flagged, setFlagged] = useState<Set<number>>(new Set())
  const [currentIdx, setCurrentIdx] = useState(0)

  const [saveState, setSaveState] = useState<SaveState>('IDLE')
  const [lastSavedAt, setLastSavedAt] = useState<string | null>(null)
  const [online, setOnline] = useState(() => (typeof navigator !== 'undefined' ? navigator.onLine : true))
  const [graceCountdown, setGraceCountdown] = useState<number | null>(null)
  const [confirmSubmit, setConfirmSubmit] = useState(false)
  const [mobilePaletteOpen, setMobilePaletteOpen] = useState(false)
  const [submitting, setSubmitting] = useState(false)

  const questionTypesById = useMemo(() => {
    const map = new Map<number, QuestionType>()
    attempt?.questions.forEach((q) => map.set(q.id, q.type))
    return map
  }, [attempt?.questions])

  const syncServerClock = useCallback((serverTimeIso: string, deadlineIso: string) => {
    const srvMs = Date.parse(serverTimeIso)
    const dlMs = Date.parse(deadlineIso)
    if (Number.isFinite(srvMs)) {
      clockOffsetRef.current = srvMs - Date.now()
    }
    if (Number.isFinite(dlMs)) {
      deadlineMsRef.current = dlMs
      const nowServerMs = Date.now() + clockOffsetRef.current
      setRemainingSec(Math.max(0, Math.floor((dlMs - nowServerMs) / 1000)))
    }
  }, [])

  // Start or resume attempt idempotently (`ASM-008`, `ASM-009`)
  useEffect(() => {
    if (!courseId || !examId) return
    let alive = true

    const bootstrapAttempt = async () => {
      setLoading(true)
      setLoadErr(null)
      try {
        const idempKey = getOrCreateStartIdempotencyKey(courseId, examId)
        let att: StudentExamAttemptDto
        try {
          att = await studentAssessmentsApi.startAttempt(courseId, examId, idempKey)
        } catch (err) {
          // If another tab/session already has an active IN_PROGRESS attempt (409 ASM-008), seamlessly resume it!
          if (err instanceof ApiClientError && err.code === 'ASM-008') {
            const list = await studentAssessmentsApi.listAttempts(courseId, examId)
            const active = list.find((item) => item.status === 'IN_PROGRESS')
            if (!active) throw err
            att = await studentAssessmentsApi.getAttempt(courseId, examId, active.attemptId)
          } else {
            throw err
          }
        }

        if (!alive) return

        // If attempt was already submitted earlier, redirect cleanly to result view
        if (att.status !== 'IN_PROGRESS') {
          clearStartIdempotencyKey(courseId, examId)
          navigate(`/student/results/${att.attemptId}?courseId=${courseId}&examId=${examId}`, {
            replace: true,
          })
          return
        }

        const { answers: hydrated, maxSeq } = hydrateDraftAnswers(att.answersDraft)
        const queued = readPendingQueue(att.attemptId)
        const maxQueuedSeq = Object.values(queued).reduce(
          (acc, v) => (v.clientSeq && v.clientSeq > acc ? v.clientSeq : acc),
          maxSeq,
        )
        seqRef.current = maxQueuedSeq + 1

        const merged = { ...hydrated, ...queued }
        answersRef.current = merged
        pendingQueueRef.current = queued

        setAttempt(att)
        setAnswers(merged)
        setPendingQueue(queued)
        if (Object.keys(queued).length > 0) setSaveState('QUEUED')
        syncServerClock(att.serverTime, att.deadlineAt)
      } catch (err) {
        if (alive) setLoadErr(getArabicErrorMessage(err))
      } finally {
        if (alive) setLoading(false)
      }
    }

    void bootstrapAttempt()
    return () => {
      alive = false
      if (essayDebounceRef.current) window.clearTimeout(essayDebounceRef.current)
    }
  }, [courseId, examId, navigate, syncServerClock])

  // Flush pending queue (or empty heartbeat if `allowHeartbeatOnly === true`) to backend `PUT .../answers` (`ASM-010`)
  const flushQueue = useCallback(
    async (
      att: StudentExamAttemptDto,
      queueSnapshot: Record<number, LocalAnswerValue>,
      allowHeartbeatOnly = false,
    ): Promise<boolean> => {
      const items = buildAutosavePayloadItems(queueSnapshot, questionTypesById)
      if (items.length === 0 && !allowHeartbeatOnly) return true

      if (items.length > 0) setSaveState('SAVING')
      try {
        const res = await studentAssessmentsApi.autosaveAnswers(courseId, examId, att.attemptId, items)
        syncServerClock(res.serverTime, res.deadlineAt)
        if (res.recommendedAutosaveIntervalSeconds >= 10) {
          setAutosaveIntervalSec(res.recommendedAutosaveIntervalSeconds)
        }

        // Remove only the keys whose seq was already flushed so concurrent edits during request are preserved!
        if (items.length > 0) {
          const nextQueue: Record<number, LocalAnswerValue> = {}
          for (const [k, v] of Object.entries(pendingQueueRef.current)) {
            const qId = Number(k)
            const sent = queueSnapshot[qId]
            if (!sent || (v.clientSeq ?? 0) > (sent.clientSeq ?? 0)) {
              nextQueue[qId] = v
            }
          }
          pendingQueueRef.current = nextQueue
          setPendingQueue(nextQueue)
          writePendingQueue(att.attemptId, nextQueue)
          setSaveState(Object.keys(nextQueue).length === 0 ? 'SAVED' : 'QUEUED')
          setLastSavedAt(res.lastSeenAt || res.serverTime)
        }
        setGraceCountdown(null)
        return true
      } catch (err) {
        if (err instanceof ApiClientError) {
          if (err.code === 'BIZ-006' || err.code === 'BIZ-007' || err.code === 'BIZ-008') {
            clearStartIdempotencyKey(courseId, examId)
            writePendingQueue(att.attemptId, {})
            toast(getArabicErrorMessage(err), 'danger')
            navigate(`/student/results/${att.attemptId}?courseId=${courseId}&examId=${examId}`, {
              replace: true,
            })
            return false
          }
          if (err.isNetwork) {
            if (items.length > 0) setSaveState('QUEUED')
            setGraceCountdown((prev) => prev ?? (att.disconnectTimeoutSeconds || 60))
            return false
          }
        }
        if (items.length > 0) setSaveState('FAILED')
        return false
      }
    },
    [courseId, examId, navigate, questionTypesById, syncServerClock, toast],
  )

  // Browser online/offline listeners + automatic reconnection recovery (`D-014`)
  useEffect(() => {
    const onUp = () => {
      setOnline(true)
      if (attempt) {
        void flushQueue(attempt, pendingQueueRef.current, true)
      }
    }
    const onDown = () => {
      setOnline(false)
      setGraceCountdown((prev) => prev ?? (attempt?.disconnectTimeoutSeconds || 60))
    }
    window.addEventListener('online', onUp)
    window.addEventListener('offline', onDown)
    return () => {
      window.removeEventListener('online', onUp)
      window.removeEventListener('offline', onDown)
    }
  }, [attempt, flushQueue])

  // Periodic server liveness heartbeat (`ASM-010` / `D-014`) so idle reading doesn't trigger 60s disconnect auto-submit
  useEffect(() => {
    if (!attempt || !online) return
    const ms = Math.max(15, autosaveIntervalSec) * 1000
    const timer = window.setInterval(() => {
      void flushQueue(attempt, pendingQueueRef.current, true)
    }, ms)
    return () => window.clearInterval(timer)
  }, [attempt, autosaveIntervalSec, flushQueue, online])

  // D-014 reconnection grace countdown when disconnected
  useEffect(() => {
    if (graceCountdown === null || graceCountdown <= 0) return
    const t = window.setInterval(() => {
      setGraceCountdown((s) => (s !== null ? Math.max(0, s - 1) : null))
    }, 1000)
    return () => window.clearInterval(t)
  }, [graceCountdown])

  // Atomic final submission capturing any last-second unsaved answers (`ASM-012`)
  const doFinalSubmit = useCallback(
    async (isAuto = false) => {
      if (!attempt || submitting) return
      setSubmitting(true)
      if (essayDebounceRef.current) window.clearTimeout(essayDebounceRef.current)

      try {
        const finalItems = buildAutosavePayloadItems(answersRef.current, questionTypesById)
        const res = await studentAssessmentsApi.submitAttempt(
          courseId,
          examId,
          attempt.attemptId,
          finalItems,
        )
        clearStartIdempotencyKey(courseId, examId)
        writePendingQueue(attempt.attemptId, {})
        pendingQueueRef.current = {}
        setPendingQueue({})
        toast(
          isAuto
            ? 'انتهى الوقت الرسمي للجنة على الخادم وتم تسليم إجاباتك تلقائيًا.'
            : 'تم تسليم ورقة الامتحان بنجاح وتأكيد حفظها على الخادم!',
          'success',
        )
        navigate(`/student/results/${res.attemptId}?courseId=${courseId}&examId=${examId}`, {
          replace: true,
        })
      } catch (err) {
        toast(getArabicErrorMessage(err), 'danger')
        setSubmitting(false)
      }
    },
    [attempt, courseId, examId, navigate, questionTypesById, submitting, toast],
  )

  // Server-authoritative UTC countdown tick + automatic submission at deadline (`ASM-009`)
  useEffect(() => {
    if (!attempt || !deadlineMsRef.current) return
    const tick = window.setInterval(() => {
      const srvNow = Date.now() + clockOffsetRef.current
      const left = Math.max(0, Math.floor((deadlineMsRef.current - srvNow) / 1000))
      setRemainingSec(left)
      if (left === 0 && !autoSubmittedRef.current) {
        autoSubmittedRef.current = true
        void doFinalSubmit(true)
      }
    }, 1000)
    return () => window.clearInterval(tick)
  }, [attempt, doFinalSubmit])

  const recordAnswer = (qId: number, val: Omit<LocalAnswerValue, 'clientSeq'>, debounceMs = 0) => {
    if (!attempt) return
    const nextSeq = seqRef.current++
    const stamped: LocalAnswerValue = { ...val, clientSeq: nextSeq }

    const nextAnswers = { ...answersRef.current, [qId]: stamped }
    const nextQueue = { ...pendingQueueRef.current, [qId]: stamped }
    answersRef.current = nextAnswers
    pendingQueueRef.current = nextQueue

    setAnswers(nextAnswers)
    setPendingQueue(nextQueue)
    writePendingQueue(attempt.attemptId, nextQueue)

    if (!online) {
      setSaveState('QUEUED')
      setGraceCountdown((prev) => prev ?? (attempt.disconnectTimeoutSeconds || 60))
      return
    }

    if (debounceMs > 0) {
      if (essayDebounceRef.current) window.clearTimeout(essayDebounceRef.current)
      essayDebounceRef.current = window.setTimeout(() => {
        void flushQueue(attempt, pendingQueueRef.current, false)
      }, debounceMs)
    } else {
      void flushQueue(attempt, nextQueue, false)
    }
  }

  const answeredCount = useMemo(() => {
    if (!attempt) return 0
    return attempt.questions.filter((q) => isLocalAnswerPopulated(answers[q.id])).length
  }, [answers, attempt])

  if (loading) return <SkeletonBlocks rows={4} />
  if (loadErr || !attempt) {
    return (
      <div className="space-y-4">
        <ErrorState message={loadErr || 'تعذّر فتح ورقة الامتحان'} onRetry={() => window.location.reload()} />
        <div className="text-center">
          <Link to="/student/exams">
            <Button variant="outline" size="sm">
              العودة إلى {SAIDI_DICTIONARY.student.examCenter.title}
            </Button>
          </Link>
        </div>
      </div>
    )
  }

  if (attempt.questions.length === 0) {
    return (
      <Alert tone="warning" title="ورقة الامتحان فارغة">
        لا توجد أسئلة مجمدة في هذه المحاولة حاليًا. تواصل مع أستاذ المادة.
      </Alert>
    )
  }

  const currentQ = attempt.questions[currentIdx] ?? attempt.questions[0]
  const currentAns = answers[currentQ.id]

  const renderPaletteGrid = (onPick?: () => void) => (
    <div className="space-y-4">
      <div className="grid grid-cols-5 gap-2">
        {attempt.questions.map((qn, idx) => {
          const ans = isLocalAnswerPopulated(answers[qn.id])
          const rev = flagged.has(qn.id)
          return (
            <button
              key={qn.id}
              type="button"
              onClick={() => {
                setCurrentIdx(idx)
                onPick?.()
              }}
              aria-label={`السؤال ${idx + 1}`}
              className={cn(
                'min-h-11 rounded-xl font-extrabold text-sm border transition-all',
                idx === currentIdx && 'ring-2 ring-[var(--color-navy)]',
                rev
                  ? 'bg-[var(--color-warning-bg)] text-[var(--color-warning)] border-[var(--color-warning)]'
                  : ans
                    ? 'bg-[var(--color-success)] text-white border-[var(--color-success)]'
                    : 'bg-white text-[var(--color-charcoal)] border-[var(--color-line)]',
              )}
            >
              {formatNumber(idx + 1)}
            </button>
          )
        })}
      </div>

      <div className="space-y-1 text-xs text-[var(--color-muted)] border-t border-[var(--color-line)] pt-3">
        <p>الأخضر: تمت الإجابة • الأصفر: مُعلّم للمراجعة • الأبيض: لم يُجب بعد</p>
        <p>
          موعد الإغلاق الرسمي (خادم):{' '}
          <span className="ltr font-semibold">{new Date(attempt.deadlineAt).toLocaleTimeString('ar-EG')}</span>
        </p>
        {lastSavedAt && (
          <p>آخر تأكيد حفظ من الخادم: {new Date(lastSavedAt).toLocaleTimeString('ar-EG')}</p>
        )}
      </div>
    </div>
  )

  return (
    <div className="space-y-4">
      {/* Focused Distraction-Free Sticky Top Bar (Mobile-First + 1:1 Figma Navy Surface) */}
      <div className="sticky top-14 z-20 rounded-[var(--radius-lg)] bg-[var(--color-navy)] text-[#fffaec] p-3.5 sm:p-4 shadow-md flex flex-col sm:flex-row sm:items-center justify-between gap-3">
        <div className="min-w-0">
          <div className="flex items-center gap-2">
            <ShieldCheck className="size-4 text-[var(--color-sage)] shrink-0" />
            <h1 className="text-base sm:text-lg font-extrabold text-[#f5ecd5] truncate">
              {SAIDI_DICTIONARY.student.examRunner.title}: {attempt.title}
            </h1>
          </div>
          <p className="text-xs text-[#fffaec]/80">
            محاولة {formatNumber(attempt.attemptNo)} من {formatNumber(attempt.maxAttempts)} • أُجيب على{' '}
            {formatNumber(answeredCount)} من {formatNumber(attempt.questions.length)}
          </p>
        </div>

        <div className="flex flex-wrap items-center justify-between sm:justify-end gap-2 sm:gap-3">
          {/* Honest Autosave Status Pill */}
          <div
            data-testid="autosave-status"
            className="rounded-xl bg-white/10 px-2.5 py-1.5 text-[11px] sm:text-xs font-bold flex items-center gap-1.5"
          >
            {saveState === 'SAVING' && (
              <>
                <Loader2 className="size-3.5 animate-spin" /> جاري الحفظ على الخادم...
              </>
            )}
            {saveState === 'SAVED' && (
              <>
                <CheckCircle2 className="size-3.5 text-emerald-300" /> محفوظ على الخادم
              </>
            )}
            {saveState === 'QUEUED' && (
              <>
                <CloudOff className="size-3.5 text-amber-300" /> بالطابور المحلي (
                {formatNumber(Object.keys(pendingQueue).length)})
              </>
            )}
            {saveState === 'FAILED' && (
              <>
                <AlertTriangle className="size-3.5 text-rose-300" /> تعذّر الحفظ — أعد المحاولة
              </>
            )}
            {saveState === 'IDLE' && <span>الحفظ التلقائي نشط</span>}
          </div>

          {/* Server-Authoritative Countdown */}
          <div
            data-testid="exam-countdown"
            aria-live="off"
            className={cn(
              'rounded-xl px-3.5 py-1.5 font-latin font-extrabold text-base sm:text-lg ltr tabular-nums',
              remainingSec <= 180
                ? 'bg-[var(--color-danger)] text-white animate-pulse'
                : 'bg-[#f5ecd5] text-[var(--color-navy)]',
            )}
          >
            {formatDuration(remainingSec)}
          </div>

          <Button variant="sage" size="sm" onClick={() => setConfirmSubmit(true)}>
            <Send className="size-4" /> تسليم الورقة
          </Button>
        </div>
      </div>

      {/* Network Interruption & D-014 Reconnection Grace Warning */}
      {(!online || saveState === 'QUEUED' || saveState === 'FAILED') && (
        <Alert
          tone="warning"
          title={`تنبيه الاتصال — مهلة العودة الرسمية (D-014): ${formatNumber(graceCountdown ?? attempt.disconnectTimeoutSeconds ?? 60)} ثانية`}
          action={
            <Button size="sm" variant="outline" onClick={() => void flushQueue(attempt, pendingQueueRef.current, true)}>
              مزامنة الآن
            </Button>
          }
        >
          إجاباتك محفوظة مؤقتًا في طابور المتصفح المحلي ولا تُعتمد نهائيًا إلا بعد تأكيد الخادم قبل انتهاء مهلة
          إعادة الاتصال أو موعد إغلاق اللجنة الرسمي.
        </Alert>
      )}

      <div className="grid gap-6 lg:grid-cols-12 items-start">
        {/* Main Question Area */}
        <Card className="lg:col-span-8 space-y-5">
          <div className="flex flex-wrap items-center justify-between gap-2 border-b border-[var(--color-line)] pb-3">
            <div className="flex flex-wrap items-center gap-1.5 sm:gap-2">
              <Badge tone="info">
                السؤال {formatNumber(currentIdx + 1)} من {formatNumber(attempt.questions.length)}
              </Badge>
              <Badge tone="neutral">{QUESTION_TYPE_LABELS[currentQ.type]}</Badge>
              <Badge tone="sage">{formatNumber(currentQ.marks)} درجات</Badge>
            </div>

            <div className="flex items-center gap-2">
              <button
                type="button"
                onClick={() => setMobilePaletteOpen(true)}
                className="lg:hidden min-h-10 inline-flex items-center gap-1 rounded-lg border border-[var(--color-line)] bg-[var(--color-parchment)] px-3 py-1.5 text-xs font-bold text-[var(--color-navy)]"
              >
                <LayoutGrid className="size-3.5" /> فهرس الأسئلة
              </button>

              <button
                type="button"
                onClick={() =>
                  setFlagged((prev) => {
                    const next = new Set(prev)
                    if (next.has(currentQ.id)) next.delete(currentQ.id)
                    else next.add(currentQ.id)
                    return next
                  })
                }
                className={cn(
                  'min-h-10 inline-flex items-center gap-1.5 rounded-lg px-3 py-1.5 text-xs font-bold border transition-colors',
                  flagged.has(currentQ.id)
                    ? 'bg-[var(--color-warning-bg)] text-[var(--color-warning)] border-[var(--color-warning)]/40'
                    : 'border-[var(--color-line)] text-[var(--color-muted)] hover:bg-[var(--color-parchment)]',
                )}
              >
                <Bookmark className="size-3.5" />
                <span>{flagged.has(currentQ.id) ? 'مُعلّم للمراجعة' : 'علّم للمراجعة'}</span>
              </button>
            </div>
          </div>

          <h2 className="text-lg sm:text-xl font-extrabold text-[var(--color-navy)] leading-relaxed">
            {currentQ.text}
          </h2>

          {resolveMediaUrl(currentQ.imageKey) && (
            <img
              src={resolveMediaUrl(currentQ.imageKey)!}
              alt="صورة توضيحية للسؤال"
              className="max-h-64 rounded-xl border border-[var(--color-line)] object-contain"
            />
          )}

          {currentQ.type === 'ESSAY' ? (
            <Textarea
              label="اكتب إجابتك المقالية التفصيلية"
              rows={6}
              value={currentAns?.answerText ?? ''}
              onChange={(e) => recordAnswer(currentQ.id, { answerText: e.target.value }, 1200)}
              placeholder="اكتب خطوات الحل والشرح بوضوح... يتم الحفظ تلقائيًا."
            />
          ) : (
            <div className="space-y-2.5">
              {currentQ.options.map((opt) => {
                const picked = currentAns?.selectedOptionIds ?? []
                const checked = picked.includes(opt.id)
                return (
                  <label
                    key={opt.id}
                    className={cn(
                      'min-h-12 flex items-center gap-3 rounded-[var(--radius-md)] border p-3.5 cursor-pointer font-semibold transition-colors',
                      checked
                        ? 'border-[var(--color-royal)] bg-[var(--color-info-bg)]/55 text-[var(--color-navy)]'
                        : 'border-[var(--color-line)] bg-white hover:bg-[var(--color-parchment)]/35',
                    )}
                  >
                    <input
                      type={currentQ.type === 'MCQ_MULTI' ? 'checkbox' : 'radio'}
                      name={`ex-q-${currentQ.id}`}
                      checked={checked}
                      onChange={() => {
                        const nextIds =
                          currentQ.type === 'MCQ_MULTI'
                            ? checked
                              ? picked.filter((x) => x !== opt.id)
                              : [...picked, opt.id]
                            : [opt.id]
                        recordAnswer(currentQ.id, { selectedOptionIds: nextIds }, 0)
                      }}
                    />
                    <span className="text-sm sm:text-base">{opt.text}</span>
                  </label>
                )
              })}
            </div>
          )}

          <div className="flex items-center justify-between gap-2 pt-3 border-t border-[var(--color-line)]">
            <Button
              variant="outline"
              disabled={currentIdx === 0}
              onClick={() => setCurrentIdx((i) => Math.max(0, i - 1))}
            >
              السؤال السابق
            </Button>

            {currentIdx < attempt.questions.length - 1 ? (
              <Button variant="primary" onClick={() => setCurrentIdx((i) => i + 1)}>
                السؤال التالي
              </Button>
            ) : (
              <Button variant="sage" onClick={() => setConfirmSubmit(true)}>
                مراجعة وتسليم الورقة
              </Button>
            )}
          </div>
        </Card>

        {/* Desktop Question Navigation Panel */}
        <Card tone="parchment" className="hidden lg:block lg:col-span-4 space-y-4 sticky top-36">
          <h3 className="font-extrabold text-[var(--color-navy)]">لوحة التنقل بين الأسئلة</h3>
          {renderPaletteGrid()}
        </Card>
      </div>

      {/* Mobile Bottom-Sheet Question Palette */}
      <Modal
        open={mobilePaletteOpen}
        onClose={() => setMobilePaletteOpen(false)}
        title="لوحة التنقل بين الأسئلة"
      >
        {renderPaletteGrid(() => setMobilePaletteOpen(false))}
      </Modal>

      {/* Final Submission Confirmation Modal */}
      <Modal
        open={confirmSubmit}
        onClose={() => setConfirmSubmit(false)}
        title="تأكيد التسليم النهائي لورقة الامتحان"
        footer={
          <>
            <Button variant="ghost" onClick={() => setConfirmSubmit(false)}>
              العودة للمراجعة
            </Button>
            <Button variant="primary" loading={submitting} onClick={() => void doFinalSubmit(false)}>
              تأكيد التسليم النهائي
            </Button>
          </>
        }
      >
        <div className="space-y-3 text-sm">
          <p>
            أجبت على <strong>{formatNumber(answeredCount)}</strong> من إجمالي{' '}
            <strong>{formatNumber(attempt.questions.length)}</strong> أسئلة.
          </p>
          {answeredCount < attempt.questions.length && (
            <Alert tone="warning">
              يوجد {formatNumber(attempt.questions.length - answeredCount)} سؤال بدون إجابة حتى الآن.
            </Alert>
          )}
          {flagged.size > 0 && (
            <Alert tone="info">لديك {formatNumber(flagged.size)} سؤال مُعلّم للمراجعة.</Alert>
          )}
          <p className="text-[var(--color-muted)]">
            بعد التسليم النهائي تُغلق المحاولة فورًا ولا يمكن تعديل الإجابات.
          </p>
        </div>
      </Modal>
    </div>
  )
}
