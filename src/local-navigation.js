// Browser backup I/O; presentation uses the recovered My boards menu.
const input=document.createElement('input');
input.id='local-import-file';input.type='file';input.accept='.json,application/json';input.hidden=true;
document.body.append(input);
const notify=message=>window.dispatchEvent(new CustomEvent('local-backup-message',{detail:message}));
window.localBackups={
 export:boardId=>exportBackup(boardId).catch(error=>notify(error.message)),
 restore:()=>input.click()
};
async function exportBackup(boardId=null){
 if(localApp.uploading()){notify('Images are still uploading. Please wait before exporting a backup.');return;}
 await window.localFlush();
 if(window.localPendingSnapshot){notify('Save is pending. Retry export after saving.');return;}
 const snapshot=localApp.snapshot(boardId);
 const assets=[];
 for(const asset of await browserDB.assets()){
  if(boardId&&!snapshot.data.includes(asset.id.replace(/\.thumbnail$/,'')))continue;
  const data=await new Promise((resolve,reject)=>{const reader=new FileReader();reader.onload=()=>resolve(reader.result.split(',')[1]);reader.onerror=()=>reject(reader.error);reader.readAsDataURL(asset.blob);});
  assets.push({id:asset.id,type:asset.blob.type,data});
 }
 const backup={format:'boards-backup-v1',document:snapshot,assets};
 const url=URL.createObjectURL(new Blob([JSON.stringify(backup)],{type:'application/json'}));const link=document.createElement('a');link.href=url;link.download='boards-backup.json';link.click();setTimeout(()=>URL.revokeObjectURL(url),1000);
};
input.onchange=async event=>{
 const file=event.target.files[0];if(!file)return;
 try{
  const backup=JSON.parse(await file.text());
  if((typeof backup.format!=='string'||!backup.format.endsWith('-backup-v1'))||!Array.isArray(backup.assets))throw Error('Unrecognized backup');
  localApp.validateSnapshot(backup.document);
  if(!confirm('Replace your current board library with this backup? Export a backup first if you want to keep the current library.')){input.value='';return;}
  await window.localFlush();if(window.localPendingSnapshot)throw Error('Current save is pending');
  const restored={...backup.document,revision:Math.max(Date.now(),localApp.snapshot().revision+1)};
  const assets=backup.assets.map(asset=>({id:asset.id,blob:new Blob([Uint8Array.from(atob(asset.data),c=>c.charCodeAt(0))],{type:asset.type})}));
  await browserDB.restore(restored,assets);
  try{localStorage.setItem('boards.document.v1',JSON.stringify(restored));}catch{}
  location.reload();
 }catch(error){notify(error.message);}
 event.target.value='';
};

