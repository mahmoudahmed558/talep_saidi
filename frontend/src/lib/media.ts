import { API_BASE_URL } from '@/api/config'
import { ApiClientError } from '@/api/http'
import type { ApiErrorEnvelope, Role } from '@/api/types'

export const ALLOWED_IMAGE_MIME_TYPES = ['image/jpeg', 'image/png', 'image/webp'] as const
export const MAX_IMAGE_UPLOAD_BYTES = 5 * 1024 * 1024
export const MAX_PDF_UPLOAD_BYTES = 25 * 1024 * 1024
export const MAX_VIDEO_UPLOAD_BYTES = 1024 * 1024 * 1024

/**
 * Roles permitted to upload or hold a personal profile avatar (ISS-08).
 * SUPER_ADMIN is strictly excluded on both Backend and Frontend.
 */
export function canRoleManageAvatar(role?: Role | null): boolean {
  return role === 'STUDENT' || role === 'TEACHER' || role === 'MODERATOR' || role === 'SUPPORT'
}

/**
 * Single authoritative media URL resolver (Wave 04 — ISS-08 / ISS-11.7).
 *
 * - Storage keys (`public/...`, `private/...`) are NEVER rendered directly as `<img src>`.
 * - Converts `public/{category}/{ownerId}/{fileName}` keys into `/api/v1/public/media/images/...`
 *   prefixed with `API_BASE_URL` so images work seamlessly even when Frontend and Backend run on separate origins.
 * - Preserves already-signed `/api/v1/public/media/restricted/...` paths by prefixing `API_BASE_URL`.
 * - Blocks raw unsigned `private/...` keys from leaking into DOM requests and returns `fallback` instead.
 */
export function resolveMediaUrl(
  keyOrUrl?: string | null,
  fallback: string | null = null,
  apiBaseOverride?: string,
): string | null {
  const base = (apiBaseOverride !== undefined ? apiBaseOverride : API_BASE_URL).replace(/\/$/, '')
  if (!keyOrUrl || !keyOrUrl.trim()) {
    return fallback
  }

  const trimmed = keyOrUrl.trim()

  // Never emit unsigned private storage keys as browser URLs
  if (trimmed.startsWith('private/')) {
    return fallback
  }

  // Absolute external URLs, inline data/blob previews, or static Vite heritage `/assets/...`
  if (
    /^https?:\/\//i.test(trimmed) ||
    trimmed.startsWith('data:') ||
    trimmed.startsWith('blob:') ||
    trimmed.startsWith('/assets/')
  ) {
    return trimmed
  }

  // Relative backend API paths (including signed `/api/v1/public/media/restricted/...`)
  if (trimmed.startsWith('/api/')) {
    return `${base}${trimmed}`
  }

  // Canonical `public/{category}/{ownerId}/{fileName}` storage key
  if (trimmed.startsWith('public/')) {
    const rest = trimmed.slice('public/'.length).replace(/^\/+/, '')
    return rest ? `${base}/api/v1/public/media/images/${rest}` : fallback
  }

  // Category-prefixed storage key (`avatars/...`, `course-covers/...`, `lesson-thumbnails/...`)
  if (
    trimmed.startsWith('avatars/') ||
    trimmed.startsWith('course-covers/') ||
    trimmed.startsWith('lesson-thumbnails/')
  ) {
    return `${base}/api/v1/public/media/images/${trimmed}`
  }

  if (trimmed.startsWith('/')) {
    return `${base}${trimmed}`
  }

  return `${base}/api/v1/public/media/images/${trimmed}`
}

/**
 * Resolves signed video stream / upload / attachment download URLs across same-origin or split-origin deployments.
 */
export function resolveStreamOrUploadUrl(rawUrl: string, apiBaseOverride?: string): string {
  const base = (apiBaseOverride !== undefined ? apiBaseOverride : API_BASE_URL).replace(/\/$/, '')
  const trimmed = rawUrl.trim()
  if (/^https?:\/\//i.test(trimmed) || trimmed.startsWith('blob:') || trimmed.startsWith('data:')) {
    return trimmed
  }
  return `${base}${trimmed.startsWith('/') ? '' : '/'}${trimmed}`
}

