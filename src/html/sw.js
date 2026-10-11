// Service worker of the local app: network-first caching of the app's own
// files so the library opens offline. Mirrors the reference host's sw.js
// (built into dist/ by scripts/build-reference.mjs).
// /local/assets/<id> answers the uploads the page keeps in its IndexedDB
// (database boards-browser-v1, store "assets": see local.browser-db), so the
// renderer's image cache and downloads can fetch them by URL.
const CACHE = 'boards-next-static-v1';
// The app's sub-path ('' at the root of the origin; dist:web --base sets it).
const BASE = '';
const CORE = [
  BASE + '/',
  BASE + '/js/main.js',
  BASE + '/s/css/fonts.min_0e4a678dc96c27a92828a6728183459c.css',
  BASE + '/s/css/bundle.min_606de02d69b065c57278f77c2b243cf7.css'
];

self.addEventListener('install', event => event.waitUntil((async () => {
  const cache = await caches.open(CACHE);
  await cache.addAll(CORE);
  await self.skipWaiting();
})()));

self.addEventListener('activate', event => event.waitUntil(self.clients.claim()));

const assetBlob = id => new Promise((resolve, reject) => {
  const open = indexedDB.open('boards-browser-v1', 1);
  open.onupgradeneeded = () => { open.result.createObjectStore('state'); open.result.createObjectStore('assets'); };
  open.onerror = () => reject(open.error);
  open.onsuccess = () => {
    const db = open.result;
    const request = db.transaction('assets').objectStore('assets').get(id);
    request.onsuccess = () => { db.close(); resolve(request.result); };
    request.onerror = () => { db.close(); reject(request.error); };
  };
});

self.addEventListener('fetch', event => {
  const url = new URL(event.request.url);
  if (url.origin !== self.location.origin) return;
  if (url.pathname.startsWith('/local/assets/') && event.request.method === 'GET') {
    event.respondWith((async () => {
      try {
        const blob = await assetBlob(decodeURIComponent(url.pathname.slice('/local/assets/'.length)));
        return blob ? new Response(blob, {headers: {'Content-Type': blob.type}}) : new Response('Asset not found', {status: 404});
      } catch (error) { return new Response(String(error), {status: 500}); }
    })());
    return;
  }
  if (event.request.method !== 'GET' || url.pathname.startsWith('/local/') || url.pathname.startsWith('/api/') ||
      url.pathname.startsWith('/auth/') || url.pathname.startsWith('/invite/') || url.pathname === '/app-config') return;
  // Under a sub-path, the rest of the origin isn't ours to cache.
  if (BASE && url.pathname !== BASE && !url.pathname.startsWith(BASE + '/')) return;
  event.respondWith((async () => {
    const cache = await caches.open(CACHE);
    try {
      const response = await fetch(event.request);
      if (response.ok) {
        await cache.put(event.request, response.clone());
        if (event.request.mode === 'navigate') await cache.put(BASE + '/', response.clone());
      }
      return response;
    } catch (error) {
      const cached = await cache.match(event.request) || (event.request.mode === 'navigate' ? await cache.match(BASE + '/') : null);
      if (cached) return cached;
      throw error;
    }
  })());
});
