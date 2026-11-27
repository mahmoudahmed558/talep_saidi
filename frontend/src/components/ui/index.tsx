import React, {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useId,
  useRef,
  useState,
} from 'react'
import { Link } from 'react-router-dom'
import {
  AlertTriangle,
  CheckCircle2,
  ChevronLeft,
  ChevronRight,
  Info,
  Loader2,
  Search,
  X,
  XCircle,
} from 'lucide-react'
import { cn, formatNumber, toLatinDigits } from '@/lib/format'
import { PUBLISH_STATUS_LABELS, type PublishStatus } from '@/api/types'

/* ==================== 1. BUTTON (Thumb-Friendly >=44px on Mobile) ==================== */
export type ButtonVariant = 'primary' | 'secondary' | 'sage' | 'outline' | 'ghost' | 'danger'
export type ButtonSize = 'sm' | 'md' | 'lg'

const BUTTON_VARIANTS: Record<ButtonVariant, string> = {
  primary: 'bg-[var(--color-royal)] text-[#fffaec] hover:bg-[var(--color-navy)] shadow-xs',
  secondary:
    'bg-[var(--color-parchment)] text-[var(--color-navy)] hover:bg-[var(--color-parchment-deep)] border border-[var(--color-line)]',
  sage: 'bg-[var(--color-sage)] text-[#fffaec] hover:bg-[var(--color-sage-dark)] shadow-xs',
  outline:
    'bg-white/90 text-[var(--color-navy)] border border-[var(--color-line)] hover:border-[var(--color-navy)]',
  ghost: 'bg-transparent text-[var(--color-navy)] hover:bg-[var(--color-parchment)]/75',
  danger: 'bg-[var(--color-danger)] text-white hover:opacity-90 shadow-xs',
}

const BUTTON_SIZES: Record<ButtonSize, string> = {
  sm: 'min-h-10 px-3.5 py-2 text-sm rounded-[var(--radius-sm)] gap-1.5',
  md: 'min-h-11 px-5 py-2.5 text-base rounded-[var(--radius-md)] gap-2',
  lg: 'min-h-13 px-7 py-3 text-lg rounded-[var(--radius-lg)] gap-2.5',
}

export interface ButtonProps extends React.ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: ButtonVariant
  size?: ButtonSize
  loading?: boolean
}

export function Button({
  variant = 'primary',
  size = 'md',
  loading = false,
  disabled,
  className,
  children,
  type = 'button',
  ...rest
}: ButtonProps) {
  return (
    <button
      type={type}
      disabled={disabled || loading}
      className={cn(
        'inline-flex items-center justify-center font-bold transition-colors active:scale-[0.99] disabled:opacity-55 disabled:cursor-not-allowed shrink-0',
        BUTTON_VARIANTS[variant],
        BUTTON_SIZES[size],
        className,
      )}
      {...rest}
    >
      {loading && <Loader2 className="size-4 animate-spin" aria-hidden />}
      {children}
    </button>
  )
}

/* ==================== 2. ACCESSIBLE FORM CONTROLS & OTP INPUT ==================== */
export interface FieldProps {
  label: string
  hint?: string
  error?: string
  required?: boolean
  children: (id: string, errId?: string) => React.ReactNode
}

export function Field({ label, hint, error, required, children }: FieldProps) {
  const id = useId()
  const errId = error ? `${id}-err` : undefined
  return (
    <div className="space-y-1.5">
      <label htmlFor={id} className="block text-sm font-bold text-[var(--color-navy)]">
        {label} {required && <span className="text-[var(--color-danger)]">*</span>}
      </label>
      {children(id, errId)}
      {hint && !error && <p className="text-xs text-[var(--color-muted)]">{hint}</p>}
      {error && (
        <p id={errId} role="alert" className="text-xs font-bold text-[var(--color-danger)]">
          {error}
        </p>
      )}
    </div>
  )
}

export const inputBaseClass = (hasError?: boolean) =>
  cn(
    'w-full min-h-11 rounded-[var(--radius-md)] bg-white px-3.5 py-2 text-base text-[var(--color-ink)] border transition-colors placeholder:text-[var(--color-muted)]/70',
    hasError
      ? 'border-[var(--color-danger)] bg-[var(--color-danger-bg)]/25'
      : 'border-[var(--color-line)] focus:border-[var(--color-royal)]',
  )

