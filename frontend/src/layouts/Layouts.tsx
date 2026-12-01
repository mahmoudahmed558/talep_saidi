import React, { useEffect, useState } from 'react'
import { Link, NavLink, Outlet, useNavigate } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import {
  Activity,
  Award,
  Bell,
  BookOpen,
  CheckSquare,
  ClipboardList,
  FileCheck2,
  FileQuestion,
  FolderKanban,
  GraduationCap,
  HelpCircle,
  Home,
  KeyRound,
  LayoutDashboard,
  LogOut,
  Megaphone,
  Menu,
  MoreHorizontal,
  Search,
  Settings,
  Shield,
  ShieldAlert,
  Ticket,
  UserCheck,
  UserCog,
  Users,
  Video,
  WifiOff,
  Wrench,
  X,
} from 'lucide-react'
import { publicBannersApi } from '@/api/admin-support-api'
import { SUPPORT_CONTACT } from '@/api/config'
import { notificationsApi } from '@/api/notifications-api'
import { roleHomePath, useAuth } from '@/auth/AuthContext'
import { PwaInstallPrompt } from '@/components/pwa/PwaInstallPrompt'
import { Badge, Button, Drawer } from '@/components/ui'
import { SAIDI_DICTIONARY } from '@/constants/saidi-dictionary'
import { cn, formatNumber } from '@/lib/format'
import { canRoleManageAvatar, resolveMediaUrl } from '@/lib/media'

function NotificationBellLink({ tone = 'light' }: { tone?: 'light' | 'dark' }) {
  const { user } = useAuth()
  const unreadQ = useQuery({
    queryKey: ['notifications-unread-count'],
    queryFn: notificationsApi.getUnreadCount,
    enabled: Boolean(user),
    staleTime: 30_000,
  })

  const count = unreadQ.data?.unreadCount ?? 0
  const label =
    count > 0
      ? `${SAIDI_DICTIONARY.student.notifications.title} (${formatNumber(count)} غير مقروء)`
      : SAIDI_DICTIONARY.student.notifications.title

  return (
    <Link
      to="/notifications"
      aria-label={label}
      className={cn(
        'relative min-h-10 min-w-10 grid place-items-center rounded-xl transition-colors',
        tone === 'dark'
          ? 'text-[#fffaec]/90 hover:bg-white/10 hover:text-white'
          : 'text-[var(--color-navy)] hover:bg-[var(--color-parchment)]',
      )}
    >
      <Bell className="size-5" />
      {count > 0 && (
        <span
          data-testid="unread-bell-badge"
          className="absolute -top-0.5 -end-0.5 min-w-5 h-5 rounded-full bg-[var(--color-danger)] px-1 text-[10px] font-extrabold text-white grid place-items-center shadow-xs"
        >
          {count > 99 ? '+٩٩' : formatNumber(count)}
        </span>
      )}
    </Link>
  )
}

export function SystemNetworkBanner() {
  const [online, setOnline] = useState(() => (typeof navigator !== 'undefined' ? navigator.onLine : true))

  useEffect(() => {
    const handleOnline = () => setOnline(true)
    const handleOffline = () => setOnline(false)
    window.addEventListener('online', handleOnline)
    window.addEventListener('offline', handleOffline)
    return () => {
      window.removeEventListener('online', handleOnline)
      window.removeEventListener('offline', handleOffline)
    }
  }, [])

  if (online) return null

  return (
    <div
      role="alert"
      className="bg-[var(--color-danger)] text-white px-3 py-2 text-xs sm:text-sm font-bold flex flex-wrap items-center justify-center gap-2 text-center"
    >
      <WifiOff className="size-4 shrink-0" aria-hidden />
      <span>الشبكة ريّحت شوية — لو كنت جوه لجنة امتحان، إجاباتك محفوظة على جهازك وهتتبعت أول ما الشبكة ترجع.</span>
      <Link to="/offline" className="underline underline-offset-4 font-extrabold">
        التفاصيل
      </Link>
    </div>
  )
}

export function PublicSystemBannersStrip() {
  const [dismissedIds, setDismissedIds] = useState<string[]>([])
  const bannersQ = useQuery({
    queryKey: ['public-system-banners'],
    queryFn: async () => {
      try {
        return await publicBannersApi.listActiveBanners()
      } catch {
        return []
      }
    },
    staleTime: 60_000,
    retry: false,
  })

  const list = Array.isArray(bannersQ.data) ? bannersQ.data : []
  const visible = list.filter((b) => !dismissedIds.includes(b.id))
  if (visible.length === 0) return null

  return (
    <div className="space-y-px" aria-label="إعلانات ولافتات المنصة">
      {visible.map((banner) => {
        const toneClass =
          banner.severity === 'CRITICAL'
            ? 'bg-[var(--color-danger)] text-white'
            : banner.severity === 'WARNING'
              ? 'bg-amber-600 text-white'
              : 'bg-[var(--color-royal)] text-[#fffaec]'
        return (
          <div
            key={banner.id}
            role="status"
            className={cn(
              'px-3.5 py-2 text-xs sm:text-sm font-bold flex items-center justify-between gap-3',
              toneClass,
            )}
          >
            <div className="flex items-center gap-2 min-w-0">
              <Megaphone className="size-4 shrink-0" aria-hidden />
              <span className="truncate">
                <strong>{banner.title}:</strong> {banner.body}
              </span>
            </div>
            <button
              type="button"
              onClick={() => setDismissedIds((ids) => [...ids, banner.id])}
              aria-label="إخفاء اللافتة"
              className="rounded-lg p-1 hover:bg-white/15 shrink-0"
            >
              <X className="size-4" />
            </button>
          </div>
        )
      })}
    </div>
  )
}

