const SHELL_CACHE = 'taleb-saidi-shell-v1'
const PRECACHE_URLS = ['/', '/offline.html', '/manifest.webmanifest', '/favicon.png']

self.addEventListener('install', (event) => {
  event.waitUntil(
    caches.open(SHELL_CACHE).then((cache) => cache.addAll(PRECACHE_URLS)).then(() => self.skipWaiting()),
  )
})

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches
      .keys()
      .then((keys) => Promise.all(keys.filter((k) => k !== SHELL_CACHE).map((k) => caches.delete(k))))
      .then(() => self.clients.claim()),
  )
})

/**
 * Security Rule (FE-001 / FE-012 / MED-005 / MED-008):
 * NEVER cache `/api/**`, signed HLS streams (`.m3u8`, `.ts`), or signed PDF downloads.
 * Only static app-shell assets and navigation fallback to `/offline.html` are cached.
 */
self.addEventListener('fetch', (event) => {
  const req = event.request
  if (req.method !== 'GET') return

  const url = new URL(req.url)
  if (
    url.origin !== self.location.origin ||
    url.pathname.startsWith('/api/') ||
    url.pathname.startsWith('/actuator/') ||
    url.pathname.endsWith('.m3u8') ||
    url.pathname.endsWith('.ts')
  ) {
    return
  }

  if (req.mode === 'navigate') {
    event.respondWith(
      fetch(req).catch(async () => {
        const cachedIndex = await caches.match('/')
        if (cachedIndex) return cachedIndex
        return caches.match('/offline.html')
      }),
    )
    return
  }

  event.respondWith(
    caches.match(req).then((cached) => {
      if (cached) return cached
      return fetch(req).then((networkRes) => {
        if (networkRes.ok && (url.pathname.startsWith('/assets/') || url.pathname.endsWith('.woff2'))) {
          const clone = networkRes.clone()
          caches.open(SHELL_CACHE).then((c) => c.put(req, clone))
        }
        return networkRes
      })
    }),
  )
})
