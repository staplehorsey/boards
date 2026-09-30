import {chromium} from 'playwright';
import {spawn} from 'node:child_process';
import {mkdtemp,readFile,rm} from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import assert from 'node:assert/strict';
const directory=await mkdtemp(path.join(os.tmpdir(),'boards-test-'));
const server=spawn(process.execPath,['scripts/server.mjs'],{env:{...process.env,PORT:'4174',DATA_DIR:directory},stdio:['ignore','pipe','pipe']});
await new Promise((resolve,reject)=>{server.stdout.once('data',resolve);server.once('error',reject);server.once('exit',code=>reject(Error('Server exited '+code)));});
const browser=await chromium.launch({executablePath:process.env.CHROME_PATH||'/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',headless:true});
let page=await browser.newPage({viewport:{width:1440,height:1000}});
page.setDefaultTimeout(10000);
const errors=[];const missing=[];
page.on('pageerror',e=>errors.push(e.stack));
page.on('console',m=>{if(m.type()==='error'||m.type()==='warning')errors.push(m.text()+' '+JSON.stringify(m.location()))});
page.on('response',r=>{if(r.status()>=400)missing.push(r.status()+' '+r.url())});
try{
 await page.goto('http://127.0.0.1:4174/?debug=1');
 await page.waitForFunction(()=>window.localApp&&document.querySelector('#local-boards-button'));
 await page.locator('[aria-description="Sticky note"]').click();await page.mouse.click(500,350);await page.waitForTimeout(250);await page.keyboard.type('Browser export test');await page.keyboard.press('Escape');
 await page.getByText('Export',{exact:true}).click();await page.waitForTimeout(1800);
 console.log(await page.locator('body').innerText());console.log('errors',errors,'missing',missing);
 await page.screenshot({path:'restoration/export-probe.png'});
 console.log('buttons',await page.getByRole('button').allTextContents());
 console.log('unsupported',await page.evaluate(()=>window.localUnsupportedCalls));
}finally{await browser.close();server.kill();await rm(directory,{recursive:true,force:true});}