/* ==================== 1. PUBLIC STOREFRONT LAYOUT (1:1 Figma + Mobile-First) ==================== */
export function PublicLayout() {
  const { user, logout } = useAuth()
  const navigate = useNavigate()
  const [query, setQuery] = useState('')
  const [mobileMenuOpen, setMobileMenuOpen] = useState(false)

  const handleSearch = (e: React.FormEvent) => {
    e.preventDefault()
    const trimmed = query.trim()
    navigate(`/courses${trimmed ? `?q=${encodeURIComponent(trimmed)}` : ''}`)
    setMobileMenuOpen(false)
  }

  return (
    <div className="min-h-dvh flex flex-col bg-[var(--color-bg)] text-[var(--color-ink)]">
      <SystemNetworkBanner />
      <PublicSystemBannersStrip />
      <PwaInstallPrompt />

      <header className="sticky top-0 z-30 bg-[var(--color-navy)] text-[#fffaec] shadow-md">
        <div className="mx-auto max-w-7xl px-3.5 sm:px-6">
          <div className="flex min-h-16 sm:min-h-20 items-center justify-between gap-2.5 py-2">
            {/* Brand + Secondary Stage Quick Links */}
            <div className="flex items-center gap-3 lg:gap-6 min-w-0">
              <Link to="/" className="flex items-center gap-2.5 shrink-0">
                <img
                  src="/assets/8459e.png"
                  alt="شعار طالب صعيدي"
                  width={52}
                  height={52}
                  className="size-11 sm:size-14 object-contain drop-shadow"
                />
                <div className="leading-tight">
                  <span className="block font-display text-lg sm:text-2xl font-extrabold text-[#f5ecd5]">
                    {SAIDI_DICTIONARY.brand.name}
                  </span>
                  <span className="block text-[10px] sm:text-[11px] text-[#f5ecd5]/80">
                    {SAIDI_DICTIONARY.brand.shortTagline}
                  </span>
                </div>
              </Link>

              <nav aria-label="أبواب العلم والمراحل" className="hidden xl:flex items-center gap-1">
                {[
                  { n: '1', g: 'SEC_1', label: 'أولى ثانوي' },
                  { n: '2', g: 'SEC_2', label: 'تانية ثانوي' },
                  { n: '3', g: 'SEC_3', label: 'تالتة ثانوي' },
                ].map((stage) => (
                  <Link
                    key={stage.g}
                    to={`/courses?grade=${stage.g}`}
                    className="rounded-xl px-3 py-1.5 text-center hover:bg-white/10 transition-colors"
                  >
                    <span className="block font-latin font-bold text-lg leading-none">{stage.n}</span>
                    <span className="block text-[11px] font-bold text-[#f5ecd5]/90">{stage.label}</span>
                  </Link>
                ))}
                <Link to="/courses" className="rounded-xl px-3 py-2 text-sm font-bold hover:bg-white/10">
                  {SAIDI_DICTIONARY.public.catalog.navLabel}
                </Link>
                <Link to="/teachers" className="rounded-xl px-3 py-2 text-sm font-bold hover:bg-white/10">
                  {SAIDI_DICTIONARY.public.teachersDirectory.navLabel}
                </Link>
              </nav>
            </div>

            {/* Figma Pill Search Bar */}
            <form onSubmit={handleSearch} role="search" className="hidden md:flex flex-1 max-w-sm mx-2">
              <div className="relative flex w-full items-center">
                <Search className="size-4 text-[#49454f] absolute start-4 pointer-events-none" aria-hidden />
                <input
                  type="search"
                  value={query}
                  onChange={(e) => setQuery(e.target.value)}
                  placeholder={SAIDI_DICTIONARY.public.searchPlaceholder}
                  aria-label="دوّر على العلم"
                  className="h-11 w-full rounded-full bg-[#fffaec] ps-10 pe-4 text-sm text-[var(--color-charcoal)] placeholder:text-[#49454f]/80 focus:outline-none"
                />
              </div>
            </form>

            {/* Desktop Actions */}
            <div className="hidden sm:flex items-center gap-2 shrink-0">
              <Link to={user?.role === 'STUDENT' ? '/student/courses#redeem' : '/login?intent=redeem'}>
                <Button variant="sage" size="sm">
                  <Ticket className="size-4" /> فعّل كودك
                </Button>
              </Link>
              {user ? (
                <>
                  <NotificationBellLink tone="dark" />
                  <Link to={roleHomePath(user.role)}>
                    <Button variant="secondary" size="sm">
                      ساحتي ({user.fullName.split(' ')[0]})
                    </Button>
                  </Link>
                  <button
                    type="button"
                    onClick={() => logout()}
                    className="min-h-10 min-w-10 grid place-items-center rounded-lg text-[#fffaec]/85 hover:bg-white/10 hover:text-white"
                    aria-label="تسجيل الخروج"
                  >
                    <LogOut className="size-4" />
                  </button>
                </>
              ) : (
                <>
                  <Link
                    to="/login"
                    className="min-h-10 inline-flex items-center rounded-xl px-3.5 py-2 text-sm font-bold text-[#fffaec] hover:bg-white/10"
                  >
                    {SAIDI_DICTIONARY.auth.login.navLabel}
                  </Link>
                  <Link to="/register">
                    <Button variant="secondary" size="sm">
                      {SAIDI_DICTIONARY.auth.register.navLabel}
                    </Button>
                  </Link>
                </>
              )}
            </div>

            {/* Mobile Hamburger Button (>=44px touch target) */}
            <button
              type="button"
              onClick={() => setMobileMenuOpen((v) => !v)}
              className="sm:hidden min-h-11 min-w-11 grid place-items-center rounded-xl hover:bg-white/10"
              aria-label={mobileMenuOpen ? 'إغلاق القائمة' : 'فتح القائمة'}
              aria-expanded={mobileMenuOpen}
            >
              {mobileMenuOpen ? <X className="size-6" /> : <Menu className="size-6" />}
            </button>
          </div>

          {/* Mobile Expandable Menu */}
          {mobileMenuOpen && (
            <div className="sm:hidden border-t border-white/15 py-4 space-y-3">
              <form onSubmit={handleSearch} className="flex gap-2">
                <input
                  type="search"
                  value={query}
                  onChange={(e) => setQuery(e.target.value)}
                  placeholder="دوّر على مادة أو أستاذ..."
                  className="min-h-11 flex-1 rounded-full bg-[#fffaec] px-4 text-sm text-[var(--color-charcoal)]"
                />
                <Button type="submit" variant="sage" size="sm">
                  بحث
                </Button>
              </form>

              <div className="grid grid-cols-3 gap-2 text-center text-xs font-bold">
                <Link
                  onClick={() => setMobileMenuOpen(false)}
                  to="/courses?grade=SEC_1"
                  className="min-h-10 grid place-items-center rounded-xl bg-white/10 px-2 py-2"
                >
                  أولى ثانوي
                </Link>
                <Link
                  onClick={() => setMobileMenuOpen(false)}
                  to="/courses?grade=SEC_2"
                  className="min-h-10 grid place-items-center rounded-xl bg-white/10 px-2 py-2"
                >
                  تانية ثانوي
                </Link>
                <Link
                  onClick={() => setMobileMenuOpen(false)}
                  to="/courses?grade=SEC_3"
                  className="min-h-10 grid place-items-center rounded-xl bg-white/10 px-2 py-2"
                >
                  تالتة ثانوي
                </Link>
              </div>

              <div className="grid grid-cols-2 gap-2 text-center text-xs font-bold">
                <Link
                  onClick={() => setMobileMenuOpen(false)}
                  to="/courses"
                  className="min-h-11 grid place-items-center rounded-xl bg-white/15 px-3 py-2 text-[#f5ecd5]"
                >
                  {SAIDI_DICTIONARY.public.catalog.title} (الكورسات)
                </Link>
                <Link
                  onClick={() => setMobileMenuOpen(false)}
                  to="/teachers"
                  className="min-h-11 grid place-items-center rounded-xl bg-white/15 px-3 py-2 text-[#f5ecd5]"
                >
                  {SAIDI_DICTIONARY.public.teachersDirectory.title} (المدرسون)
                </Link>
              </div>

              <div className="flex flex-wrap gap-2 pt-1">
                {user ? (
                  <>
                    <Link onClick={() => setMobileMenuOpen(false)} to={roleHomePath(user.role)} className="flex-1">
                      <Button variant="secondary" size="md" className="w-full">
                        ادخل ساحتك
                      </Button>
                    </Link>
                    <Button
                      variant="danger"
                      size="md"
                      onClick={() => {
                        setMobileMenuOpen(false)
                        logout()
                      }}
                    >
                      خروج
                    </Button>
                  </>
                ) : (
                  <>
                    <Link onClick={() => setMobileMenuOpen(false)} to="/login" className="flex-1">
                      <Button variant="secondary" size="md" className="w-full">
                        {SAIDI_DICTIONARY.auth.login.title} (دخول)
                      </Button>
                    </Link>
                    <Link onClick={() => setMobileMenuOpen(false)} to="/register" className="flex-1">
                      <Button variant="sage" size="md" className="w-full">
                        {SAIDI_DICTIONARY.auth.register.title}
                      </Button>
                    </Link>
                  </>
                )}
              </div>
            </div>
          )}
        </div>
      </header>

      <main className="flex-1">
        <Outlet />
      </main>

      {/* Authentic Figma 3-Column Charcoal Footer */}
      <footer className="bg-[var(--color-charcoal)] text-[#fffaec] mt-14 sm:mt-20">
        <div className="mx-auto max-w-7xl px-4 sm:px-6 py-10 sm:py-12 grid gap-8 md:grid-cols-3">
          <div className="space-y-3">
            <div className="flex items-center gap-3">
              <img src="/assets/8459e.png" alt="" width={48} height={48} className="size-12 object-contain" />
              <h2 className="font-display text-2xl font-bold text-[#fffaec]">منصة طالب صعيدي</h2>
            </div>
            <p className="text-sm leading-relaxed text-[#fffaec]/85">
              منصتك التعليمية الأولى في صعيد مصر. نقدم لك محتوى علميًا رصينًا بأيدي نخبة من أكفأ معلمي الثانوية العامة،
              بأصالة الهوية الصعيدية وأحدث تقنيات التعلم والتقييم.
            </p>
          </div>

          <div className="space-y-3">
            <h3 className="text-lg font-bold text-[#f5ecd5]">أبواب الدار السريعة</h3>
            <ul className="space-y-2 text-sm text-[#fffaec]/85">
              <li>
                <Link to="/" className="hover:text-[#f5ecd5] hover:underline">
                  {SAIDI_DICTIONARY.public.home.title} (الرئيسية)
                </Link>
              </li>
              <li>
                <Link to="/courses" className="hover:text-[#f5ecd5] hover:underline">
                  {SAIDI_DICTIONARY.public.catalog.title} (كل الكورسات والدروس)
                </Link>
              </li>
              <li>
                <Link to="/teachers" className="hover:text-[#f5ecd5] hover:underline">
                  {SAIDI_DICTIONARY.public.teachersDirectory.title} (نخبة الأساتذة)
                </Link>
              </li>
              <li>
                <Link to="/register" className="hover:text-[#f5ecd5] hover:underline">
                  {SAIDI_DICTIONARY.auth.register.title} (إنشاء حساب طالب)
                </Link>
              </li>
              <li>
                <Link to="/login" className="hover:text-[#f5ecd5] hover:underline">
                  {SAIDI_DICTIONARY.auth.login.title} (تسجيل الدخول وتفعيل الأكواد)
                </Link>
              </li>
              <li>
                <Link to="/privacy" className="hover:text-[#f5ecd5] hover:underline">
                  سياسة الخصوصية وشروط الاستخدام (قانون ١٥١/٢٠٢٠)
                </Link>
              </li>
            </ul>
          </div>

          <div className="space-y-3">
            <h3 className="text-lg font-bold text-[#f5ecd5]">{SAIDI_DICTIONARY.public.contact.title} (التواصل والدعم)</h3>
            <p className="text-sm text-[#fffaec]/85">
              البريد الرسمي:{' '}
              <a href={SUPPORT_CONTACT.emailHref} className="ltr underline-offset-2 hover:underline">
                {SUPPORT_CONTACT.email}
              </a>
            </p>
            <p className="text-sm text-[#fffaec]/85">
              واتساب وهاتف:{' '}
              <a href={SUPPORT_CONTACT.phoneHref} className="ltr underline-offset-2 hover:underline">
                {SUPPORT_CONTACT.phone}
              </a>
              {' — '}
              <a
                href={SUPPORT_CONTACT.whatsappUrl}
                target="_blank"
                rel="noopener noreferrer"
                className="underline-offset-2 hover:underline"
              >
                راسلنا على واتساب
              </a>
            </p>
            <div className="flex gap-4 pt-1 font-latin text-sm text-[#f5ecd5]">
              <span>facebook</span>
              <span>youtube</span>
            </div>
          </div>
        </div>
        <div className="border-t border-white/10 py-4 px-4 text-center text-xs text-[#fffaec]/70">
          © ٢٠٢٦ منصة طالب صعيدي التعليمية — جميع الحقوق محفوظة لأهل الصعيد.
        </div>
      </footer>
    </div>
  )
}

