import {cp,mkdir,copyFile,rm,readFile,writeFile} from 'node:fs/promises';
// Rebuild from scratch so retired assets cannot survive a rename.
await rm('dist',{recursive:true,force:true});
await mkdir('dist',{recursive:true});
await cp('public','dist',{recursive:true});
await rm('dist/generated',{recursive:true,force:true});
await mkdir('dist/src',{recursive:true});
for(const file of ['bootstrap.js','browser-db.js','local-navigation.js','local.css'])await copyFile('src/'+file,'dist/src/'+file);
await mkdir('dist/s/css',{recursive:true});
for(const file of ['bundle.min_606de02d69b065c57278f77c2b243cf7.css','fonts.min_0e4a678dc96c27a92828a6728183459c.css'])await copyFile(file,'dist/s/css/'+file);
const inputs=JSON.parse(await readFile('restoration/inputs.json','utf8'));
for(const input of inputs){const filename=input.file.split('/').pop(),name=filename.split('.')[0];await copyFile(name==='main'?'public/generated/main.js':'src/recovered/'+name+'.js','dist/s/app/'+filename);}
await writeFile('dist/_redirects','/* /index.html 200\n');
console.log('Standalone browser app built in dist/. Serve at the root of any HTTPS static site or localhost.');
