importScripts('/src/browser-db.js');
const CACHE='boards-static-v2';
const CORE=['/','/src/bootstrap.js','/src/browser-db.js','/src/local-navigation.js','/src/local.css','/s/app/shared.D2EB490E9C2D9B9A7C4E99BCAE739DF6.js','/s/app/main.46CA542C4A9D85BA00107A1EBC1590C7.js','/s/css/fonts.min_0e4a678dc96c27a92828a6728183459c.css','/s/css/bundle.min_606de02d69b065c57278f77c2b243cf7.css'];
self.addEventListener('install',event=>event.waitUntil((async()=>{const cache=await caches.open(CACHE);await cache.addAll(CORE);await self.skipWaiting();})()));
self.addEventListener('activate',event=>event.waitUntil(self.clients.claim()));
self.addEventListener('fetch',event=>{
 const url=new URL(event.request.url);
 if(url.origin!==self.location.origin)return;
 if(url.pathname.startsWith('/local/assets/')){
  event.respondWith((async()=>{
   try{
    const id=url.pathname.slice('/local/assets/'.length);
    if(event.request.method==='POST'&&id.endsWith('/complete')){await browserDB.complete(id.slice(0,-9));return new Response(null,{status:200});}
    if(event.request.method==='PUT'){await browserDB.put('assets',id,await event.request.blob());return new Response(null,{status:200});}
    const blob=await browserDB.get('assets',id);
    return blob?new Response(blob,{headers:{'Content-Type':blob.type}}):new Response('Asset not found',{status:404});
   }catch(error){return new Response(String(error),{status:500});}
  })());return;
 }
 if(event.request.method!=='GET'||url.pathname.startsWith('/local/')||url.pathname.startsWith('/api/'))return;
 event.respondWith((async()=>{
  const cache=await caches.open(CACHE);
  try{
   const response=await fetch(event.request);
   if(response.ok){await cache.put(event.request,response.clone());if(event.request.mode==='navigate')await cache.put('/',response.clone());}
   return response;
  }catch(error){
   const cached=await cache.match(event.request)|| (event.request.mode==='navigate'?await cache.match('/'):null);
   if(cached)return cached;
   throw error;
  }
 })());
});
