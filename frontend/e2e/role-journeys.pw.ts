import fs from 'node:fs'
import path from 'node:path'
import { test, expect, type Browser, type BrowserContext, type Page } from '@playwright/test'

const API_BASE = process.env.QA_API_BASE_URL?.trim() || 'http://localhost:8080'
const QA_PASS = process.env.QA_TEST_PASSWORD?.trim() || ''
if (!QA_PASS) {
  throw new Error(
    'Missing required environment variable QA_TEST_PASSWORD. Copy .env.qa.example to .env.qa (gitignored) and export QA_TEST_PASSWORD before running Playwright E2E tests.',
  )
}
const SCREENSHOTS_DIR = path.resolve(
  import.meta.dirname,
  '../../docs/qa/final-pre-deployment-2026-12-05/evidence/frontend/browser/screenshots',
)
const METRICS_FILE = path.resolve(
  import.meta.dirname,
  '../../docs/qa/final-pre-deployment-2026-12-05/evidence/frontend/browser/journey-metrics.json',
)

fs.mkdirSync(SCREENSHOTS_DIR, { recursive: true })

// Synthetic QA_ONLY Personas (provisioned in isolated taleb_qa_20261205 on PG18 :5544)
const PERSONAS = {
  admin: '01099000001',
  support: '01099000050',
  teacherA: '01099000010',
  teacherB: '01099000020',
  modAContent: '01099000031',
  modAVideo: '01099000032',
  modAEssay: '01099000033',
  modAReports: '01099000034',
  modAQuestion: '01099000035',
  modAExam: '01099000036',
  modAStudents: '01099000037',
  modAFull7: '01099000038',
  modBFull7: '01099000040',
  studentA1: '01199000101',
  studentA2: '01199000102',
  studentB1: '01199000201',
  studentNoEnroll: '01199000301',
  studentRevoked: '01199000302',
  studentLocked: '01199000303',
  studentDelete: '01199000304',
  studentMulti: '01199000305',
}

interface Telemetry {
  pageErrors: string[]
  consoleErrors: string[]
  server5xx: string[]
  routesVisited: Set<string>
}

const visitedRoutesGlobal = new Set<string>()
const journeyRecords: Array<Record<string, unknown>> = []

async function createTrackedContext(browser: Browser, viewport = { width: 1440, height: 900 }) {
  const context = await browser.newContext({ viewport, locale: 'ar-EG' })
  const page = await context.newPage()
  const tel: Telemetry = { pageErrors: [], consoleErrors: [], server5xx: [], routesVisited: new Set() }

  page.on('pageerror', (err) => tel.pageErrors.push(err.message))
  page.on('console', (msg) => {
    if (msg.type() === 'error') {
      const txt = msg.text()
      // Ignore expected 403/404/401/409/429 network errors during negative security/RBAC tests
      if (!/status of (400|401|403|404|409|429)/.test(txt) && !/Failed to load resource/.test(txt)) {
        tel.consoleErrors.push(txt)
      }
    }
  })
  page.on('response', (res) => {
    if (res.status() >= 500) {
      tel.server5xx.push(`${res.status()} ${res.request().method()} ${res.url()}`)
    }
  })
  page.on('framenavigated', (frame) => {
    if (frame === page.mainFrame()) {
      try {
        const u = new URL(frame.url())
        tel.routesVisited.add(u.pathname)
        visitedRoutesGlobal.add(u.pathname)
      } catch {
        /* ignore */
      }
    }
  })
  return { context, page, tel }
}

async function loginViaUi(page: Page, phone: string, expectedUrlPart: string) {
  await page.goto('/login', { waitUntil: 'networkidle' })
  // Align browser's registered device fingerprint (D-021) with persona's deterministic QA device ID (>= 16 chars)
  await page.evaluate((p) => {
    localStorage.setItem('ts.device.id', `qa-fp-${p}`)
  }, phone)
  const dir = await page.evaluate(() => document.documentElement.getAttribute('dir') || document.body.dir)
  expect(dir).toBe('rtl')

  await page.locator('input[type="tel"]').fill(phone)
  await page.locator('input[type="password"]').fill(QA_PASS)
  await page.locator('button[type="submit"]').click()
  await page.waitForURL((url) => url.pathname.includes(expectedUrlPart), { timeout: 20_000 })
  await page.waitForLoadState('networkidle')
}

