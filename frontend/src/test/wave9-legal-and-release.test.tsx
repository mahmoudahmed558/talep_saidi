import { describe, expect, it } from 'vitest'
import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { LegalPolicyPage } from '@/pages/public/LegalPolicyPage'

describe('Wave 9 — Legal Privacy & Terms Readiness (REL-001 / Law 151 of 2020)', () => {
  it('renders Arabic Privacy Policy, Guardian Consent notice, D-012 self-deletion right, and Fair-Use rules', () => {
    render(
      <MemoryRouter initialEntries={['/privacy']}>
        <LegalPolicyPage />
      </MemoryRouter>,
    )

    expect(
      screen.getByRole('heading', { name: /سياسة الخصوصية وشروط الاستخدام — منصة طالب صعيدي/i }),
    ).toBeInTheDocument()
    expect(screen.getByText(/قانون حماية البيانات الشخصية المصري رقم ١٥١ لسنة ٢٠٢٠/i)).toBeInTheDocument()
    expect(screen.getByText(/إقرار ولي الأمر لطلاب الثانوية/i)).toBeInTheDocument()
    expect(screen.getByText(/حق الحذف الذاتي الفوري \(D-012\)/i)).toBeInTheDocument()
    expect(screen.getByText(/وحدة الحساب والجهاز \(BR-04\)/i)).toBeInTheDocument()
  })
})
