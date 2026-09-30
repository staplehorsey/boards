/* Local host adapter for the recovered client. All drawing, selection, layout,
   text editing, object tools and history remain original client code. */
const localMap = (...pairs) => new $W.I(null, pairs.length / 2, pairs, null);
const localVector = values => $W.bd.B($W.Vc, $W.x(values));
const localArray = value => {const result=[]; for(let s=$W.n(value);s;s=$W.kb(s)) result.push($W.p(s)); return result;};
const localUserId = $W.Xd('11111111-1111-4111-8111-111111111111');
const localWorkspaceId = $W.Xd('22222222-2222-4222-8222-222222222222');
const localFolderId = $W.Xd('33333333-3333-4333-8333-333333333333');
const localTrashId=$W.Xd('44444444-4444-4444-8444-444444444444');
const localStorageKey = 'boards.document.v1';
let localReady = false;
let localRestoringHistory=false;
let localRevision = 0;
let localSaveTimer;
let localLastSnapshot = '';
const localGetItem = (state,id) => $W.W.I(state,$W.OA,$W.x([id]));
const localItems = state => localArray($W.ld($W.st.F(state))).flatMap(parent=>localArray($W.ld($W.st.F(vA.F(parent)))));
const localBoards = (state,includeDeleted=false) => localItems(state).filter(item => $W.u.B(ap(item),$W.dp) && (includeDeleted||(!$W.Fn(item) && !$W.Gn(item))));
function localSnapshot(state,boardId=null) {
 const items = new Map();
 for(const parent of localArray($W.ld($W.st.F(state)))) {
  const children = $W.st.F(vA.F(parent));
  for(const item of localArray($W.ld(children))) if($W.zn.F(item)) items.set(String($W.zn.F(item)),item);
 }
 if(boardId){
  const keep=new Set([boardId]);
  let changed=true;
  while(changed){changed=false;for(const [id,item] of items)if(keep.has(String($W.Hn.F(item)))&&!keep.has(id)){keep.add(id);changed=true;}}
  for(let parent=String($W.Hn.F(items.get(boardId)));items.has(parent)&&!keep.has(parent);parent=String($W.Hn.F(items.get(parent))))keep.add(parent);
  keep.add(String(localFolderId));
  for(const id of items.keys())if(!keep.has(id))items.delete(id);
 }
 const userItems=localArray($W.ld(rG.F(state))).flatMap(parent=>localArray($W.ld($W.st.F(vA.F(parent))))).filter(item=>!boardId||items.has(String($W.zn.F(item)))||$W.u.B($W.zn.F(item),localWorkspaceId));
 return {format:1,userData:$W.l(Y4b).write(localVector(userItems)),revision:localRevision,selected:boardId||String($W.W(state,JE)||''),preferences:$W.l(Y4b).write($W.qf.F($W.NA.F(state))),data:$W.l(Y4b).write(localVector([...items.values()]))};
}
function localPersist(state) {
 if(!localReady)return;
 try {
  const snapshot=localSnapshot(state);
  const signature=snapshot.selected+'\n'+snapshot.preferences+'\n'+snapshot.data+'\n'+snapshot.userData;
  if(signature===localLastSnapshot)return;
  localLastSnapshot=signature;
  snapshot.revision=localRevision=Math.max(Date.now(),localRevision+1);
  const text=JSON.stringify(snapshot);
  try{localStorage.setItem(localStorageKey,text);}catch{} // IndexedDB saves continue if the localStorage recovery copy is full.
  window.localPendingSnapshot=snapshot;
  window.dispatchEvent(new CustomEvent('local-save-pending'));
  clearTimeout(localSaveTimer);
  localSaveTimer=setTimeout(()=>window.localFlush?.(),250);
  window.dispatchEvent(new CustomEvent('local-boards-changed'));
 }catch(error){console.error('Local save failed',error);window.dispatchEvent(new CustomEvent('local-save-error',{detail:String(error)}));}
}
function localOpen(state,id) {
 if(!localGetItem(state,id))throw Error('Board does not exist');
 state=gu(state,SGe);
 const item=localGetItem(state,id);
 if($W.u.B(ap(item),$W.dp))state=localEnsureTaskContainer(state,item);
 state=Gmc(state,id,$W.D);
 if(localReady&&!localRestoringHistory&&history.state?.localItem!==String(id))history.pushState({localItem:String(id)},'', '/'+nRa(item)+location.search);
 return jxc(state); // Use the original navigation.
}
function localEnsureTaskContainer(state,board){
 const id=O8b(board);
 if(!id||localGetItem(state,id))return state;
 const container=BRa(localMap($W.zn,id,$W.Hn,$W.zn.F(board),$W.Bn,$W.CF,$W.Jn,0,$W.qf,$W.D),board);
 return xfc(cG(state,container),container);
}
function localCreate(state,title) {
 const parent=localGetItem(state,localFolderId);
 const board=r9b($W.O.G(lCc(parent,$W.dp,localMap($W.ho,title||'Untitled board')),$W.Jn,0),$W.D,state);
 return localOpen(localEnsureTaskContainer(w9b(xfc(MA(state,board),board),board),board),$W.zn.F(board));
}
const localCreateKey=$W.Id.F('local/create-board');
const localOpenKey=$W.Id.F('local/open-board');
$W.Qr(localCreateKey,localCreate);
$W.Qr(localOpenKey,localOpen);
// Replace cloud startup and synchronization at the host boundary.
pzg=function(state){
 $W.Kc(Bec,true);
 state=IZc(state);
 state=$W.O.G(state,Fv,true);
 const workspace=localMap($W.rm,localWorkspaceId,$W.Cg,'My boards',$W.Wy,true,$W.$Mb,localFolderId,gqc,localTrashId,$W.Ro,new Date(),$W.sB,false,yB,$W.O.I(FXi,$W.HQ,64,$W.x([$W.GQ,1048576])),$W.qf,$W.D);
 state=$W.O.G(state,$W.NA,localMap($W.om,localUserId,$W.Cg,'Local user',$W.ym,'local@localhost',$W.QA,localVector([workspace]),$W.qf,window.localInitialSnapshot?.preferences?a5b(window.localInitialSnapshot.preferences):$W.D));
 state=$W.O.G(state,$W.IB,localWorkspaceId);
 const workspaceItem=localMap($W.zn,localWorkspaceId,$W.rm,localWorkspaceId,$W.Bn,$W.wm,$W.Jn,0,$W.tm,$W.ao,Yn,true,$W.qf,localMap($W.Cg,'My boards'));
 state=MA(state,workspaceItem);
 const parent=localMap($W.rm,localWorkspaceId,Yn,true,$W.zn,localFolderId,$W.Hn,localWorkspaceId,$W.Bn,$W.wA,$W.Jn,0,$W.tm,$W.ao,$W.qf,localMap($W.Cg,'My boards',$W.Tn,localMap($W.rm,localWorkspaceId,$W.aKa,localMap($W.om,localUserId))));
 state=xfc(MA(state,parent),parent);
 const trash=localMap($W.zn,localTrashId,$W.Hn,localWorkspaceId,$W.rm,localWorkspaceId,$W.Bn,Wn,$W.Jn,0,$W.tm,$W.ao,$W.qf,$W.D);
 state=xfc(MA(state,trash),trash);
 if(!window.localInitialSnapshot?.userData)state=TCe(state,localFolderId,true);
 const saved=window.localInitialSnapshot;
 if(saved){
  if(saved.format!==1)throw Error('Unsupported local document format');
  const items=localArray(a5b(saved.data));
  for(const item of items)if($W.u.B($W.Bn.F(item),$W.Nj)||$W.u.B($W.Bn.F(item),$W.kG))state=xfc(state,item);
  for(const item of items)if($W.u.B($W.Bn.F(item),$W.Nj)||$W.u.B($W.Bn.F(item),$W.kG))state=MA(state,item);
  for(const item of items)if(!$W.u.B($W.Bn.F(item),$W.Nj)&&!$W.u.B($W.Bn.F(item),$W.kG)&&!$W.u.B($W.zn.F(item),localFolderId)){
   state=$W.u.B($W.Bn.F(item),$W.rt)?VJ.I(state,item,$W.x([NO,true,WL,true,jN,true])):cG(state,item);
  }
  // Rebuild the original ordered folder indexes, supplying positions for legacy boards.
  for(let item of localItems(state))if(LF.F(item)){
   if(!bTa(item))item=r9b(item,$W.D,state);
   state=w9b(MA(state,item),item);
  }
  if(saved.userData)for(const item of localArray(a5b(saved.userData)))state=Wmc(state,item,$W.D);
  localRevision=saved.revision||0;
 }
 const boards=localBoards(state);
 for(const board of boards)state=localEnsureTaskContainer(state,board);
 const linked=localItems(state).find(item=>location.pathname.endsWith(String($W.hl($W.zn.F(item)))));
 const selected=linked||(saved?.selected?localGetItem(state,$W.Xd(saved.selected)):null);
 state=selected&&!$W.Fn(selected)&&!$W.Gn(selected)?localOpen(state,$W.zn.F(selected)):boards.length?localOpen(state,$W.zn.F(boards[0])):localCreate(state,'Untitled board');
 localReady=true;
 history.replaceState({localItem:String($W.W(state,JE))},'',location.href);
 return state;
};
$W.Qr(X9k,pzg);
zfb=function(){return true;};
JY=function(){return null;};
kEe=function(){return null;};
// A local session has no collaboration socket. The original editor stays intact.
okc=function(state){return state;};
// Hide cloud-only controls using original component boundaries, identified below.

