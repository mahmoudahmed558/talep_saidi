import { useEffect, useState } from 'react'
import { Download, Smartphone, X } from 'lucide-react'
import { Button } from '@/components/ui'

interface BeforeInstallPromptEvent extends Event {
  prompt: () => Promise<void>
  userChoice: Promise<{ outcome: 'accepted' | 'dismissed' }>
}

const DISMISS_KEY = 'ts.pwa.install.dismissed'

/**
 * Progressive Web App (PWA) mobile install banner (FE-012).
 * Captures `beforeinstallprompt` on Android/Chrome/Edge so students can pin «طالب صعيدي»
 * to their home screen without ever caching sensitive `/api/**` or signed media URLs.
 */
export function PwaInstallPrompt() {
  const [deferredPrompt, setDeferredPrompt] = useState<BeforeInstallPromptEvent | null>(null)
  const [dismissed, setDismissed] = useState(() => {
    try {
      return localStorage.getItem(DISMISS_KEY) === '1'
    } catch {
      return false
    }
  })

  useEffect(() => {
    const handler = (e: Event) => {
      e.preventDefault()
      setDeferredPrompt(e as BeforeInstallPromptEvent)
    }
    window.addEventListener('beforeinstallprompt', handler)
    return () => window.removeEventListener('beforeinstallprompt', handler)
  }, [])

  if (!deferredPrompt || dismissed) return null

  const handleInstall = async () => {
    try {
      await deferredPrompt.prompt()
      const choice = await deferredPrompt.userChoice
      if (choice.outcome === 'accepted') {
        setDeferredPrompt(null)
      }
    } catch {
      /* ignore browser prompt errors */
    }
  }

  const handleDismiss = () => {
    setDismissed(true)
    try {
      localStorage.setItem(DISMISS_KEY, '1')
    } catch {
      /* ignore */
    }
  }

  return (
    <div
      role="region"
      aria-label="تثبيت تطبيق طالب صعيدي"
      className="bg-[var(--color-parchment)] border-b border-[var(--color-line)] px-3.5 py-2.5 text-xs sm:text-sm"
    >
      <div className="mx-auto max-w-7xl flex flex-wrap items-center justify-between gap-2">
        <div className="flex items-center gap-2 min-w-0">
          <Smartphone className="size-4 text-[var(--color-sage-dark)] shrink-0" aria-hidden />
          <span className="font-bold text-[var(--color-navy)]">
            ثبّت منصة «طالب صعيدي» على شاشة هاتفك لفتح أسرع وتجربة أوفر للباقة!
          </span>
        </div>
        <div className="flex items-center gap-2 shrink-0">
          <Button size="sm" variant="sage" onClick={() => void handleInstall()}>
            <Download className="size-3.5" /> تثبيت التطبيق
          </Button>
          <button
            type="button"
            onClick={handleDismiss}
            aria-label="إخفاء رسالة التثبيت"
            className="min-h-9 min-w-9 grid place-items-center rounded-lg hover:bg-black/5 text-[var(--color-muted)]"
          >
            <X className="size-4" />
          </button>
        </div>
      </div>
    </div>
  )
}