export function Input({
  label,
  hint,
  error,
  required,
  className,
  ...rest
}: Omit<React.InputHTMLAttributes<HTMLInputElement>, 'id'> & {
  label: string
  hint?: string
  error?: string
}) {
  return (
    <Field label={label} hint={hint} error={error} required={required}>
      {(id, errId) => (
        <input
          id={id}
          aria-invalid={Boolean(error)}
          aria-describedby={errId}
          required={required}
          className={cn(inputBaseClass(Boolean(error)), className)}
          {...rest}
        />
      )}
    </Field>
  )
}

export function Select({
  label,
  hint,
  error,
  required,
  children,
  className,
  ...rest
}: Omit<React.SelectHTMLAttributes<HTMLSelectElement>, 'id'> & {
  label: string
  hint?: string
  error?: string
}) {
  return (
    <Field label={label} hint={hint} error={error} required={required}>
      {(id, errId) => (
        <select
          id={id}
          aria-invalid={Boolean(error)}
          aria-describedby={errId}
          required={required}
          className={cn(inputBaseClass(Boolean(error)), className)}
          {...rest}
        >
          {children}
        </select>
      )}
    </Field>
  )
}

export function Textarea({
  label,
  hint,
  error,
  required,
  className,
  ...rest
}: Omit<React.TextareaHTMLAttributes<HTMLTextAreaElement>, 'id'> & {
  label: string
  hint?: string
  error?: string
}) {
  return (
    <Field label={label} hint={hint} error={error} required={required}>
      {(id, errId) => (
        <textarea
          id={id}
          aria-invalid={Boolean(error)}
          aria-describedby={errId}
          required={required}
          rows={rest.rows ?? 3}
          className={cn(inputBaseClass(Boolean(error)), 'min-h-24 py-2.5', className)}
          {...rest}
        />
      )}
    </Field>
  )
}

export function SearchField({
  value,
  onChange,
  placeholder = 'دوّر على العلم...',
  onSubmit,
  className,
}: {
  value: string
  onChange: (value: string) => void
  placeholder?: string
  onSubmit?: () => void
  className?: string
}) {
  return (
    <form
      onSubmit={(e) => {
        e.preventDefault()
        onSubmit?.()
      }}
      className={cn('relative flex items-center w-full', className)}
      role="search"
    >
      <Search className="size-4 text-[var(--color-muted)] pointer-events-none absolute start-3.5" aria-hidden />
      <input
        type="search"
        value={value}
        onChange={(e) => onChange(e.target.value)}
        placeholder={placeholder}
        aria-label={placeholder}
        className={cn(inputBaseClass(false), 'ps-10 pe-3')}
      />
    </form>
  )
}

/**
 * Mobile-optimized 6-digit OTP Input (LTR visual order inside RTL page, supports SMS autofill & Arabic numerals).
 */
