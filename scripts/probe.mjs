import {chromium} from 'playwright';
import {writeFile,readFile} from 'node:fs/promises';
const browser=await chromium.launch({executablePath:'/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',headless:true,args:['--no-sandbox']});
const page=await browser.newPage({viewport:{width:1440,height:1000}});
const logs=[];
page.on('pageerror',e=>logs.push({type:'error',text:e.stack}));
page.on('response',r=>{if(r.status()>=400)logs.push({type:'http',text:r.status()+' '+r.url()})});
page.on('console',m=>logs.push({type:m.type(),text:m.text()}));
await page.goto('http://127.0.0.1:4173/?debug=1');
await page.waitForTimeout(3000);
if(process.argv[2]) {
 try{console.log(await page.evaluate('('+await readFile(process.argv[2],'utf8')+')()'))}catch(e){console.log(e.stack)}
}
await page.waitForTimeout(1000); console.log(JSON.stringify(logs.filter(x=>!x.text.startsWith('Failed to load resource')),null,2));
console.log((await page.locator('body').innerText()).slice(0,4000));
await page.screenshot({path:'restoration/browser-current.png'});
await browser.close();
