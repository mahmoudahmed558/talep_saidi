import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { useState } from 'react'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { ApiClientError, getArabicErrorMessage } from '@/api/http'
import { ARABIC_ERROR_MESSAGES, FIELD_LABELS_AR } from '@/api/error-messages'
import { SUPPORT_CONTACT } from '@/api/config'
import { EXAM_RESULT_POLICIES, EXAM_RESULT_POLICY_LABELS } from '@/api/student-learning-api'
import { Drawer, Input, Modal } from '@/components/ui'

const REPO_ROOT = resolve(process.cwd(), '..')

function readRepoFile(relative: string): string {
  return readFileSync(resolve(REPO_ROOT, relative), 'utf8')
}

describe('Repair Wave 02 — ISS-11.5 error dictionary contract', () => {
  it('covers EVERY code declared in backend ErrorCode.java with an Arabic message', () => {
    const source = readRepoFile('src/main/java/com/elsaidi/TalebSaidi/common/exception/ErrorCode.java')
    const codes = Array.from(new Set(Array.from(source.matchAll(/\("([A-Z]{3}-\d{3})"/g)).map((m) => m[1])))
    expect(codes.length).toBeGreaterThan(80)

    const missing = codes.filter((c) => !ARABIC_ERROR_MESSAGES[c])
    expect(missing).toEqual([])
    for (const code of codes) {
      expect(ARABIC_ERROR_MESSAGES[code]).toMatch(/[\u0600-\u06FF]/)
    }
  })

  it('translates GEN-002 fieldErrors into Arabic field names without leaking English internals', () => {
    const err = new ApiClientError(400, {
      code: 'GEN-002',
      message: 'Validation failed for request parameters',
      fieldErrors: { title: 'Course title must not be blank', 'items[0].priceMinor': 'priceMinor cannot be negative' },
    })
    const msg = getArabicErrorMessage(err)
    expect(msg).toContain('«العنوان»')
    expect(msg).toContain('«السعر»')
    expect(msg).not.toMatch(/[A-Za-z]{4,}/)
    expect(FIELD_LABELS_AR.slug).toBeTruthy()
  })

  it('shows an Arabic message for a duplicate course slug (CAT-002) and never the raw English text', () => {
    const err = new ApiClientError(409, { code: 'CAT-002', message: 'Course slug is already in use within this teacher space' })
    expect(getArabicErrorMessage(err)).toMatch(/[\u0600-\u06FF]/)
    expect(getArabicErrorMessage(err)).not.toContain('Course slug')
  })

  it('never leaks raw English or SQL internals on an unknown future error code', () => {
    const err = new ApiClientError(400, {
      code: 'NEW-999',
      message: 'org.postgresql.util.PSQLException: SELECT * FROM courses failed',
    })
    const msg = getArabicErrorMessage(err)
    expect(msg).toMatch(/[\u0600-\u06FF]/)
    expect(msg).not.toContain('PSQLException')
    expect(msg).not.toContain('SELECT')
  })
})

describe('Repair Wave 02 — ISS-07A-1 ExamResultPolicy contract', () => {
  it('frontend literals exactly equal backend ExamResultPolicy enum constants', () => {
    const source = readRepoFile('src/main/java/com/elsaidi/TalebSaidi/assessment/domain/ExamResultPolicy.java')
    const body = /public enum ExamResultPolicy \{([\s\S]*?);/.exec(source)?.[1] ?? ''
    const backend = Array.from(body.matchAll(/^\s*([A-Z_]+)\s*,?\s*$/gm)).map((m) => m[1])
    expect([...EXAM_RESULT_POLICIES].sort()).toEqual([...backend].sort())
    for (const p of EXAM_RESULT_POLICIES) {
      expect(EXAM_RESULT_POLICY_LABELS[p]).toMatch(/[\u0600-\u06FF]/)
    }
  })
})

describe('Repair Wave 02 — ISS-02 unified contact details', () => {
  it('exposes the official phone, WhatsApp and email from a single constant', () => {
    expect(SUPPORT_CONTACT.phone).toBe('01146928851')
    expect(SUPPORT_CONTACT.phoneHref).toBe('tel:01146928851')
    expect(SUPPORT_CONTACT.whatsappUrl).toBe('https://wa.me/201146928851')
    expect(SUPPORT_CONTACT.email).toBe('mahmoudaahmedo404@gmail.com')
    expect(SUPPORT_CONTACT.emailHref).toBe('mailto:mahmoudaahmedo404@gmail.com')
  })

  it('leaves no legacy contact values in sources, env example, or public legal docs', () => {
    const files = [
      'frontend/src/api/config.ts',
      'frontend/.env.example',
      'frontend/src/layouts/Layouts.tsx',
      'frontend/src/components/feedback/SaidiErrorScreens.tsx',
      'docs/release/PRIVACY_AND_TERMS_AR.md',
    ]
    for (const f of files) {
      const text = readRepoFile(f)
      expect(text, f).not.toContain('123 456 7890')
      expect(text, f).not.toContain('info@saidi-student.com')
      expect(text, f).not.toContain('support@talebsaidi.edu.eg')
    }
    expect(readRepoFile('docs/release/PRIVACY_AND_TERMS_AR.md')).toContain('mahmoudaahmedo404@gmail.com')
  })
})

/** Parent re-renders on every keystroke AND passes a brand-new onClose each render (the original bug trigger). */
function TypingHarness() {
  const [text, setText] = useState('')
  const [notes, setNotes] = useState('')
  return (
    <Modal open onClose={() => setText('closed')} title="إنشاء مقرر دراسي جديد">
      <Input label="عنوان المقرر" value={text} onChange={(e) => setText(e.target.value)} />
      <textarea aria-label="وصف المقرر" value={notes} onChange={(e) => setNotes(e.target.value)} />
    </Modal>
  )
}

describe('Repair Wave 02 — ISS-03 Modal/Drawer focus lifecycle', () => {
  it('keeps focus on the typed field (never jumps to the X button) during continuous typing', async () => {
    const user = userEvent.setup()
    render(<TypingHarness />)

    const input = screen.getByLabelText('عنوان المقرر')
    await waitFor(() => expect(input).toHaveFocus())

    await user.type(input, 'فيزياء الكهربية')
    expect(input).toHaveFocus()
    expect(input).toHaveValue('فيزياء الكهربية')
    expect(screen.getByRole('button', { name: 'إغلاق النافذة' })).not.toHaveFocus()

    const textarea = screen.getByLabelText('وصف المقرر')
    await user.click(textarea)
    await user.type(textarea, 'شرح')
    expect(textarea).toHaveFocus()
  })

  it('honors data-autofocus, closes on Escape, and restores focus to the opener', async () => {
    const user = userEvent.setup()
    function Opener() {
      const [open, setOpen] = useState(false)
      return (
        <div>
          <button type="button" onClick={() => setOpen(true)}>
            فتح النافذة
          </button>
          <Modal open={open} onClose={() => setOpen(false)} title="نافذة اختبار">
            <button type="button">زر أول</button>
            <button type="button" data-autofocus>
              الزر المفضل
            </button>
          </Modal>
        </div>
      )
    }
    render(<Opener />)
    const opener = screen.getByRole('button', { name: 'فتح النافذة' })
    await user.click(opener)
    await waitFor(() => expect(screen.getByRole('button', { name: 'الزر المفضل' })).toHaveFocus())

    await user.keyboard('{Escape}')
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    expect(opener).toHaveFocus()
  })

  it('traps Tab and Shift+Tab inside the dialog', async () => {
    const user = userEvent.setup()
    render(
      <Modal open onClose={() => {}} title="فخ التركيز">
        <button type="button">أ</button>
        <button type="button">ب</button>
      </Modal>,
    )
    const b = screen.getByRole('button', { name: 'ب' })
    b.focus()
    await user.tab()
    expect(screen.getByRole('button', { name: 'إغلاق النافذة' })).toHaveFocus()
    await user.tab({ shift: true })
    expect(b).toHaveFocus()
  })

  it('closes only the top-most dialog on Escape when dialogs are nested', async () => {
    const user = userEvent.setup()
    let closedOuter = 0
    let closedInner = 0
    render(
      <>
        <Modal open onClose={() => (closedOuter += 1)} title="الخارجية">
          <p>outer</p>
        </Modal>
        <Modal open onClose={() => (closedInner += 1)} title="الداخلية">
          <p>inner</p>
        </Modal>
      </>,
    )
    await user.keyboard('{Escape}')
    expect(closedInner).toBe(1)
    expect(closedOuter).toBe(0)
  })

  it('Drawer keeps a stable lifecycle and closes on Escape', async () => {
    const user = userEvent.setup()
    let closed = 0
    render(
      <Drawer open onClose={() => (closed += 1)} title="القائمة">
        <button type="button">رابط</button>
      </Drawer>,
    )
    await waitFor(() => expect(screen.getByRole('button', { name: 'رابط' })).toHaveFocus())
    await user.keyboard('{Escape}')
    expect(closed).toBe(1)
  })
})
