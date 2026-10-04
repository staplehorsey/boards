const storageKey='boards.document.v1';
let flushPromise=null;
window.localFlush=()=>{
 if(flushPromise)return flushPromise;
 flushPromise=(async()=>{
  while(window.localPendingSnapshot){
   const snapshot=window.localPendingSnapshot;
   try{
    await browserDB.save(snapshot);
    if(window.localPendingSnapshot===snapshot)window.localPendingSnapshot=null;
    if(!window.localPendingSnapshot)window.dispatchEvent(new CustomEvent('local-save-ok'));
   }catch(error){window.dispatchEvent(new CustomEvent('local-save-error',{detail:String(error)}));return;}
  }
 })().finally(()=>{flushPromise=null;});
 return flushPromise;
};
window.addEventListener('online',()=>window.localFlush());
window.addEventListener('load',async()=>{
 try{
  let browserCopy=null;
  try{
   for(const key of Object.keys(localStorage).filter(key=>key===storageKey||key.endsWith('.document.v1'))){
    const copy=JSON.parse(localStorage.getItem(key));
    if(copy?.format===1&&typeof copy.data==='string'&&typeof copy.selected==='string'&&(!browserCopy||(copy.revision||0)>(browserCopy.revision||0)))browserCopy=copy;
   }
  }catch{};
  if(!('serviceWorker' in navigator))throw Error('Use a browser with service-worker support on HTTPS or localhost.');
  await navigator.serviceWorker.register('/sw.js');
  await navigator.serviceWorker.ready;
  if(!navigator.serviceWorker.controller)await new Promise(resolve=>navigator.serviceWorker.addEventListener('controllerchange',resolve,{once:true}));
  let stored=await browserDB.get('state','document');
  if(!stored&&window.localDiskMigration){
   // One-time migration from the earlier local-server version. Static hosts need no API.
   let legacy=null;
   try{const response=await fetch('/local/backup');if(response.ok&&response.headers.get('content-type')?.includes('application/json'))legacy=await response.json();}catch{}
   if(typeof legacy?.format==='string'&&legacy.format.endsWith('-backup-v1')){
    for(const asset of legacy.assets){const bytes=Uint8Array.from(atob(asset.data),c=>c.charCodeAt(0));await browserDB.put('assets',asset.id,new Blob([bytes],{type:asset.type}));}
    stored=legacy.document;
   }
  }
  window.localInitialSnapshot=(browserCopy?.revision||0)>(stored?.revision||0)?browserCopy:stored;
  if(window.localInitialSnapshot)await browserDB.save(window.localInitialSnapshot);
  app.main.init({server:{url:location.origin},'api-url':'','imager-url':location.origin,environment:'local',stylesheets:{bundle:{href:'/s/css/bundle.min_606de02d69b065c57278f77c2b243cf7.css',id:'bundle-css'},fonts:{href:'/s/css/fonts.min_0e4a678dc96c27a92828a6728183459c.css'}},'report-slow-events-threshold':5000});
  window.localApp.save();
  import('/src/local-navigation.js');
 }catch(error){document.getElementById('root').textContent='Could not open your local boards: '+error.message;console.error(error);}
});
window.addEventListener('visibilitychange',()=>{if(document.visibilityState==='hidden')window.localFlush();});
window.addEventListener('pagehide',()=>window.localFlush());
