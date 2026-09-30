import {readFile, writeFile, mkdir,access} from 'node:fs/promises';
import {createHash} from 'node:crypto';
import {parse} from 'acorn';
import {generate} from 'astring';
const files=['shared.D2EB490E9C2D9B9A7C4E99BCAE739DF6.js','main.46CA542C4A9D85BA00107A1EBC1590C7.js','hunspell.236B65496B6456C46CDBD1882087A695.js','public/s/app/component-library.FFEBCF6481FA17EB40149570C9C9F04E.js','public/s/app/shiki.6E4037EC92924C358A92FBDCCF87C519.js','public/s/app/polyfill.8ED3B86C3245D54C3201A4D9E9C79A61.js'];
await mkdir('src/recovered',{recursive:true});
await mkdir('public/generated',{recursive:true});
const inventory=[];
for(const file of files){
 const source=await readFile(file,'utf8');
 const ast=parse(source,{ecmaVersion:'latest',locations:true});
 const label=file.split('/').pop().split('.')[0];
 try{await access(`src/recovered/${label}.js`);if(process.argv.includes('--overwrite'))await writeFile(`src/recovered/${label}.js`,generate(ast));}catch{await writeFile(`src/recovered/${label}.js`,generate(ast));}
 inventory.push({file,bytes:Buffer.byteLength(source),sha256:createHash('sha256').update(source).digest('hex')});
 if(label==='main'){
  const symbols=[];
  const walk=node=>{if(!node||typeof node!=='object')return;if(node.type==='AssignmentExpression'||node.type==='VariableDeclarator'){
   const val=node.right||node.init;
   if(val?.type==='NewExpression' && generate(val.callee)==='$W.A' && val.arguments[2]?.type==='Literal') symbols.push({symbol:generate(node.left||node.id),keyword:val.arguments[2].value,line:node.loc.start.line});
  }for(const [k,v] of Object.entries(node))if(k!=='loc'){if(Array.isArray(v))v.forEach(walk);else if(v&&typeof v==='object')walk(v)}};
  walk(ast);
  await writeFile('restoration/keywords.json',JSON.stringify(symbols,null,2)+'\n');

 }
}
await writeFile('restoration/inputs.json',JSON.stringify(inventory,null,2)+'\n');
console.log('Recovered JavaScript and indexed current keyword names. Updated baseline checksums.');