export function OtpInput({
  value,
  onChange,
  length = 6,
  error,
  disabled,
}: {
  value: string
  onChange: (next: string) => void
  length?: number
  error?: string
  disabled?: boolean
}) {
  const refs = useRef<Array<HTMLInputElement | null>>([])
  const normalized = toLatinDigits(value).replace(/\D/g, '').slice(0, length)
  const chars = Array.from({ length }, (_, idx) => normalized[idx] ?? '')

  const handleDigit = (idx: number, raw: string) => {
    const clean = toLatinDigits(raw).replace(/\D/g, '')
    if (!clean) {
      const next = chars.slice()
      next[idx] = ''
      onChange(next.join(''))
      return
    }
    if (clean.length > 1) {
      const merged = clean.slice(0, length)
      onChange(merged)
      const focusIdx = Math.min(length - 1, merged.length)
      refs.current[focusIdx]?.focus()
      return
    }
    const next = chars.slice()
    next[idx] = clean
    onChange(next.join(''))
    if (idx < length - 1) {
      refs.current[idx + 1]?.focus()
    }
  }

  return (
    <div className="space-y-2">
      <div dir="ltr" className="grid grid-cols-6 gap-1.5 sm:gap-2.5 max-w-sm mx-auto">
        {chars.map((digit, idx) => (
          <input
            key={idx}
            ref={(el) => {
              refs.current[idx] = el
            }}
            type="text"
            inputMode="numeric"
            autoComplete={idx === 0 ? 'one-time-code' : 'off'}
            maxLength={length}
            disabled={disabled}
            value={digit}
            aria-label={`الرقم ${idx + 1} من رمز التحقق`}
            onChange={(e) => handleDigit(idx, e.target.value)}
            onKeyDown={(e) => {
              if (e.key === 'Backspace' && !chars[idx] && idx > 0) {
                refs.current[idx - 1]?.focus()
              } else if (e.key === 'ArrowLeft' && idx > 0) {
                refs.current[idx - 1]?.focus()
              } else if (e.key === 'ArrowRight' && idx < length - 1) {
                refs.current[idx + 1]?.focus()
              }
            }}
            onPaste={(e) => {
              e.preventDefault()
              const pasted = toLatinDigits(e.clipboardData.getData('text')).replace(/\D/g, '').slice(0, length)
              if (pasted) {
                onChange(pasted)
                refs.current[Math.min(length - 1, pasted.length - 1)]?.focus()
              }
            }}
            className={cn(
              'h-12 sm:h-14 w-full rounded-[var(--radius-md)] border bg-white text-center font-latin text-xl font-bold text-[var(--color-navy)] transition-colors',
              error
                ? 'border-[var(--color-danger)] bg-[var(--color-danger-bg)]/25'
                : 'border-[var(--color-line)] focus:border-[var(--color-royal)]',
            )}
          />
        ))}
      </div>
      {error && (
        <p role="alert" className="text-center text-xs font-bold text-[var(--color-danger)]">
          {error}
        </p>
      )}
    </div>
  )
}

/* ==================== 3. SURFACES, CARDS & PAGE HEADERS ==================== */
export function Card({
  children,
  className,
  tone = 'surface',
}: {
  children: React.ReactNode
  className?: string
  tone?: 'surface' | 'parchment' | 'navy' | 'charcoal' | 'sage'
}) {
  const tones = {
    surface: 'bg-[var(--color-surface)] border border-[var(--color-line)]/80 shadow-[var(--shadow-card)]',
    parchment: 'bg-[var(--color-parchment)] border border-[var(--color-line)]',
    navy: 'bg-[var(--color-navy)] text-[#fffaec]',
    charcoal: 'bg-[var(--color-charcoal)] text-[#fffaec]',
    sage: 'bg-[var(--color-sage)] text-[#fffaec]',
  }
  return <div className={cn('rounded-[var(--radius-lg)] p-4 sm:p-5', tones[tone], className)}>{children}</div>
}

export function StatCard({
  label,
  value,
  sub,
  accent = 'navy',
}: {
  label: string
  value: string | number
  sub?: string
  accent?: 'navy' | 'sage' | 'parchment' | 'charcoal'
}) {
  const styles = {
    navy: 'bg-[var(--color-navy)] text-[#fffaec]',
    sage: 'bg-[var(--color-sage)] text-[#fffaec]',
    charcoal: 'bg-[var(--color-charcoal)] text-[#fffaec]',
    parchment: 'bg-[var(--color-parchment)] text-[var(--color-navy)] border border-[var(--color-line)]',
  }
  return (
    <div className={cn('rounded-[var(--radius-lg)] p-4 sm:p-5 flex flex-col justify-between gap-1.5', styles[accent])}>
      <span className="text-xs sm:text-sm opacity-85 font-semibold">{label}</span>
      <span className="text-2xl sm:text-3xl font-extrabold">
        {typeof value === 'number' ? formatNumber(value) : value}
      </span>
      {sub && <span className="text-xs opacity-80">{sub}</span>}
    </div>
  )
}

