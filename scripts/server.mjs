import http from 'node:http';
import {readFile, appendFile, mkdir} from 'node:fs/promises';
import path from 'node:path';
import {createStorage,validateDocument} from './storage.mjs';
import {createAssets} from './assets.mjs';
const root=process.cwd();
const storage=createStorage(process.env.DATA_DIR||path.join(root,'.local-data'));
const assets=createAssets(process.env.DATA_DIR||path.join(root,'.local-data'));
const port=Number(process.env.PORT||4173);
await mkdir('restoration',{recursive:true});
const types={'.html':'text/html','.js':'text/javascript','.css':'text/css','.json':'application/json','.woff2':'font/woff2','.ttf':'font/ttf','.wasm':'application/wasm','.svg':'image/svg+xml','.png':'image/png','.jpg':'image/jpeg','.aff':'text/plain','.dic':'text/plain'};
http.createServer(async(req,res)=>{
 try {
  const pathname=new URL(req.url,'http://localhost').pathname;
  if(pathname==='/local/backup'&&req.method==='GET'){
   const backup={format:'boards-backup-v1',document:await storage.read(),assets:await assets.exportAll()};
   res.writeHead(200,{'Content-Type':'application/json','Content-Disposition':'attachment; filename="boards-backup.json"'}).end(JSON.stringify(backup));return;
  }
  if(pathname==='/local/restore'&&req.method==='POST'){
   if(req.headers.origin&&req.headers.origin!==`http://${req.headers.host}`){res.writeHead(403).end();return;}
   let body='';for await(const chunk of req){body+=chunk;if(body.length>96*1024*1024){res.writeHead(413).end();return;}}
   const backup=JSON.parse(body);if((typeof backup.format!=='string'||!backup.format.endsWith('-backup-v1'))||!Array.isArray(backup.assets))throw Error('Invalid backup');
   validateDocument(backup.document);
   const current=await storage.read();
   const document={...backup.document,revision:Math.max(Date.now(),(current?.revision||0)+1)};
   for(const asset of backup.assets)await assets.save(asset.id,Buffer.from(asset.data,'base64'),asset.type);
   await storage.save(document);res.writeHead(200,{'Content-Type':'application/json'}).end(JSON.stringify(document));return;
  }
  if(pathname.startsWith('/local/assets/')){
   const id=pathname.slice('/local/assets/'.length);
   if(id.endsWith('/complete')&&req.method==='POST'){if(req.headers.origin&&req.headers.origin!==`http://${req.headers.host}`){res.writeHead(403).end();return;}await assets.complete(id.slice(0,-9));res.writeHead(200).end();return;}
   if(req.method==='PUT'){
    if(req.headers.origin&&req.headers.origin!==`http://${req.headers.host}`){res.writeHead(403).end();return;}
    const chunks=[];let size=0;
    for await(const chunk of req){size+=chunk.length;if(size>64*1024*1024){res.writeHead(413).end();return;}chunks.push(chunk);}
    await assets.save(id,Buffer.concat(chunks),req.headers['content-type']||'application/octet-stream');res.writeHead(200).end();return;
   }
   if(req.method==='GET'){
    const asset=await assets.read(id);res.writeHead(200,{'Content-Type':asset.type,'X-Content-Type-Options':'nosniff','Content-Security-Policy':"default-src 'none'; style-src 'unsafe-inline'; sandbox"}).end(asset.data);return;
   }
   res.writeHead(405).end();return;
  }
  if(pathname==='/favicon.ico'){res.writeHead(204).end();return;}
  if(pathname==='/local/document'){
   if(req.method==='GET'){res.writeHead(200,{'Content-Type':'application/json'}).end(JSON.stringify(await storage.read()));return;}
   if(req.method==='PUT'||req.method==='POST'){
    const origin=req.headers.origin;
    if(origin&&origin!==`http://${req.headers.host}`){res.writeHead(403).end('Origin rejected');return;}
    let body='';for await(const chunk of req){body+=chunk;if(body.length>64*1024*1024){res.writeHead(413).end('Document too large');return;}}
    try{await storage.save(JSON.parse(body));res.writeHead(204).end();}catch(error){res.writeHead(409).end(error.message);}return;
   }
   res.writeHead(405).end();return;
  }
  if(pathname.startsWith('/api/')) {
   let body='';for await(const chunk of req) body+=chunk;
   await appendFile('restoration/requests.ndjson',JSON.stringify({method:req.method,path:pathname,body})+'\n');
   res.writeHead(501,{'Content-Type':'application/transit+json'}).end('["^ ","~:error","Local adapter not implemented"]');return;
  }
  let file;
  if(pathname==='/s/app/main.46CA542C4A9D85BA00107A1EBC1590C7.js')file='public/generated/main.js';
  else if(pathname.startsWith('/s/app/')){const name=path.basename(pathname);file=/^(shared|hunspell|shiki|component-library|polyfill)\./.test(name)?'src/recovered/'+name.split('.')[0]+'.js':'public'+pathname;}
  else if(pathname.startsWith('/s/css/'))file=path.basename(pathname);
  else if(pathname.startsWith('/fonts/')||pathname.startsWith('/s/'))file='public'+pathname;
  else if(pathname.startsWith('/src/'))file=pathname.slice(1);
  else if(pathname==='/001bfa32')file='001bfa32';
  else if(!path.extname(pathname))file='public/index.html';
  else file='public'+pathname;
  const resolved=path.resolve(root,file);
  if(!resolved.startsWith(root+path.sep))throw Error('Invalid path');
  let data=await readFile(resolved);
  if(file==='public/index.html')data=Buffer.from(data.toString().replace('<script src="/src/browser-db.js">','<script>window.localDiskMigration=true;</script><script src="/src/browser-db.js">'));
  res.writeHead(200,{'Content-Type':types[path.extname(file)]||'application/octet-stream','Cache-Control':'no-store'}).end(data);
 }catch(e){res.writeHead(e.code==='ENOENT'?404:400).end(e.code==='ENOENT'?'Not found':e.message);}
}).listen(port,'127.0.0.1',()=>console.log(`Restoration: http://127.0.0.1:${port}`));
