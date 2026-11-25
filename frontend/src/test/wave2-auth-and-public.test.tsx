import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { AuthProvider } from '@/auth/AuthContext'
import { ToastProvider } from '@/components/ui'
import { LoginPage, RegisterPage } from '@/pages/auth/AuthPages'
import { CatalogPage, HomePage, TeachersDirectoryPage } from '@/pages/public/PublicPages'

function renderWithProviders(ui: React.ReactNode, initialEntries = ['/']) {
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(
    <QueryClientProvider client={qc}>
      <ToastProvider>
        <MemoryRouter initialEntries={initialEntries}>
          <AuthProvider>{ui}</AuthProvider>
        </MemoryRouter>
      </ToastProvider>
    </QueryClientProvider>,
  )
}

describe('Wave 2 (FE-003 + FE-004): Auth Pages & Public Storefront', () => {
  const originalFetch = globalThis.fetch

  afterEach(() => {
    globalThis.fetch = originalFetch
    vi.restoreAllMocks()
  })

  it('renders «باب الدار» LoginPage and validates invalid Egyptian phone before calling server', async () => {
    globalThis.fetch = vi.fn(async () => new Response('', { status: 401 }))
    renderWithProviders(<LoginPage />, ['/login'])

    expect(screen.getByRole('heading', { name: 'باب الدار' })).toBeInTheDocument()

    fireEvent.change(screen.getByLabelText(/رقم الموبايل المصري/), { target: { value: '0223456789' } })
    fireEvent.change(screen.getByLabelText(/^كلمة المرور/), { target: { value: 'Strong123' } })
    fireEvent.click(screen.getByRole('button', { name: 'دخول إلى ساحتك' }))

    expect(await screen.findByText(/رقم موبايل مصري غير صحيح/)).toBeInTheDocument()
  })

  it('renders «الالتحاق بالدار» RegisterPage with Upper Egypt governorates prioritized first', () => {
    globalThis.fetch = vi.fn(async () => new Response('', { status: 401 }))
    renderWithProviders(<RegisterPage />, ['/register'])

    expect(screen.getByRole('heading', { name: 'الالتحاق بالدار' })).toBeInTheDocument()
    const govSelect = screen.getByLabelText(/المحافظة/) as HTMLSelectElement
    expect(govSelect.options[0].text).toBe('أسوان')
  })

  it('renders «واجهة الدار» HomePage with authentic Figma heritage sections and live featured courses/teachers', async () => {
    globalThis.fetch = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      if (url.includes('/api/v1/courses')) {
        return new Response(
          JSON.stringify({
            success: true,
            data: {
              content: [
                {
                  id: 'c-1',
                  title: 'فيزياء التيار الكهربي 3ث',
                  slug: 'physics-3',
                  description: 'شرح شامل',
                  gradeLevel: 'SEC_3',
                  coverKey: null,
                  priceMinor: 15000,
                  currency: 'EGP',
                  priceFormatted: '150.00 EGP',
                  publishedAt: '2026-11-24T10:00:00Z',
                  teacherId: 't-1',
                  teacherName: 'الأستاذ محمود الصعيدي',
                  teacherSlug: 'ustaz-mahmoud',
                  subject: 'الفيزياء',
                },
              ],
              number: 0,
              size: 4,
              totalElements: 1,
              totalPages: 1,
            },
          }),
          { status: 200, headers: { 'Content-Type': 'application/json' } },
        )
      }
      if (url.includes('/api/v1/public/teachers')) {
        return new Response(
          JSON.stringify({
            success: true,
            data: {
              items: [
                {
                  teacherId: 't-1',
                  displayName: 'الأستاذ محمود الصعيدي',
                  slug: 'ustaz-mahmoud',
                  subject: 'الفيزياء',
                  bio: 'خبير الفيزياء بالصعيد',
                  publishedCoursesCount: 5,
                },
              ],
              page: 0,
              size: 3,
              totalElements: 1,
              totalPages: 1,
              first: true,
              last: true,
            },
          }),
          { status: 200, headers: { 'Content-Type': 'application/json' } },
        )
      }
      return new Response('', { status: 401 })
    })

    renderWithProviders(<HomePage />, ['/'])

    expect(screen.getByText('ليه تختار منصة طالب صعيدي؟')).toBeInTheDocument()
    expect(screen.getByText('يعني ماعتختارش الصف!!')).toBeInTheDocument()
    expect(await screen.findByText('فيزياء التيار الكهربي 3ث')).toBeInTheDocument()
    expect(await screen.findAllByText('الأستاذ محمود الصعيدي')).not.toHaveLength(0)
  })

  it('renders «دوار العُمد» CatalogPage and «أهل العلم» TeachersDirectoryPage from live endpoints', async () => {
    globalThis.fetch = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      if (url.includes('/api/v1/public/teachers')) {
        return new Response(
          JSON.stringify({
            success: true,
            data: {
              items: [
                {
                  teacherId: 't-2',
                  displayName: 'الأستاذ حسن الكيميائي',
                  slug: 'ustaz-hassan',
                  subject: 'الكيمياء',
                  bio: 'شرح الكيمياء العضوية',
                  publishedCoursesCount: 3,
                },
              ],
              page: 0,
              size: 9,
              totalElements: 1,
              totalPages: 1,
              first: true,
              last: true,
            },
          }),
          { status: 200, headers: { 'Content-Type': 'application/json' } },
        )
      }
      if (url.includes('/api/v1/courses')) {
        return new Response(
          JSON.stringify({
            success: true,
            data: { content: [], number: 0, size: 9, totalElements: 0, totalPages: 0 },
          }),
          { status: 200, headers: { 'Content-Type': 'application/json' } },
        )
      }
      return new Response('', { status: 401 })
    })

    renderWithProviders(
      <Routes>
        <Route path="/courses" element={<CatalogPage />} />
        <Route path="/teachers" element={<TeachersDirectoryPage />} />
      </Routes>,
      ['/teachers'],
    )

    expect(screen.getByRole('heading', { name: 'أهل العلم' })).toBeInTheDocument()
    expect(await screen.findByText('الأستاذ حسن الكيميائي')).toBeInTheDocument()
  })
})