/* ==================== 2. AUTH LAYOUT (1:1 Figma Frame 4 Heritage Shell) ==================== */
export function AuthLayout() {
  return (
    <div className="min-h-dvh flex flex-col bg-[#fffaec] relative overflow-hidden">
      <SystemNetworkBanner />

      {/* Heritage Khamsa, Dotted Orbit, and Geometric Arcs from Figma Frame 4 */}
      <div className="pointer-events-none select-none" aria-hidden>
        <img
          src="/assets/7d4cc.png"
          alt=""
          width={200}
          height={200}
          className="hidden sm:block absolute -top-6 -left-8 size-44 opacity-90"
        />
        <img
          src="/assets/075cf.png"
          alt=""
          width={180}
          height={135}
          className="hidden sm:block absolute -top-3 -left-4 w-36 rotate-[-166deg]"
        />
        <img
          src="/assets/36a4c.svg"
          alt=""
          width={240}
          height={240}
          className="absolute -top-28 -right-28 sm:-top-24 sm:-right-24 size-48 sm:size-60 opacity-85 sm:opacity-95"
        />
        <img
          src="/assets/36a4c.svg"
          alt=""
          width={240}
          height={240}
          className="hidden sm:block absolute -bottom-24 -left-24 size-60 opacity-95"
        />
        <img
          src="/assets/72bd3.svg"
          alt=""
          width={160}
          height={160}
          className="hidden sm:block absolute -bottom-14 -left-12 size-40 opacity-95"
        />
        <img
          src="/assets/e3e22.svg"
          alt=""
          width={1404}
          height={209}
          className="absolute bottom-0 inset-x-0 w-full h-20 sm:h-28 object-cover opacity-75 sm:opacity-85"
        />
      </div>

      <div className="relative z-10 mx-auto flex w-full max-w-xl flex-1 flex-col justify-center px-3.5 sm:px-4 py-6 sm:py-12">
        <div className="mb-5 flex items-center justify-between gap-2">
          <Link to="/" className="inline-flex items-center gap-2.5">
            <img src="/assets/8459e.png" alt="طالب صعيدي" width={48} height={48} className="size-11 sm:size-12 object-contain" />
            <div>
              <span className="block font-display text-lg sm:text-xl font-extrabold text-[var(--color-navy)]">
                {SAIDI_DICTIONARY.brand.name}
              </span>
              <span className="block text-xs text-[var(--color-muted)]">العودة إلى {SAIDI_DICTIONARY.public.home.title}</span>
            </div>
          </Link>
          <Link to="/courses" className="text-xs sm:text-sm font-bold text-[var(--color-royal)] hover:underline">
            {SAIDI_DICTIONARY.public.catalog.title}
          </Link>
        </div>

        <div className="rounded-[var(--radius-xl)] border border-[var(--color-line)] bg-white/95 backdrop-blur-xs p-5 sm:p-8 shadow-[var(--shadow-card)]">
          <Outlet />
        </div>
      </div>
    </div>
  )
}

