import React, { useRef, useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import {
  AlertCircle,
  Eye,
  FileVideo,
  RotateCcw,
  Upload,
  Video,
  XCircle,
} from 'lucide-react'
import { getArabicErrorMessage } from '@/api/http'
import {
  teacherContentApi,
  type TeacherVideoPreviewDto,
  type VideoAssetDto,
} from '@/api/teacher-content-api'
import { useAuth } from '@/auth/AuthContext'
import { FreePreviewHlsVideo } from '@/components/media/ProtectedHlsPlayer'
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
  SkeletonBlocks,
  useToast,
} from '@/components/ui'
import { SAIDI_DICTIONARY } from '@/constants/saidi-dictionary'
import { formatDate, formatDuration, formatNumber } from '@/lib/format'
import {
  probeBrowserVideoDurationSec,
  uploadVideoBinaryWithProgress,
  validateVideoFileClientSide,
} from '@/lib/media'

function formatVideoSize(sizeBytes?: number | null): string | null {
  if (!sizeBytes || !Number.isFinite(sizeBytes) || sizeBytes <= 0) return null
  const mb = sizeBytes / (1024 * 1024)
  if (mb < 1) return `${formatNumber(Math.max(1, Math.round(sizeBytes / 1024)))} كيلوبايت`
  return `${formatNumber(Number(mb.toFixed(1)))} ميجابايت`
}

function videoStatusMeta(status: string): {
  label: string
  tone: 'success' | 'warning' | 'danger' | 'neutral' | 'info'
} {
  switch (status) {
    case 'READY':
      return { label: 'جاهز للبث والربط', tone: 'success' }
    case 'UPLOADING':
      return { label: 'جاري الرفع', tone: 'info' }
    case 'PROCESSING':
      return { label: 'قيد المعالجة', tone: 'warning' }
    case 'FAILED':
      return { label: 'فشل التحقق', tone: 'danger' }
    case 'CANCELED':
      return { label: 'تم الإلغاء', tone: 'neutral' }
    default:
      return { label: status, tone: 'neutral' }
  }
}

