// Shows the app's notifications and answers clicks on them. A phone's browser shows a page's
// notifications only through a service worker. It caches nothing and never touches the page's requests.
self.addEventListener('install', () => self.skipWaiting())
self.addEventListener('activate', event => event.waitUntil(self.clients.claim()))

self.addEventListener('notificationclick', event => {
    event.notification.close()
    const data = event.notification.data || {}
    event.waitUntil(
        self.clients.matchAll({ type: 'window', includeUncontrolled: true }).then(pages => {
            // The page knows what the notification was about, so it opens it, in the right account.
            pages.forEach(page => page.postMessage({ amethystNotification: data.id }))
            const page = pages.find(page => page.focused) || pages.find(page => page.visibilityState === 'visible') || pages[0]
            // The tab was closed since: a new one opens at the note.
            return page ? page.focus() : self.clients.openWindow(new URL('./' + (data.address || ''), self.location.href).href)
        }).catch(() => {})
    )
})
