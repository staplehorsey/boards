import {test} from 'node:test';
import assert from 'node:assert/strict';
import {mkdtemp,readFile,rm} from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import {createStorage} from '../scripts/storage.mjs';
test('durable snapshots retain a backup and reject stale and malformed writes',async()=>{
 const dir=await mkdtemp(path.join(os.tmpdir(),'restoration-storage-'));
 try{
  const storage=createStorage(dir);
  assert.equal(await storage.read(),null);
  const first={format:1,revision:1,selected:'board-a',data:'[]'};
  await storage.save(first);
  await storage.save({...first,revision:2,selected:'board-b'});
  assert.equal((await createStorage(dir).read()).selected,'board-b');
  assert.deepEqual(JSON.parse(await readFile(path.join(dir,'document.json.bak'),'utf8')),first);
  await assert.rejects(storage.save(first),/Stale/);
  assert.throws(()=>storage.save({...first,data:'broken'}));
  assert.equal((await storage.read()).revision,2);
  await Promise.all([3,4,5].map(revision=>storage.save({...first,revision})));
  assert.equal((await storage.read()).revision,5);
 }finally{await rm(dir,{recursive:true,force:true});}
});
