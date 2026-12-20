// Cache only files in this app. Never intercept live radio, imports or remote catalog checks.
const prefix = 'wanderdial-play-'
const version = prefix + '__VERSION__'
const root = self.registration.scope
const files = __ASSETS__
const urls = new Set(files.map(file => new URL(file,root).href))
self.addEventListener('install',event => {
  event.waitUntil((async () => {
    const storage = await caches.open(version)
    await storage.addAll([...urls].map(url => new Request(url,{cache:'no-cache'})))
  })())
})
// Let existing sessions finish before adopting an update. Never reload during playback.
self.addEventListener('activate',event => {
  event.waitUntil((async () => {
    for (const name of await caches.keys()) {
      if (name.startsWith(prefix) && name !== version) await caches.delete(name)
    }
    await self.clients.claim()
  })())
})
self.addEventListener('fetch',event => {
  const req = event.request
  if (req.method !== 'GET' || !req.url.startsWith(root) || req.headers.has('Range')) return
  const url = new URL(req.url)
  if (req.mode === 'navigate') {
    url.search = ''
    if (url.href === root) url.pathname += 'index.html'
  }
  if (!urls.has(url.href)) return
  event.respondWith((async () => {
    const storage = await caches.open(version)
    return (await storage.match(url.href)) || fetch(req)
  })())
})
