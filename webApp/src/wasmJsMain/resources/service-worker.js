// Opens the site when there is no network, shows its notifications and answers clicks on them (a
// phone's browser shows a page's notifications only through a service worker).
const CACHE = 'amethyst-site'

// Named after their contents, or their version, so the copy in the browser's own cache is good however
// old it is. A second copy here would cost 60 MB.
const NEVER_CHANGES = /\.wasm$|\/fallback-fonts\//
// Opened with a login code in its address, which is not for keeping.
const NOT_KEPT = /\/openrouter\.html$/

self.addEventListener('install', () => self.skipWaiting())
self.addEventListener('activate', event => event.waitUntil(self.clients.claim()))

// The network first, always: the texts and the code that reads them must be of the same version.
// Each request says so itself, because a host may tell the browser something else: GitHub Pages has it
// keep every file for ten minutes, no more and no less.
self.addEventListener('fetch', event => {
    const request = event.request
    const url = new URL(request.url)
    if (request.method !== 'GET' || url.origin !== self.location.origin || request.headers.has('range')) return
    if (NOT_KEPT.test(url.pathname)) return
    if (NEVER_CHANGES.test(url.pathname)) return event.respondWith(fetch(request, { cache: 'force-cache' }))
    event.respondWith(
        fetch(request, { cache: 'no-cache' }).then(response => {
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

// What another app shares with the installed app (share_target, in manifest.webmanifest) is a form
// posted to this address, which no server answers. It is kept here, whether or not the app runs or
// someone is logged in, until the user picks what to do with it (ShareInbox.kt). Any site can post
// here too, so nothing in it is trusted, and only the newest ones are kept.
const SHARE_ADDRESS = new URL('./share', self.location.href)
const SHARES_KEPT = 5

self.addEventListener('fetch', event => {
    const request = event.request
    const url = new URL(request.url)
    if (request.method !== 'POST' || request.mode !== 'navigate') return
    if (url.origin !== SHARE_ADDRESS.origin || url.pathname !== SHARE_ADDRESS.pathname) return
    event.respondWith(
        keepShare(request)
            .catch(error => console.warn('A share was lost:', error))
            .then(() => Response.redirect(new URL('./', self.location.href).href, 303))
    )
})

async function keepShare(request) {
    const id = Date.now() + '-' + crypto.randomUUID()
    let share = { id: id, title: '', text: '', url: '', files: [], lostFiles: true }
    try {
        const form = await request.formData()
        const text = name => typeof form.get(name) === 'string' ? form.get(name).slice(0, 100000) : ''
        const files = form.getAll('files').filter(file => file instanceof File && file.size > 0)
        share = { id: id, title: text('title'), text: text('text'), url: text('url'), files: files, lostFiles: false }
        if (!files.length && !(share.title + share.text + share.url).trim()) return
        await storeShare(share)
    } catch (error) {
        // No room for the files: the words are kept, and the app says the rest is gone.
        await storeShare({ ...share, files: [], lostFiles: true })
    }
    const running = new BroadcastChannel('amethyst-shares')
    running.postMessage({ share: id })
    running.close()
}

// ShareInbox.kt reads and empties it: the names, the version and the fields are the same there.
function storeShare(share) {
    return new Promise((resolve, reject) => {
        const opening = indexedDB.open('amethyst-shares', 1)
        opening.onupgradeneeded = () => opening.result.createObjectStore('shares', { keyPath: 'id' })
        opening.onerror = () => reject(opening.error)
        opening.onsuccess = () => {
            const db = opening.result
            const transaction = db.transaction('shares', 'readwrite')
            const shares = transaction.objectStore('shares')
            transaction.oncomplete = () => { db.close(); resolve() }
            transaction.onabort = () => { db.close(); reject(transaction.error) }
            const ids = shares.getAllKeys()
            ids.onsuccess = () => {
                ids.result.slice(0, Math.max(0, ids.result.length + 1 - SHARES_KEPT)).forEach(old => shares.delete(old))
                shares.put(share)
            }
        }
    })
}

self.addEventListener('notificationclick', event => {
    event.notification.close()
    const data = event.notification.data || {}
    event.waitUntil(
        self.clients.matchAll({ type: 'window', includeUncontrolled: true }).then(async pages => {
            // The page knows what the notification was about, so it opens it, in the right account.
            pages.forEach(page => page.postMessage({ amethystNotification: data.id, note: data.note || '', account: data.account || '' }))
            const page = pages.find(page => page.focused) || pages.find(page => page.visibilityState === 'visible') || pages[0]
            // The tab was closed since: a new one opens at the note, or at what it finds kept here
            // (WebNotifications.takeKeptClick): a private chat has no address to leave in a history.
            if (!page && !data.address && data.note) {
                const kept = new Response(JSON.stringify({ id: data.id, note: data.note, account: data.account || '', clickedAt: Date.now() }))
                await caches.open('amethyst-clicked').then(cache => cache.put('notification-click', kept)).catch(() => {})
            }
            return page ? page.focus() : self.clients.openWindow(new URL('./' + (data.address || ''), self.location.href).href)
        }).catch(() => {})
    )
})
