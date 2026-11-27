import React, { useState } from 'react'
import { Link } from 'react-router-dom'
import { Clock, Copy, Home, PhoneCall, RefreshCw, ShieldAlert, Smartphone, WifiOff } from 'lucide-react'
import { SUPPORT_CONTACT } from '@/api/config'
import { roleHomePath, useAuth } from '@/auth/AuthContext'
import { Alert, Badge, Button, Card } from '@/components/ui'
import { SAIDI_ERROR_COPY } from '@/constants/saidi-dictionary'

interface SaidiErrorFrameProps {
  badgeText: string
  badgeTone: 'danger' | 'warning' | 'info' | 'sage'
  headline: string
  explanation: string
  illustrationSrc: string
  iconNode?: React.ReactNode
  extraContent?: React.ReactNode
  actions: React.ReactNode
}

function SaidiErrorFrame({
  badgeText,
  badgeTone,
  headline,
  explanation,
  illustrationSrc,
  iconNode,
  extraContent,
  actions,
}: SaidiErrorFrameProps) {
  return (
    <div className="mx-auto w-full max-w-xl px-4 py-10 sm:py-16">
      <Card
        tone="parchment"
        className="relative overflow-hidden border-2 border-[var(--color-line)] p-6 sm:p-10 text-center space-y-5 shadow-[var(--shadow-pop)]"
      >
        {/* Subtle heritage corner motif */}
        <img
          src="/assets/36a4c.svg"
          alt=""
          aria-hidden
          className="pointer-events-none select-none absolute -top-20 -left-20 size-44 opacity-35"
        />
        <img
          src="/assets/23fef.png"
          alt=""
          aria-hidden
          className="pointer-events-none select-none hidden sm:block absolute top-6 right-6 w-14 opacity-45"
        />

        <div className="relative z-10 flex flex-col items-center gap-4">
          <div className="relative flex items-center justify-center">
            <img
              src={illustrationSrc}
              alt=""
              width={160}
              height={110}
              className="h-24 sm:h-28 w-auto object-contain drop-shadow-xs"
            />
            {iconNode && (
              <span className=" -ms-3 mt-12 grid size-10 place-items-center rounded-2xl bg-[var(--color-navy)] text-[#fffaec] shadow-md">
                {iconNode}
              </span>
            )}
          </div>

          <Badge tone={badgeTone}>{badgeText}</Badge>

          <h1 className="font-display text-2xl sm:text-3xl font-extrabold text-[var(--color-navy)] leading-snug">
            {headline}
          </h1>

          <p className="max-w-md text-sm sm:text-base text-[var(--color-charcoal)] leading-relaxed">{explanation}</p>

          {extraContent && <div className="w-full text-right">{extraContent}</div>}

          <div className="flex flex-col sm:flex-row flex-wrap items-stretch sm:items-center justify-center gap-2.5 w-full sm:w-auto pt-2">
            {actions}
          </div>
        </div>
      </Card>
    </div>
  )
}

/* ==================== 1. 403 FORBIDDEN («رايح فين يا ولد؟!») ==================== */
export function ForbiddenPage() {
  const { user } = useAuth()
  const copy = SAIDI_ERROR_COPY.FORBIDDEN_403

  return (
    <SaidiErrorFrame
      badgeText={copy.badge}
      badgeTone="danger"
      headline={copy.headline}
      explanation={copy.explanation}
      illustrationSrc="/assets/86d48.png"
      iconNode={<ShieldAlert className="size-5" />}
      actions={
        <>
          <Link to={roleHomePath(user?.role)} className="w-full sm:w-auto">
            <Button variant="primary" size="lg" className="w-full">
              <Home className="size-4" /> {copy.primaryCta}
            </Button>
          </Link>
          <Link to="/" className="w-full sm:w-auto">
            <Button variant="outline" size="lg" className="w-full">
              {copy.secondaryCta}
            </Button>
          </Link>
        </>
      }
    />
  )
}

/* ==================== 2. 404 NOT FOUND («يا ولد العم.. الدرب ده مقطوع!») ==================== */
export function NotFoundPage() {
  const { user } = useAuth()
  const copy = SAIDI_ERROR_COPY.NOT_FOUND_404

  return (
    <SaidiErrorFrame
      badgeText={copy.badge}
      badgeTone="warning"
      headline={copy.headline}
      explanation={copy.explanation}
      illustrationSrc="/assets/60149.png"
      actions={
        <>
          <Link to={user ? roleHomePath(user.role) : '/'} className="w-full sm:w-auto">
            <Button variant="primary" size="lg" className="w-full">
              {user ? 'ارجع لساحتك' : copy.primaryCta}
            </Button>
          </Link>
          <Link to="/courses" className="w-full sm:w-auto">
            <Button variant="sage" size="lg" className="w-full">
              {copy.secondaryCta}
            </Button>
          </Link>
        </>
      }
    />
  )
}

/* ==================== 3. 401 SESSION EXPIRED (Single Active Session D-013) ==================== */
export function SessionExpiredPage() {
  const copy = SAIDI_ERROR_COPY.SESSION_EXPIRED_401

  return (
    <SaidiErrorFrame
      badgeText={copy.badge}
      badgeTone="warning"
      headline={copy.headline}
      explanation={copy.explanation}
      illustrationSrc="/assets/8459e.png"
      iconNode={<Clock className="size-5" />}
      actions={
        <>
          <Link to="/login" className="w-full sm:w-auto">
            <Button variant="primary" size="lg" className="w-full">
              {copy.primaryCta}
            </Button>
          </Link>
          <Link to="/" className="w-full sm:w-auto">
            <Button variant="outline" size="lg" className="w-full">
              {copy.secondaryCta}
            </Button>
          </Link>
        </>
      }
    />
  )
}

