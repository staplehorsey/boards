import {readFile,writeFile,mkdir} from 'node:fs/promises';
const source=await readFile('src/recovered/main.js','utf8');
const bridge=await readFile('src/bridge.js','utf8');
const boundary=source.lastIndexOf('}).call(this);');
if(boundary<0)throw Error('Recovered main closure not found');
await mkdir('public/generated',{recursive:true});
await writeFile('public/generated/main.js',source.slice(0,boundary)+'\n'+bridge+'\n'+source.slice(boundary));
console.log('Built from editable recovered source and local host adapter.');
