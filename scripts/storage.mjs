import {mkdir,readFile,writeFile,rename,copyFile} from 'node:fs/promises';
import path from 'node:path';
export function validateDocument(doc){
 if(!doc||doc.format!==1||!Number.isSafeInteger(doc.revision)||doc.revision<0||typeof doc.data!=='string'||typeof doc.selected!=='string')throw Error('Invalid document');
 JSON.parse(doc.data);
 if(doc.preferences!==undefined){if(typeof doc.preferences!=='string')throw Error('Invalid preferences');JSON.parse(doc.preferences);}
 return doc;
}
export function createStorage(directory){
 const file=path.join(directory,'document.json');
 let queue=Promise.resolve();
 async function read(){try{return validateDocument(JSON.parse(await readFile(file,'utf8')));}catch(e){if(e.code==='ENOENT')return null;throw e;}}
 function save(doc){
  validateDocument(doc);
  const operation=queue.then(async()=>{
   await mkdir(directory,{recursive:true});
   const current=await read();
   if(current&&current.revision>doc.revision)throw Error('Stale document revision');
   if(current)await copyFile(file,file+'.bak');
   await writeFile(file+'.tmp',JSON.stringify(doc)+'\n');
   await rename(file+'.tmp',file);
  });
  queue=operation.catch(()=>{});
  return operation;
 }
 return {read,save};
}