/* ==================== 3..7. MOBILE-FIRST WORKSPACE SHELL + BOTTOM NAV + 5 ROLE PORTALS ==================== */
export interface WorkspaceNavItem {
  to: string
  label: string
  shortMobileLabel?: string
  icon: React.ComponentType<{ className?: string }>
  end?: boolean
  mobilePrimary?: boolean
}

function WorkspaceShell({
  areaTitle,
  areaBadge,
  accentClass,
  items,
}: {
  areaTitle: string
  areaBadge: string
  accentClass: string
  items: WorkspaceNavItem[]
}) {
  const { user, logout } = useAuth()
  const navigate = useNavigate()
  const [drawerOpen, setDrawerOpen] = useState(false)

  const mobileTabs = items.filter((i) => i.mobilePrimary).slice(0, 4)

  const handleLogout = async () => {
    setDrawerOpen(false)
    await logout()
    navigate('/login', { replace: true })
  }

  return (
    <div className="min-h-dvh flex flex-col bg-[var(--color-bg)]">
      <SystemNetworkBanner />
      <PublicSystemBannersStrip />

      <div className="flex flex-1 min-w-0">
        {/* Desktop Sidebar (>= lg) */}
        <aside className="hidden lg:flex w-68 shrink-0 flex-col border-e border-[var(--color-line)] bg-[#fffdf6]">
          <div className={cn('p-4 text-[#fffaec] flex items-center justify-between gap-2', accentClass)}>
            <Link to="/" className="flex items-center gap-2.5 min-w-0">
              <img src="/assets/8459e.png" alt="" width={40} height={40} className="size-10 object-contain shrink-0" />
              <div className="leading-tight min-w-0">
                <span className="block font-display text-lg font-extrabold truncate">{areaTitle}</span>
                <span className="block text-[11px] opacity-85 truncate">{areaBadge}</span>
              </div>
            </Link>
          </div>

          <nav aria-label={areaTitle} className="flex-1 p-3 space-y-1 overflow-y-auto scroll-thin">
            {items.map((item) => {
              const Icon = item.icon
              return (
                <NavLink
                  key={item.to}
                  to={item.to}
                  end={item.end}
                  className={({ isActive }) =>
                    cn(
                      'flex items-center gap-3 rounded-[var(--radius-md)] px-3.5 py-2.5 text-sm font-bold transition-colors',
                      isActive
                        ? 'bg-[var(--color-navy)] text-[#fffaec]'
                        : 'text-[var(--color-charcoal)] hover:bg-[var(--color-parchment)]',
                    )
                  }
                >
                  <Icon className="size-4 shrink-0" />
                  <span className="truncate">{item.label}</span>
                </NavLink>
              )
            })}
          </nav>

          <div className="border-t border-[var(--color-line)] p-3 space-y-2 text-xs">
            <div className="px-2 py-1">
              <p className="font-bold text-[var(--color-navy)] truncate">{user?.fullName}</p>
              <p className="text-[var(--color-muted)] ltr text-right">{user?.phone}</p>
            </div>
            <div className="flex gap-1.5">
              <Link
                to="/profile"
                className="flex-1 rounded-lg bg-[var(--color-parchment)] px-2.5 py-2 text-center font-bold text-[var(--color-navy)] hover:bg-[var(--color-parchment-deep)]"
              >
                {SAIDI_DICTIONARY.auth.profile.navLabel}
              </Link>
              <Link
                to="/settings/security"
                className="flex-1 rounded-lg bg-[var(--color-parchment)] px-2.5 py-2 text-center font-bold text-[var(--color-navy)] hover:bg-[var(--color-parchment-deep)]"
              >
                {SAIDI_DICTIONARY.auth.securitySettings.navLabel}
              </Link>
              <button
                type="button"
                onClick={handleLogout}
                aria-label="تسجيل الخروج"
                className="rounded-lg bg-[var(--color-danger-bg)] px-2.5 py-2 font-bold text-[var(--color-danger)] hover:opacity-85"
              >
                <LogOut className="size-4" />
              </button>
            </div>
          </div>
        </aside>

        {/* Main Workspace Column */}
        <div className="flex-1 flex flex-col min-w-0">
          {/* Sticky Top Bar */}
          <header className="sticky top-0 z-30 flex h-14 sm:h-15 items-center justify-between gap-2 border-b border-[var(--color-line)] bg-[#fffaec]/95 backdrop-blur-xs px-3.5 sm:px-6">
            <div className="flex items-center gap-2 min-w-0">
              <button
                type="button"
                onClick={() => setDrawerOpen(true)}
                className="lg:hidden min-h-10 min-w-10 grid place-items-center rounded-xl hover:bg-[var(--color-parchment)]"
                aria-label="فتح القائمة الجانبية"
              >
                <Menu className="size-5" />
              </button>
              <span className="font-display font-extrabold text-[var(--color-navy)] text-sm sm:text-base truncate">
                {areaTitle}
              </span>
              <Badge tone="sage" className="hidden sm:inline-flex shrink-0">
                {areaBadge}
              </Badge>
            </div>

            <div className="flex items-center gap-1.5 sm:gap-2 shrink-0">
              <NotificationBellLink tone="light" />
              <Link
                to="/profile"
                className="min-h-10 inline-flex items-center gap-2 rounded-xl px-3 py-1.5 text-xs sm:text-sm font-bold bg-[var(--color-parchment)] text-[var(--color-navy)] hover:bg-[var(--color-parchment-deep)] max-w-44 sm:max-w-none truncate"
              >
                {canRoleManageAvatar(user?.role) && resolveMediaUrl(user?.avatarKey) ? (
                  <img
                    src={resolveMediaUrl(user?.avatarKey)!}
                    alt=""
                    className="size-6 rounded-full object-cover shrink-0"
                  />
                ) : null}
                <span className="truncate">{user?.fullName.split(' ').slice(0, 2).join(' ') || 'بطاقتك'}</span>
              </Link>
            </div>
          </header>

          {/* Mobile Full Navigation Drawer */}
          <Drawer open={drawerOpen} onClose={() => setDrawerOpen(false)} title={areaTitle}>
            <nav aria-label={areaTitle} className="space-y-1">
              {items.map((item) => {
                const Icon = item.icon
                return (
                  <NavLink
                    key={item.to}
                    to={item.to}
                    end={item.end}
                    onClick={() => setDrawerOpen(false)}
                    className={({ isActive }) =>
                      cn(
                        'min-h-11 flex items-center gap-3 rounded-xl px-3.5 py-2.5 text-sm font-bold transition-colors',
                        isActive
                          ? 'bg-[var(--color-navy)] text-[#fffaec]'
                          : 'text-[var(--color-charcoal)] hover:bg-[var(--color-parchment)]',
                      )
                    }
                  >
                    <Icon className="size-4 shrink-0" />
                    <span>{item.label}</span>
                  </NavLink>
                )
              })}
            </nav>

            <div className="border-t border-[var(--color-line)] pt-4 mt-4 space-y-2">
              <div className="grid grid-cols-2 gap-2">
                <Link
                  onClick={() => setDrawerOpen(false)}
                  to="/profile"
                  className="min-h-11 grid place-items-center rounded-xl bg-[var(--color-parchment)] text-xs font-bold text-[var(--color-navy)]"
                >
                  {SAIDI_DICTIONARY.auth.profile.title}
                </Link>
                <Link
                  onClick={() => setDrawerOpen(false)}
                  to="/settings/security"
                  className="min-h-11 grid place-items-center rounded-xl bg-[var(--color-parchment)] text-xs font-bold text-[var(--color-navy)]"
                >
                  {SAIDI_DICTIONARY.auth.securitySettings.title}
                </Link>
              </div>
              <Button variant="danger" size="md" className="w-full" onClick={handleLogout}>
                <LogOut className="size-4" /> تسجيل الخروج
              </Button>
            </div>
          </Drawer>

          {/* Content Container (padded for Mobile Bottom Tab Bar!) */}
          <main className="flex-1 p-3.5 sm:p-6 lg:p-8 pb-24 lg:pb-8 max-w-7xl w-full mx-auto min-w-0">
            <Outlet />
          </main>

          {/* Fixed Mobile Thumb-Zone Bottom Navigation Bar (< lg) */}
          {mobileTabs.length > 0 && (
            <nav
              aria-label="التنقل السريع للهاتف"
              className="fixed bottom-0 inset-x-0 z-30 lg:hidden border-t border-[var(--color-line)] bg-[#fffdf6]/98 backdrop-blur-md pb-safe shadow-[0_-4px_16px_rgb(17_42_70/0.08)]"
            >
              <div className="grid grid-cols-5 items-stretch">
                {mobileTabs.map((tab) => {
                  const Icon = tab.icon
                  return (
                    <NavLink
                      key={tab.to}
                      to={tab.to}
                      end={tab.end}
                      className={({ isActive }) =>
                        cn(
                          'min-h-14 flex flex-col items-center justify-center gap-0.5 px-1 py-1.5 text-[11px] font-bold transition-colors',
                          isActive ? 'text-[var(--color-royal)]' : 'text-[var(--color-muted)]',
                        )
                      }
                    >
                      <Icon className="size-5 shrink-0" />
                      <span className="truncate max-w-full">{tab.shortMobileLabel ?? tab.label}</span>
                    </NavLink>
                  )
                })}
                <button
                  type="button"
                  onClick={() => setDrawerOpen(true)}
                  className="min-h-14 flex flex-col items-center justify-center gap-0.5 px-1 py-1.5 text-[11px] font-bold text-[var(--color-muted)] hover:text-[var(--color-navy)]"
                >
                  <MoreHorizontal className="size-5 shrink-0" />
                  <span>المزيد</span>
                </button>
              </div>
            </nav>
          )}
        </div>
      </div>
    </div>
  )
}

