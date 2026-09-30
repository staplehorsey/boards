import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFile,readdir} from 'node:fs/promises';
import {parse} from 'acorn';
const modules=JSON.parse(await readFile('src/modules.json','utf8'));
test('every editable module is mapped to one runtime URL',async()=>{
 assert.equal(new Set(Object.values(modules)).size,Object.keys(modules).length);
 assert.deepEqual((await readdir('src/recovered')).sort(),Object.keys(modules).map(name=>name+'.js').sort());
 for(const [name,filename] of Object.entries(modules)){
  assert.ok(filename.startsWith(name+'.')&&filename.endsWith('.js'));
  parse(await readFile('src/recovered/'+name+'.js','utf8'),{ecmaVersion:'latest'});
 }
});
test('spelling module contains a valid standalone WebAssembly payload',async()=>{
 const source=await readFile('src/recovered/hunspell.js','utf8');
 const match=source.match(/Ma = "data:application\/octet-stream;base64,([^"\n]+)"/);
 assert.ok(match,'Spelling binary must remain embedded');
 const binary=Buffer.from(match[1].replaceAll('\\x3d','='),'base64');
 assert.ok(WebAssembly.validate(binary));
});
