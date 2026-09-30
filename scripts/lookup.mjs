import {readFile} from 'node:fs/promises';
import {parse} from 'acorn';
import {generate} from 'astring';
const s=await readFile('main.46CA542C4A9D85BA00107A1EBC1590C7.js','utf8');
const ast=parse(s,{ecmaVersion:'latest'});
const wanted=new Set(process.argv.slice(2));
function walk(n){if(!n||typeof n!=='object')return;if(n.type==='CallExpression'&&n.callee.type==='MemberExpression'&&wanted.has(generate(n.callee))){console.log(generate(n)+';');return;}if(n.type==='AssignmentExpression'||n.type==='VariableDeclarator'){const lhs=n.left||n.id;if(wanted.has(generate(lhs))){console.log(generate(n)+';');return;}}for(const v of Object.values(n)){if(Array.isArray(v))v.forEach(walk);else if(v&&typeof v==='object')walk(v)}}walk(ast);