/* ==================== 4. SEC-008 DEVICE BLOCKED (Single Student Device D-021) ==================== */
export function DeviceBlockedPage() {
  const copy = SAIDI_ERROR_COPY.DEVICE_BLOCKED_SEC008

  return (
    <SaidiErrorFrame
      badgeText={copy.badge}
      badgeTone="danger"
      headline={copy.headline}
      explanation={copy.explanation}
      illustrationSrc="/assets/8459e.png"
      iconNode={<Smartphone className="size-5" />}
      extraContent={
        <Alert tone="info" title="كيف تفك ربط الجهاز القديم في دقيقة؟">
          تواصل مع <strong>باب العون</strong> (واتساب وهاتف) على الرقم{' '}
          <a href={SUPPORT_CONTACT.phoneHref} className="ltr font-bold underline underline-offset-2">
            {SUPPORT_CONTACT.phone}
          </a>{' '}
          أو البريد{' '}
          <a href={SUPPORT_CONTACT.emailHref} className="ltr font-bold underline underline-offset-2">
            {SUPPORT_CONTACT.email}
          </a>{' '}
          واذكر رقم موبايلك المسجل ليتم تصفير الجهاز فورًا.
        </Alert>
      }
      actions={
        <>
          <Link to="/login" className="w-full sm:w-auto">
            <Button variant="primary" size="lg" className="w-full">
              {copy.primaryCta}
            </Button>
          </Link>
          <a href={SUPPORT_CONTACT.phoneHref} className="w-full sm:w-auto">
            <Button variant="sage" size="lg" className="w-full">
              <PhoneCall className="size-4" /> اتصال بباب العون
            </Button>
          </a>
          <a
            href={SUPPORT_CONTACT.whatsappUrl}
            target="_blank"
            rel="noopener noreferrer"
            className="w-full sm:w-auto"
          >
            <Button variant="outline" size="lg" className="w-full">
              مراسلة واتساب
            </Button>
          </a>
        </>
      }
    />
  )
}

/* ==================== 5. OFFLINE / WEAK NETWORK SHELL ==================== */
export function OfflinePage() {
  const [online, setOnline] = useState(() => (typeof navigator !== 'undefined' ? navigator.onLine : true))
  const copy = SAIDI_ERROR_COPY.OFFLINE_NETWORK

  return (
    <SaidiErrorFrame
      badgeText={online ? 'متصل بالشبكة الآن ✓' : copy.badge}
      badgeTone={online ? 'sage' : 'warning'}
      headline={copy.headline}
      explanation={copy.explanation}
      illustrationSrc="/assets/60149.png"
      iconNode={<WifiOff className="size-5" />}
      actions={
        <>
          <Button
            variant="primary"
            size="lg"
            className="w-full sm:w-auto"
            onClick={() => {
              const current = navigator.onLine
              setOnline(current)
              if (current && window.history.length > 1) {
                window.history.back()
              }
            }}
          >
            <RefreshCw className="size-4" /> {copy.primaryCta}
          </Button>
          <Link to="/" className="w-full sm:w-auto">
            <Button variant="outline" size="lg" className="w-full">
              {copy.secondaryCta}
            </Button>
          </Link>
        </>
      }
    />
  )
}

/* ==================== 6. 500 SERVER / UNEXPECTED ERROR ==================== */
export function ServerErrorPage({
  correlationId,
  onReset,
}: {
  correlationId?: string
  onReset?: () => void
}) {
  const [copied, setCopied] = useState(false)
  const copy = SAIDI_ERROR_COPY.SERVER_ERROR_500

  const copyCorrelation = async () => {
    if (!correlationId) return
    try {
      await navigator.clipboard.writeText(correlationId)
      setCopied(true)
      window.setTimeout(() => setCopied(false), 2000)
    } catch {
      /* ignore clipboard denial */
    }
  }

  return (
    <SaidiErrorFrame
      badgeText={copy.badge}
      badgeTone="danger"
      headline={copy.headline}
      explanation={copy.explanation}
      illustrationSrc="/assets/86d48.png"
      extraContent={
        correlationId ? (
          <Alert
            tone="warning"
            title="رقم تتبع العملية لباب العون"
            action={
              <Button variant="outline" size="sm" onClick={copyCorrelation}>
                <Copy className="size-3.5" /> {copied ? 'تم النسخ' : 'نسخ'}
              </Button>
            }
          >
            <code className="ltr font-bold text-xs">{correlationId}</code>
          </Alert>
        ) : undefined
      }
      actions={
        <>
          <Button
            variant="primary"
            size="lg"
            className="w-full sm:w-auto"
            onClick={() => {
              if (onReset) onReset()
              else window.location.reload()
            }}
          >
            <RefreshCw className="size-4" /> {copy.primaryCta}
          </Button>
          <a href="/" className="w-full sm:w-auto">
            <Button variant="outline" size="lg" className="w-full">
              {copy.secondaryCta}
            </Button>
          </a>
        </>
      }
    />
  )
}
