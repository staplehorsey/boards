import {cp,mkdir,copyFile,rm,readFile,writeFile} from 'node:fs/promises';
// Rebuild from scratch so retired assets cannot survive a rename.
await rm('dist',{recursive:true,force:true});
await mkdir('dist',{recursive:true});
await cp('public','dist',{recursive:true});
await rm('dist/generated',{recursive:true,force:true});
await mkdir('dist/src',{recursive:true});
for(const file of ['bootstrap.js','browser-db.js','local-navigation.js','local.css'])await copyFile('src/'+file,'dist/src/'+file);
await mkdir('dist/s/app',{recursive:true});
const modules=JSON.parse(await readFile('src/modules.json','utf8'));
for(const [name,filename] of Object.entries(modules))await copyFile(name==='main'?'public/generated/main.js':'src/recovered/'+name+'.js','dist/s/app/'+filename);
await writeFile('dist/_redirects','/* /index.html 200\n');
console.log('Standalone browser app built in dist/. Serve at the root of any HTTPS static site or localhost.');
