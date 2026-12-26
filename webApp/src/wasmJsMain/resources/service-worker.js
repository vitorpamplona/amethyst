// Opens the site when there is no network, shows its notifications and answers clicks on them (a
// phone's browser shows a page's notifications only through a service worker).
const CACHE = 'amethyst-site'

// Named after their contents, or their version, so the browser's own cache keeps them for good
// (_headers). A second copy here would cost 60 MB, and the browser's compiled copy of the app.
const KEPT_BY_BROWSER = /\.wasm$|\/fallback-fonts\//

self.addEventListener('install', () => self.skipWaiting())
self.addEventListener('activate', event => event.waitUntil(self.clients.claim()))

// The network first, always: the texts and the code that reads them must be of the same version.
self.addEventListener('fetch', event => {
    const request = event.request
    const url = new URL(request.url)
    if (request.method !== 'GET' || url.origin !== self.location.origin || request.headers.has('range')) return
    if (KEPT_BY_BROWSER.test(url.pathname)) return
    event.respondWith(
        fetch(request).then(response => {
            if (response.ok) {
                const copy = response.clone()
                event.waitUntil(caches.open(CACHE).then(cache => cache.put(request, copy)).catch(() => {}))
            }
            return response
        }).catch(async error => {
            const kept = await caches.match(request, { ignoreSearch: request.mode === 'navigate' })
            if (kept) return kept
            throw error
        })
    )
})

self.addEventListener('notificationclick', event => {
    event.notification.close()
    const data = event.notification.data || {}
    event.waitUntil(
        self.clients.matchAll({ type: 'window', includeUncontrolled: true }).then(pages => {
            // The page knows what the notification was about, so it opens it, in the right account.
            pages.forEach(page => page.postMessage({ amethystNotification: data.id, note: data.note || '', account: data.account || '' }))
            const page = pages.find(page => page.focused) || pages.find(page => page.visibilityState === 'visible') || pages[0]
            // The tab was closed since: a new one opens at the note.
            return page ? page.focus() : self.clients.openWindow(new URL('./' + (data.address || ''), self.location.href).href)
        }).catch(() => {})
    )
})