Hma(Vr,'local-persistence',(_key,_atom,oldState,newState)=>{
 if(rG.F(oldState)!==rG.F(newState)||$W.NA.F(oldState)!==$W.NA.F(newState)||$W.st.F(oldState)!==$W.st.F(newState)||$W.W(oldState,JE)!==$W.W(newState,JE))localPersist(newState);
});
window.localApp={
 validateSnapshot(snapshot){
  if(snapshot?.format!==1||typeof snapshot.data!=='string')throw Error('Invalid backup document');
  const items=localArray(a5b(snapshot.data));
  if(!items.length||items.some(item=>!$W.zn.F(item)||!$W.Bn.F(item)))throw Error('Invalid backup items');
  if(!items.some(item=>String($W.zn.F(item))===snapshot.selected&&($W.u.B(ap(item),$W.dp)||$W.u.B($W.Bn.F(item),$W.kG)||$W.u.B($W.Bn.F(item),$W.wA)||$W.u.B($W.Bn.F(item),Wn))))throw Error('Selected board is missing');
  return true;
 },
 library(){return localItems($W.l(Vr)).filter(item=>LF.F(item)).map(item=>({id:String($W.zn.F(item)),parent:String($W.Hn.F(item)),title:$W.jo(item),type:String($W.Bn.F(item)),deleted:!!$W.Fn(item)||!!$W.Gn(item)}));},
 boards(includeDeleted=false){return localBoards($W.l(Vr),includeDeleted).map(b=>({id:String($W.zn.F(b)),title:$W.jo(b)||'Untitled board',deleted:$W.Fn(b)||$W.Gn(b)}));},
 selected(){return String($W.W($W.l(Vr),JE)||'');},
 create(title){$W.Wr(localCreateKey,title);},
 open(id){$W.Wr(localOpenKey,$W.Xd(id));},
 snapshot(boardId=null){return localSnapshot($W.l(Vr),boardId);},
 save(){localPersist($W.l(Vr));},
 uploading(){return $W.W($W.l(Vr),Ivd);},
 objects(){return localArray($W.ld($W.W.I($W.l(Vr),GA,$W.x([$W.W($W.l(Vr),JE)])))).filter(x=>$W.u.B($W.Bn.F(x),$W.rt)&&!$W.Fn(x)&&!$W.Gn(x)).map(x=>({id:String($W.zn.F(x)),type:String($W.Pw.F($W.qf.F(x))),rect:$W.Pg($W.fx.F($W.qf.F(x)))}));}
};
// Local-only diagnostic access; never exposed by a production service.
// Parity probe for the differential harness (parity/): records dispatched event ids
// and exposes the app state. The reimplementation provides the same window.__parity API.
if(new URLSearchParams(location.search).has('parity')){
 const eventName=e=>{
  if(e instanceof $W.A)return $W.M.F(e).slice(1);
  const meta=typeof e?.ia==='function'?e.ia():null,key=meta?$W.z.B(meta,H3a):null;
  return key?$W.M.F(key).slice(1):'<anonymous>';
 };
 const originalDispatch=$W.V.I;
 window.__parity={
  impl:'reference',
  events:[],
  take(){const taken=this.events;this.events=[];return taken;},
  ready(){return localReady&&!!document.querySelector('#root > *');},
  document(){return localSnapshot($W.l(Vr));},
  stateKeys(){return localArray($W.l(Vr)).map(entry=>$W.M.F($W.p(entry)));},
  get(path){return $W.Ue.I($W.x([$W.He.B($W.l(Vr),localVector(path.map(p=>$W.Id.F(p))))]));}
 };
 $W.V.I=function(event,args){window.__parity.events.push(eventName(event));return originalDispatch.call(this,event,args);};
}
if(new URLSearchParams(location.search).has('debug'))window.recovery={evaluate(expression){return eval(expression);},print(value){return $W.Ue.I($W.x([value]));},state(){return this.print($W.l(Vr));},js(value){return $W.Pg(value);}};
// Local persistence replaces the cloud sync scheduler, not object operations.
edc=function(state){return state;};
fdc=function(state){return state;};
gDe=function(){return null;};
aG=function(state){return state;};
$W.Qr(AUl,aG);
$W.Qr(Syk,okc);
// Revive the original Export panel in the former Share position.
const originalExportButton=ngi;
ngi=function(props){
 const current=$W.W($W.l(Vr),KE);
 if(current&&!$W.u.B(ap(current),$W.dp))return null;
 const node=originalExportButton(props);
 const attrs=$W.O.I($W.w.G(node,1,null),$W.BP,'Export board or selection',$W.x([$W.ku,()=> $W.V(ZX,localMap(xuc,Uyh))]));
 return $W.O.G($W.O.G($W.O.G(node,1,attrs),2,localVector([$W.sP,localMap($W.ju,jhd)])),3,'Export');
};
const originalExportTabs=Pfi;
Pfi=function(props){
 const node=originalExportTabs(props);
 return localVector([$W.w.G(node,0,null),$W.w.G(node,1,null),$W.w.G(node,3,null),$W.w.G(node,5,null)]);
};
JZh=function(){return null;}; // Original comments sidebar button.
n3h=function(){return null;}; // Cloud sync indicator; host reports browser save status.
Gze=function(){return null;}; // Team/workspace/account switcher.

