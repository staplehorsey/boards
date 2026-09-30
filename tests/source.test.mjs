import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {createHash} from 'node:crypto';
import {parse} from 'acorn';
const digest=s=>createHash('sha256').update(s).digest('hex');
function syntaxDigest(source){
 const ast=parse(source,{ecmaVersion:'latest'});
 return digest(JSON.stringify(ast,(key,value)=>['start','end','loc','raw'].includes(key)?undefined:typeof value==='bigint'?String(value):value));
}
const inputs=JSON.parse(await readFile('restoration/inputs.json','utf8'));
for(const input of inputs)test('cache/source parity: '+input.file,async()=>{
 const original=await readFile(input.file,'utf8');
 assert.equal(digest(original),input.sha256,'Rebranded baseline changed');
 const recovered=await readFile('src/recovered/'+input.file.split('/').pop().split('.')[0]+'.js','utf8');
 const expected=syntaxDigest(original);
 assert.equal(syntaxDigest(recovered),expected,'Recovered syntax changed');
});
