import { useState } from 'react'
import { fireEvent, render, screen } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { describe, expect, it, vi } from 'vitest'
import {
  DeviceBlockedPage,
  ForbiddenPage,
  NotFoundPage,
  ServerErrorPage,
} from '@/components/feedback/SaidiErrorScreens'
import { Modal, OtpInput, PublishBadge, ResponsiveDataView } from '@/components/ui'
import { AuthProvider, RequireRole } from '@/auth/AuthContext'

describe('FE-002 Design System, Mobile-First Primitives & Custom Saidi Error Screens', () => {
  it('renders accessible Modal and closes when Escape is pressed', () => {
    const onClose = vi.fn()
    render(
      <Modal open onClose={onClose} title="تأكيد الاشتراك">
        <p>محتوى النافذة التجريبي</p>
      </Modal>,
    )

    const dialog = screen.getByRole('dialog', { name: 'تأكيد الاشتراك' })
    expect(dialog).toBeInTheDocument()
    expect(document.body.style.overflow).toBe('hidden')

    fireEvent.keyDown(window, { key: 'Escape' })
    expect(onClose).toHaveBeenCalledTimes(1)
  })

  it('normalizes pasted Arabic-Indic OTP digits into 6 clean ASCII digits', () => {
    function OtpHarness() {
      const [code, setCode] = useState('')
      return (
        <div>
          <OtpInput value={code} onChange={setCode} />
          <output data-testid="otp-val">{code}</output>
        </div>
      )
    }

    render(<OtpHarness />)
    const firstBox = screen.getByLabelText('الرقم 1 من رمز التحقق')
    fireEvent.paste(firstBox, {
      clipboardData: { getData: () => '٩٨٧٦٥٤' },
    })
    expect(screen.getByTestId('otp-val')).toHaveTextContent('987654')
  })

  it('renders ResponsiveDataView mobile cards and desktop table columns together plus APPROVED PublishBadge', () => {
    const rows = [{ id: '1', name: 'فيزياء الكهربية', status: 'APPROVED' as const }]

    render(
      <ResponsiveDataView
        items={rows}
        keyExtractor={(r) => r.id}
        columns={[
          { key: 'name', header: 'المقرر', render: (r) => r.name },
          { key: 'status', header: 'الحالة', render: (r) => <PublishBadge status={r.status} /> },
        ]}
        renderMobileCard={(r) => <div data-testid="mobile-card">{r.name}</div>}
      />,
    )

    expect(screen.getByTestId('mobile-card')).toHaveTextContent('فيزياء الكهربية')
    expect(screen.getByText('معتمد وجاهز للنشر')).toBeInTheDocument()
  })

  it('renders custom Upper Egyptian heritage error screens (403, 404, SEC-008, 500 with Correlation ID)', () => {
    globalThis.fetch = vi.fn(async () => new Response('', { status: 401 }))

    render(
      <MemoryRouter initialEntries={['/forbidden']}>
        <AuthProvider>
          <Routes>
            <Route path="/forbidden" element={<ForbiddenPage />} />
          </Routes>
        </AuthProvider>
      </MemoryRouter>,
    )

    expect(screen.getByText(/رايح فين يا ولد/)).toBeInTheDocument()

    const { unmount } = render(
      <MemoryRouter>
        <AuthProvider>
          <NotFoundPage />
          <DeviceBlockedPage />
          <ServerErrorPage correlationId="corr-saidi-2026" />
        </AuthProvider>
      </MemoryRouter>,
    )

    expect(screen.getByText(/يا ولد العم/)).toBeInTheDocument()
    expect(screen.getByText(/SEC-008/)).toBeInTheDocument()
    expect(screen.getByText('corr-saidi-2026')).toBeInTheDocument()
    unmount()
  })

  it('redirects unauthenticated access on RequireRole-protected routes to /login («باب الدار»)', async () => {
    globalThis.fetch = vi.fn(async () => new Response('', { status: 401 }))

    render(
      <MemoryRouter initialEntries={['/admin/dashboard']}>
        <AuthProvider>
          <Routes>
            <Route path="/login" element={<div>شاشة باب الدار</div>} />
            <Route path="/admin/*" element={<RequireRole allow={['SUPER_ADMIN']} />} />
          </Routes>
        </AuthProvider>
      </MemoryRouter>,
    )

    expect(await screen.findByText('شاشة باب الدار')).toBeInTheDocument()
  })
})