export function PageHeader({
  title,
  subtitle,
  breadcrumbs,
  actions,
}: {
  title: string
  subtitle?: string
  breadcrumbs?: { label: string; to?: string }[]
  actions?: React.ReactNode
}) {
  return (
    <header className="mb-5 sm:mb-6 flex flex-col gap-3 sm:flex-row sm:items-end sm:justify-between border-b border-[var(--color-line)]/80 pb-4">
      <div className="space-y-1 min-w-0">
        {breadcrumbs && breadcrumbs.length > 0 && (
          <nav
            aria-label="مسار الصفحة"
            className="flex flex-wrap items-center gap-1 text-xs font-semibold text-[var(--color-muted)]"
          >
            {breadcrumbs.map((b, idx) => (
              <React.Fragment key={idx}>
                {idx > 0 && <ChevronLeft className="size-3.5 opacity-60 shrink-0" aria-hidden />}
                {b.to ? (
                  <Link to={b.to} className="hover:text-[var(--color-royal)] underline-offset-4 hover:underline">
                    {b.label}
                  </Link>
                ) : (
                  <span className="truncate">{b.label}</span>
                )}
              </React.Fragment>
            ))}
          </nav>
        )}
        <h1 className="font-display text-2xl sm:text-3xl font-extrabold text-[var(--color-navy)]">{title}</h1>
        {subtitle && <p className="text-sm sm:text-base text-[var(--color-muted)] leading-relaxed">{subtitle}</p>}
      </div>
      {actions && <div className="flex flex-wrap items-center gap-2 shrink-0">{actions}</div>}
    </header>
  )
}

/* ==================== 4. BADGES, ALERTS & PROGRESS ==================== */
export type BadgeTone = 'neutral' | 'success' | 'warning' | 'danger' | 'info' | 'sage'

export function Badge({
  children,
  tone = 'neutral',
  className,
}: {
  children: React.ReactNode
  tone?: BadgeTone
  className?: string
}) {
  const tones: Record<BadgeTone, string> = {
    neutral: 'bg-[var(--color-parchment)] text-[var(--color-charcoal)] border-[var(--color-line)]',
    success: 'bg-[var(--color-success-bg)] text-[var(--color-success)] border-[var(--color-success)]/25',
    warning: 'bg-[var(--color-warning-bg)] text-[var(--color-warning)] border-[var(--color-warning)]/25',
    danger: 'bg-[var(--color-danger-bg)] text-[var(--color-danger)] border-[var(--color-danger)]/25',
    info: 'bg-[var(--color-info-bg)] text-[var(--color-info)] border-[var(--color-info)]/25',
    sage: 'bg-[var(--color-sage)]/15 text-[var(--color-sage-dark)] border-[var(--color-sage)]/30',
  }
  return (
    <span
      className={cn(
        'inline-flex items-center gap-1 rounded-full border px-2.5 py-0.5 text-xs font-bold',
        tones[tone],
        className,
      )}
    >
      {children}
    </span>
  )
}

export function PublishBadge({ status }: { status: PublishStatus }) {
  const map: Record<PublishStatus, BadgeTone> = {
    DRAFT: 'neutral',
    PENDING_REVIEW: 'warning',
    APPROVED: 'sage',
    REJECTED: 'danger',
    PUBLISHED: 'success',
    ARCHIVED: 'info',
  }
  return <Badge tone={map[status] ?? 'neutral'}>{PUBLISH_STATUS_LABELS[status] ?? status}</Badge>
}

export function Alert({
  tone = 'info',
  title,
  children,
  action,
  className,
}: {
  tone?: 'info' | 'success' | 'warning' | 'danger'
  title?: string
  children: React.ReactNode
  action?: React.ReactNode
  className?: string
}) {
  const styles = {
    info: {
      box: 'bg-[var(--color-info-bg)] border-[var(--color-info)]/30 text-[var(--color-navy)]',
      Icon: Info,
    },
    success: {
      box: 'bg-[var(--color-success-bg)] border-[var(--color-success)]/30 text-[var(--color-success)]',
      Icon: CheckCircle2,
    },
    warning: {
      box: 'bg-[var(--color-warning-bg)] border-[var(--color-warning)]/35 text-[var(--color-warning)]',
      Icon: AlertTriangle,
    },
    danger: {
      box: 'bg-[var(--color-danger-bg)] border-[var(--color-danger)]/35 text-[var(--color-danger)]',
      Icon: XCircle,
    },
  }[tone]
  const { Icon } = styles
  return (
    <div
      role={tone === 'danger' ? 'alert' : 'status'}
      className={cn('rounded-[var(--radius-md)] border p-3.5 flex items-start gap-3', styles.box, className)}
    >
      <Icon className="size-5 shrink-0 mt-0.5" aria-hidden />
      <div className="flex-1 min-w-0 text-sm">
        {title && <p className="font-bold mb-0.5">{title}</p>}
        <div className="text-[var(--color-ink)] break-words">{children}</div>
      </div>
      {action && <div className="shrink-0">{action}</div>}
    </div>
  )
}

