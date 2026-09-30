#!/usr/bin/env node
// Draft ClojureScript from a compiled function in the recovered bundle.
//
//   node tools/decompile.mjs <ident>        e.g. KZe, or an event/sub id like navbar.state/show-navbar
//
// The output is a *reading draft*, not code to paste blindly: locals keep their
// minified names, loops are left as JS, and every $W.x the tables below don't
// know is printed as-is. Hiccup, keywords, subscriptions, events, core
// functions, conditionals and class lists come out readable, which is most of
// what a view or handler is made of.
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import {execFileSync} from 'node:child_process';
import * as acorn from 'acorn';
import {cssTable, describeClasses} from './css-table.mjs';

const ROOT = path.resolve(new URL('..', import.meta.url).pathname);
const ANNOTATED = path.join(ROOT, '.cache/annotated/main.js');
execFileSync('node', [path.join(ROOT, 'tools/oracle.mjs'), 'kw', 'x'], {stdio: 'ignore'}); // ensures the cache exists
const lines = (await readFile(ANNOTATED, 'utf8')).split('\n');
const keywords = JSON.parse(await readFile(path.join(ROOT, '.cache/annotated/keywords.json'), 'utf8'));
const table = await cssTable();

// Registered events/subs by minified function name.
const registered = {};
for (const line of lines) {
  const m = line.match(/(reg-event|reg-sub)ʹ\(«:([^»]+)», ([$\w.]+)/);
  if (m && m[3] !== 'function') registered[m[3]] = {kind: m[1] === 'reg-event' ? 'event' : 'sub', id: m[2]};
}
const byId = Object.fromEntries(Object.entries(registered).map(([k, v]) => [v.id, k]));

// cljs.core (and a few library) functions by minified name, as seen in this build.
const CORE = {
  '$W.z': 'get', '$W.O': 'assoc', '$W.ce': 'dissoc', '$W.He': 'get-in', '$W.Ie': 'assoc-in', '$W.Hk': 'update-in',
  '$W.Je': 'update', '$W.p': 'first', '$W.kb': 'next', '$W.n': 'seq', '$W.Hc': 'apply', '$W.Td': 'swap!', '$W.Kc': 'reset!',
  '$W.l': 'deref', '$W.X': '<sub', '$W.W': 'sub', '$W.V': 'dispatch', '$W.Wr': 'dispatch-sync', '$W.fu': 'dispatch-next',
  '$W.M': 'str', '$W.Ob': 'boolean', '$W.sb': 'count', '$W.Sb': 'contains?', '$W.hc': 'conj', '$W.bd': 'into',
  '$W.Xb': 'reduce', '$W.Ne': 'merge', '$W.w': 'nth', '$W.Pg': 'clj->js', '$W.Ue': 'pr-str', '$W.Id': 'keyword',
  '$W.Xd': 'uuid', '$W.ld': 'vals', '$W.kd': 'keys', '$W.lg': 'select-keys', '$W.Gc': 'some', '$W.Dc': 'not-empty',
  '$W.td': 'butlast', '$W.zb': 'last', '$W.Cb': 'meta', '$W.Bb': 'with-meta', '$W.ag': 'uuid?', '$W.Ib': 'map?',
  '$W.J': 'atom', '$W.Wg': 'r/atom', '$W.u': '=', '$W.oe': 'not=', '$W.h': 'not', '$W.ah': 'str/join', '$W.pg': 'str/replace',
  '$W.ke': 'min', '$W.Le': 'subvec', '$W.Tb': 'compare', '$W.Yd': 'random-uuid', '$W.am': 'now', '$W.rg': 'str/lower-case',
  '$W.qe': 'mapv', '$W.dK': 'cx', '$W.Z': 'css', '$W.Yr': 'event-vec', '$W.E': 'destructure', '$W.Wk': 'reader/read-string',
  '$W.Kb': 'sequential?', '$W.Pc': 'filter', '$W.Ee': 'remove', '$W.we': 'map', '$W.Fe': 'map', '$W.Fn': 'deleted?',
  '$W.Cn': 'item-type', '$W.vp': 'use-effect', '$W.Ap': 'use-state-atom', '$W.B_a': 'js/setTimeout', '$W.qr': 'js/clearTimeout',
  '$W.Or': 'storage/set-item', '$W.Ov': 'storage/get-item', '$W.yv': 'storage/remove-item', '$W.hl': 'short-id',
  'es': 'apply-hooks', 'Zr': 'dispatch-delayed', '$r': 'dispatch-debounced', 'Hf': 'now-ms', 'wk': 'js/Math.round',
  'EMPTY_MAP': '{}', 'EMPTY_VEC': '[]', 'In': ':parent-id', '$W.x': 'list', '$W.Te': 'doall', '$W.Bf': 'nil?', '$W.jb': 'rest', '$W.gd': 'zipmap',
  '$W.je': 'max', '$W.Eb': 'empty?', '$W.yg': 'str/blank?', '$W.vd': 'name', '$W.Zb': 'identity', '$W.nd': '#{}'
};

const kw = id => `:${id}`;
const nameOf = id => {
  if (registered[id]) return (registered[id].kind === 'sub' ? '' : '') + kw(registered[id].id);
  if (CORE[id]) return CORE[id];
  if (keywords[id]) return kw(keywords[id]);
  return id;
};

// Undo the annotation rewrite so acorn sees plain JS; keywords become KW("...") calls.
function toJs(text) {
  return text
    .replace(/«:([^»]+)»/g, (_, k) => `KW(${JSON.stringify(k)})`)
    .replace(/([\w!?<>=*+-]+)ʹ\(/g, (_, n) => `CORE(${JSON.stringify(n)})(`);
}

function findDef(ident) {
  const esc = ident.replace(/[$.]/g, c => '\\' + c);
  const top = new RegExp(`^  (var )?${esc} = |^  function ${esc}\\(`);
  let i = lines.findIndex(l => top.test(l));
  if (i < 0) return null;
  const own = new RegExp(`^  ${esc.replace(/^\\\$W\\\./, '(\\$W\\.)?')}\\.`);
  const out = [lines[i]];
  for (let j = i + 1; j < lines.length; j++) {
    if (/^  \S/.test(lines[j]) && !/^  [})\]]/.test(lines[j]) && !own.test(lines[j])) break;
    out.push(lines[j]);
  }
  return {line: i + 1, text: out.join('\n')};
}

