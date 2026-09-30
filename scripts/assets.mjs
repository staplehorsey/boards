import {mkdir,readFile,writeFile,rename,readdir,rm} from 'node:fs/promises';
import path from 'node:path';
const valid=/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}(?:\.thumbnail|\.part-[1-9][0-9]*)?$/;
export function createAssets(directory){
 function file(id){if(!valid.test(id))throw Error('Invalid asset ID');return path.join(directory,'assets',id);}
 return {
  async exportAll(){
   let names;try{names=await readdir(path.join(directory,'assets'));}catch(error){if(error.code==='ENOENT')return [];throw error;}
   return Promise.all(names.filter(id=>valid.test(id)&&!id.includes('.part-')).map(async id=>{const asset=await this.read(id);return {id,type:asset.type,data:asset.data.toString('base64')};}));
  },
  async save(id,data,type){
   if(typeof type!=='string'||!/^[-a-zA-Z0-9.+]+\/[-a-zA-Z0-9.+]+(?:;[^\r\n]*)?$/.test(type))throw Error('Invalid asset type');
   const target=file(id);await mkdir(path.dirname(target),{recursive:true});
   await writeFile(target+'.tmp',data);await writeFile(target+'.json',JSON.stringify({type}));await rename(target+'.tmp',target);
  },
  async complete(id){
   file(id);
   try{await this.read(id);return;}catch(error){if(error.code!=='ENOENT')throw error;}
   const names=(await readdir(path.join(directory,'assets'))).filter(n=>n.startsWith(id+'.part-')&&!n.endsWith('.json')).sort((a,b)=>Number(a.split('.part-')[1])-Number(b.split('.part-')[1]));
   if(!names.length)throw Error('No uploaded parts');
   const parts=await Promise.all(names.map(name=>this.read(name)));
   if(parts.reduce((n,p)=>n+p.data.length,0)>64*1024*1024)throw Error('Asset too large');
   await this.save(id,Buffer.concat(parts.map(p=>p.data)),parts[0].type);
   for(const name of names){await rm(file(name));await rm(file(name)+'.json');}
  },
  async read(id){const target=file(id);return {data:await readFile(target),...JSON.parse(await readFile(target+'.json','utf8'))};}
 };
}