export function VideoLibraryWorkspace({ isModeratorMode = false }: { isModeratorMode?: boolean }) {
  const { user, hasPermission } = useAuth()
  const qc = useQueryClient()
  const toast = useToast()

  const isOwner = !isModeratorMode && user?.role === 'TEACHER'
  const canUpload = isOwner || hasPermission('VIDEO_UPLOAD')

  const [uiPage, setUiPage] = useState(1)
  const [uploadOpen, setUploadOpen] = useState(false)
  const [retryTarget, setRetryTarget] = useState<VideoAssetDto | null>(null)

  const [videoTitle, setVideoTitle] = useState('')
  const [selectedFile, setSelectedFile] = useState<File | null>(null)
  const [browserDurationHintSec, setBrowserDurationHintSec] = useState<number | null>(null)
  const [dragActive, setDragActive] = useState(false)
  const [fileError, setFileError] = useState<string | null>(null)

  const [uploading, setUploading] = useState(false)
  const [uploadProgressPct, setUploadProgressPct] = useState(0)
  const [activeAssetId, setActiveAssetId] = useState<string | null>(null)
  const abortControllerRef = useRef<AbortController | null>(null)
  const fileInputRef = useRef<HTMLInputElement | null>(null)

  const [previewTarget, setPreviewTarget] = useState<VideoAssetDto | null>(null)
  const [previewTicket, setPreviewTicket] = useState<TeacherVideoPreviewDto | null>(null)
  const [previewLoading, setPreviewLoading] = useState(false)
  const [previewErr, setPreviewErr] = useState<string | null>(null)

  const videosQ = useQuery({
    queryKey: ['teacher-videos-library', uiPage],
    queryFn: () => teacherContentApi.listVideos(uiPage, 20),
    enabled: canUpload,
  })

  const refreshLibrary = () => {
    void qc.invalidateQueries({ queryKey: ['teacher-videos-library'] })
    void qc.invalidateQueries({ queryKey: ['teacher-videos'] })
    void qc.invalidateQueries({ queryKey: ['moderator-videos'] })
    void qc.invalidateQueries({ queryKey: ['teacher-dashboard'] })
  }

  const resetModalState = () => {
    setVideoTitle('')
    setSelectedFile(null)
    setBrowserDurationHintSec(null)
    setFileError(null)
    setUploadProgressPct(0)
    setActiveAssetId(null)
    setRetryTarget(null)
  }

  const openFreshUploadModal = () => {
    if (uploading) return
    resetModalState()
    setUploadOpen(true)
  }

  const openRetryModal = (asset: VideoAssetDto) => {
    if (uploading) return
    resetModalState()
    setRetryTarget(asset)
    setVideoTitle(asset.title)
    setUploadOpen(true)
  }

  const handlePickFile = async (file: File | null | undefined) => {
    if (!file) return
    const validationMsg = validateVideoFileClientSide(file)
    if (validationMsg) {
      setSelectedFile(null)
      setBrowserDurationHintSec(null)
      setFileError(validationMsg)
      return
    }
    setFileError(null)
    setSelectedFile(file)
    if (!videoTitle.trim() && !retryTarget) {
      const baseName = file.name.replace(/\.(mp4|webm)$/i, '').replace(/[_-]+/g, ' ').trim()
      if (baseName.length >= 2) setVideoTitle(baseName)
    }
    const hinted = await probeBrowserVideoDurationSec(file)
    setBrowserDurationHintSec(hinted)
  }

  const handleDrop = (e: React.DragEvent<HTMLDivElement>) => {
    e.preventDefault()
    setDragActive(false)
    const dropped = e.dataTransfer.files?.[0]
    void handlePickFile(dropped)
  }

  const startUploadFlow = async () => {
    if (!selectedFile) {
      setFileError('يرجى اختيار ملف فيديو بصيغة MP4 أو WebM أولاً.')
      return
    }
    const cleanTitle = videoTitle.trim()
    if (!retryTarget && cleanTitle.length < 2) {
      setFileError('يرجى كتابة عنوان واضح للمحاضرة (حرفان على الأقل).')
      return
    }

    setUploading(true)
    setFileError(null)
    setUploadProgressPct(0)
    const abortCtrl = new AbortController()
    abortControllerRef.current = abortCtrl

    let issuedAssetId: string | null = retryTarget?.id ?? null
    try {
      const ticket = retryTarget
        ? await teacherContentApi.retryVideoUpload(retryTarget.id, selectedFile.size)
        : await teacherContentApi.requestVideoUploadTicket(cleanTitle, selectedFile.size)

      issuedAssetId = ticket.assetId
      setActiveAssetId(ticket.assetId)

      await uploadVideoBinaryWithProgress({
        uploadUrl: ticket.uploadUrl,
        protocol: ticket.protocol,
        uploadHeaders: ticket.uploadHeaders,
        file: selectedFile,
        signal: abortCtrl.signal,
        onProgress: (pct) => setUploadProgressPct(pct),
      })

      toast(
        ticket.provider === 'local'
          ? 'تم رفع الفيديو والتحقق من سلامة الحاوية والترميز بنجاح — أصبح جاهزًا للبث!'
          : 'تم رفع ملف الفيديو بنجاح وجاري استكمال المعالجة لدى مزوّد البث.',
        'success',
      )
      setUploadOpen(false)
      resetModalState()
      refreshLibrary()
    } catch (err) {
      if ((err as Error)?.name === 'AbortError') {
        if (issuedAssetId) {
          try {
            await teacherContentApi.cancelVideoUpload(issuedAssetId)
          } catch {
            /* ignore secondary cancel error */
          }
        }
        toast('تم إلغاء رفع الفيديو وتنظيف الملف الجزئي بنجاح.', 'info')
        refreshLibrary()
      } else {
        const msg = getArabicErrorMessage(err)
        setFileError(msg)
        toast(msg, 'danger')
        refreshLibrary()
      }
    } finally {
      setUploading(false)
      abortControllerRef.current = null
    }
  }

  const handleCancelActiveUpload = async () => {
    abortControllerRef.current?.abort()
  }

  const handleCancelStalledAsset = async (asset: VideoAssetDto) => {
    try {
      await teacherContentApi.cancelVideoUpload(asset.id)
      toast('تم إلغاء عملية الرفع المعلقة بنجاح.', 'info')
      refreshLibrary()
    } catch (err) {
      toast(getArabicErrorMessage(err), 'danger')
    }
  }

  const openPreviewPlayer = async (asset: VideoAssetDto) => {
    setPreviewTarget(asset)
    setPreviewTicket(null)
    setPreviewErr(null)
    setPreviewLoading(true)
    try {
      const res = await teacherContentApi.previewVideo(asset.id)
      setPreviewTicket(res)
    } catch (err) {
      setPreviewErr(getArabicErrorMessage(err))
    } finally {
      setPreviewLoading(false)
    }
  }

  const headerMeta = isModeratorMode ? SAIDI_DICTIONARY.moderator.videos : SAIDI_DICTIONARY.teacher.videos

  if (!canUpload) {
    return (
      <div className="space-y-4">
        <PageHeader title={headerMeta.title} subtitle={headerMeta.subtitle} />
        <Alert tone="warning" title="صلاحية رفع الفيديوهات غير مفعّلة لحسابك">
          يتطلب الدخول إلى مكتبة الفيديوهات ورفع ملفات الشرح تفعيل صلاحية{' '}
          <strong>رفع الفيديوهات (VIDEO_UPLOAD)</strong> من الأستاذ المالك.
        </Alert>
      </div>
    )
  }

  return (
    <div className="space-y-6">
      <PageHeader
        title={headerMeta.title}
        subtitle={headerMeta.subtitle}
        breadcrumbs={[
          {
            label: isModeratorMode
              ? SAIDI_DICTIONARY.moderator.dashboard.title
              : SAIDI_DICTIONARY.teacher.dashboard.title,
            to: isModeratorMode ? '/moderator/dashboard' : '/teacher/dashboard',
          },
          { label: headerMeta.breadcrumbLabel },
        ]}
        actions={
          <Button variant="sage" size="sm" onClick={openFreshUploadModal}>
            <Upload className="size-4" /> رفع محاضرة مصوّرة جديدة
          </Button>
        }
      />

      {isModeratorMode ? (
        <Alert tone="info" title="صلاحية رفع الفيديوهات (VIDEO_UPLOAD)">
          يمكنك رفع ملفات الفيديو (MP4 / WebM)، معاينتها بعد التحقق، وإعادة المحاولة عند انقطاع الشبكة دون الحاجة لصلاحية إعداد الدروس. ربط الفيديو بالحصة ونشرها يخضعان لصلاحيات المحتوى واعتماد الأستاذ المالك.
        </Alert>
      ) : (
        <Alert tone="info" title="فحص سلامة الفيديو والبث المتقطع (HTTP Range)">
          يتم التحقق خادميًا من توقيع الحاوية والمدة والترميز الفعلي قبل تحويل حالة الفيديو إلى <strong>جاهز للبث</strong>، مع دعم التقديم والتأخير الفوري ومعاينة البث المؤمّن من هنا مباشرة.
        </Alert>
      )}

      {videosQ.isLoading ? (
        <SkeletonBlocks rows={4} />
      ) : videosQ.isError || !videosQ.data ? (
        <ErrorState message={getArabicErrorMessage(videosQ.error)} onRetry={() => videosQ.refetch()} />
      ) : videosQ.data.items.length === 0 ? (
        <EmptyState
          title="لا توجد فيديوهات مرفوعة في مكتبة الديوان بعد"
          description="ارفع أول ملف محاضرة بصيغة MP4 أو WebM ليتم فحصه وتجهيزه للربط بحصص المنهج."
          action={
            <Button variant="sage" size="sm" onClick={openFreshUploadModal}>
              <Upload className="size-4" /> رفع أول فيديو الآن
            </Button>
          }
        />
      ) : (
        <div className="space-y-3">
          {videosQ.data.items.map((v) => {
            const status = videoStatusMeta(v.status)
            const sizeLabel = formatVideoSize(v.sizeBytes)
            const canRetry = v.status === 'FAILED' || v.status === 'CANCELED'
            const canCancel = v.status === 'UPLOADING'

            return (
              <Card
                key={v.id}
                className="flex flex-col sm:flex-row sm:items-center justify-between gap-3.5"
              >
                <div className="space-y-1.5 min-w-0">
                  <div className="flex flex-wrap items-center gap-2">
                    <Video className="size-4 text-[var(--color-royal)] shrink-0" />
                    <h2 className="font-extrabold text-sm sm:text-base text-[var(--color-navy)]">
                      {v.title}
                    </h2>
                    <Badge tone={status.tone}>{status.label}</Badge>
                    {v.codec && (
                      <Badge tone="neutral" className="font-latin uppercase">
                        {v.codec}
                      </Badge>
                    )}
                  </div>

                  <p className="text-xs text-[var(--color-muted)] flex flex-wrap gap-x-3 gap-y-1">
                    <span>المزوّد: {v.provider === 'local' ? 'تخزين محلي مؤمّن' : v.provider}</span>
                    {v.durationSec ? <span>المدة المعتمدة: {formatDuration(v.durationSec)}</span> : null}
                    {sizeLabel ? <span>الحجم: {sizeLabel}</span> : null}
                    <span>تاريخ الإضافة: {formatDate(v.createdAt, true)}</span>
                  </p>

                  {v.status === 'FAILED' && v.failureReason && (
                    <p className="text-xs font-semibold text-[var(--color-danger)] flex items-center gap-1.5">
                      <AlertCircle className="size-3.5 shrink-0" />
                      <span>سبب الفشل: {v.failureReason}</span>
                    </p>
                  )}
                </div>

                <div className="flex flex-wrap items-center gap-2 shrink-0">
                  {v.status === 'READY' && (
                    <Button size="sm" variant="primary" onClick={() => void openPreviewPlayer(v)}>
                      <Eye className="size-4" /> معاينة البث
                    </Button>
                  )}

                  {canRetry && (
                    <Button size="sm" variant="sage" onClick={() => openRetryModal(v)}>
                      <RotateCcw className="size-4" /> إعادة الرفع
                    </Button>
                  )}

                  {canCancel && (
                    <Button size="sm" variant="ghost" onClick={() => void handleCancelStalledAsset(v)}>
                      <XCircle className="size-4 text-[var(--color-danger)]" /> إلغاء الرفع
                    </Button>
                  )}
                </div>
              </Card>
            )
          })}

          <Pagination
            page={videosQ.data.uiPage}
            pageSize={videosQ.data.size}
            total={videosQ.data.totalElements}
            onPageChange={setUiPage}
          />
        </div>
      )}

      {/* Upload / Retry Video Modal */}
      <Modal
        open={uploadOpen}
        onClose={() => {
          if (!uploading) {
            setUploadOpen(false)
            resetModalState()
          }
        }}
        title={
          retryTarget
            ? `إعادة رفع الفيديو لنفس الأصل: ${retryTarget.title}`
            : 'رفع محاضرة مصوّرة إلى مكتبة الديوان'
        }
        footer={
          <>
            {uploading ? (
              <Button variant="danger" onClick={() => void handleCancelActiveUpload()}>
                <XCircle className="size-4" /> إلغاء الرفع الجاري
              </Button>
            ) : (
              <Button
                variant="ghost"
                onClick={() => {
                  setUploadOpen(false)
                  resetModalState()
                }}
              >
                إغلاق
              </Button>
            )}
            <Button
              variant="sage"
              loading={uploading}
              disabled={!selectedFile || (!retryTarget && videoTitle.trim().length < 2)}
              onClick={() => void startUploadFlow()}
            >
              <Upload className="size-4" /> {retryTarget ? 'بدء إعادة الرفع' : 'بدء رفع الفيديو الآن'}
            </Button>
          </>
        }
      >
        <div className="space-y-4">
          {retryTarget && (
            <Alert tone="info" title="إعادة استخدام نفس معرّف الفيديو دون تكرار">
              سيتم رفع الملف الجديد على نفس سجل الفيديو (<code className="ltr">{retryTarget.id}</code>) دون إنشاء أصل مكرر في المكتبة.
            </Alert>
          )}

          {!retryTarget && (
            <Input
              label="عنوان المحاضرة في المكتبة"
              required
              disabled={uploading}
              value={videoTitle}
              onChange={(e) => setVideoTitle(e.target.value)}
              placeholder="مثال: المحاضرة الأولى — التيار الكهربي وقانون أوم"
            />
          )}

          {/* Drag & Drop + File Picker */}
          <div
            onDragOver={(e) => {
              e.preventDefault()
              if (!uploading) setDragActive(true)
            }}
            onDragLeave={() => setDragActive(false)}
            onDrop={handleDrop}
            className={`rounded-2xl border-2 border-dashed p-5 text-center transition-colors ${
              dragActive
                ? 'border-[var(--color-sage)] bg-[var(--color-sage)]/10'
                : 'border-[var(--color-line)] bg-[var(--color-parchment)]/40'
            }`}
          >
            <input
              ref={fileInputRef}
              type="file"
              accept="video/mp4,video/webm,.mp4,.webm"
              aria-label="اختيار ملف الفيديو"
              disabled={uploading}
              className="sr-only"
              onChange={(e) => void handlePickFile(e.target.files?.[0])}
            />
            <FileVideo className="size-9 mx-auto text-[var(--color-navy)] mb-2" />
            <p className="text-sm font-bold text-[var(--color-navy)]">
              اسحب ملف الفيديو وأفلته هنا أو اختره من جهازك
            </p>
            <p className="text-xs text-[var(--color-muted)] mt-1">
              الصيغ المدعومة: MP4 و WebM • يتم فحص التوقيع الثنائي والمدة خادميًا
            </p>
            <div className="mt-3">
              <Button
                type="button"
                size="sm"
                variant="outline"
                disabled={uploading}
                onClick={() => fileInputRef.current?.click()}
              >
                اختيار ملف فيديو من الجهاز
              </Button>
            </div>
          </div>

          {selectedFile && (
            <div className="rounded-xl border border-[var(--color-line)] bg-white p-3 text-xs space-y-1">
              <p className="font-bold text-[var(--color-navy)] truncate">{selectedFile.name}</p>
              <p className="text-[var(--color-muted)]">
                الحجم الفعلي: {formatVideoSize(selectedFile.size)}
                {browserDurationHintSec !== null
                  ? ` • المدة التقريبية من المتصفح (للعرض فقط): ${formatDuration(browserDurationHintSec)}`
                  : ' • سيتم استخراج المدة المعتمدة من الخادم فور اكتمال الرفع'}
              </p>
            </div>
          )}

          {uploading && (
            <div className="space-y-1.5" data-testid="video-upload-progress">
              <ProgressBar
                value={uploadProgressPct}
                label={`نسبة النقل الفعلي للبايتات (${formatNumber(uploadProgressPct)}٪)`}
              />
              {activeAssetId && (
                <p className="text-[11px] text-[var(--color-muted)]">
                  جاري النقل المباشر وتدقيق الحاوية للأصل <code className="ltr">{activeAssetId}</code>...
                </p>
              )}
            </div>
          )}

          {fileError && <Alert tone="danger">{fileError}</Alert>}
        </div>
      </Modal>

      {/* Signed Preview Playback Modal */}
      <Modal
        open={Boolean(previewTarget)}
        onClose={() => {
          setPreviewTarget(null)
          setPreviewTicket(null)
          setPreviewErr(null)
        }}
        title={`معاينة المحاضرة: ${previewTarget?.title ?? ''}`}
        maxWidthClass="sm:max-w-2xl"
        footer={
          <Button
            onClick={() => {
              setPreviewTarget(null)
              setPreviewTicket(null)
            }}
          >
            إغلاق المعاينة
          </Button>
        }
      >
        {previewLoading ? (
          <SkeletonBlocks rows={2} />
        ) : previewErr ? (
          <Alert tone="danger">{previewErr}</Alert>
        ) : previewTicket ? (
          <div className="space-y-3">
            <div className="overflow-hidden rounded-2xl bg-black aspect-video">
              <FreePreviewHlsVideo hlsUrl={previewTicket.playbackUrl} />
            </div>
            <p className="text-xs text-[var(--color-muted)] text-center">
              رابط معاينة مؤقّت وموقّع خاص بديوان الأستاذ • المدة المعتمدة:{' '}
              {formatDuration(previewTicket.durationSec ?? previewTarget?.durationSec ?? 0)}
            </p>
          </div>
        ) : null}
      </Modal>
    </div>
  )
}
