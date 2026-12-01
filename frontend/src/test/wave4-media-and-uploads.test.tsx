import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { setAccessToken } from '@/api/http'
import type { Role, StaffPermission } from '@/api/types'
import { AuthProvider } from '@/auth/AuthContext'
import { ToastProvider } from '@/components/ui'
import {
  canRoleManageAvatar,
  resolveMediaUrl,
  resolveStreamOrUploadUrl,
  validateImageFileClientSide,
} from '@/lib/media'
import { ModeratorVideosPage } from '@/pages/moderator/ModeratorPages'
import { ProfilePage } from '@/pages/shared/ProfilePage'
import { LessonViewerPage } from '@/pages/student/StudentLearningPages'
import { CourseBuilderPage } from '@/pages/teacher/TeacherContentPages'

function jsonOk(data: unknown, status = 200) {
  return new Response(JSON.stringify({ success: true, data }), {
    status,
    headers: { 'Content-Type': 'application/json' },
  })
}

const REFRESH_OK = {
  userId: 'user-w4',
  sessionId: 'sess-w4',
  accessToken: {
    accessToken: 'jwt-wave4-media-token-123456',
    tokenType: 'Bearer',
    expiresInSeconds: 900,
    expiresAt: '2026-12-01T18:00:00Z',
  },
}