// Explicit local service boundary: unsupported cloud operations never report success.
window.localApiCalls=[];
$W.Lv.O=function(state,request,success,failure){
 const method=$W.Gv.F(request);
 if(!window.localApiCalls.includes(method))window.localApiCalls.push(method);
 let body;
 switch(method){
  case 'bucket.presign':{const id=crypto.randomUUID();const url='/local/assets/'+id;body=localMap($W.Xt,url,qVb,url,gVb,id);break;}
  case 'attachment.initiate-upload':{
   const params=$W.tj.F(request),id=String($W.SC.F(params)),count=Uvd.F(params);
   body=localMap(EC,localVector(Array.from({length:count},(_,i)=>localMap(Pvd,i+1,$W.Xt,'/local/assets/'+id+'.part-'+(i+1)))));break;
  }
  case 'attachment.complete-upload':{
   const id=String($W.SC.F($W.tj.F(request)));
   fetch('/local/assets/'+id+'/complete',{method:'POST'}).then(r=>{if(!r.ok)throw Error('Local upload completion failed');if(success)success(localMap($W.Ye,200,$W.Bl,$W.D));}).catch(error=>{if(failure)failure(localMap($W.Ye,500,$W.Bl,localMap($W.ef,String(error))));});
   return state;
  }
  case 'attachment.presign-thumbnail-upload-url':body=localMap(qVb,'/local/assets/'+String($W.SC.F($W.tj.F(request)))+'.thumbnail');break;
  case 'attachment.presign-thumbnail-download-urls':{
   const pairs=[];for(const id of localArray(uvd.F($W.tj.F(request))))pairs.push(id,'/local/assets/'+String(id));
   body=localMap(Zud,localMap(...pairs));break;
  }
  case 'attachment.download':body=localMap($W.Xt,'/local/assets/'+String($W.SC.F($W.tj.F(request))));break;
  case 'account.get-user':body=$W.NA.F(state);break;
  case 'account.get-avatar':body=localMap($W.Cg,'Local user',$W.Rv,'Local user',$W.SH,'L');break;
  case 'workspace.list-members':body=localVector([$W.NA.F(state)]);break;
  case 'workspace.get-member-stats':body=localMap($W.Id.F('editors'),1,$W.Id.F('members'),1);break;
  case 'items.list-ordered':{
   const params=$W.tj.F(request),parent=$W.Hn.F(params),limit=$W.Qv.F(params)||1000;
   body=localVector(localArray($W.W.I(state,MF,$W.x([parent]))).slice(0,limit).map(id=>localGetItem(state,id)).filter(Boolean));break;
  }
  case 'items.list-recents':body=$W.Vc;break;
  case 'team.get-workspace-teams':case 'integrations.get-all':body=$W.Vc;break;
  case 'items.remove-recent':case 'items.update-recent':case 'account.accept-terms':case 'account.update-user-data':body=$W.D;break;
  default:{
   const message='This feature still depends on an unavailable online service.';
   (window.localUnsupportedCalls??=[]).push(method);
   window.dispatchEvent(new CustomEvent('local-service-unavailable',{detail:message}));
   if(failure)$W.B_a.F(()=>failure(localMap($W.Ye,501,$W.Bl,localMap($W.ef,message))));
   return state;
  }
 }
 if(success)$W.B_a.F(()=>success(localMap($W.Ye,200,$W.Bl,body)));
 return state;
};