// ---- printer ------------------------------------------------------------

const ind = n => '  '.repeat(n);

function callee(node) {
  // f.F / f.B / f.G / f.O / f.I / f.W arity methods, and (0, f)(...)
  if (node.type === 'SequenceExpression') return callee(node.expressions.at(-1));
  // Arity methods (f.F, f.B, f.K …) and .call — but $W.X etc. are real functions on the $W namespace object.
  const onW = node.type === 'MemberExpression' && node.object.type === 'Identifier' && node.object.name === '$W';
  if (node.type === 'MemberExpression' && !node.computed && !onW && /^([A-Z]|ca|call)$/.test(node.property.name)) return callee(node.object);
  return node;
}

function ident(node) {
  if (node.type === 'Identifier') return node.name;
  if (node.type === 'MemberExpression' && !node.computed && node.object.type === 'Identifier') return `${node.object.name}.${node.property.name}`;
  return null;
}

function isKw(node) {
  return node.type === 'CallExpression' && node.callee.type === 'Identifier' && node.callee.name === 'KW';
}

function expr(node, d = 0) {
  if (!node) return 'nil';
  switch (node.type) {
    case 'Literal':
      if (node.value === null) return 'nil';
      if (typeof node.value === 'string' && /^us-[0-9a-f]{8}( us-[0-9a-f]{8})*$/.test(node.value)) return classes(node.value);
      if (typeof node.value === 'string') return JSON.stringify(node.value);
      return String(node.value);
    case 'Identifier': return nameOf(node.name);
    case 'UnaryExpression':
      if (node.operator === '!' && node.argument.type === 'Literal') return node.argument.value ? 'false' : 'true';
      if (node.operator === '!') return `(not ${expr(node.argument, d)})`;
      if (node.operator === '-') return `(- ${expr(node.argument, d)})`;
      if (node.operator === 'void') return 'nil';
      return `(js* "${node.operator}" ${expr(node.argument, d)})`;
    case 'BinaryExpression': {
      const op = {'===': '=', '==': '=', '!==': 'not=', '!=': 'not=', '%': 'mod'}[node.operator] || node.operator;
      if ((node.operator === '!=' || node.operator === '==') && node.right.type === 'Literal' && node.right.value === null)
        return node.operator === '!=' ? `(some? ${expr(node.left, d)})` : `(nil? ${expr(node.left, d)})`;
      return `(${op} ${expr(node.left, d)} ${expr(node.right, d)})`;
    }
    case 'LogicalExpression': return `(${node.operator === '&&' ? 'and' : 'or'} ${expr(node.left, d)} ${expr(node.right, d)})`;
    case 'ConditionalExpression': {
      // f.B ? f.B(x) : f.call(null, x) is one call through an arity method.
      if (node.consequent.type === 'CallExpression' && node.alternate.type === 'CallExpression' && node.test.type === 'MemberExpression'
          && ident(callee(node.consequent.callee)) && ident(callee(node.consequent.callee)) === ident(callee(node.alternate.callee)))
        return expr(node.consequent, d);
      const test = unwrapTruthy(node.test);
      return `(if ${expr(test, d)}\n${ind(d + 2)}${expr(node.consequent, d + 2)}\n${ind(d + 2)}${expr(node.alternate, d + 2)})`;
    }
    case 'SequenceExpression': return `(do ${node.expressions.map(e => expr(e, d)).join(' ')})`;
    case 'AssignmentExpression': return `(set! ${expr(node.left, d)} ${expr(node.right, d)})`;
    case 'MemberExpression': {
      const id = ident(node);
      if (id && (CORE[id] || registered[id] || keywords[id])) return nameOf(id);
      if (node.computed) return `(aget ${expr(node.object, d)} ${expr(node.property, d)})`;
      if (node.object.type === 'Identifier' && node.object.name === '$W') return `$W.${node.property.name}`;
      return `(.-${node.property.name} ${expr(node.object, d)})`;
    }
    case 'ArrayExpression': return `#js [${node.elements.map(e => expr(e, d)).join(' ')}]`;
    case 'ObjectExpression': return `#js {${node.properties.map(p => `:${p.key.name ?? p.key.value} ${expr(p.value, d)}`).join(' ')}}`;
    case 'FunctionExpression': case 'ArrowFunctionExpression': return fn(node, d);
    case 'NewExpression': return newExpr(node, d);
    case 'CallExpression': return call(node, d);
    case 'ThisExpression': return 'this';
    case 'TemplateLiteral': return `(str ${node.quasis.map((q, i) => [JSON.stringify(q.value.cooked), node.expressions[i] ? expr(node.expressions[i], d) : ''].join(' ')).join(' ')})`;
    default: return `#_js ${JSON.stringify(src.slice(node.start, node.end).slice(0, 200))}`;
  }
}

