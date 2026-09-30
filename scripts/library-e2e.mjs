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
await new Promise(resolve=>server.listen(4176,'127.0.0.1',resolve));
const browser=await chromium.launch({executablePath:process.env.CHROME_PATH||'/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',headless:true});
const context=await browser.newContext({viewport:{width:1440,height:1000},permissions:['clipboard-read','clipboard-write']});
const page=await context.newPage();page.setDefaultTimeout(15000);
const errors=[];
page.on('pageerror',e=>errors.push(e.message));page.on('console',m=>{if(m.type()==='error')console.log('ERROR',m.text().slice(0,1500));});
const dimensions=data=>{assert.equal(data.subarray(1,4).toString(),'PNG');return {width:data.readUInt32BE(16),height:data.readUInt32BE(20)};};
async function downloadImage(){const pending=page.waitForEvent('download');await page.getByRole('button',{name:'Download',exact:true}).click();return dimensions(await readFile(await (await pending).path()));}
const rows=()=>page.evaluate(()=>localApp.library().sort((a,b)=>a.id.localeCompare(b.id)));
const rename=async title=>{await page.locator('[data-wc="item-name-input"]').fill(title);await page.keyboard.press('Enter');};
const home=async()=>{await page.locator('[id^="navbar"]').getByRole('link',{name:'My boards',exact:true}).click();};
try{
 await page.goto('http://127.0.0.1:4176/?debug=1');await page.waitForFunction(()=>window.localApp&&window.localBackups);
 await home();await page.mouse.click(70,24);await page.getByRole('button',{name:'Folder F',exact:true}).click();await rename('Projects');
 const folder=(await rows()).find(i=>i.title==='Projects');assert.ok(folder);
 await page.getByRole('button',{name:'+ New folder',exact:true}).click();await rename('Design');
 const nested=(await rows()).find(i=>i.title==='Design');assert.equal(nested.parent,folder.id);
 await page.getByRole('button',{name:'+ New Board',exact:true}).click();await rename('Design board');
 const board=(await rows()).find(i=>i.title==='Design board');assert.equal(board.parent,nested.id);
 await page.locator('[aria-description="Sticky note"]').click();await page.mouse.click(800,400);await page.waitForTimeout(200);await page.keyboard.type('Saved inside Design');await page.keyboard.press('Escape');await page.waitForTimeout(300);
 const objects=await page.evaluate(()=>localApp.objects());assert.equal(objects.length,1);
 // Move with the recovered location picker, preserving board ID and contents.
 await page.getByRole('button',{name:'More',exact:true}).click();await page.getByText('Move to...',{exact:true}).click();await page.waitForTimeout(300);await page.getByText('My boards',{exact:true}).last().click();
 await page.waitForTimeout(600);assert.equal((await rows()).find(i=>i.id===board.id).parent,'33333333-3333-4333-8333-333333333333');assert.deepEqual(await page.evaluate(()=>localApp.objects()),objects);
 // Original folder context menu exposes rename, move, and delete.
 await home();await page.getByText('Projects',{exact:true}).last().click();await page.waitForTimeout(250);
 await page.getByRole('button',{name:'More',exact:true}).click();await page.getByText('Delete folder',{exact:true}).waitFor();await page.keyboard.press('Escape');
 await page.waitForTimeout(400);await page.locator('button[aria-label^="List view"]').click();await page.getByText('Name',{exact:true}).waitFor();
 // Reload offline from IndexedDB while a folder, rather than a board, is open.
 await page.evaluate(()=>localFlush());const before=await rows();const selected=await page.evaluate(()=>localApp.selected());await page.evaluate(()=>localStorage.clear());
 await context.setOffline(true);await page.reload();await page.waitForFunction(()=>window.localApp&&window.localBackups);assert.equal(await page.evaluate(()=>localApp.selected()),selected);assert.deepEqual(await rows(),before);await page.getByText('Name',{exact:true}).waitFor();
 await home();await page.getByText('Design board',{exact:true}).last().click();await page.waitForTimeout(250);assert.deepEqual(await page.evaluate(()=>localApp.objects()),objects);
 await page.getByRole('button',{name:'More',exact:true}).click();await page.getByText('Delete board',{exact:true}).click();await page.waitForTimeout(250);
 assert.ok((await rows()).find(i=>i.id===board.id).deleted);
 await page.getByRole('link',{name:'Trash',exact:true}).click();await page.waitForTimeout(500);await page.getByText('Design board',{exact:true}).last().click();await page.waitForTimeout(300);await page.getByRole('button',{name:'Restore',exact:true}).click();await page.waitForTimeout(250);assert.equal((await rows()).find(i=>i.id===board.id).deleted,false);assert.deepEqual(await page.evaluate(()=>localApp.objects()),objects);
 // Copy through the original picker, keeping a separate board identity.
 const originalIds=await page.evaluate(()=>localApp.boards().map(b=>b.id));const count=originalIds.length;
 await page.getByRole('button',{name:'More',exact:true}).click();await page.getByText('Copy to...',{exact:true}).click();await page.waitForTimeout(300);await page.getByText('My boards',{exact:true}).last().click();
 await page.waitForFunction(count=>localApp.boards().length===count+1,count);
 await page.keyboard.press('Escape');
 const copied=await page.evaluate(ids=>localApp.boards().find(b=>!ids.includes(b.id)),originalIds);assert.ok(copied);
 await page.evaluate(id=>localApp.open(id),copied.id);await page.waitForTimeout(600);assert.ok(await page.evaluate(()=>localApp.snapshot().data.includes('Saved inside Design')));
 const copiedObjects=await page.evaluate(()=>localApp.objects());assert.equal(copiedObjects.length,objects.length);assert.notEqual(copiedObjects[0].id,objects[0].id);
 await page.evaluate(()=>localFlush());await page.reload();await page.waitForFunction(()=>window.localApp&&window.localBackups);assert.deepEqual(await page.evaluate(()=>localApp.objects()),copiedObjects);

 await page.locator('[id^=navbar]').getByRole('link',{name:'My boards',exact:true}).click({button:'right'});const pending=page.waitForEvent('download');await page.getByText('Export all boards',{exact:true}).click();const backup=JSON.parse(await readFile(await(await pending).path(),'utf8'));assert.ok(backup.document.data.includes('Design'));assert.ok(backup.document.data.includes('Projects'));
 assert.equal(requests.filter(p=>p.startsWith('/local/')||p.startsWith('/api/')).length,0);assert.deepEqual(errors,[]);assert.deepEqual(await page.evaluate(()=>window.localUnsupportedCalls||[]),[]);
 await page.keyboard.press('Escape');await home();await page.getByText('Projects',{exact:true}).last().waitFor();await page.locator('button[aria-label^="Grid view"]').click();await page.waitForFunction(()=>Array.from(document.querySelectorAll('[style]')).some(e=>e.style.backgroundImage.includes('blob:')));await page.mouse.move(1200,850);await page.waitForTimeout(300);await page.screenshot({path:'restoration/native-library-tested.png'});
 console.log('PASS native folders, nested board creation, rename, move, offline folder/board reload, delete/restore, independent board copy, full backup; no backend requests.');
}catch(error){console.log('Failed UI:',await page.locator('body').innerText());await page.screenshot({path:'restoration/library-failed.png'});throw error;}finally{await browser.close();await new Promise(resolve=>server.close(resolve));}
