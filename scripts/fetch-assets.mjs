// Inventory bundled assets locally. Retired hosted assets are not fetched.
import {readFile,writeFile} from 'node:fs/promises';
import path from 'node:path';
import {createHash} from 'node:crypto';
const previous=JSON.parse(await readFile('restoration/assets.json','utf8'));
const manifest=[];
for(const entry of previous){
 try{
  const data=await readFile(path.join('public',entry.path));
  manifest.push({path:entry.path,bytes:data.length,sha256:createHash('sha256').update(data).digest('hex')});
 }catch{manifest.push({path:entry.path,error:'Not included in local capture'});}
}
await writeFile('restoration/assets.json',JSON.stringify(manifest,null,2)+'\n');
console.log({bundled:manifest.filter(entry=>!entry.error).length,missing:manifest.filter(entry=>entry.error).length});