function unwrapTruthy(node) {
  // $W.f(x) is ClojureScript truthiness; drop it.
  if (node.type === 'CallExpression' && ident(node.callee) === '$W.f' && node.arguments.length === 1) return node.arguments[0];
  return node;
}

function newExpr(node, d) {
  const c = ident(node.callee);
  const a = node.arguments;
  if (c === '$W.G' && a[4]?.type === 'ArrayExpression') return vector(a[4].elements, d); // PersistentVector
  if (c === '$W.I' && a[2]?.type === 'ArrayExpression') return map(a[2].elements, d);    // PersistentArrayMap
  if (c === '$W.md' && a[1]?.type === 'NewExpression') {                                 // PersistentHashSet
    const els = a[1].arguments[2]?.elements ?? [];
    return `#{${els.filter((_, i) => i % 2 === 0).map(e => expr(e, d)).join(' ')}}`;
  }
  if (c === '$W.A') return `:${a[2]?.value}`;
  return `(new ${nameOf(c ?? '?')} ${a.map(x => expr(x, d)).join(' ')})`;
}

function vector(els, d) {
  const parts = els.map(e => expr(e, d + 1));
  const flat = `[${parts.join(' ')}]`;
  if (flat.length < 90 && !flat.includes('\n')) return flat;
  return `[${parts[0]}${parts.slice(1).map(p => `\n${ind(d + 1)}${p}`).join('')}]`;
}

function map(els, d) {
  const pairs = [];
  for (let i = 0; i < els.length; i += 2) pairs.push(`${expr(els[i], d + 1)} ${expr(els[i + 1], d + 1)}`);
  const flat = `{${pairs.join(' ')}}`;
  if (flat.length < 90 && !flat.includes('\n')) return flat;
  return `{${pairs.join(`\n${ind(d + 1)}`)}}`;
}

