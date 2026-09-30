import http from 'node:http';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import assert from 'node:assert/strict';
import {chromium} from 'playwright';
const requests=[];
const mime={'.html':'text/html','.js':'text/javascript','.css':'text/css','.json':'application/json','.woff2':'font/woff2','.svg':'image/svg+xml','.png':'image/png'};
const server=http.createServer(async(req,res)=>{
 const url=new URL(req.url,'http://localhost');requests.push(url.pathname);
 if(url.pathname.startsWith('/local/')||url.pathname.startsWith('/api/')){res.writeHead(404).end();return;}
 if(url.pathname==='/favicon.ico'){res.writeHead(204).end();return;}
 const file=path.resolve('dist','.'+(url.pathname==='/'?'/index.html':url.pathname));
 if(!file.startsWith(path.resolve('dist')+path.sep)){res.writeHead(403).end();return;}
 try{res.setHeader('Content-Type',mime[path.extname(file)]||'application/octet-stream');res.end(await readFile(file));}catch{res.writeHead(404).end();}
});
await new Promise(resolve=>server.listen(4175,'127.0.0.1',resolve));
const browser=await chromium.launch({executablePath:process.env.CHROME_PATH||'/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',headless:true});
const context=await browser.newContext({viewport:{width:1440,height:1000},permissions:['clipboard-read','clipboard-write']});
const page=await context.newPage();page.setDefaultTimeout(15000);
const errors=[];
page.on('pageerror',e=>errors.push(e.message));
const dimensions=data=>{assert.equal(data.subarray(1,4).toString(),'PNG');return {width:data.readUInt32BE(16),height:data.readUInt32BE(20)};};
async function downloadImage(){const pending=page.waitForEvent('download');await page.getByRole('button',{name:'Download',exact:true}).click();return dimensions(await readFile(await (await pending).path()));}
try{
 await page.goto('http://127.0.0.1:4175/?debug=1');
 await page.waitForFunction(()=>window.localApp&&window.localBackups);
 await page.getByRole('button',{name:'Close sidebar',exact:true}).click();
 await page.locator('[aria-description="Diagram mode"]').click();
 for(const [x,y,text] of [[300,300,'Browser-only board'],[750,600,'Selected region']]){
  await page.locator('[aria-description="Sticky note"]').click();await page.mouse.click(x,y);await page.waitForTimeout(250);await page.keyboard.type(text);await page.keyboard.press('Escape');await page.waitForTimeout(250);
 }

 await page.getByRole('button',{name:'Export',exact:true}).click();
 await page.waitForTimeout(700);
 const selected=await downloadImage();assert.ok(selected.width>=240&&selected.height>=240);
 await page.getByText('Selection only',{exact:true}).click();await page.waitForTimeout(300);
 const entire=await downloadImage();assert.ok(entire.width>selected.width&&entire.height>selected.height);
 await page.getByText('Selection only',{exact:true}).click();await page.waitForTimeout(300);
 await page.getByRole('button',{name:'Copy',exact:true}).click();
 await page.waitForTimeout(300);
 const clipboard=await page.evaluate(async()=>{const items=await navigator.clipboard.read();const blob=await items[0].getType('image/png');return Array.from(new Uint8Array(await blob.arrayBuffer()));});
 assert.deepEqual(dimensions(Buffer.from(clipboard)),selected);
 await page.keyboard.press('Escape');
 await page.mouse.click(1250,700);await page.waitForTimeout(150);
 const chooser=page.waitForEvent('filechooser');await page.keyboard.press('i');
 await (await chooser).setFiles({name:'test.png',mimeType:'image/png',buffer:Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAusB9Y9ZQmcAAAAASUVORK5CYII=','base64')});
 await page.waitForFunction(()=>localApp.objects().some(o=>o.type===':attachment'));
 await page.waitForTimeout(1000);await page.evaluate(()=>window.localFlush());
 const original=await page.evaluate(()=>localApp.objects());
 await page.evaluate(()=>localStorage.clear());
 await context.setOffline(true);await page.reload();
 await page.waitForFunction(()=>window.localApp&&window.localBackups);
 assert.deepEqual(await page.evaluate(()=>localApp.objects()),original);
 await page.getByRole('button',{name:'Export',exact:true}).click();await page.waitForTimeout(600);
 const offlineImage=await downloadImage();assert.ok(offlineImage.width>0);
 await page.keyboard.press('Escape');
 await page.locator('[id^=navbar]').getByRole('link',{name:'My boards',exact:true}).click({button:'right'});
 const backupDownload=page.waitForEvent('download');await page.getByText('Export all boards',{exact:true}).click();
 const backup=JSON.parse(await readFile(await (await backupDownload).path(),'utf8'));
 assert.equal(backup.format,'boards-backup-v1');assert.ok(backup.assets.length>0);assert.ok(backup.document.data.includes('Browser-only board'));
 await page.keyboard.press('Escape');await page.evaluate(()=>localApp.create('Other board'));
 await page.waitForFunction(()=>localApp.boards().length===2);
 await page.locator('[id^=navbar]').getByRole('link',{name:'My boards',exact:true}).click({button:'right'});
 const oneDownload=page.waitForEvent('download');await page.getByText('Export this board',{exact:true}).click();
 const one=JSON.parse(await readFile(await (await oneDownload).path(),'utf8'));
 assert.ok(one.document.data.includes('Other board'));assert.ok(!one.document.data.includes('Browser-only board'));assert.equal(one.assets.length,0);
 await page.locator('[id^=navbar]').getByRole('link',{name:'My boards',exact:true}).click({button:'right'});
 const restoreChooser=page.waitForEvent('filechooser');await page.getByText('Restore backup…',{exact:true}).click();
 page.once('dialog',dialog=>dialog.accept());
 await (await restoreChooser).setFiles({name:'backup.json',mimeType:'application/json',buffer:Buffer.from(JSON.stringify({...backup,format:'previous-backup-v1'}))});
 await page.waitForFunction(()=>window.localApp?.boards().length===1);
 assert.deepEqual(await page.evaluate(()=>localApp.objects()),original);
 // A separate profile starts with only a previous database and recovery key.
 const migration=await browser.newContext();const migrationPage=await migration.newPage();
 await migrationPage.route('**/migration-setup',route=>route.fulfill({contentType:'text/html',body:'<title>Migration setup</title>'}));
 await migrationPage.goto('http://127.0.0.1:4175/migration-setup');
 await migrationPage.evaluate(async backup=>{
  const db=await new Promise((resolve,reject)=>{const r=indexedDB.open('previous-browser-v1',1);r.onupgradeneeded=()=>{r.result.createObjectStore('state');r.result.createObjectStore('assets');};r.onsuccess=()=>resolve(r.result);r.onerror=()=>reject(r.error);});
  await new Promise((resolve,reject)=>{const tx=db.transaction(['state','assets'],'readwrite');tx.oncomplete=resolve;tx.onerror=()=>reject(tx.error);tx.objectStore('state').put(backup.document,'document');for(const asset of backup.assets)tx.objectStore('assets').put(new Blob([Uint8Array.from(atob(asset.data),c=>c.charCodeAt(0))],{type:asset.type}),asset.id);});db.close();
  localStorage.setItem('previous.document.v1',JSON.stringify(backup.document));
 },backup);
 await migrationPage.goto('http://127.0.0.1:4175/?debug=1');await migrationPage.waitForFunction(()=>window.localApp&&window.localBackups);
 assert.deepEqual(await migrationPage.evaluate(()=>localApp.objects()),original);
 assert.equal(await migrationPage.evaluate(async()=>(await browserDB.assets()).length),backup.assets.length);
 assert.ok((await migrationPage.evaluate(()=>indexedDB.databases())).some(db=>db.name==='boards-browser-v1'));
 await migrationPage.evaluate(()=>localFlush());await migrationPage.evaluate(()=>localStorage.clear());
 await migration.setOffline(true);await migrationPage.reload();await migrationPage.waitForFunction(()=>window.localApp&&window.localBackups);
 assert.deepEqual(await migrationPage.evaluate(()=>localApp.objects()),original);await migration.close();
 assert.deepEqual(requests.filter(p=>p.startsWith('/local/')||p.startsWith('/api/')),[]);
 assert.deepEqual(errors,[]);
 await page.locator('[id^=navbar]').getByRole('link',{name:'My boards',exact:true}).click();
 await page.getByRole('button',{name:'More',exact:true}).click();
 await page.getByText('Export all boards',{exact:true}).waitFor();
 await page.getByText('Saved in this browser',{exact:true}).waitFor();
 assert.equal(await page.locator('#local-boards-button, #local-board-dialog').count(),0);
 assert.equal(await page.getByText('Export this board',{exact:true}).count(),0);
 await page.mouse.move(1100,750);await page.screenshot({path:'restoration/native-backups-tested.png'});
 console.log('PASS: static-only server; IndexedDB objects/images; offline reload, PNG export and backup; selected/full-board dimensions; real PNG clipboard.');
 console.log({selected,entire,offlineImage});
}catch(error){await page.screenshot({path:'restoration/browser-export-failed.png'});throw error;}finally{await browser.close();server.close();}
