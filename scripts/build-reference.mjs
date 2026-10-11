// Builds the reference: the original app, recovered (src/recovered) with its local host adapter
// (src/bridge.js) and assets, as a static site in dist/. The parity harness serves it as the spec.
import {cp,mkdir,copyFile,rm,readFile,writeFile} from 'node:fs/promises';
const source=await readFile('src/recovered/main.js','utf8');
const bridge=await readFile('src/bridge.js','utf8');
const boundary=source.lastIndexOf('}).call(this);');
if(boundary<0)throw Error('Recovered main closure not found');
// Rebuild from scratch so retired assets cannot survive a rename.
await rm('dist',{recursive:true,force:true});
await mkdir('dist',{recursive:true});
await cp('public','dist',{recursive:true});
await rm('dist/generated',{recursive:true,force:true});
await mkdir('dist/src',{recursive:true});
for(const file of ['bootstrap.js','browser-db.js','local-navigation.js','local.css'])await copyFile('src/'+file,'dist/src/'+file);
await mkdir('dist/s/app',{recursive:true});
const modules=JSON.parse(await readFile('src/modules.json','utf8'));
for(const [name,filename] of Object.entries(modules)){
 if(name==='main')await writeFile('dist/s/app/'+filename,source.slice(0,boundary)+'\n'+bridge+'\n'+source.slice(boundary));
 else await copyFile('src/recovered/'+name+'.js','dist/s/app/'+filename);
}
await writeFile('dist/_redirects','/* /index.html 200\n');
console.log('Reference build in dist/.');