export function ProgressBar({ value, label }: { value: number; label?: string }) {
  const pct = Math.min(100, Math.max(0, Math.round(value)))
  return (
    <div className="space-y-1">
      {label && (
        <div className="flex justify-between text-xs font-bold text-[var(--color-muted)]">
          <span>{label}</span>
          <span>{formatNumber(pct)}٪</span>
        </div>
      )}
      <div
        className="h-2.5 w-full overflow-hidden rounded-full bg-[var(--color-parchment-deep)]"
        role="progressbar"
        aria-valuenow={pct}
        aria-valuemin={0}
        aria-valuemax={100}
      >
        <div className="h-full rounded-full bg-[var(--color-sage)] transition-all" style={{ width: `${pct}%` }} />
      </div>
    </div>
  )
}

/* ==================== 5. SKELETON, EMPTY & INLINE ERROR STATES ==================== */
export function SkeletonBlocks({ rows = 3 }: { rows?: number }) {
  return (
    <div aria-busy="true" aria-label="جاري التحميل" className="space-y-3">
      {Array.from({ length: rows }).map((_, i) => (
        <div
          key={i}
          className="h-20 rounded-[var(--radius-lg)] bg-[var(--color-parchment)] animate-pulse border border-[var(--color-line)]/50"
        />
      ))}
    </div>
  )
}

export function EmptyState({
  title,
  description,
  action,
}: {
  title: string
  description?: string
  action?: React.ReactNode
}) {
  return (
    <div className="rounded-[var(--radius-lg)] border border-dashed border-[var(--color-line)] bg-[var(--color-surface-warm)] p-6 sm:p-8 text-center flex flex-col items-center gap-3">
      <img src="/assets/86d48.png" alt="" width={36} height={78} className="h-16 w-auto opacity-85" />
      <h3 className="text-lg font-bold text-[var(--color-navy)]">{title}</h3>
      {description && <p className="max-w-md text-sm text-[var(--color-muted)]">{description}</p>}
      {action && <div className="mt-1">{action}</div>}
    </div>
  )
}

export function ErrorState({
  message,
  correlationId,
  onRetry,
}: {
  message: string
  correlationId?: string
  onRetry?: () => void
}) {
  return (
    <div
      role="alert"
      className="rounded-[var(--radius-lg)] border border-[var(--color-danger)]/35 bg-[var(--color-danger-bg)]/60 p-5 sm:p-6 text-center space-y-3"
    >
      <XCircle className="size-9 mx-auto text-[var(--color-danger)]" aria-hidden />
      <p className="font-bold text-[var(--color-navy)]">{message}</p>
      {correlationId && (
        <p className="text-xs text-[var(--color-muted)]">
          رمز التتبع للدعم الفني: <code className="ltr font-bold">{correlationId}</code>
        </p>
      )}
      {onRetry && (
        <Button variant="outline" size="sm" onClick={onRetry}>
          إعادة المحاولة
        </Button>
      )}
    </div>
  )
}

/* ==================== 6. MOBILE-FIRST RESPONSIVE TABLE / CARDS ==================== */
export interface TableColumn<T> {
  key: string
  header: string
  className?: string
  render: (row: T, index: number) => React.ReactNode
}

/**
 * Renders stacked touch-friendly cards on smartphones (< md) and a structured heritage table on desktop (>= md),
 * guaranteeing zero horizontal scroll overflow on 360px student/teacher screens.
 */