export function StudentLayout() {
  return (
    <WorkspaceShell
      areaTitle={SAIDI_DICTIONARY.student.areaTitle}
      areaBadge={SAIDI_DICTIONARY.student.areaBadge}
      accentClass="bg-[var(--color-sage-dark)]"
      items={[
        {
          to: '/student/dashboard',
          label: SAIDI_DICTIONARY.student.dashboard.navLabel,
          shortMobileLabel: 'ساحة الدار',
          icon: Home,
          mobilePrimary: true,
        },
        {
          to: '/student/courses',
          label: SAIDI_DICTIONARY.student.myCourses.navLabel,
          shortMobileLabel: 'حصصي',
          icon: BookOpen,
          mobilePrimary: true,
        },
        {
          to: '/student/exams',
          label: SAIDI_DICTIONARY.student.examCenter.navLabel,
          shortMobileLabel: 'الامتحانات',
          icon: ClipboardList,
          mobilePrimary: true,
        },
        {
          to: '/student/results',
          label: SAIDI_DICTIONARY.student.results.navLabel,
          shortMobileLabel: 'درجاتي',
          icon: Award,
          mobilePrimary: true,
        },
        { to: '/notifications', label: SAIDI_DICTIONARY.student.notifications.navLabel, icon: Bell },
        { to: '/courses', label: SAIDI_DICTIONARY.public.catalog.title, icon: Ticket },
        { to: '/settings/security', label: SAIDI_DICTIONARY.auth.securitySettings.navLabel, icon: Shield },
      ]}
    />
  )
}