// Remove hosted collaboration and promotional sections from the native sidebar.
tYe=function(){return null;};
QVe=function(){return null;};
VSe=function(){return null;};
// Board thumbnails use the same recovered browser renderer as image export.
const localThumbs=new Map();
Tbi=function(item){
 const id=$W.zn.F(item),key=String(id);
 let entry=localThumbs.get(key);
 if(!entry){entry={url:$W.Wg(null),signature:null,busy:false};localThumbs.set(key,entry);}
 const state=$W.l(Vr);
 const signature=$W.l(Y4b).write(localGetItem(state,id))+'\n'+$W.l(Y4b).write($W.W.I(state,GA,$W.x([id])));
 const url=$W.l(entry.url);
 if(!entry.busy&&entry.signature!==signature){
  entry.busy=true;entry.signature=signature;
  setTimeout(()=>FRf(id,localMap($W.YB,false,iE,null,$F,2,fIg,512*512)).then(blob=>{
   const old=$W.l(entry.url);$W.Kc(entry.url,URL.createObjectURL(blob));if(old)URL.revokeObjectURL(old);
  }).catch(error=>console.warn('Local thumbnail unavailable',error)).finally(()=>{entry.busy=false;}),0);
 }
 return url?localVector([Sbi,url]):null;
};
// Route the original links and create/move dialogs into the local item store.
function localNavigate(state,route){
 const path=String($W.Zt(route));
 const item=localItems(state).find(item=>path.split(/[/?#]/).some(part=>part===String($W.hl($W.zn.F(item)))||part.endsWith('-'+String($W.hl($W.zn.F(item))))));
 if(item)return localOpen(state,$W.zn.F(item));
 return state;
}
$W.bu=localNavigate;du=localNavigate;
$W.Qr(hik,localNavigate);$W.Qr(F3l,localNavigate);
// Local creations are committed immediately; no server acknowledgement is required.
const localOriginalFileFactory=lCc;
lCc=function(...args){return $W.O.G(localOriginalFileFactory(...args),$W.Jn,0);};
const localOriginalFolderFactory=K6d.B;
K6d.B=function(...args){return $W.O.G(localOriginalFolderFactory(...args),$W.Jn,0);};
s4h=function(){return null;}; // Teams in the original location picker.
SYe=function(){return null;}; // Collaboration inbox.
const localOriginalSection=GXe;
GXe=function(props){
 const node=localOriginalSection(props),header=$W.w.G(node,2,null),attrs=$W.w.G(header,1,null);
 return $W.O.G(node,2,$W.O.G(header,1,$W.O.I(attrs,$W.ho,'My boards',$W.x([$W.BP,'Boards and folders saved in this browser']))));
};
// Reuse the original section menu for local backups and reactive save status.
const localSaveStatus=$W.Wg('Saved in this browser');
const localNotify=message=>$W.V.B($W.nu,localMap($W.ho,String(message),$W.Yt,6000));
window.addEventListener('local-save-pending',()=>$W.Kc(localSaveStatus,'Saving in this browser…'));
window.addEventListener('local-save-ok',()=>$W.Kc(localSaveStatus,'Saved in this browser'));
window.addEventListener('local-save-error',event=>{
 $W.Kc(localSaveStatus,'Could not save in this browser');localNotify(event.detail);
});
for(const event of ['local-backup-message','local-service-unavailable'])window.addEventListener(event,e=>localNotify(e.detail));
function localBackupMenu(){
 const selected=String($W.W($W.l(Vr),JE));
 const isBoard=localBoards($W.l(Vr)).some(board=>String($W.zn.F(board))===selected);
 const action=(title,callback)=>localVector([$W.mQ,localMap($W.ho,title,$W.ju,jhd,$W.ku,()=>{dH();callback();})]);
 return localVector([$W.iz,
  localVector([$W.mQ,localMap($W.ho,$W.l(localSaveStatus),$W.CP,true)]),
  localVector([$W.tQ]),
  isBoard?action('Export this board',()=>window.localBackups.export(selected)):null,
  action('Export all boards',()=>window.localBackups.export()),
  action('Restore backup…',()=>window.localBackups.restore())
 ]);
}
NRi=localBackupMenu;
H3h.J(null,$W.wA,props=>localVector([$W.iz,localVector([localBackupMenu]),localVector([$W.tQ]),localVector([ahi,$W.bp.F(props)])]));
dS.J(null,localVector([$W.AI,$W.wA]),()=>localVector([localBackupMenu]));
$W.io.J(null,$W.wA,()=> 'My boards');
uYe=function(){return null;}; // Remote recent-files feed; the local tree is the entry point.
const localOriginalCreateOptions=abe;
abe=function(props){const node=localOriginalCreateOptions(props);return $W.O.G(node,$W.As,localVector(localArray($W.As.F(node)).filter(option=>!['From template...','Ask agent...'].includes($W.Cg.F(option)))));};
Wni=function(){return null;}; // Hosted template gallery.

// Feed the original Trash screen from locally deleted items.
xgc=function(state){
 const trash=localGetItem(state,localTrashId);
 return HOb(trash,localVector(localItems(state).filter(item=>LF.F(item)&&$W.Gn(item)&&!$W.Fn(item)).map(item=>$W.zn.F(item))));
};
$W.as(srl,xgc,null);
a9f=function(){return null;}; // The hosted backlink feed has no local service.

window.addEventListener('popstate',event=>{
 const id=event.state?.localItem;
 if(id){localRestoringHistory=true;try{window.localApp.open(id);}finally{localRestoringHistory=false;}}
});
// The original Copy to menu used a backend import job. Materialize that job locally,
// retaining original item data and remapping all references inside the copied tree.
const localOriginalCopy=Oze;
Oze=function(state,copy,parent){
 const source=$W.He.B(copy,localVector([$W.qf,sRa]));
 if(!source)return localOriginalCopy(state,copy,parent);
 const items=localItems(state),ids=new Set([String(source)]);
 let changed=true;
 while(changed){changed=false;for(const item of items)if(ids.has(String($W.Hn.F(item)))&&!ids.has(String($W.zn.F(item)))){ids.add(String($W.zn.F(item)));changed=true;}}
 const remap=new Map([...ids].map(id=>[id,id===String(source)?String($W.zn.F(copy)):crypto.randomUUID()]));
 const rekey=item=>a5b($W.l(Y4b).write(item).replace(/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/gi,id=>remap.get(id)||id));
 const root=rekey($W.O.G(wRa(uRa(copy,null),null),$W.Jn,0));
 const children=items.filter(item=>ids.has(String($W.zn.F(item)))&&String($W.zn.F(item))!==String(source)).map(rekey);
 state=xfc(wH(state,root),root);
 for(const item of children)if(!$W.u.B($W.Bn.F(item),$W.rt))state=xfc(state,item);
 for(const item of children)if(!$W.u.B($W.Bn.F(item),$W.rt))state=MA(state,item);
 for(const item of children){
  if($W.u.B($W.Bn.F(item),$W.rt))state=VJ.I(state,item,$W.x([NO,true,WL,true,jN,true]));
  else if(LF.F(item))state=w9b(state,item);
 }
 return Nze.G(state,parent,root);
};