export function ResponsiveDataView<T>({
  items,
  keyExtractor,
  columns,
  renderMobileCard,
  emptyTitle = 'لا توجد بيانات لعرضها حاليًا',
  emptyDescription,
}: {
  items: T[]
  keyExtractor: (item: T, index: number) => string | number
  columns: TableColumn<T>[]
  renderMobileCard: (item: T, index: number) => React.ReactNode
  emptyTitle?: string
  emptyDescription?: string
}) {
  if (items.length === 0) {
    return <EmptyState title={emptyTitle} description={emptyDescription} />
  }

  return (
    <div>
      {/* Mobile stacked cards (< 768px) */}
      <div className="space-y-3 md:hidden">
        {items.map((item, idx) => (
          <React.Fragment key={keyExtractor(item, idx)}>{renderMobileCard(item, idx)}</React.Fragment>
        ))}
      </div>

      {/* Desktop heritage table (>= 768px) */}
      <div className="hidden md:block overflow-x-auto rounded-[var(--radius-lg)] border border-[var(--color-line)] bg-white shadow-[var(--shadow-card)]">
        <table className="w-full text-right text-sm">
          <thead className="border-b border-[var(--color-line)] bg-[var(--color-parchment)] text-xs font-extrabold text-[var(--color-navy)]">
            <tr>
              {columns.map((col) => (
                <th key={col.key} scope="col" className={cn('px-4 py-3.5', col.className)}>
                  {col.header}
                </th>
              ))}
            </tr>
          </thead>
          <tbody className="divide-y divide-[var(--color-line)]/60">
            {items.map((item, idx) => (
              <tr key={keyExtractor(item, idx)} className="hover:bg-[var(--color-surface-warm)] transition-colors">
                {columns.map((col) => (
                  <td key={col.key} className={cn('px-4 py-3.5 align-middle', col.className)}>
                    {col.render(item, idx)}
                  </td>
                ))}
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  )
}

/* ==================== 7. ACCESSIBLE BOTTOM-SHEET MODAL, DRAWER, TABS & PAGINATION ==================== */
const FOCUSABLE_SELECTOR =
  'a[href], button:not([disabled]), textarea:not([disabled]), input:not([disabled]), select:not([disabled]), [tabindex]:not([tabindex="-1"])'

/* ---- Shared dialog lifecycle (Modal + Drawer): focus must NEVER be re-stolen while open (ISS-03) ---- */
const dialogStack: symbol[] = []

function pickInitialFocus(panel: HTMLElement): HTMLElement {
  const explicit = panel.querySelector<HTMLElement>('[data-autofocus]')
  if (explicit) return explicit
  const field = panel.querySelector<HTMLElement>(
    'textarea:not([disabled]), input:not([disabled]):not([type="hidden"]), select:not([disabled])',
  )
  if (field) return field
  const nonClose = Array.from(panel.querySelectorAll<HTMLElement>(FOCUSABLE_SELECTOR)).find(
    (n) => !n.hasAttribute('data-dialog-close'),
  )
  return nonClose ?? panel
}

function useDialogLifecycle(
  open: boolean,
  onClose: () => void,
  panelRef: React.RefObject<HTMLDivElement | null>,
) {
  // Always call the LATEST onClose without re-running the focus effect when its identity changes.
  const onCloseRef = useRef(onClose)
  useEffect(() => {
    onCloseRef.current = onClose
  })

  useEffect(() => {
    if (!open) return
    const id = Symbol('dialog')
    dialogStack.push(id)
    const previousFocus = document.activeElement as HTMLElement | null
    const prevOverflow = document.body.style.overflow
    document.body.style.overflow = 'hidden'

    const focusTimer = window.setTimeout(() => {
      const panel = panelRef.current
      if (panel && !panel.contains(document.activeElement)) {
        pickInitialFocus(panel).focus()
      }
    }, 10)

    const onKeyDown = (e: KeyboardEvent) => {
      if (dialogStack[dialogStack.length - 1] !== id) return // only the top-most dialog reacts
      if (e.key === 'Escape') {
        e.preventDefault()
        onCloseRef.current()
        return
      }
      if (e.key === 'Tab' && panelRef.current) {
        const nodes = Array.from(panelRef.current.querySelectorAll<HTMLElement>(FOCUSABLE_SELECTOR))
        if (nodes.length === 0) {
          e.preventDefault()
          panelRef.current.focus()
          return
        }
        const first = nodes[0]
        const last = nodes[nodes.length - 1]
        const active = document.activeElement
        if (e.shiftKey && (active === first || active === panelRef.current)) {
          e.preventDefault()
          last.focus()
        } else if (!e.shiftKey && active === last) {
          e.preventDefault()
          first.focus()
        }
      }
    }

    window.addEventListener('keydown', onKeyDown)
    return () => {
      window.clearTimeout(focusTimer)
      window.removeEventListener('keydown', onKeyDown)
      const idx = dialogStack.indexOf(id)
      if (idx >= 0) dialogStack.splice(idx, 1)
      document.body.style.overflow = prevOverflow
      if (previousFocus && previousFocus.isConnected) previousFocus.focus?.()
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps -- panelRef is a stable ref object
  }, [open])
}
export function Modal({
  open,
  onClose,
  title,
  children,
  footer,
  maxWidthClass = 'sm:max-w-lg',
}: {
  open: boolean
  onClose: () => void
  title: string
  children: React.ReactNode
  footer?: React.ReactNode
  maxWidthClass?: string
}) {
  const panelRef = useRef<HTMLDivElement>(null)
  useDialogLifecycle(open, onClose, panelRef)

  if (!open) return null

  return (
    <div
      className="fixed inset-0 z-50 flex items-end sm:items-center justify-center bg-black/50 p-0 sm:p-4"
      role="dialog"
      aria-modal="true"
      aria-label={title}
      onMouseDown={(e) => {
        if (e.target === e.currentTarget) onClose()
      }}
    >
      <div
        ref={panelRef}
        tabIndex={-1}
        className={cn(
          'w-full rounded-t-[26px] sm:rounded-[var(--radius-lg)] bg-[var(--color-bg)] border border-[var(--color-line)] shadow-[var(--shadow-pop)] overflow-hidden pb-safe',
          maxWidthClass,
        )}
      >
        {/* Mobile bottom-sheet handle */}
        <div className="flex justify-center pt-2 pb-0.5 sm:hidden bg-[var(--color-parchment)]">
          <span className="h-1.5 w-12 rounded-full bg-[var(--color-line)]" aria-hidden />
        </div>
        <div className="flex items-center justify-between border-b border-[var(--color-line)] bg-[var(--color-parchment)] px-4 sm:px-5 py-3.5">
          <h2 className="text-base sm:text-lg font-extrabold text-[var(--color-navy)]">{title}</h2>
          <button
            type="button"
            onClick={onClose}
            data-dialog-close
            aria-label="إغلاق النافذة"
            className="min-h-10 min-w-10 grid place-items-center rounded-lg hover:bg-black/5"
          >
            <X className="size-5" />
          </button>
        </div>
        <div className="p-4 sm:p-5 max-h-[78dvh] overflow-y-auto space-y-4">{children}</div>
        {footer && (
          <div className="flex flex-wrap justify-end gap-2 border-t border-[var(--color-line)] bg-[var(--color-surface-warm)] px-4 sm:px-5 py-3">
            {footer}
          </div>
        )}
      </div>
    </div>
  )
}

export function Drawer({
  open,
  onClose,
  title,
  children,
}: {
  open: boolean
  onClose: () => void
  title: string
  children: React.ReactNode
}) {
  const panelRef = useRef<HTMLDivElement>(null)
  useDialogLifecycle(open, onClose, panelRef)

  if (!open) return null

  return (
    <div
      className="fixed inset-0 z-50 flex justify-start bg-black/45"
      role="dialog"
      aria-modal="true"
      aria-label={title}
      onMouseDown={(e) => {
        if (e.target === e.currentTarget) onClose()
      }}
    >
      <div ref={panelRef} tabIndex={-1} className="h-full w-80 max-w-[88vw] bg-[var(--color-bg)] border-e border-[var(--color-line)] shadow-[var(--shadow-pop)] flex flex-col">
        <div className="flex items-center justify-between border-b border-[var(--color-line)] bg-[var(--color-parchment)] px-4 py-3.5">
          <h2 className="text-base font-extrabold text-[var(--color-navy)]">{title}</h2>
          <button
            type="button"
            onClick={onClose}
            data-dialog-close
            aria-label="إغلاق القائمة"
            className="min-h-10 min-w-10 grid place-items-center rounded-lg hover:bg-black/5"
          >
            <X className="size-5" />
          </button>
        </div>
        <div className="flex-1 overflow-y-auto p-4 space-y-3">{children}</div>
      </div>
    </div>
  )
}

export function Tabs<K extends string>({
  tabs,
  active,
  onChange,
}: {
  tabs: { key: K; label: string; badge?: number }[]
  active: K
  onChange: (key: K) => void
}) {
  return (
    <div
      role="tablist"
      className="flex items-center gap-1.5 overflow-x-auto scroll-thin rounded-[var(--radius-lg)] bg-[var(--color-parchment)] p-1.5 border border-[var(--color-line)]"
    >
      {tabs.map((tab) => {
        const isSelected = tab.key === active
        return (
          <button
            key={tab.key}
            type="button"
            role="tab"
            aria-selected={isSelected}
            onClick={() => onChange(tab.key)}
            className={cn(
              'min-h-10 shrink-0 rounded-[var(--radius-md)] px-4 py-2 text-sm font-bold transition-colors inline-flex items-center gap-1.5',
              isSelected
                ? 'bg-[var(--color-navy)] text-[#fffaec] shadow-xs'
                : 'text-[var(--color-charcoal)] hover:bg-white/60',
            )}
          >
            <span>{tab.label}</span>
            {tab.badge !== undefined && tab.badge > 0 && (
              <span
                className={cn(
                  'rounded-full px-2 py-0.5 text-[11px] font-extrabold',
                  isSelected ? 'bg-[#fffaec] text-[var(--color-navy)]' : 'bg-[var(--color-navy)]/10 text-[var(--color-navy)]',
                )}
              >
                {formatNumber(tab.badge)}
              </span>
            )}
          </button>
        )
      })}
    </div>
  )
}

export function Pagination({
  page,
  pageSize,
  total,
  onPageChange,
}: {
  page: number
  pageSize: number
  total: number
  onPageChange: (nextUiPage: number) => void
}) {
  const totalPages = Math.max(1, Math.ceil(total / Math.max(1, pageSize)))
  if (totalPages <= 1) return null

  return (
    <nav aria-label="ترقيم الصفحات" className="mt-6 flex flex-wrap items-center justify-center gap-2">
      <Button variant="outline" size="sm" disabled={page <= 1} onClick={() => onPageChange(page - 1)}>
        <ChevronRight className="size-4" /> السابق
      </Button>
      <span className="px-3 text-sm font-bold text-[var(--color-navy)]">
        صفحة {formatNumber(page)} من {formatNumber(totalPages)}
      </span>
      <Button variant="outline" size="sm" disabled={page >= totalPages} onClick={() => onPageChange(page + 1)}>
        التالي <ChevronLeft className="size-4" />
      </Button>
    </nav>
  )
}

/* ==================== 8. TOAST NOTIFICATIONS (Mobile Bottom-Nav Safe) ==================== */
export type ToastTone = 'success' | 'danger' | 'info'
interface ToastItem {
  id: number
  text: string
  tone: ToastTone
}

const ToastContext = createContext<(text: string, tone?: ToastTone) => void>(() => {})
export const useToast = () => useContext(ToastContext)

export function ToastProvider({ children }: { children: React.ReactNode }) {
  const [items, setItems] = useState<ToastItem[]>([])

  const push = useCallback((text: string, tone: ToastTone = 'info') => {
    const id = Date.now() + Math.random()
    setItems((prev) => [...prev, { id, text, tone }])
    window.setTimeout(() => {
      setItems((prev) => prev.filter((t) => t.id !== id))
    }, 4000)
  }, [])

  return (
    <ToastContext.Provider value={push}>
      {children}
      <div
        aria-live="polite"
        className="fixed bottom-20 lg:bottom-5 inset-x-4 sm:inset-x-auto sm:start-5 z-50 flex flex-col gap-2 sm:max-w-sm pointer-events-none"
      >
        {items.map((t) => (
          <div
            key={t.id}
            className={cn(
              'pointer-events-auto rounded-[var(--radius-md)] px-4 py-3 text-sm font-bold shadow-[var(--shadow-pop)] border',
              t.tone === 'success' && 'bg-[var(--color-success)] text-white border-white/20',
              t.tone === 'danger' && 'bg-[var(--color-danger)] text-white border-white/20',
              t.tone === 'info' && 'bg-[var(--color-navy)] text-[#fffaec] border-white/15',
            )}
          >
            {t.text}
          </div>
        ))}
      </div>
    </ToastContext.Provider>
  )
}