export function TeacherLayout() {
  return (
    <WorkspaceShell
      areaTitle={SAIDI_DICTIONARY.teacher.areaTitle}
      areaBadge={SAIDI_DICTIONARY.teacher.areaBadge}
      accentClass="bg-[var(--color-navy)]"
      items={[
        {
          to: '/teacher/dashboard',
          label: SAIDI_DICTIONARY.teacher.dashboard.navLabel,
          shortMobileLabel: 'الديوان',
          icon: LayoutDashboard,
          mobilePrimary: true,
        },
        {
          to: '/teacher/courses',
          label: SAIDI_DICTIONARY.teacher.courses.navLabel,
          shortMobileLabel: 'الحصص',
          icon: BookOpen,
          mobilePrimary: true,
        },
        { to: '/teacher/videos', label: SAIDI_DICTIONARY.teacher.videos.navLabel, icon: Video },
        {
          to: '/teacher/reviews',
          label: SAIDI_DICTIONARY.teacher.reviewInbox.navLabel,
          shortMobileLabel: 'الاعتماد',
          icon: FileCheck2,
          mobilePrimary: true,
        },
        {
          to: '/teacher/grading',
          label: SAIDI_DICTIONARY.teacher.grading.navLabel,
          shortMobileLabel: 'الجرد',
          icon: CheckSquare,
          mobilePrimary: true,
        },
        { to: '/teacher/paths', label: SAIDI_DICTIONARY.teacher.paths.navLabel, icon: FolderKanban },
        { to: '/teacher/questions', label: SAIDI_DICTIONARY.teacher.questionBank.navLabel, icon: FileQuestion },
        { to: '/teacher/exams', label: SAIDI_DICTIONARY.teacher.exams.navLabel, icon: ClipboardList },
        { to: '/teacher/codes', label: SAIDI_DICTIONARY.teacher.activationCodes.navLabel, icon: KeyRound },
        { to: '/teacher/students', label: SAIDI_DICTIONARY.teacher.students.navLabel, icon: GraduationCap },
        { to: '/teacher/staff', label: SAIDI_DICTIONARY.teacher.staff.navLabel, icon: Users },
        { to: '/teacher/reports', label: SAIDI_DICTIONARY.teacher.reports.navLabel, icon: Activity },
        { to: '/teacher/settings', label: SAIDI_DICTIONARY.teacher.settings.navLabel, icon: Settings },
      ]}
    />
  )
}