function args(node) {
  // $W.x([a, b]) is an array-seq of varargs: splice it.
  return node.arguments.flatMap(a =>
    a.type === 'CallExpression' && ident(a.callee) === '$W.x' && a.arguments[0]?.type === 'ArrayExpression' ? a.arguments[0].elements : [a]);
}

// (function k(g){ return new $W.qc(null, function(){ for(;;){ … var y = $W.p(q), …; return $W.kc(BODY, k(…)) … } }) })(COLL)
// is how `for` compiles; recover (for [y COLL] BODY) from the unchunked branch.
function forComprehension(node, d) {
  const f = node.callee;
  if (f.type !== 'FunctionExpression' || !f.id || f.params.length !== 1 || node.arguments.length !== 1) return null;
  const ret = f.body.body.find(s => s.type === 'ReturnStatement');
  if (!ret || ret.argument?.type !== 'NewExpression' || ident(ret.argument.callee) !== '$W.qc') return null;
  let found = null;
  const visit = (n, block) => {
    if (!n || typeof n !== 'object' || found) return;
    if (n.type === 'BlockStatement') block = n;
    if (n.type === 'ReturnStatement' && n.argument?.type === 'CallExpression' && ident(n.argument.callee) === '$W.kc') { found = {ret: n, block}; return; }
    for (const k of Object.keys(n)) if (k !== 'type' && typeof n[k] === 'object') {
      if (Array.isArray(n[k])) n[k].forEach(c => visit(c, block)); else visit(n[k], block);
    }
  };
  visit(ret.argument, null);
  if (!found) return null;
  const stmts = found.block.body.slice(0, found.block.body.indexOf(found.ret));
  let binding = null;
  const lets = [];
  for (const st of stmts) {
    if (st.type !== 'VariableDeclaration') continue;
    for (const v of st.declarations) {
      if (!binding && v.init?.type === 'CallExpression' && ident(v.init.callee) === '$W.p') binding = v.id.name;
      else lets.push(`${v.id.name} ${expr(v.init, d + 3)}`);
    }
  }
  const bodyExpr = expr(found.ret.argument.arguments[0], d + 2);
  const inner = lets.length ? `(let [${lets.join(`\n${ind(d + 3)}`)}]\n${ind(d + 2)}${bodyExpr})` : bodyExpr;
  return `(for [${binding ?? '_'} ${expr(node.arguments[0], d)}]\n${ind(d + 1)}${inner})`;
}

function call(node, d) {
  if (isKw(node)) return `:${node.arguments[0].value}`;
  const comprehension = forComprehension(node, d);
  if (comprehension) return comprehension;
  // Immediately-invoked zero-arg fn: just its body.
  if (node.callee.type === 'FunctionExpression' && !node.callee.params.length && !node.arguments.length && !node.callee.id)
    return body(node.callee.body, d);
  // f.B ? f.B(x) : f.call(null, x)  -- arity dispatch; print once.
  const target = callee(node.callee);
  let id = ident(target);
  if (target.type === 'CallExpression' && target.callee.type === 'Identifier' && target.callee.name === 'CORE') id = 'CORE:' + target.arguments[0].value;
  let as = args(node);
  if (ident(node.callee.object ?? {}) && node.callee.property?.name === 'call') as = as.slice(1); // .call(null, ...)
  if (id?.startsWith('CORE:')) return `(${id.slice(5)} ${as.map(a => expr(a, d)).join(' ')})`;
  if (id === '$W.f') return expr(as[0], d);
  if (id === '$W.Z') return classes(as[0].value);
  if (id === '$W.dK') {
    // Unconditional class groups fold into one (css …); conditional ones stay separate.
    // Adjacent unconditional class groups fold into one (css …); order is preserved.
    const parts = [];
    let run = [], runProps = new Set();
    const flush = () => { if (run.length) parts.push(classes(run.join(' '))); run = []; runProps = new Set(); };
    const propsOf = v => v.split(' ').flatMap(c => (table.byClass.get(c) ?? []).flatMap(e => e.decls.map(([p]) => `${e.media}|${e.variant}|${p}`)));
    for (const a of as) {
      const isStatic = (a.type === 'Literal' && typeof a.value === 'string' && a.value.startsWith('us-'))
        || (a.type === 'CallExpression' && ident(callee(a.callee)) === '$W.Z');
      const value = isStatic ? (a.type === 'Literal' ? a.value : a.arguments[0].value) : null;
      // A named style group (one class, several declarations) stays its own (css …).
      const named = isStatic && value.split(' ').some(c => { const e = table.byClass.get(c); return e && (e.length > 1 || e[0].decls.length > 1); });
      // A property set twice would be resolved by cx at runtime, so it starts a new (css …).
      if (isStatic && propsOf(value).some(p => runProps.has(p))) flush();
      if (isStatic && !named) { run.push(value); propsOf(value).forEach(p => runProps.add(p)); }
      else { flush(); parts.push(isStatic ? classes(value) : expr(a, d)); }
    }
    flush();
    return parts.length === 1 && !parts[0].startsWith('(if') ? parts[0] : `(cx ${parts.join(' ')})`;
  }
  if (id === '$W.X' || id === '$W.W') {
    const [s, ...rest] = id === '$W.W' ? as.slice(1) : as;
    const sid = ident(s);
    const name = sid && registered[sid] ? kw(registered[sid].id) : expr(s, d);
    return id === '$W.X' ? `(<sub ${[name, ...rest.map(a => expr(a, d))].join(' ')})` : `(sub ${[expr(as[0], d), name, ...rest.map(a => expr(a, d))].join(' ')})`;
  }
  const head = id ? nameOf(id) : expr(target, d);
  return `(${[head, ...as.map(a => expr(a, d + 1))].join(' ')})`;
}