export function validateImageFileClientSide(file: File): string | null {
  const lowerName = file.name.toLowerCase()
  if (file.type === 'image/svg+xml' || lowerName.endsWith('.svg') || lowerName.endsWith('.svgz')) {
    return 'ملفات SVG غير مسموح بها لدواعٍ أمنية. اختر صورة بصيغة JPEG أو PNG أو WebP.'
  }
  const validExt = /\.(jpe?g|png|webp)$/i.test(lowerName)
  const validMime = (ALLOWED_IMAGE_MIME_TYPES as readonly string[]).includes(file.type)
  if (!validMime && !validExt) {
    return 'صيغة الصورة غير مدعومة. الصيغ المسموحة فقط: JPEG و PNG و WebP.'
  }
  if (file.size <= 0) {
    return 'ملف الصورة فارغ.'
  }
  if (file.size > MAX_IMAGE_UPLOAD_BYTES) {
    return 'حجم الصورة يتجاوز الحد الأقصى المسموح (٥ ميجابايت).'
  }
  return null
}

export function validatePdfFileClientSide(file: File): string | null {
  const lowerName = file.name.toLowerCase()
  if (file.type !== 'application/pdf' && !lowerName.endsWith('.pdf')) {
    return 'يُسمح برفع ملفات الملازم بصيغة PDF فقط.'
  }
  if (file.size <= 0) {
    return 'ملف الملزمة المختار فارغ.'
  }
  if (file.size > MAX_PDF_UPLOAD_BYTES) {
    return 'حجم ملف PDF يتجاوز الحد الأقصى المسموح (٢٥ ميجابايت).'
  }
  return null
}

export function validateVideoFileClientSide(file: File): string | null {
  const lowerName = file.name.toLowerCase()
  const validMime = file.type === 'video/mp4' || file.type === 'video/webm'
  const validExt = lowerName.endsWith('.mp4') || lowerName.endsWith('.webm')
  if (!validMime && !validExt) {
    return 'صيغة الفيديو غير مدعومة. الصيغ المعتمدة للرفع المباشر هي MP4 و WebM فقط.'
  }
  if (file.size <= 0) {
    return 'ملف الفيديو المختار فارغ.'
  }
  if (file.size > MAX_VIDEO_UPLOAD_BYTES) {
    return 'حجم ملف الفيديو يتجاوز الحد الأقصى المسموح (١ جيجابايت).'
  }
  return null
}

/**
 * Extracts a display-only duration hint from browser `<video>` metadata before upload.
 * Backend container inspection (`VideoContainerInspector` / provider webhook) remains the sole source of truth.
 */
export function probeBrowserVideoDurationSec(file: File): Promise<number | null> {
  if (typeof document === 'undefined' || typeof URL === 'undefined' || typeof URL.createObjectURL !== 'function') {
    return Promise.resolve(null)
  }

  return new Promise((resolve) => {
    let settled = false
    let objectUrl = ''
    try {
      objectUrl = URL.createObjectURL(file)
    } catch {
      resolve(null)
      return
    }

    const video = document.createElement('video')
    video.preload = 'metadata'

    const finish = (val: number | null) => {
      if (settled) return
      settled = true
      try {
        video.removeAttribute('src')
        video.load()
      } catch {
        /* ignore cleanup in non-media test environments */
      }
      try {
        URL.revokeObjectURL(objectUrl)
      } catch {
        /* ignore */
      }
      resolve(val)
    }

    const timer = window.setTimeout(() => finish(null), 2500)
    video.onloadedmetadata = () => {
      window.clearTimeout(timer)
      const dur = Number(video.duration)
      finish(Number.isFinite(dur) && dur > 0 ? Math.max(1, Math.round(dur)) : null)
    }
    video.onerror = () => {
      window.clearTimeout(timer)
      finish(null)
    }

    video.src = objectUrl
  })
}