export function ModeratorLayout() {
  const { hasPermission, user } = useAuth()
  const items: WorkspaceNavItem[] = [
    {
      to: '/moderator/dashboard',
      label: SAIDI_DICTIONARY.moderator.dashboard.navLabel,
      shortMobileLabel: 'الديوان',
      icon: LayoutDashboard,
      mobilePrimary: true,
    },
    ...(hasPermission('CONTENT_WRITE')
      ? [
          {
            to: '/moderator/content',
            label: SAIDI_DICTIONARY.moderator.contentDrafts.navLabel,
            shortMobileLabel: 'الحصص',
            icon: BookOpen,
            mobilePrimary: true,
          },
          {
            to: '/moderator/paths',
            label: SAIDI_DICTIONARY.moderator.paths.navLabel,
            icon: FolderKanban,
          },
        ]
      : []),
    ...(hasPermission('VIDEO_UPLOAD')
      ? [
          {
            to: '/moderator/videos',
            label: SAIDI_DICTIONARY.moderator.videos.navLabel,
            shortMobileLabel: 'الفيديو',
            icon: Video,
            mobilePrimary: true,
          },
        ]
      : []),
    ...(hasPermission('QUESTION_WRITE')
      ? [
          {
            to: '/moderator/questions',
            label: SAIDI_DICTIONARY.moderator.questions.navLabel,
            shortMobileLabel: 'الأسئلة',
            icon: FileQuestion,
            mobilePrimary: true,
          },
        ]
      : []),
    ...(hasPermission('EXAM_DRAFT')
      ? [
          {
            to: '/moderator/exams',
            label: SAIDI_DICTIONARY.moderator.exams.navLabel,
            shortMobileLabel: 'اللجان',
            icon: ClipboardList,
            mobilePrimary: true,
          },
        ]
      : []),
    ...(hasPermission('ESSAY_GRADE')
      ? [
          {
            to: '/moderator/grading',
            label: SAIDI_DICTIONARY.moderator.essayGrading.navLabel,
            shortMobileLabel: 'الجرد',
            icon: CheckSquare,
            mobilePrimary: true,
          },
        ]
      : []),
    ...(hasPermission('STUDENTS_VIEW')
      ? [
          {
            to: '/moderator/students',
            label: SAIDI_DICTIONARY.moderator.students.navLabel,
            icon: GraduationCap,
          },
        ]
      : []),
    ...(hasPermission('REPORTS_VIEW')
      ? [
          {
            to: '/moderator/reports',
            label: SAIDI_DICTIONARY.moderator.reports.navLabel,
            icon: Activity,
          },
        ]
      : []),
    { to: '/notifications', label: SAIDI_DICTIONARY.student.notifications.navLabel, icon: Bell },
  ]

  return (
    <WorkspaceShell
      areaTitle={SAIDI_DICTIONARY.moderator.areaTitle}
      areaBadge={user?.teacherDisplayName ? `معاون: ${user.teacherDisplayName}` : SAIDI_DICTIONARY.moderator.areaBadge}
      accentClass="bg-[var(--color-royal)]"
      items={items}
    />
  )
}

