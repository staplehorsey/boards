// Service worker of the local app: network-first caching of the app's own
// files so the library opens offline. Mirrors the reference host's sw.js
// (built into dist/ by scripts/build-static.mjs).
// TODO(port): /local/assets/ (uploaded images and files kept in IndexedDB),
// when attachments are ported.
const CACHE = 'boards-next-static-v1';
const CORE = [
  '/',
  '/js/main.js',
  '/s/css/fonts.min_0e4a678dc96c27a92828a6728183459c.css',
  '/s/css/bundle.min_606de02d69b065c57278f77c2b243cf7.css'
];

self.addEventListener('install', event => event.waitUntil((async () => {
  const cache = await caches.open(CACHE);
  await cache.addAll(CORE);
  await self.skipWaiting();
})()));

self.addEventListener('activate', event => event.waitUntil(self.clients.claim()));

self.addEventListener('fetch', event => {
  const url = new URL(event.request.url);
  if (url.origin !== self.location.origin) return;
  if (event.request.method !== 'GET' || url.pathname.startsWith('/local/') || url.pathname.startsWith('/api/') ||
      url.pathname.startsWith('/auth/') || url.pathname.startsWith('/invite/') || url.pathname === '/app-config') return;
  event.respondWith((async () => {
    const cache = await caches.open(CACHE);
    try {
      const response = await fetch(event.request);
      if (response.ok) {
        await cache.put(event.request, response.clone());
        if (event.request.mode === 'navigate') await cache.put('/', response.clone());
      }
      return response;
    } catch (error) {
      const cached = await cache.match(event.request) || (event.request.mode === 'navigate' ? await cache.match('/') : null);
      if (cached) return cached;
      throw error;
    }
  })());
});