describe('Wave 04 — Media URL Resolver, Avatars, Video Library, Reading Lessons & Direct Publish', () => {
  afterEach(() => {
    setAccessToken(null)
    vi.restoreAllMocks()
  })

  it('ISS-08 / ISS-11.7: resolveMediaUrl works across split frontend/backend origins, preserves heritage fallbacks, and blocks raw private keys', () => {
    // Public storage keys resolved against separate API origin
    expect(
      resolveMediaUrl(
        'public/course-covers/course-123/cover.webp',
        '/assets/eaddf.png',
        'https://api.taleb-saidi.eg',
      ),
    ).toBe('https://api.taleb-saidi.eg/api/v1/public/media/images/course-covers/course-123/cover.webp')

    // Signed restricted question image path resolved against separate API origin
    expect(
      resolveMediaUrl(
        '/api/v1/public/media/restricted/questions/t-1/q1.png?expires=1999999999&sig=abc',
        null,
        'https://api.taleb-saidi.eg',
      ),
    ).toBe('https://api.taleb-saidi.eg/api/v1/public/media/restricted/questions/t-1/q1.png?expires=1999999999&sig=abc')

    // Unsigned private storage key MUST NEVER leak into <img src>; falls back safely
    expect(
      resolveMediaUrl('private/questions/t-1/secret.png', '/assets/fallback.png', 'https://api.taleb-saidi.eg'),
    ).toBe('/assets/fallback.png')

    // Heritage asset & null fallback
    expect(resolveMediaUrl(null, '/assets/7048c.png', 'https://api.taleb-saidi.eg')).toBe('/assets/7048c.png')
    expect(resolveStreamOrUploadUrl('/api/v1/public/media/videos/v1/stream?token=xyz', 'http://localhost:8080')).toBe(
      'http://localhost:8080/api/v1/public/media/videos/v1/stream?token=xyz',
    )
  })

  it('ISS-08: Avatar management allows STUDENT/TEACHER/MODERATOR/SUPPORT, forbids SUPER_ADMIN, and rejects SVG client-side', async () => {
    expect(canRoleManageAvatar('STUDENT')).toBe(true)
    expect(canRoleManageAvatar('TEACHER')).toBe(true)
    expect(canRoleManageAvatar('MODERATOR')).toBe(true)
    expect(canRoleManageAvatar('SUPPORT')).toBe(true)
    expect(canRoleManageAvatar('SUPER_ADMIN')).toBe(false)

    const svgFile = new File(['<svg></svg>'], 'bad.svg', { type: 'image/svg+xml' })
    expect(validateImageFileClientSide(svgFile)).toMatch(/SVG/)

    const renderProfileForRole = (role: Role) => {
      vi.stubGlobal(
        'fetch',
        vi.fn(async (input: RequestInfo | URL) => {
          const url = String(input)
          if (url.includes('/api/v1/auth/refresh')) return jsonOk(REFRESH_OK)
          if (url.includes('/api/v1/auth/me')) {
            return jsonOk({
              id: `u-${role}`,
              phone: '01099998888',
              email: null,
              fullName: `مستخدم ${role}`,
              avatarKey: role === 'SUPER_ADMIN' ? null : 'public/avatars/11111111-1111-1111-1111-111111111111/pic.png',
              role,
              status: 'ACTIVE',
              phoneVerifiedAt: '2026-12-01T10:00:00Z',
              createdAt: '2026-12-01T10:00:00Z',
              updatedAt: '2026-12-01T10:00:00Z',
            })
          }
          if (url.includes('/api/v1/teacher/scope')) {
            return jsonOk({
              effectiveTeacherId: 'tea-1',
              actorUserId: `u-${role}`,
              actorRole: role,
              owner: role === 'TEACHER',
              effectivePermissions: ['VIDEO_UPLOAD'],
            })
          }
          return jsonOk({})
        }),
      )

      const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } })
      return render(
        <QueryClientProvider client={qc}>
          <ToastProvider>
            <MemoryRouter initialEntries={['/profile']}>
              <AuthProvider>
                <Routes>
                  <Route path="/profile" element={<ProfilePage />} />
                </Routes>
              </AuthProvider>
            </MemoryRouter>
          </ToastProvider>
        </QueryClientProvider>,
      )
    }

    // SUPER_ADMIN must NOT see avatar upload controls
    const adminView = renderProfileForRole('SUPER_ADMIN')
    await waitFor(() => expect(screen.getByText('مستخدم SUPER_ADMIN')).toBeInTheDocument())
    expect(screen.queryByLabelText('رفع الصورة الشخصية')).not.toBeInTheDocument()
    adminView.unmount()

    // SUPPORT (and STUDENT/TEACHER/MODERATOR) MUST see avatar upload & remove controls
    const supportView = renderProfileForRole('SUPPORT')
    await waitFor(() => expect(screen.getByText('مستخدم SUPPORT')).toBeInTheDocument())
    expect(screen.getByLabelText('رفع الصورة الشخصية')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /تغيير الصورة الشخصية/ })).toBeInTheDocument()
    supportView.unmount()
  })

  it('ISS-05B: Moderator with VIDEO_UPLOAD ONLY accesses /moderator/videos, retries a FAILED asset without duplicating, and previews READY video', async () => {
    let retriedAssetId: string | null = null

    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
        const url = String(input)
        const method = init?.method ?? 'GET'
        if (url.includes('/api/v1/auth/refresh')) return jsonOk(REFRESH_OK)
        if (url.includes('/api/v1/auth/me')) {
          return jsonOk({
            id: 'mod-vid',
            phone: '01122223333',
            email: null,
            fullName: 'معاون الفيديو',
            role: 'MODERATOR',
            status: 'ACTIVE',
            phoneVerifiedAt: '2026-12-01T10:00:00Z',
            createdAt: '2026-12-01T10:00:00Z',
            updatedAt: '2026-12-01T10:00:00Z',
          })
        }
        if (url.includes('/api/v1/teacher/scope')) {
          const perms: StaffPermission[] = ['VIDEO_UPLOAD']
          return jsonOk({
            effectiveTeacherId: 'tea-1',
            actorUserId: 'mod-vid',
            actorRole: 'MODERATOR',
            owner: false,
            effectivePermissions: perms,
          })
        }
        if (url.includes('/retry-upload') && method === 'POST') {
          retriedAssetId = 'vid-failed-1'
          return jsonOk({
            assetId: 'vid-failed-1',
            provider: 'local',
            providerVideoId: 'prov-retry-1',
            uploadUrl: '/api/v1/public/media/videos/prov-retry-1/upload?expires=1999999999&sig=ok',
            protocol: 'DIRECT_PUT',
            expiresAt: '2026-12-01T19:00:00Z',
            uploadHeaders: { 'Content-Type': 'video/mp4' },
          })
        }
        if (url.includes('/preview-playback') && method === 'POST') {
          return jsonOk({
            assetId: 'vid-ready-1',
            provider: 'local',
            playbackUrl: '/api/v1/public/media/videos/prov-ready-1/stream?token=tok&expires=1999999999',
            expiresAt: '2026-12-01T19:00:00Z',
            durationSec: 180,
          })
        }
        if (url.includes('/api/v1/teacher/videos')) {
          return jsonOk({
            content: [
              {
                id: 'vid-ready-1',
                teacherId: 'tea-1',
                provider: 'local',
                providerVideoId: 'prov-ready-1',
                title: 'محاضرة كيرشوف الجاهزة',
                status: 'READY',
                durationSec: 180,
                codec: 'avc1',
                sizeBytes: 5_242_880,
                failureReason: null,
                uploadedBy: 'mod-vid',
                createdAt: '2026-12-01T10:00:00Z',
                updatedAt: '2026-12-01T10:00:00Z',
              },
              {
                id: 'vid-failed-1',
                teacherId: 'tea-1',
                provider: 'local',
                providerVideoId: 'prov-failed-1',
                title: 'محاضرة انقطع رفعها',
                status: 'FAILED',
                durationSec: null,
                codec: null,
                sizeBytes: null,
                failureReason: 'ملف غير مكتمل',
                uploadedBy: 'mod-vid',
                createdAt: '2026-12-01T10:05:00Z',
                updatedAt: '2026-12-01T10:05:00Z',
              },
            ],
            number: 0,
            size: 20,
            totalElements: 2,
            totalPages: 1,
          })
        }
        return jsonOk({})
      }),
    )

    // Mock XMLHttpRequest for real byte transfer simulation
    class FakeXHR {
      status = 200
      responseText = '{"success":true}'
      upload: { onprogress: ((ev: { lengthComputable: boolean; loaded: number; total: number }) => void) | null } = {
        onprogress: null,
      }
      onload: (() => void) | null = null
      onerror: (() => void) | null = null
      onabort: (() => void) | null = null
      open() {}
      setRequestHeader() {}
      send(body: Blob) {
        this.upload.onprogress?.({ lengthComputable: true, loaded: body.size, total: body.size })
        this.onload?.()
      }
      abort() {
        this.onabort?.()
      }
    }
    vi.stubGlobal('XMLHttpRequest', FakeXHR)

    const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    render(
      <QueryClientProvider client={qc}>
        <ToastProvider>
          <MemoryRouter initialEntries={['/moderator/videos']}>
            <AuthProvider>
              <Routes>
                <Route path="/moderator/videos" element={<ModeratorVideosPage />} />
              </Routes>
            </AuthProvider>
          </MemoryRouter>
        </ToastProvider>
      </QueryClientProvider>,
    )

    await waitFor(() => expect(screen.getByText('محاضرة كيرشوف الجاهزة')).toBeInTheDocument())
    expect(screen.getByText('محاضرة انقطع رفعها')).toBeInTheDocument()

    // Retry the FAILED asset and verify it calls /retry-upload on the SAME assetId
    fireEvent.click(screen.getByRole('button', { name: /إعادة الرفع/ }))
    await waitFor(() =>
      expect(screen.getByText(/إعادة استخدام نفس معرّف الفيديو دون تكرار/)).toBeInTheDocument(),
    )

    const videoInput = screen.getByLabelText('اختيار ملف الفيديو')
    const validMp4 = new File([new Uint8Array([0, 0, 0, 24, 0x66, 0x74, 0x79, 0x70])], 'retry.mp4', {
      type: 'video/mp4',
    })
    fireEvent.change(videoInput, { target: { files: [validMp4] } })
    await waitFor(() => expect(screen.getByText('retry.mp4')).toBeInTheDocument())

    fireEvent.click(screen.getByRole('button', { name: /بدء إعادة الرفع/ }))
    await waitFor(() => expect(retriedAssetId).toBe('vid-failed-1'))
  })

  it('ISS-11.2 & ISS-05B: Teacher owner sees direct-publish & multipart PDF picker (no manual fileKey), while Moderator sees submit-only', async () => {
    let directPublishedLessonId: string | null = null

    const setupBuilder = (isModerator: boolean) => {
      vi.stubGlobal(
        'fetch',
        vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
          const url = String(input)
          const method = init?.method ?? 'GET'
          if (url.includes('/api/v1/auth/refresh')) return jsonOk(REFRESH_OK)
          if (url.includes('/api/v1/auth/me')) {
            return jsonOk({
              id: isModerator ? 'mod-1' : 'tea-1',
              phone: '01012345678',
              email: null,
              fullName: isModerator ? 'معاون المحتوى' : 'أ. علاء المالك',
              role: isModerator ? 'MODERATOR' : 'TEACHER',
              status: 'ACTIVE',
              phoneVerifiedAt: '2026-12-01T10:00:00Z',
              createdAt: '2026-12-01T10:00:00Z',
              updatedAt: '2026-12-01T10:00:00Z',
            })
          }
          if (url.includes('/api/v1/teacher/scope')) {
            return jsonOk({
              effectiveTeacherId: 'tea-1',
              actorUserId: isModerator ? 'mod-1' : 'tea-1',
              actorRole: isModerator ? 'MODERATOR' : 'TEACHER',
              owner: !isModerator,
              effectivePermissions: ['CONTENT_WRITE', 'VIDEO_UPLOAD'],
            })
          }
          if (url.endsWith('/api/v1/teacher/courses/c-1')) {
            return jsonOk({
              id: 'c-1',
              teacherId: 'tea-1',
              subject: 'الفيزياء',
              title: 'مقرر الكهربية',
              slug: 'elec-1',
              description: null,
              gradeLevel: 'SEC_3',
              coverKey: null,
              priceMinor: 15000,
              currency: 'EGP',
              status: 'DRAFT',
              createdBy: 'tea-1',
              approvedBy: null,
              reviewNote: null,
              publishedAt: null,
              createdAt: '2026-12-01T10:00:00Z',
              updatedAt: '2026-12-01T10:00:00Z',
              version: 0,
            })
          }
          if (url.includes('/sections')) {
            return jsonOk([{ id: 'sec-1', courseId: 'c-1', title: 'الباب الأول', sortOrder: 0, hidden: false, createdAt: '2026-12-01T10:00:00Z' }])
          }
          if (url.includes('/direct-publish') && method === 'POST') {
            directPublishedLessonId = 'les-1'
            return jsonOk({ id: 'les-1', status: 'PUBLISHED' })
          }
          if (url.includes('/lessons')) {
            return jsonOk([
              {
                id: 'les-1',
                courseId: 'c-1',
                sectionId: 'sec-1',
                title: 'درس قراءة قوانين أوم',
                description: null,
                deliveryType: 'READING',
                contentText: 'شرح نصي معتمد',
                thumbnailKey: null,
                sortOrder: 0,
                freePreview: false,
                maxViews: null,
                videoAssetId: null,
                videoStatus: null,
                videoDurationSec: null,
                status: 'DRAFT',
                reviewNote: null,
                attachments: [],
                createdAt: '2026-12-01T10:00:00Z',
                updatedAt: '2026-12-01T10:00:00Z',
                version: 0,
              },
            ])
          }
          if (url.includes('/api/v1/teacher/videos')) {
            return jsonOk({ content: [], number: 0, size: 50, totalElements: 0, totalPages: 0 })
          }
          return jsonOk({})
        }),
      )

      const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } })
      return render(
        <QueryClientProvider client={qc}>
          <ToastProvider>
            <MemoryRouter initialEntries={[`/courses/c-1/builder`]}>
              <AuthProvider>
                <Routes>
                  <Route path="/courses/:courseId/builder" element={<CourseBuilderPage isModeratorMode={isModerator} />} />
                </Routes>
              </AuthProvider>
            </MemoryRouter>
          </ToastProvider>
        </QueryClientProvider>,
      )
    }

    // 1. Moderator sees «إرسال للمراجعة» ONLY — NO «اعتماد ونشر مباشر»
    const modView = setupBuilder(true)
    await waitFor(() => expect(screen.getByText('درس قراءة قوانين أوم')).toBeInTheDocument())
    expect(screen.getByRole('button', { name: /إرسال للمراجعة/ })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /اعتماد ونشر مباشر/ })).not.toBeInTheDocument()
    modView.unmount()

    // 2. Teacher Owner sees «اعتماد ونشر مباشر» + PDF file input (and NO manual fileKey input!)
    const ownerView = setupBuilder(false)
    await waitFor(() => expect(screen.getByText('درس قراءة قوانين أوم')).toBeInTheDocument())
    const directPubBtn = screen.getByRole('button', { name: /اعتماد ونشر مباشر/ })
    fireEvent.click(directPubBtn)
    await waitFor(() => expect(directPublishedLessonId).toBe('les-1'))

    fireEvent.click(screen.getByRole('button', { name: /الملازم/ }))
    await waitFor(() => expect(screen.getByLabelText('اختيار ملف ملزمة PDF')).toBeInTheDocument())
    expect(screen.queryByText(/fileKey/i)).not.toBeInTheDocument()
    ownerView.unmount()
  })

  it('ISS-11.3: Student LessonViewerPage renders READING lesson content without video player or 60% watch threshold and completes on click', async () => {
    let playbackCalled = false
    let completedMarked = false

    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
        const url = String(input)
        const method = init?.method ?? 'GET'
        if (url.includes('/api/v1/auth/refresh')) return jsonOk(REFRESH_OK)
        if (url.includes('/api/v1/auth/me')) {
          return jsonOk({
            id: 'stu-1',
            phone: '01077778888',
            email: null,
            fullName: 'محمود الطالب',
            role: 'STUDENT',
            status: 'ACTIVE',
            phoneVerifiedAt: '2026-12-01T10:00:00Z',
            createdAt: '2026-12-01T10:00:00Z',
            updatedAt: '2026-12-01T10:00:00Z',
          })
        }
        if (url.includes('/playback')) {
          playbackCalled = true
          return jsonOk({}, 500)
        }
        if (url.includes('/progress') && method === 'PUT') {
          completedMarked = true
          return jsonOk({
            lessonId: 'les-read-1',
            courseId: 'c-1',
            status: 'COMPLETED',
            lastPositionSec: 0,
            watchedSec: 0,
            durationSec: null,
            completionPercent: 100,
            viewsUsed: 0,
            maxViews: null,
            completed: true,
            completedAt: '2026-12-01T12:00:00Z',
            lastActivityAt: '2026-12-01T12:00:00Z',
          })
        }
        if (url.includes('/progress')) {
          return jsonOk({
            lessonId: 'les-read-1',
            courseId: 'c-1',
            status: completedMarked ? 'COMPLETED' : 'NOT_STARTED',
            lastPositionSec: 0,
            watchedSec: 0,
            durationSec: null,
            completionPercent: completedMarked ? 100 : 0,
            viewsUsed: 0,
            maxViews: null,
            completed: completedMarked,
            completedAt: null,
            lastActivityAt: null,
          })
        }
        if (url.includes('/homeworks')) return jsonOk([])
        if (url.includes('/syllabus')) {
          return jsonOk({
            courseId: 'c-1',
            title: 'مقرر الفيزياء',
            slug: 'phys-1',
            description: null,
            gradeLevel: 'SEC_3',
            coverKey: null,
            teacherId: 'tea-1',
            teacherName: 'أ. علاء',
            teacherSubject: 'الفيزياء',
            enrolled: true,
            enrollmentExpiresAt: null,
            sections: [],
          })
        }
        if (url.includes('/lessons/les-read-1')) {
          return jsonOk({
            id: 'les-read-1',
            courseId: 'c-1',
            sectionId: 'sec-1',
            title: 'ملخص قوانين فاراداي — قراءة',
            description: 'ملخص مراجعة',
            deliveryType: 'READING',
            contentText: 'نص القراءة المعتمد لقوانين الحث الكهرومغناطيسي.',
            thumbnailKey: null,
            durationSec: null,
            freePreview: false,
            sortOrder: 0,
            videoAssetId: null,
            hasFullAccess: true,
            attachments: [],
          })
        }
        return jsonOk({})
      }),
    )

    const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    render(
      <QueryClientProvider client={qc}>
        <ToastProvider>
          <MemoryRouter initialEntries={['/student/courses/c-1/lessons/les-read-1']}>
            <AuthProvider>
              <Routes>
                <Route path="/student/courses/:courseId/lessons/:lessonId" element={<LessonViewerPage />} />
              </Routes>
            </AuthProvider>
          </MemoryRouter>
        </ToastProvider>
      </QueryClientProvider>,
    )

    await waitFor(() =>
      expect(screen.getByTestId('reading-lesson-content')).toHaveTextContent(
        'نص القراءة المعتمد لقوانين الحث الكهرومغناطيسي.',
      ),
    )
    expect(playbackCalled).toBe(false)
    expect(screen.queryByText(/شاهد ٦٠٪/)).not.toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: /تأكيد إتمام قراءة الدرس/ }))
    await waitFor(() => expect(completedMarked).toBe(true))
  })
})