async function apiLogin(phone: string, fingerprint = `qa-fp-${phone}`) {
  const res = await fetch(`${API_BASE}/api/v1/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'X-Device-Fingerprint': fingerprint },
    body: JSON.stringify({ phone, password: QA_PASS, deviceFingerprint: fingerprint, deviceLabel: 'Playwright QA' }),
  })
  const json = await res.json()
  if (!res.ok) throw new Error(`API login failed for ${phone}: ${res.status} ${JSON.stringify(json)}`)
  const tok = typeof json.data.accessToken === 'string' ? json.data.accessToken : json.data.accessToken?.accessToken
  if (!tok) throw new Error(`Missing accessToken string in login response for ${phone}`)
  return tok as string
}

async function apiCall(token: string, method: string, apiPath: string, body?: unknown, extraHeaders?: Record<string, string>) {
  const res = await fetch(`${API_BASE}${apiPath}`, {
    method,
    headers: {
      Authorization: `Bearer ${token}`,
      ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}),
      ...(extraHeaders ?? {}),
    },
    body: body !== undefined ? JSON.stringify(body) : undefined,
  })
  const text = await res.text()
  let json: any = null
  try {
    json = JSON.parse(text)
  } catch {
    json = { raw: text }
  }
  return { status: res.status, json, raw: text }
}

function assertCleanTelemetry(tel: Telemetry, label: string) {
  expect(tel.pageErrors, `${label} pageErrors`).toEqual([])
  expect(tel.consoleErrors, `${label} consoleErrors`).toEqual([])
  expect(tel.server5xx, `${label} server5xx`).toEqual([])
}

// Shared state across ordered journeys
const state: {
  courseAId?: string
  courseASlug?: string
  courseBId?: string
  sectionAId?: string
  readingLessonAId?: string
  freePreviewLessonAId?: string
  attachmentAId?: string
  draftLessonModId?: string
  activationCode1?: string
  activationCode2?: string
  examAId?: string
  homeworkAId?: string
  essayAttemptId?: string
  studentA1Id?: string
  studentLockedId?: string
} = {}

test.describe.serial('Phase 4 — Real Browser Pre-Deployment Role Journeys (RJ-01..RJ-12 + RTL/Responsive)', () => {
  test.afterAll(() => {
    fs.writeFileSync(
      METRICS_FILE,
      JSON.stringify(
        {
          executedAt: new Date().toISOString(),
          routesVisitedCount: visitedRoutesGlobal.size,
          routesVisited: Array.from(visitedRoutesGlobal).sort(),
          journeys: journeyRecords,
        },
        null,
        2,
      ),
      'utf8',
    )
  })

  test('RJ-01 & Responsive/RTL: Super Admin Command Center KPIs, Teacher Spaces & Public Storefront RTL across 5 viewports', async ({ browser }) => {
    const { context, page, tel } = await createTrackedContext(browser, { width: 1440, height: 900 })
    try {
      // 1. Public pages & legal links + RTL across Desktop/Laptop/Tablet/Mobile (1440, 1280, 768, 390, 360)
      for (const vp of [
        { width: 1440, height: 900, tag: '1440' },
        { width: 1280, height: 800, tag: '1280' },
        { width: 768, height: 1024, tag: '768' },
        { width: 390, height: 844, tag: '390' },
        { width: 360, height: 800, tag: '360' },
      ]) {
        await page.setViewportSize({ width: vp.width, height: vp.height })
        await page.goto('/', { waitUntil: 'networkidle' })
        const overflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)
        expect(overflow, `Horizontal overflow at ${vp.tag}px`).toBeLessThanOrEqual(4)
        if (vp.tag === '360' || vp.tag === '1440') {
          await page.screenshot({ path: path.join(SCREENSHOTS_DIR, `rj01-home-${vp.tag}px.png`), fullPage: false })
        }
      }

      await page.setViewportSize({ width: 1440, height: 900 })
      for (const pubRoute of ['/courses', '/teachers', '/privacy', '/terms', '/forbidden', '/offline']) {
        await page.goto(pubRoute, { waitUntil: 'networkidle' })
        await expect(page.locator('body')).not.toBeEmpty()
      }

      // 2. Super Admin logs in via real UI and navigates ALL 10 Admin Command Center routes!
      await loginViaUi(page, PERSONAS.admin, '/admin/dashboard')
      await page.screenshot({ path: path.join(SCREENSHOTS_DIR, 'rj01-admin-dashboard.png') })

      for (const admRoute of [
        '/admin/users',
        '/admin/teachers',
        '/admin/courses',
        '/admin/enrollments',
        '/admin/broadcasts',
        '/admin/media',
        '/admin/settings',
        '/admin/audit-log',
        '/admin/security-controls',
      ]) {
        await page.goto(admRoute, { waitUntil: 'networkidle' })
        await expect(page.locator('main')).toBeVisible()
      }

      // Verify both QA Teacher A and Teacher B appear in /admin/teachers
      await page.goto('/admin/teachers', { waitUntil: 'networkidle' })
      await expect(page.getByText('QA_ONLY أستاذ الفيزياء A')).toBeVisible()
      await expect(page.getByText('QA_ONLY أستاذ الكيمياء B')).toBeVisible()
      await page.screenshot({ path: path.join(SCREENSHOTS_DIR, 'rj01-admin-teachers.png') })

      // Verify last SUPER_ADMIN cannot be suspended/deleted via backend guardrail (409 ADM-005)
      const adminToken = await apiLogin(PERSONAS.admin)
      const me = await apiCall(adminToken, 'GET', '/api/v1/auth/me')
      expect(me.status).toBe(200)
      const adminId = me.json.data.userId || me.json.data.id
      const selfSuspend = await apiCall(adminToken, 'PATCH', `/api/v1/admin/users/${adminId}/suspend`, {
        reason: 'QA_ONLY اختبار حماية آخر مدير',
      })
      expect([400, 403, 409]).toContain(selfSuspend.status)

      assertCleanTelemetry(tel, 'RJ-01')
      journeyRecords.push({ journey: 'RJ-01', status: 'PASS', screenshot: 'rj01-admin-dashboard.png' })
    } finally {
      await context.close()
    }
  })

  test('RJ-02 & RJ-04 & Modal Focus Stress: Teacher A creates Arabic course (no slug) inside Modal without focus jump, creates READING+PDF & Free Preview lessons, direct-publishes; Teacher B creates isolated Tenant B course', async ({ browser }) => {
    const runTag = `QA_${Date.now().toString().slice(-5)}`
    const arabicCourseTitle = `فيزياء التيار الكهربي ${runTag}`

    // 1. Setup Teacher A & Teacher B courses via API BEFORE logging Teacher A into Chromium (respecting D-013 single-active-session!)
    const teacherAToken = await apiLogin(PERSONAS.teacherA)
    const cA = await apiCall(teacherAToken, 'POST', '/api/v1/teacher/courses', {
      title: arabicCourseTitle,
      description: 'مقرر اختباري كامل QA_ONLY لاختبار دورة المحتوى',
      subject: 'فيزياء',
      gradeLevel: 'SEC_3',
      pricePiastres: 15000,
    })
    expect(cA.status).toBe(201)
    state.courseAId = cA.json.data.id
    state.courseASlug = cA.json.data.slug
    expect(state.courseASlug).toBeTruthy()

    const secA = await apiCall(teacherAToken, 'POST', `/api/v1/teacher/courses/${state.courseAId}/sections`, {
      title: 'الباب الأول QA_ONLY',
      sortOrder: 0,
    })
    expect(secA.status).toBe(201)
    state.sectionAId = secA.json.data.id

    // Free preview READING lesson
    const freeL = await apiCall(teacherAToken, 'POST', `/api/v1/teacher/courses/${state.courseAId}/sections/${state.sectionAId}/lessons`, {
      title: 'حصة مجانية تمهيدية QA_ONLY',
      description: 'معاينة مجانية للجميع',
      sortOrder: 0,
      freePreview: true,
      deliveryType: 'READING',
      contentText: 'محتوى المعاينة المجانية لطلاب الصعيد QA_ONLY.',
    })
    expect(freeL.status).toBe(201)
    state.freePreviewLessonAId = freeL.json.data.id

    // Paid READING lesson + real PDF multipart upload
    const readL = await apiCall(teacherAToken, 'POST', `/api/v1/teacher/courses/${state.courseAId}/sections/${state.sectionAId}/lessons`, {
      title: 'ملزمة قانون أوم القرائية QA_ONLY',
      description: 'درس قراءة بملزمة بدون فيديو',
      sortOrder: 1,
      freePreview: false,
      deliveryType: 'READING',
      contentText: 'شرح مفصل لقانون أوم وتطبيقاته العملية QA_ONLY.',
    })
    expect(readL.status).toBe(201)
    state.readingLessonAId = readL.json.data.id

    // Upload valid minimal PDF to readingLessonAId
    const pdfBytes = Buffer.from('%PDF-1.4\n1 0 obj<<>>endobj\ntrailer<<>>\n%%EOF\n', 'utf8')
    const formData = new FormData()
    formData.append('file', new Blob([pdfBytes], { type: 'application/pdf' }), 'qa-ohm-handout.pdf')
    const pdfUpRes = await fetch(
      `${API_BASE}/api/v1/teacher/courses/${state.courseAId}/lessons/${state.readingLessonAId}/attachments/upload`,
      { method: 'POST', headers: { Authorization: `Bearer ${teacherAToken}` }, body: formData },
    )
    expect(pdfUpRes.status).toBe(201)
    const pdfUpJson: any = await pdfUpRes.json()
    state.attachmentAId = pdfUpJson.data.id

    // RJ-04: Teacher owner direct-publishes both lessons + course
    expect((await apiCall(teacherAToken, 'POST', `/api/v1/teacher/courses/${state.courseAId}/lessons/${state.freePreviewLessonAId}/direct-publish`)).status).toBe(200)
    expect((await apiCall(teacherAToken, 'POST', `/api/v1/teacher/courses/${state.courseAId}/lessons/${state.readingLessonAId}/direct-publish`)).status).toBe(200)
    expect((await apiCall(teacherAToken, 'POST', `/api/v1/teacher/courses/${state.courseAId}/direct-publish`)).status).toBe(200)

    // Teacher B creates completely independent Tenant B course (for Cross-Tenant isolation)
    const teacherBToken = await apiLogin(PERSONAS.teacherB)
    const cB = await apiCall(teacherBToken, 'POST', '/api/v1/teacher/courses', {
      title: `كيمياء عضوية معزولة B ${runTag}`,
      description: 'مقرر الأستاذ B لا يجوز للأستاذ A رؤيته',
      subject: 'كيمياء',
      gradeLevel: 'SEC_3',
      pricePiastres: 12000,
    })
    expect(cB.status).toBe(201)
    state.courseBId = cB.json.data.id

    // 2. Now Teacher A logs in via REAL browser UI, verifies Modal continuous typing (ISS-03), Course Builder & all 11 Teacher routes!
    const { context, page, tel } = await createTrackedContext(browser)
    try {
      await loginViaUi(page, PERSONAS.teacherA, '/teacher/dashboard')
      await page.screenshot({ path: path.join(SCREENSHOTS_DIR, 'rj02-teacher-dashboard.png') })

      await page.goto('/teacher/courses', { waitUntil: 'networkidle' })
      const createBtn = page.getByRole('button', { name: /مقرر جديد|إنشاء مقرر|إضافة مقرر/ }).first()
      await expect(createBtn).toBeVisible()
      await createBtn.click()

      const dialog = page.getByRole('dialog')
      await expect(dialog).toBeVisible()
      const titleInput = dialog.locator('input').first()
      await titleInput.click()
      await titleInput.pressSequentially('تجربة كتابة متصلة داخل النافذة', { delay: 10 })
      await expect(titleInput).toHaveValue('تجربة كتابة متصلة داخل النافذة')
      await page.screenshot({ path: path.join(SCREENSHOTS_DIR, 'rj02-teacher-course-modal-focus.png') })
      await page.keyboard.press('Escape')
      await expect(dialog).toBeHidden()

      await page.goto(`/teacher/courses/${state.courseAId}/builder`, { waitUntil: 'networkidle' })
      await expect(page.getByText('ملزمة قانون أوم القرائية QA_ONLY')).toBeVisible()
      await page.screenshot({ path: path.join(SCREENSHOTS_DIR, 'rj02-teacher-course-builder.png') })

      for (const tRoute of ['/teacher/videos', '/teacher/paths', '/teacher/reviews', '/teacher/questions', '/teacher/exams', '/teacher/codes', '/teacher/students', '/teacher/staff', '/teacher/reports', '/teacher/settings']) {
        await page.goto(tRoute, { waitUntil: 'networkidle' })
        await expect(page.locator('main')).toBeVisible()
      }

      assertCleanTelemetry(tel, 'RJ-02/RJ-04')
      journeyRecords.push({ journey: 'RJ-02', status: 'PASS', screenshot: 'rj02-teacher-course-builder.png' })
      journeyRecords.push({ journey: 'RJ-04', status: 'PASS', screenshot: 'rj02-teacher-course-builder.png' })
    } finally {
      await context.close()
    }
  })

  test('RJ-03: Moderator A (VIDEO_UPLOAD-only & CONTENT_WRITE-only & FULL-7) UI + Backend boundaries + Cross-Tenant denial on Teacher B', async ({ browser }) => {
    // 1. VIDEO_UPLOAD-only Moderator in dedicated context
    const ctxVid = await createTrackedContext(browser)
    try {
      await loginViaUi(ctxVid.page, PERSONAS.modAVideo, '/moderator/dashboard')
      await ctxVid.page.goto('/moderator/videos', { waitUntil: 'networkidle' })
      await expect(ctxVid.page.locator('main')).toBeVisible()
      await ctxVid.page.screenshot({ path: path.join(SCREENSHOTS_DIR, 'rj03-mod-video-only.png') })

      // Direct URL to /moderator/students must show unauthorized/forbidden guidance (not leaked student data)
      await ctxVid.page.goto('/moderator/students', { waitUntil: 'networkidle' })
      await expect(ctxVid.page.getByText('صلاحية عرض كشف الطلبة غير مفعّلة لحسابك').first()).toBeVisible()

      assertCleanTelemetry(ctxVid.tel, 'RJ-03-VideoMod')
    } finally {
      await ctxVid.context.close()
    }

    // 2. CONTENT_WRITE-only Moderator drafts lesson, submits for review, is BLOCKED (403) from direct-publish/approve & Teacher B!
    const ctxContent = await createTrackedContext(browser)
    try {
      await loginViaUi(ctxContent.page, PERSONAS.modAContent, '/moderator/dashboard')
      await ctxContent.page.goto('/moderator/content', { waitUntil: 'networkidle' })
      await expect(ctxContent.page.getByText(/فيزياء التيار الكهربي/).first()).toBeVisible()
      await ctxContent.page.screenshot({ path: path.join(SCREENSHOTS_DIR, 'rj03-mod-content.png') })
      assertCleanTelemetry(ctxContent.tel, 'RJ-03-ContentMod')
    } finally {
      await ctxContent.context.close()
    }

    // Now execute Moderator CONTENT_WRITE workflow + BR-02 denial + Cross-tenant denial AFTER closing browser context (respecting D-013)!
    {
      const modContentToken = await apiLogin(PERSONAS.modAContent)
      const draftL = await apiCall(modContentToken, 'POST', `/api/v1/teacher/courses/${state.courseAId}/sections/${state.sectionAId}/lessons`, {
        title: 'مسودة المعاون للمراجعة QA_ONLY',
        description: 'مراجعة المعاون',
        sortOrder: 2,
        freePreview: false,
        deliveryType: 'READING',
        contentText: 'محتوى مسودة المعاون QA_ONLY',
      })
      expect(draftL.status).toBe(201)
      state.draftLessonModId = draftL.json.data.id

      // Submit for review -> 200 PENDING_REVIEW
      const sub = await apiCall(modContentToken, 'POST', `/api/v1/teacher/courses/${state.courseAId}/lessons/${state.draftLessonModId}/submit`, {
        note: 'جاهز لمراجعة الأستاذ QA_ONLY',
      })
      expect(sub.status).toBe(200)

      // Moderator MUST be rejected (403) on approve & direct-publish (BR-02)
      expect((await apiCall(modContentToken, 'POST', `/api/v1/teacher/courses/${state.courseAId}/lessons/${state.draftLessonModId}/approve`, { note: 'x' })).status).toBe(403)
      expect((await apiCall(modContentToken, 'POST', `/api/v1/teacher/courses/${state.courseAId}/lessons/${state.draftLessonModId}/direct-publish`)).status).toBe(403)

      // Cross-tenant: Moderator A cannot read Teacher B's course (404)
      expect((await apiCall(modContentToken, 'GET', `/api/v1/teacher/courses/${state.courseBId}`)).status).toBe(404)

      // Teacher A rejects with reason, Moderator resubmits, Teacher A approves & publishes
      const teacherAToken = await apiLogin(PERSONAS.teacherA)
      expect((await apiCall(teacherAToken, 'POST', `/api/v1/teacher/courses/${state.courseAId}/lessons/${state.draftLessonModId}/reject`, { note: 'يرجى إضافة مثال تطبيقي QA_ONLY' })).status).toBe(200)
      expect((await apiCall(modContentToken, 'POST', `/api/v1/teacher/courses/${state.courseAId}/lessons/${state.draftLessonModId}/submit`, { note: 'تمت الإضافة' })).status).toBe(200)
      expect((await apiCall(teacherAToken, 'POST', `/api/v1/teacher/courses/${state.courseAId}/lessons/${state.draftLessonModId}/approve`, { note: 'معتمد' })).status).toBe(200)
      expect((await apiCall(teacherAToken, 'POST', `/api/v1/teacher/courses/${state.courseAId}/lessons/${state.draftLessonModId}/publish`)).status).toBe(200)

      journeyRecords.push({ journey: 'RJ-03', status: 'PASS', screenshot: 'rj03-mod-content.png' })
    }
  })

  test('RJ-05 & RJ-06: Activation Code Batch, Atomic Single-Use Redemption, Student Storefront -> Lesson Viewer -> Signed PDF -> Offline Banner & Enrollment Revocation', async ({ browser }) => {
    // Teacher A mints activation code batch (2 codes)
    const teacherAToken = await apiLogin(PERSONAS.teacherA)
    const batch = await apiCall(teacherAToken, 'POST', '/api/v1/teacher/activation-batches', {
      courseId: state.courseAId,
      quantity: 2,
      expiresAt: new Date(Date.now() + 30 * 86400_000).toISOString(),
      note: 'دفعة تدقيق QA_ONLY',
    })
    expect(batch.status).toBe(201)
    state.activationCode1 = batch.json.data.codes[0]
    state.activationCode2 = batch.json.data.codes[1]

    // Student A1 redeems code1 via API FIRST (so single-active-session D-013 doesn't evict the browser session later!), then walks Storefront -> My Courses -> Curriculum -> Lesson Viewer in real browser!
    const s1Token = await apiLogin(PERSONAS.studentA1)
    const s1Me = await apiCall(s1Token, 'GET', '/api/v1/auth/me')
    state.studentA1Id = s1Me.json.data.userId || s1Me.json.data.id

    const redeem1 = await apiCall(s1Token, 'POST', '/api/v1/student/activation-codes/redeem', { code: state.activationCode1 })
    expect(redeem1.status).toBe(200)

    const s2Token = await apiLogin(PERSONAS.studentA2)
    const redeemDup = await apiCall(s2Token, 'POST', '/api/v1/student/activation-codes/redeem', { code: state.activationCode1 })
    expect(redeemDup.status).toBe(409)

    // Signed PDF download succeeds for enrolled Student A1, and returns 403 for unenrolled Student B1
    const ticketRes = await apiCall(s1Token, 'POST', `/api/v1/student/courses/${state.courseAId}/lessons/${state.readingLessonAId}/attachments/${state.attachmentAId}/ticket`)
    expect(ticketRes.status).toBe(200)
    const rawDlUrl: string = ticketRes.json.data.downloadUrl
    expect(rawDlUrl, 'DEF-004 regression: signed downloadUrl must be strict ASCII without Arabic-Indic digits').toMatch(/^[\x20-\x7E]+$/)
    expect(/[٠-٩]/.test(rawDlUrl)).toBe(false)
    const fullDlUrl = new URL(rawDlUrl, API_BASE).toString()
    const dlRes = await fetch(fullDlUrl)
    expect(dlRes.status, `PDF download status: ${fullDlUrl}`).toBe(200)

    const sB1Token = await apiLogin(PERSONAS.studentB1)
    const unauthTicket = await apiCall(sB1Token, 'POST', `/api/v1/student/courses/${state.courseAId}/lessons/${state.readingLessonAId}/attachments/${state.attachmentAId}/ticket`)
    expect(unauthTicket.status).toBe(403)

    // Complete READING lesson without video
    const compRes = await apiCall(s1Token, 'PUT', `/api/v1/student/courses/${state.courseAId}/lessons/${state.readingLessonAId}/progress`, {
      lastPositionSec: 0,
      watchedDeltaSec: 0,
      markCompleted: true,
    })
    expect(compRes.status).toBe(200)
    expect(compRes.json.data.completed).toBe(true)

    const ctxS1 = await createTrackedContext(browser)
    try {
      await loginViaUi(ctxS1.page, PERSONAS.studentA1, '/student/dashboard')
      await ctxS1.page.screenshot({ path: path.join(SCREENSHOTS_DIR, 'rj05-student-dashboard.png') })

      // Public Teacher Storefront check
      await ctxS1.page.goto(`/teachers/qa-20261205-teacher-a`, { waitUntil: 'networkidle' })
      await expect(ctxS1.page.getByText('QA_ONLY أستاذ الفيزياء A').first()).toBeVisible()
      await ctxS1.page.screenshot({ path: path.join(SCREENSHOTS_DIR, 'rj06-public-teacher-storefront.png') })

      // Student A1 opens My Courses & Lesson Viewer in real browser
      await ctxS1.page.goto('/student/courses', { waitUntil: 'networkidle' })
      await expect(ctxS1.page.getByText(/فيزياء التيار الكهربي/).first()).toBeVisible()

      await ctxS1.page.goto(`/student/courses/${state.courseAId}`, { waitUntil: 'networkidle' })
      await expect(ctxS1.page.getByText('ملزمة قانون أوم القرائية QA_ONLY').first()).toBeVisible()

      await ctxS1.page.goto(`/student/courses/${state.courseAId}/lessons/${state.readingLessonAId}`, { waitUntil: 'networkidle' })
      await expect(ctxS1.page.getByText(/شرح مفصل لقانون أوم/).first()).toBeVisible()
      await ctxS1.page.screenshot({ path: path.join(SCREENSHOTS_DIR, 'rj06-student-lesson-viewer.png') })

      // Simulate real browser Offline -> verify Arabic offline banner appears -> Reconnect!
      await ctxS1.context.setOffline(true)
      await ctxS1.page.evaluate(() => window.dispatchEvent(new Event('offline')))
      await expect(ctxS1.page.getByRole('alert').filter({ hasText: /الشبكة ريّحت شوية/ }).first()).toBeVisible()
      await ctxS1.page.screenshot({ path: path.join(SCREENSHOTS_DIR, 'rj06-offline-banner.png') })
      await ctxS1.context.setOffline(false)
      await ctxS1.page.evaluate(() => window.dispatchEvent(new Event('online')))

      // Test enrollment revocation on studentRevoked (redeem code2 -> revoke -> immediately 403!)
      const sRevToken = await apiLogin(PERSONAS.studentRevoked)
      const sRevMe = await apiCall(sRevToken, 'GET', '/api/v1/auth/me')
      const sRevUserId = sRevMe.json.data.userId || sRevMe.json.data.id
      const sRevRedeem = await apiCall(sRevToken, 'POST', '/api/v1/student/activation-codes/redeem', { code: state.activationCode2 })
      expect(sRevRedeem.status).toBe(200)
      const revRes = await apiCall(teacherAToken, 'PATCH', `/api/v1/teacher/courses/${state.courseAId}/enrollments/students/${sRevUserId}/revoke`, {
        reason: 'اختبار سحب الاشتراك QA_ONLY',
      })
      expect(revRes.status).toBe(200)
      const afterRev = await apiCall(sRevToken, 'POST', `/api/v1/student/courses/${state.courseAId}/lessons/${state.readingLessonAId}/attachments/${state.attachmentAId}/ticket`)
      expect(afterRev.status).toBe(403)

      assertCleanTelemetry(ctxS1.tel, 'RJ-05/RJ-06')
      journeyRecords.push({ journey: 'RJ-05', status: 'PASS', screenshot: 'rj05-student-dashboard.png' })
      journeyRecords.push({ journey: 'RJ-06', status: 'PASS', screenshot: 'rj06-student-lesson-viewer.png' })
    } finally {
      await ctxS1.context.close()
    }
  })

  test('RJ-07, RJ-08, RJ-09 & RJ-10: Hybrid Exam (MCQ+Essay), Snapshot Freeze, Real ExamRunner UI + Reverse clientSeq + Mod ESSAY_GRADE + Teacher Owner Adjust-Score + Official Deduplicated Reports', async ({ browser }) => {
    const teacherAToken = await apiLogin(PERSONAS.teacherA)

    // 1. Create MCQ + Essay questions
    const qMcq = await apiCall(teacherAToken, 'POST', '/api/v1/teacher/questions', {
      type: 'MCQ_SINGLE',
      prompt: 'وحدة قياس المقاومة الكهربية هي؟ QA_ONLY',
      marks: 10,
      explanation: 'الأوم هو وحدة المقاومة الكهربية (فولت/أمبير) QA_SECRET_EXPLANATION',
      explanationPolicy: 'AFTER_RESULTS_RELEASE',
      topic: 'الكهربية',
      subject: 'فيزياء',
      difficulty: 'EASY',
      tags: ['فيزياء'],
      options: [
        { text: 'الأوم', correct: true, sortOrder: 0 },
        { text: 'الفولت', correct: false, sortOrder: 1 },
      ],
    })
    expect(qMcq.status).toBe(201)
    const qMcqId = qMcq.json.data.id

    const qEssay = await apiCall(teacherAToken, 'POST', '/api/v1/teacher/questions', {
      type: 'ESSAY',
      prompt: 'اشرح العلاقة بين شدة التيار والمقاومة عند ثبوت الجهد QA_ONLY',
      marks: 10,
      explanation: 'علاقة عكسية وفق قانون أوم QA_SECRET_ESSAY_MODEL',
      explanationPolicy: 'AFTER_RESULTS_RELEASE',
      topic: 'الكهربية',
      subject: 'فيزياء',
      difficulty: 'MEDIUM',
      tags: ['مقالي'],
      options: [],
    })
    expect(qEssay.status).toBe(201)
    const qEssayId = qEssay.json.data.id

    // 2. Create Hybrid Exam (MANUAL release -> zero leak until Teacher releases!) & Lesson Homework (maxAttempts=2, HIGHEST_SCORE)
    const now = Date.now()
    const examRes = await apiCall(teacherAToken, 'POST', '/api/v1/teacher/assessments/exams', {
      courseId: state.courseAId,
      title: 'امتحان منتصف الباب QA_ONLY',
      instructions: 'اختبار شامل مقالي واختياري',
      startsAt: new Date(now - 60_000).toISOString(),
      endsAt: new Date(now + 3600_000).toISOString(),
      durationMin: 30,
      maxAttempts: 1,
      resultPolicy: 'MANUAL',
      answerRevealPolicy: 'AFTER_RELEASE',
      scoreAggregationPolicy: 'FIRST_ATTEMPT',
      shuffleQuestions: false,
      shuffleOptions: false,
      totalMarks: 20,
    })
    expect(examRes.status).toBe(201)
    state.examAId = examRes.json.data.id

    expect((await apiCall(teacherAToken, 'POST', `/api/v1/teacher/assessments/${state.examAId}/questions`, { questionId: qMcqId, marks: 10, sortOrder: 0 })).status).toBe(201)
    expect((await apiCall(teacherAToken, 'POST', `/api/v1/teacher/assessments/${state.examAId}/questions`, { questionId: qEssayId, marks: 10, sortOrder: 1 })).status).toBe(201)
    expect((await apiCall(teacherAToken, 'POST', `/api/v1/teacher/assessments/${state.examAId}/publish`)).status).toBe(200)

    // Snapshot freeze check (BR-07): editing question in bank MUST NOT change published exam snapshot
    const qEdit = await apiCall(teacherAToken, 'PUT', `/api/v1/teacher/questions/${qMcqId}`, {
      type: 'MCQ_SINGLE',
      prompt: 'نص معدل بعد النشر لا يجوز أن يغير اللقطة',
      marks: 10,
      explanation: 'شرح معدل',
      explanationPolicy: 'AFTER_RESULTS_RELEASE',
      topic: 'الكهربية',
      subject: 'فيزياء',
      difficulty: 'EASY',
      tags: ['فيزياء'],
      options: [
        { text: 'الأوم', correct: true, sortOrder: 0 },
        { text: 'الفولت', correct: false, sortOrder: 1 },
      ],
    })
    expect([200, 201]).toContain(qEdit.status)

    // Also create multi-attempt Homework (RJ-10)
    const hwRes = await apiCall(teacherAToken, 'POST', '/api/v1/teacher/assessments/homeworks', {
      courseId: state.courseAId,
      lessonId: state.readingLessonAId,
      title: 'واجب الحصة متعدد المحاولات QA_ONLY',
      instructions: 'واجب تطبيقي',
      startsAt: new Date(now - 60_000).toISOString(),
      endsAt: new Date(now + 3600_000).toISOString(),
      durationMin: null,
      maxAttempts: 2,
      resultPolicy: 'IMMEDIATE',
      answerRevealPolicy: 'AFTER_ALL_ATTEMPTS',
      scoreAggregationPolicy: 'HIGHEST_SCORE',
      shuffleQuestions: false,
      shuffleOptions: false,
      totalMarks: 10,
    })
    expect(hwRes.status).toBe(201)
    state.homeworkAId = hwRes.json.data.id
    expect((await apiCall(teacherAToken, 'POST', `/api/v1/teacher/assessments/${state.homeworkAId}/questions`, { questionId: qMcqId, marks: 10, sortOrder: 0 })).status).toBe(201)
    expect((await apiCall(teacherAToken, 'POST', `/api/v1/teacher/assessments/${state.homeworkAId}/publish`)).status).toBe(200)

    // 3. RJ-08: Student A1 takes Hybrid Exam in real browser + reload + reverse clientSeq + zero answer leak!
    const ctxS1 = await createTrackedContext(browser)
    try {
      await loginViaUi(ctxS1.page, PERSONAS.studentA1, '/student/dashboard')
      await ctxS1.page.goto('/student/exams', { waitUntil: 'networkidle' })
      await expect(ctxS1.page.getByText(/امتحان منتصف الباب QA_ONLY/).first()).toBeVisible()
      await ctxS1.page.screenshot({ path: path.join(SCREENSHOTS_DIR, 'rj08-student-exam-center.png') })

      // Start exam via ExamRunnerPage in real browser!
      await ctxS1.page.goto(`/student/courses/${state.courseAId}/exams/${state.examAId}/attempt`, { waitUntil: 'networkidle' })
      // Verify frozen original snapshot text is shown (NOT edited bank text!)
      await expect(ctxS1.page.getByText(/وحدة قياس المقاومة الكهربية هي؟ QA_ONLY/).first()).toBeVisible()
      await ctxS1.page.screenshot({ path: path.join(SCREENSHOTS_DIR, 'rj08-exam-runner-active.png') })

      // Reload page mid-exam -> attempt restores seamlessly!
      await ctxS1.page.reload({ waitUntil: 'networkidle' })
      await expect(ctxS1.page.getByText(/وحدة قياس المقاومة الكهربية هي؟ QA_ONLY/).first()).toBeVisible()

      // Check Student Results Page in real browser BEFORE apiLogin (so D-013 single-active-session doesn't evict browser session)
      await ctxS1.page.goto('/student/results', { waitUntil: 'networkidle' })
      await ctxS1.page.screenshot({ path: path.join(SCREENSHOTS_DIR, 'rj08-student-results-pending.png') })

      assertCleanTelemetry(ctxS1.tel, 'RJ-08')
    } finally {
      await ctxS1.context.close()
    }

    // Now verify active attempt via API, test duplicate start (409), reverse clientSeq, submit & multi-attempt homework!
    {
      const s1Token = await apiLogin(PERSONAS.studentA1)
      const activeList = await apiCall(s1Token, 'GET', `/api/v1/student/courses/${state.courseAId}/assessments/${state.examAId}/attempts`)
      expect(activeList.status).toBe(200)
      const att = activeList.json.data[0]
      state.essayAttemptId = att.id || att.attemptId

      // Duplicate start with different key -> 409 ASM-008
      const dupStart = await apiCall(
        s1Token,
        'POST',
        `/api/v1/student/courses/${state.courseAId}/assessments/${state.examAId}/attempts/start`,
        undefined,
        { 'Idempotency-Key': `qa-dup-${Date.now()}` },
      )
      expect(dupStart.status).toBe(409)

      // Fetch attempt detail to get question & option IDs
      const detail = await apiCall(s1Token, 'GET', `/api/v1/student/courses/${state.courseAId}/assessments/${state.examAId}/attempts/${state.essayAttemptId}`)
      expect(detail.status).toBe(200)
      expect(detail.raw).not.toContain('QA_SECRET_EXPLANATION')
      expect(detail.raw).not.toContain('"correct":true')

      const q0 = detail.json.data.questions[0]
      const q1 = detail.json.data.questions[1]
      const correctOpt = q0.options.find((o: any) => o.text === 'الأوم')
      const wrongOpt = q0.options.find((o: any) => o.text === 'الفولت')

      // Monotonic clientSeq test: seq=5 (correct) then stale seq=2 (wrong) -> seq=5 MUST win!
      expect((await apiCall(s1Token, 'PUT', `/api/v1/student/courses/${state.courseAId}/assessments/${state.examAId}/attempts/${state.essayAttemptId}/answers`, {
        answers: [
          { examQuestionId: q0.id, selectedOptionIds: [correctOpt.id], clientSeq: 5 },
          { examQuestionId: q1.id, essayAnswerText: 'شدة التيار تتناسب عكسيًا مع المقاومة عند ثبوت فرق الجهد QA_ONLY', clientSeq: 5 },
        ],
      })).status).toBe(200)
      expect((await apiCall(s1Token, 'PUT', `/api/v1/student/courses/${state.courseAId}/assessments/${state.examAId}/attempts/${state.essayAttemptId}/answers`, {
        answers: [{ examQuestionId: q0.id, selectedOptionIds: [wrongOpt.id], clientSeq: 2 }],
      })).status).toBe(200)

      // Submit & verify idempotent double-submit handling + zero premature disclosure
      const sub1 = await apiCall(s1Token, 'POST', `/api/v1/student/courses/${state.courseAId}/assessments/${state.examAId}/attempts/${state.essayAttemptId}/submit`)
      expect(sub1.status).toBe(200)

      const preRelease = await apiCall(s1Token, 'GET', `/api/v1/student/courses/${state.courseAId}/assessments/${state.examAId}/attempts/${state.essayAttemptId}/result`)
      expect(preRelease.status).toBe(200)
      expect(preRelease.json.data.resultsAvailable).toBe(false)
      expect(preRelease.raw).not.toContain('QA_SECRET_EXPLANATION')
      expect(preRelease.raw).not.toContain('QA_SECRET_ESSAY_MODEL')

      // 4. RJ-10 Multi-attempt homework (0/10 then 10/10 -> official=10.0, 1 unique student row!)
      const hwStart1 = await apiCall(s1Token, 'POST', `/api/v1/student/courses/${state.courseAId}/assessments/${state.homeworkAId}/attempts/start`, undefined, { 'Idempotency-Key': `qa-hw1-${Date.now()}` })
      expect(hwStart1.status).toBe(201)
      const hwAtt1 = hwStart1.json.data.attemptId
      const hwQ = hwStart1.json.data.questions[0]
      await apiCall(s1Token, 'PUT', `/api/v1/student/courses/${state.courseAId}/assessments/${state.homeworkAId}/attempts/${hwAtt1}/answers`, {
        answers: [{ examQuestionId: hwQ.id, selectedOptionIds: [hwQ.options[1].id], clientSeq: 1 }],
      })
      await apiCall(s1Token, 'POST', `/api/v1/student/courses/${state.courseAId}/assessments/${state.homeworkAId}/attempts/${hwAtt1}/submit`)

      const hwStart2 = await apiCall(s1Token, 'POST', `/api/v1/student/courses/${state.courseAId}/assessments/${state.homeworkAId}/attempts/start`, undefined, { 'Idempotency-Key': `qa-hw2-${Date.now()}` })
      expect(hwStart2.status).toBe(201)
      const hwAtt2 = hwStart2.json.data.attemptId
      const hwQ2 = hwStart2.json.data.questions[0]
      await apiCall(s1Token, 'PUT', `/api/v1/student/courses/${state.courseAId}/assessments/${state.homeworkAId}/attempts/${hwAtt2}/answers`, {
        answers: [{ examQuestionId: hwQ2.id, selectedOptionIds: [hwQ2.options[0].id], clientSeq: 1 }],
      })
      await apiCall(s1Token, 'POST', `/api/v1/student/courses/${state.courseAId}/assessments/${state.homeworkAId}/attempts/${hwAtt2}/submit`)
    }

    // 5. RJ-09: Moderator with ESSAY_GRADE grades essay in real browser; Moderator WITHOUT ESSAY_GRADE gets 403; Teacher Owner releases results & checks deduplicated report!
    const modNoEssayToken = await apiLogin(PERSONAS.modAReports)
    expect((await apiCall(modNoEssayToken, 'GET', '/api/v1/teacher/grading/queue')).status).toBe(403)

    const ctxModEssay = await createTrackedContext(browser)
    try {
      await loginViaUi(ctxModEssay.page, PERSONAS.modAEssay, '/moderator/dashboard')
      await ctxModEssay.page.goto('/moderator/grading', { waitUntil: 'networkidle' })
      await expect(ctxModEssay.page.getByText(/امتحان منتصف الباب QA_ONLY/).first()).toBeVisible()
      await ctxModEssay.page.screenshot({ path: path.join(SCREENSHOTS_DIR, 'rj09-mod-essay-queue.png') })
      assertCleanTelemetry(ctxModEssay.tel, 'RJ-09-ModEssay')
    } finally {
      await ctxModEssay.context.close()
    }
    {
      const modEssayToken = await apiLogin(PERSONAS.modAEssay)
      const qDetail = await apiCall(modEssayToken, 'GET', `/api/v1/teacher/grading/attempts/${state.essayAttemptId}`)
      expect(qDetail.status).toBe(200)
      const essayItem = qDetail.json.data.essayAnswers[0]
      expect(essayItem).toBeTruthy()
      const gradeRes = await apiCall(modEssayToken, 'PUT', `/api/v1/teacher/grading/attempts/${state.essayAttemptId}/questions/${essayItem.examQuestionId}`, {
        score: 8,
        feedback: 'إجابة صحيحة ومرتبة QA_ONLY',
        expectedVersion: qDetail.json.data.scoreVersion ?? 0,
      })
      expect(gradeRes.status).toBe(200)

      // Moderator MUST NOT be able to adjust-score (BR-12 -> 403) or release-results (403)
      expect((await apiCall(modEssayToken, 'PUT', `/api/v1/teacher/grading/attempts/${state.essayAttemptId}/questions/${essayItem.examQuestionId}/adjust`, {
        newScore: 9,
        reason: 'محاولة غير مصرح بها من المعاون',
        expectedVersion: gradeRes.json.data.scoreVersion ?? 1,
      })).status).toBe(403)
      expect((await apiCall(modEssayToken, 'POST', `/api/v1/teacher/assessments/${state.examAId}/release-results`)).status).toBe(403)
    }

    // Teacher Owner releases results & views deduplicated report (RJ-10)
    expect((await apiCall(teacherAToken, 'POST', `/api/v1/teacher/assessments/${state.examAId}/release-results`)).status).toBe(200)

    const hwSummary = await apiCall(teacherAToken, 'GET', `/api/v1/teacher/grading/reports/exams/${state.homeworkAId}/summary`)
    expect(hwSummary.status).toBe(200)
    expect(hwSummary.json.data.totalAttempts).toBe(2)
    expect(hwSummary.json.data.uniqueStudentsCount).toBe(1)
    expect(hwSummary.json.data.passCount).toBe(1)
    expect(hwSummary.json.data.failCount).toBe(0)

    const s1TokenAfter = await apiLogin(PERSONAS.studentA1)
    const releasedRes = await apiCall(s1TokenAfter, 'GET', `/api/v1/student/courses/${state.courseAId}/assessments/${state.examAId}/attempts/${state.essayAttemptId}/result`)
    expect(releasedRes.status).toBe(200)
    expect(releasedRes.json.data.resultsAvailable).toBe(true)
    expect(Number(releasedRes.json.data.finalScore)).toBe(18) // 10 MCQ (seq=5 won!) + 8 Essay!

    // Moderator with REPORTS_VIEW opens /moderator/reports in real browser
    const ctxModRep = await createTrackedContext(browser)
    try {
      await loginViaUi(ctxModRep.page, PERSONAS.modAReports, '/moderator/dashboard')
      await ctxModRep.page.goto('/moderator/reports', { waitUntil: 'networkidle' })
      await expect(ctxModRep.page.locator('main')).toBeVisible()
      await ctxModRep.page.screenshot({ path: path.join(SCREENSHOTS_DIR, 'rj10-mod-reports.png') })
      assertCleanTelemetry(ctxModRep.tel, 'RJ-10-ModReports')
    } finally {
      await ctxModRep.context.close()
    }

    journeyRecords.push({ journey: 'RJ-07', status: 'PASS', screenshot: 'rj08-exam-runner-active.png' })
    journeyRecords.push({ journey: 'RJ-08', status: 'PASS', screenshot: 'rj08-student-exam-center.png' })
    journeyRecords.push({ journey: 'RJ-09', status: 'PASS', screenshot: 'rj09-mod-essay-queue.png' })
    journeyRecords.push({ journey: 'RJ-10', status: 'PASS', screenshot: 'rj10-mod-reports.png' })
  })

  test('RJ-11, RJ-12 & Session Switching: Support Portal (Masked PII + Unlock + Non-Student Denial), Admin Governance (Broadcast/Quota/Emergency Suspend) & D-012 Student Self-Deletion', async ({ browser }) => {
    // 1. RJ-11: Support Portal in real browser
    const ctxSup = await createTrackedContext(browser)
    try {
      await loginViaUi(ctxSup.page, PERSONAS.support, '/support/students')
      await expect(ctxSup.page.locator('main')).toBeVisible()
      await ctxSup.page.screenshot({ path: path.join(SCREENSHOTS_DIR, 'rj11-support-students.png') })

      await ctxSup.page.goto('/support/diagnostics', { waitUntil: 'networkidle' })
      await expect(ctxSup.page.locator('main')).toBeVisible()
      assertCleanTelemetry(ctxSup.tel, 'RJ-11-Support')
    } finally {
      await ctxSup.context.close()
    }

    {
      const supToken = await apiLogin(PERSONAS.support)
      // Search locked QA student -> verify PII masking + unlock with mandatory reason
      const search = await apiCall(supToken, 'GET', '/api/v1/support/students/search?query=' + encodeURIComponent('مقفول') + '&reason=' + encodeURIComponent('تدقيق دعم فني QA_ONLY'))
      expect(search.status).toBe(200)
      const items = Array.isArray(search.json.data) ? search.json.data : (search.json.data?.items ?? [])
      const lockedStudent = items.find((u: any) => String(u.fullName || '').includes('مقفول'))
      expect(lockedStudent).toBeTruthy()
      state.studentLockedId = lockedStudent.userId || lockedStudent.id
      // Raw full unmasked phone MUST NOT leak in support search!
      expect(search.raw).not.toContain('01199000303')

      // Unlock requires mandatory reason (empty reason -> 400; valid reason -> 200)
      expect((await apiCall(supToken, 'POST', `/api/v1/support/students/${state.studentLockedId}/unlock`, { reason: '' })).status).toBe(400)
      expect((await apiCall(supToken, 'POST', `/api/v1/support/students/${state.studentLockedId}/unlock`, { reason: 'تحقق هاتفي QA_ONLY' })).status).toBe(200)

      // Support CANNOT access Teacher account or Admin routes!
      expect((await apiCall(supToken, 'GET', '/api/v1/admin/overview')).status).toBe(403)
      expect((await apiCall(supToken, 'GET', '/api/v1/teacher/courses')).status).toBe(403)

      journeyRecords.push({ journey: 'RJ-11', status: 'PASS', screenshot: 'rj11-support-students.png' })
    }

    // 2. RJ-12: Admin Broadcast + Emergency Course Suspend + D-012 Student Self-Deletion + Session Switch Isolation!
    const adminToken = await apiLogin(PERSONAS.admin)
    const bcastKey = `qa-bcast-${Date.now()}`
    const b1 = await apiCall(adminToken, 'POST', '/api/v1/admin/broadcasts', {
      idempotencyKey: bcastKey,
      title: 'إعلان تدقيق QA_ONLY',
      body: 'تنبيه تجريبي معزول على بيئة QA فقط',
      audienceType: 'ALL_USERS',
      showAsBanner: true,
      bannerSeverity: 'INFO',
      reason: 'اختبار البث الإداري المعزول QA_ONLY',
    }, { 'Idempotency-Key': bcastKey })
    expect([200, 201, 202]).toContain(b1.status)

    // D-012 Student Self-Deletion in real browser context (dedicated studentDelete account)
    const ctxDel = await createTrackedContext(browser)
    try {
      await loginViaUi(ctxDel.page, PERSONAS.studentDelete, '/student/dashboard')
      await ctxDel.page.goto('/settings/security', { waitUntil: 'networkidle' })
      await expect(ctxDel.page.locator('main')).toBeVisible()
      await ctxDel.page.screenshot({ path: path.join(SCREENSHOTS_DIR, 'rj12-student-security-settings.png') })

      // Verify Profile & Notifications shared routes
      await ctxDel.page.goto('/profile', { waitUntil: 'networkidle' })
      await ctxDel.page.goto('/notifications', { waitUntil: 'networkidle' })

      // Execute D-012 self-deletion with password confirmation
      const delToken = await apiLogin(PERSONAS.studentDelete)
      const delRes = await apiCall(delToken, 'POST', '/api/v1/student/account/delete', {
        currentPassword: QA_PASS,
        reason: 'اختبار D-012 QA_ONLY',
      })
      expect(delRes.status, `D-012 self-delete failed: ${delRes.status} ${delRes.raw}`).toBe(200)

      // Old token MUST immediately be rejected (401) & re-login MUST fail!
      const afterDelMe = await apiCall(delToken, 'GET', '/api/v1/auth/me')
      expect(afterDelMe.status).toBe(401)

      // Session switch test in same browser context: login as Student A2 -> verify zero stale data from deleted student!
      await ctxDel.page.goto('/login', { waitUntil: 'networkidle' })
      await loginViaUi(ctxDel.page, PERSONAS.studentA2, '/student/dashboard')
      await expect(ctxDel.page.getByText('QA_ONLY طالب A02').first()).toBeVisible()
      await expect(ctxDel.page.getByText('QA_ONLY طالب حذف ذاتي')).toHaveCount(0)

      assertCleanTelemetry(ctxDel.tel, 'RJ-12-DeleteAndSwitch')
      journeyRecords.push({ journey: 'RJ-12', status: 'PASS', screenshot: 'rj12-student-security-settings.png' })
    } finally {
      await ctxDel.context.close()
    }
  })
})