function classes(value) {
  const readable = describeClasses(table, value);
  return readable ?? `(css ${JSON.stringify(value)})`;
}

function fn(node, d) {
  const params = node.params.map(p => p.name).join(' ');
  return `(fn [${params}]\n${ind(d + 1)}${body(node.body, d + 1)})`;
}

// Straight-line bodies become a let; an `if` that returns splits the body into
// (if test consequent rest-of-body).
const returns = st => st && (st.type === 'ReturnStatement'
  || (st.type === 'BlockStatement' && st.body.some(returns))
  || (st.type === 'IfStatement' && (returns(st.consequent) || returns(st.alternate))));

function statements(list, d) {
  const bindings = [];
  let result = 'nil';
  for (let i = 0; i < list.length; i++) {
    const st = list[i];
    if (st.type === 'VariableDeclaration') for (const v of st.declarations) bindings.push(`${v.id.name} ${expr(v.init, d + 3)}`);
    else if (st.type === 'ExpressionStatement' && st.expression.type === 'AssignmentExpression' && st.expression.left.type === 'Identifier')
      bindings.push(`${st.expression.left.name} ${expr(st.expression.right, d + 3)}`);
    else if (st.type === 'ExpressionStatement') bindings.push(`_ ${expr(st.expression, d + 3)}`);
    else if (st.type === 'ReturnStatement') { result = expr(st.argument, d + 1); break; }
    else if (st.type === 'IfStatement' && returns(st)) {
      const branch = b => b ? statements(b.type === 'BlockStatement' ? b.body : [b], d + 2) : null;
      const rest = list.slice(i + 1);
      const els = st.alternate ? branch(st.alternate) : statements(rest, d + 2);
      result = `(if ${expr(unwrapTruthy(st.test), d + 1)}\n${ind(d + 2)}${branch(st.consequent)}\n${ind(d + 2)}${els})`;
      break;
    }
    else if (st.type === 'IfStatement') bindings.push(`_ (when ${expr(unwrapTruthy(st.test), d + 3)} ${statements(st.consequent.type === 'BlockStatement' ? st.consequent.body : [st.consequent], d + 3)})`);
    else if (st.type === 'TryStatement') bindings.push(`_ (try ${statements(st.block.body, d + 3)} (catch :default ${st.handler?.param?.name ?? '_'} ${st.handler ? statements(st.handler.body.body, d + 3) : 'nil'}))`);
    else bindings.push(`_ #_js ${JSON.stringify(src.slice(st.start, st.end).slice(0, 300))}`);
  }
  if (!bindings.length) return result;
  return `(let [${bindings.join(`\n${ind(d + 3)}`)}]\n${ind(d + 1)}${result})`;
}

function body(node, d) {
  if (node.type !== 'BlockStatement') return expr(node, d);
  return statements(node.body, d);
}

let src = "";

// ---- main ---------------------------------------------------------------

function decompile(target) {
  const def = findDef(target);
  if (!def) return null;
  const src = `(function(){${toJs(def.text)}\n})`;
  const program = acorn.parse(src, {ecmaVersion: 2022});
  return {def, src, stmts: program.body[0].expression.body.body};
}