export interface UploadVideoBinaryOptions {
  uploadUrl: string
  protocol?: 'TUS' | 'DIRECT_PUT' | string | null
  uploadHeaders?: Record<string, string> | null
  file: File
  signal?: AbortSignal
  onProgress?: (percent: number, loadedBytes: number, totalBytes: number) => void
}

/**
 * Transfers actual video bytes via XMLHttpRequest (`DIRECT_PUT` for LocalVideoProvider or `TUS` for Bunny Stream)
 * with real byte-level upload progress, cancellation (`xhr.abort()`), and structured Arabic error handling.
 */
export function uploadVideoBinaryWithProgress({
  uploadUrl,
  protocol,
  uploadHeaders,
  file,
  signal,
  onProgress,
}: UploadVideoBinaryOptions): Promise<void> {
  const resolvedUrl = resolveStreamOrUploadUrl(uploadUrl)
  const isTus = protocol === 'TUS'

  return new Promise<void>((resolve, reject) => {
    if (signal?.aborted) {
      reject(new DOMException('تم إلغاء رفع الفيديو', 'AbortError'))
      return
    }

    const xhr = new XMLHttpRequest()
    const abortListener = () => {
      try {
        xhr.abort()
      } catch {
        /* ignore */
      }
    }
    signal?.addEventListener('abort', abortListener, { once: true })

    const cleanup = () => {
      signal?.removeEventListener('abort', abortListener)
    }

    xhr.upload.onprogress = (ev) => {
      const total = ev.lengthComputable && ev.total > 0 ? ev.total : file.size
      const loaded = ev.loaded
      const pct = total > 0 ? Math.min(100, Math.round((loaded / total) * 100)) : 0
      onProgress?.(pct, loaded, total)
    }

    xhr.onabort = () => {
      cleanup()
      reject(new DOMException('تم إلغاء رفع الفيديو', 'AbortError'))
    }

    xhr.onerror = () => {
      cleanup()
      reject(
        new ApiClientError(0, {
          code: 'NETWORK',
          message: 'تعذّر إرسال ملف الفيديو عبر الشبكة. تحقق من اتصالك وأعد المحاولة.',
        }),
      )
    }

    xhr.onload = () => {
      cleanup()
      if (xhr.status >= 200 && xhr.status < 300) {
        onProgress?.(100, file.size, file.size)
        resolve()
        return
      }
      let errBody: ApiErrorEnvelope = {}
      if (xhr.responseText) {
        try {
          errBody = JSON.parse(xhr.responseText) as ApiErrorEnvelope
        } catch {
          /* ignore non-JSON error body */
        }
      }
      reject(new ApiClientError(xhr.status || 500, errBody))
    }

    if (isTus) {
      // Bunny Stream TUS single-flight upload creation + payload patch
      xhr.open('PATCH', resolvedUrl, true)
      xhr.setRequestHeader('Tus-Resumable', '1.0.0')
      xhr.setRequestHeader('Upload-Offset', '0')
      xhr.setRequestHeader('Content-Type', 'application/offset+octet-stream')
      if (uploadHeaders) {
        Object.entries(uploadHeaders).forEach(([k, v]) => {
          if (v !== undefined && v !== null) xhr.setRequestHeader(k, v)
        })
      }
      xhr.send(file)
      return
    }

    xhr.open('PUT', resolvedUrl, true)
    const contentType =
      uploadHeaders?.['Content-Type'] ||
      uploadHeaders?.['content-type'] ||
      file.type ||
      (file.name.toLowerCase().endsWith('.webm') ? 'video/webm' : 'video/mp4')
    xhr.setRequestHeader('Content-Type', contentType)
    if (uploadHeaders) {
      Object.entries(uploadHeaders).forEach(([k, v]) => {
        if (k.toLowerCase() !== 'content-type' && v !== undefined && v !== null) {
          xhr.setRequestHeader(k, v)
        }
      })
    }
    xhr.send(file)
  })
}
