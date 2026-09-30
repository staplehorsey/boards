import {test} from 'node:test';
import assert from 'node:assert/strict';
import {mkdtemp,rm} from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import {createAssets} from '../scripts/assets.mjs';
test('multipart upload preserves ordered bytes, MIME type, and backup payload',async()=>{
 const dir=await mkdtemp(path.join(os.tmpdir(),'restoration-assets-'));
 try{
  const assets=createAssets(dir),id='12345678-1234-4234-8234-123456789abc';
  await assets.save(id+'.part-2',Buffer.from('second'),'image/png');
  await assets.save(id+'.part-1',Buffer.from('first'),'image/png');
  await assets.complete(id);
  await assets.complete(id); // A completion retry must be idempotent.
  assert.equal((await assets.read(id)).data.toString(),'firstsecond');
  assert.equal((await assets.read(id)).type,'image/png');
  const backup=await assets.exportAll();assert.equal(backup.length,1);
  assert.equal(Buffer.from(backup[0].data,'base64').toString(),'firstsecond');
  await assert.rejects(assets.read('../outside'),/Invalid/);
 }finally{await rm(dir,{recursive:true,force:true});}
});