// Components rendered by a draft: symbols heading hiccup vectors.
const childComponents = text => [...new Set([...text.matchAll(/\[(\$W\.[\w$]+|[A-Za-z$][\w$]*)(?=[\s\]])/g)].map(m => m[1]))]
  .filter(n => !/^(fn|let|if|do|when|and|or|not|str|cx|css|js|_)$/.test(n) && findDef(n));

if (process.argv[2] === '--method') {
  // A multimethod implementation: X.J(null, «:dispatch», function …)
  const [multi, dispatch] = [process.argv[3], process.argv[4].replace(/^:/, '')];
  const esc = multi.replace(/[$.]/g, c => '\\' + c);
  const re = new RegExp(`^  ${esc}\\.J\\(null, «:${dispatch.replace(/[.?*+]/g, c => '\\' + c)}»,`);
  const i = lines.findIndex(l => re.test(l));
  if (i < 0) { console.log(`no ${multi} method for :${dispatch}`); process.exit(1); }
  const out = [lines[i]];
  for (let j = i + 1; j < lines.length && !/^  \}\)\);?|^  \}\);/.test(lines[j - 1]); j++) out.push(lines[j]);
  src = `(function(){${toJs(out.join('\n'))}\n})`;
  const call = acorn.parse(src, {ecmaVersion: 2022}).body[0].expression.body.body[0].expression;
  const fnNode = call.arguments[2];
  console.log(`;; ${multi} :${dispatch} (main.js:${i + 1})\n(defmethod ${multi} :${dispatch} [${(fnNode.params ?? []).map(p => p.name).join(' ')}]\n  ${fnNode.body ? body(fnNode.body, 1) : expr(fnNode, 1)})`);
  process.exit(0);
}

if (process.argv[2] === '--tree') {
  // Outline of the component tree below a component (names only), to plan ports.
  const [root, depth = 3] = [process.argv[3], Number(process.argv[4] ?? 3)];
  const seen = new Set();
  const walk = (name, level) => {
    const already = seen.has(name);
    seen.add(name);
    const text = already ? '' : render(name);
    const tags = [...new Set([...text.matchAll(/\[:([a-z][\w.#-]*)/g)].map(m => m[1]))].slice(0, 6).join(' ');
    const texts = [...text.matchAll(/"([A-Z][^"]{2,40})"/g)].map(m => m[1]).slice(0, 3).join(' | ');
    console.log(`${'  '.repeat(level)}${name}${already ? ' (above)' : ''}  ${tags ? '<' + tags + '>' : ''}${texts ? '  "' + texts + '"' : ''}`);
    if (!already && level < depth) for (const child of childComponents(text)) walk(child, level + 1);
  };
  walk(root, 0);
  process.exit(0);
}

function render(target) {
  const d = decompile(target);
  if (!d) return '';
  src = d.src;
  return printStatements(target, d.def, d.stmts);
}

let target = process.argv[2];
if (!target) { console.log('usage: node tools/decompile.mjs <ident|event-or-sub-id>'); process.exit(1); }
if (byId[target.replace(/^:/, '')]) target = byId[target.replace(/^:/, '')];
if (!findDef(target)) { console.log(`no definition for ${target}`); process.exit(1); }
console.log(render(target));

function printStatements(target, def, stmts) {
const out = [`;; ${target}${registered[target] ? ` = ${registered[target].kind} :${registered[target].id}` : ''} (main.js:${def.line})`];
for (const st of stmts) {
  let name, value;
  if (st.type === 'ExpressionStatement' && st.expression.type === 'AssignmentExpression') [name, value] = [src.slice(st.expression.left.start, st.expression.left.end), st.expression.right];
  else if (st.type === 'VariableDeclaration') [name, value] = [st.declarations[0].id.name, st.declarations[0].init];
  else if (st.type === 'FunctionDeclaration') [name, value] = [st.id.name, st];
  if (!value) continue;
  if (/\.(R|U)$/.test(name)) continue;
  if (value.type === 'FunctionExpression' && value.body.body.some(s => s.type === 'SwitchStatement')) continue; // arity dispatcher
  out.push(`\n(defn ${name.replace(/^\$W\./, '')} [${(value.params ?? []).map(p => p.name).join(' ')}]\n  ${value.body ? body(value.body, 1) : expr(value, 1)})`);
}
return out.join('\n');
}