export function AdminLayout() {
  return (
    <WorkspaceShell
      areaTitle={SAIDI_DICTIONARY.admin.areaTitle}
      areaBadge={SAIDI_DICTIONARY.admin.areaBadge}
      accentClass="bg-[var(--color-charcoal)]"
      items={[
        {
          to: '/admin/dashboard',
          label: SAIDI_DICTIONARY.admin.dashboard.navLabel,
          shortMobileLabel: 'القيادة',
          icon: Activity,
          mobilePrimary: true,
        },
        {
          to: '/admin/users',
          label: SAIDI_DICTIONARY.admin.users.navLabel,
          shortMobileLabel: 'المستخدمون',
          icon: UserCog,
          mobilePrimary: true,
        },
        {
          to: '/admin/teachers',
          label: SAIDI_DICTIONARY.admin.teachers.navLabel,
          shortMobileLabel: 'الأساتذة',
          icon: Users,
          mobilePrimary: true,
        },
        {
          to: '/admin/courses',
          label: SAIDI_DICTIONARY.admin.courses.navLabel,
          shortMobileLabel: 'المقررات',
          icon: BookOpen,
          mobilePrimary: true,
        },
        { to: '/admin/enrollments', label: SAIDI_DICTIONARY.admin.enrollments.navLabel, icon: KeyRound },
        { to: '/admin/broadcasts', label: SAIDI_DICTIONARY.admin.broadcasts.navLabel, icon: Megaphone },
        { to: '/admin/media', label: SAIDI_DICTIONARY.admin.media.navLabel, icon: Video },
        { to: '/admin/settings', label: SAIDI_DICTIONARY.admin.settings.navLabel, icon: Settings },
        { to: '/admin/audit-log', label: SAIDI_DICTIONARY.admin.auditLog.navLabel, icon: ClipboardList },
        { to: '/admin/security-controls', label: SAIDI_DICTIONARY.admin.securityControls.navLabel, icon: ShieldAlert },
        { to: '/support/students', label: SAIDI_DICTIONARY.support.areaTitle, icon: HelpCircle },
      ]}
    />
  )
}

export function SupportLayout() {
  return (
    <WorkspaceShell
      areaTitle={SAIDI_DICTIONARY.support.areaTitle}
      areaBadge={SAIDI_DICTIONARY.support.areaBadge}
      accentClass="bg-[var(--color-royal)]"
      items={[
        {
          to: '/support/students',
          label: SAIDI_DICTIONARY.support.students.navLabel,
          shortMobileLabel: 'الطلبة',
          icon: UserCheck,
          mobilePrimary: true,
        },
        {
          to: '/support/diagnostics',
          label: SAIDI_DICTIONARY.support.diagnostics.navLabel,
          shortMobileLabel: 'التشخيص',
          icon: Wrench,
          mobilePrimary: true,
        },
        {
          to: '/notifications',
          label: SAIDI_DICTIONARY.student.notifications.navLabel,
          shortMobileLabel: 'التنبيهات',
          icon: Bell,
          mobilePrimary: true,
        },
        {
          to: '/settings/security',
          label: SAIDI_DICTIONARY.auth.securitySettings.navLabel,
          shortMobileLabel: 'حسابي',
          icon: Shield,
          mobilePrimary: true,
        },
      ]}
    />
  )
}
