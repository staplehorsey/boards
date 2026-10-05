#!/usr/bin/env node
// Builds docs/PORT-TODO.md: every TODO comment in src/cljs, sorted into work
// items, with a checklist per item. Rerun after closing TODOs:
// npm run todo:index
import {readdir, readFile, writeFile} from 'node:fs/promises';
import path from 'node:path';

const REPO = path.resolve(new URL('..', import.meta.url).pathname);
const ROOT = path.join(REPO, 'src/cljs');

async function* walk(dir) {
  for (const e of await readdir(dir, {withFileTypes: true})) {
    const p = path.join(dir, e.name);
    if (e.isDirectory()) yield* walk(p); else if (p.endsWith('.cljs')) yield p;
  }
}

// A TODO's text: the rest of its line, plus following comment lines (for ;;
// comments) or docstring lines (up to the closing quote).
function collect(lines, i) {
  const first = lines[i];
  const comment = /;.*TODO/.test(first);
  let text = first.replace(/^.*?TODO(\(\w+\))?:?\s*/, '');
  for (let j = i + 1; j < lines.length && j < i + 14; j++) {
    const l = lines[j];
    if (comment) {
      const m = l.match(/^\s*;+\s?(.*)$/);
      if (!m || !m[1].trim() || /TODO/.test(m[1])) break;
      text += ' ' + m[1].trim();
    } else {
      if (/"\s*$/.test(text) || !l.trim() || /^\s*[([{]/.test(l) || /TODO/.test(l)) break;
      text += ' ' + l.trim();
    }
  }
  const end = text.search(/(?<!\\)"/);
  if (!comment && end >= 0) text = text.slice(0, end);
  return text.replace(/\s+/g, ' ').trim();
}

// Work items, in priority order. P1: behavior a person sees while editing a
// board; P2: other app behavior; P3: chrome, menus and polish; the server-backed item holds
// what our Rust server makes possible and what we leave to the hosted original.
const ITEMS = [
  ['rich-text', 'P1', 'Rich text editor engine',
   'Marks, lists, links, mentions, IME, paste, word deletion, editor undo, block metrics and the editor plugins (spellcheck dictionary, emoji data).',
   [{f: /^editor\//}, {wf: /board\/editor\//}, {t: /marks|rich text|IME|input-undo|block tags|link editor|mention/i}]],
  ['text-layout', 'P1', 'Text layout and rendering',
   'Word breaking, hard line breaks, fixed-width text boxes, alignment, font sizes, sticky autosize, hovered text blocks.',
   [{wf: /board\/text\/layout/}, {t: /hovered text block|fixed-width text|text autosize|line breaks/i}]],
  ['shapes', 'P1', 'Shape types and the shape picker',
   'Every shape type besides :rect: paths, rendering, keyboard shortcuts, tool info (v2f) and the picker toolbar and context bar menu.',
   [{t: /shape types|shape-type|shape picker|v2f|other shape/i}]],
  ['connectors', 'P1', 'Connectors',
   'Straight and curved connectors, waypoints, routing, endpoints, labels, edge snapping, anchors, the selection view and preview.',
   [{t: /connector/i}, {wf: /board\/connector\//}]],
  ['mindmap', 'P1', 'Mind maps',
   'Child nodes (Tab, sibling, parent), the map layout, branch lines and colors, keyboard navigation.',
   [{t: /mind ?map|map's children|branch color|R0g|child nodes/i}]],
  ['frames', 'P1', 'Sections and frames',
   'Frame labels, frame types (kanban, grid), growing a section on quick-add, adding into sections, containment and parents.',
   [{t: /section|frame label|frame type|frame picker|frames' children|containment|sync-parent|reparent|parent \(|parents and children|children index/i}]],
  ['groups', 'P1', 'Groups and indirect selection',
   'Grouping, ungrouping, entering groups, active groups, clipping children.',
   [{t: /group/i}]],
  ['clipboard', 'P1', 'Copy, paste and duplicate',
   'System clipboard, paste-as, pasting between boards, alt-drag duplicate, scrolling copies into view.',
   [{t: /clipboard|paste|duplicate|copies/i}]],
  ['resize-rotate', 'P1', 'Resizing and rotation',
   'Aspect locking, modifiers, minimum sizes, per-type rules, size label while resizing, autosize on double-click, rotation.',
   [{t: /resiz|rotat|aspect|autosize text/i}]],
  ['move', 'P1', 'Moving objects',
   'Connectors and children following moves, fast-move sprites, no-snap, guides and snapping, object limits during moves.',
   [{t: /moving|movement|move|no-snap|guides|snap points|measuring/i}]],
  ['canvas', 'P2', 'Canvas rendering details',
   'Theme binding while drawing, overlay sprites, shadows, vote bubbles, avatars, icons and emoji on objects, image/stats/debug/history facets, tiles.',
   [{wf: /board\/canvas\/(draw|facets|views\.cljs)/}, {t: /theme binding|overlay sprite|shadow|vote bubble|avatar image|facet/i}]],
  ['hit-testing', 'P2', 'Hit testing and hover',
   'Sprite hit-testing, hitboxes, the spatial index, hover cursors and highlights for attach/parent targets.',
   [{t: /hitbox|spatial index|R-tree|hit-tests|hit must|hover|cursor|mouse-enter/i}]],
  ['selection', 'P2', 'Selection details',
   'What stays selected, filters, locks, outline shapes, multiplayer selection rects, comment deselection.',
   [{wf: /board\/selection\//}, {t: /selection/i}]],
  ['placement', 'P2', 'Placement and tools',
   'Placeholder parents and outline, repeated placement, dragging tools from the toolbar, per-tool unselect, link and icon tools, add menu.',
   [{t: /placeholder|placement|dragging the tool|add menu|unselect/i}, {wf: /board\/(link|icon|tool)\//}]],
  ['toolbars', 'P2', 'Toolbars and modes',
   'Freehand toolbar, wireframe pickers, task cards and stacks, notes/view/comment modes, toolbar wheel handling, template tip.',
   [{wf: /board\/(toolbar|freehand|wireframe|plan|flowchart)\//}, {t: /toolbar|freehand|lasso|wireframe|task card|stacks/i}]],
  ['contextbar', 'P2', 'Context bar actions',
   'Filter menu, custom colors, icon picker, AI ideas, code blocks, per-type extras, pointer-busy hiding.',
   [{wf: /board\/contextbar\//}]],
  ['keyboard', 'P2', 'Keyboard shortcuts and commands',
   'Remaining board shortcuts, global shortcuts, window clipboard events, the command palette and board commands.',
   [{t: /keyboard|shortcut|command|keybind/i}, {wf: /board\/views\/board/}]],
  ['viewport', 'P2', 'Viewport, pan and zoom',
   'Touch, wheel and gesture handlers, zoom menu, zoom to object, page scroll, middle-button navigation, force-pan, viewport layers.',
   [{t: /zoom|touch|wheel|\bpan\b|middle-button|scroll/i}, {wf: /board\/viewport\//}]],
  ['undo-sync', 'P2', 'Undo and document sync',
   'Undo merge keys and custom events, document sync details, deletions, publishing edits, item loading.',
   [{t: /publishing|did-finish-editing|undo|broadcast/i}, {f: /^items\/state\/tree/}, {wf: /board\/(undo|state|input)\/|board\/object\/state\/(del|upd|add)/}]],
  ['folder', 'P2', 'Folder pages and the explorer',
   'Sorting, list view, multiselect, thumbnails, create buttons, drag and drop, loading more, team sections.',
   [{f: /^folder\//}, {f: /^items\/explorer\//}, {f: /^team\/views\//}, {f: /^items\/new\//}]],
  ['navbar', 'P2', 'Navbar',
   'Drag and drop between folders, context menus, renaming in place, favorites, templates folder, hover auto-show, search button.',
   [{f: /^navbar\//}]],
  ['titlebar', 'P3', 'Titlebar and pane chrome',
   'Icon picker and item icons, title colors, rename command, actions menu, info panel, share/export menu, ancestors, sidebar.',
   [{f: /^items\/views\/(titlebar|meta)|^file\/(titlebar|sidebar)\//}, {f: /^items\/views\/content/}, {f: /^app\/pane\//}, {f: /^icon\//}]],
  ['actionbar', 'P3', 'Action bar, menus and app shell',
   'Zoom and help menus, history mode, tooltips popup, shortcut chips, snackbar, context menu, loading and error views, button links.',
   [{f: /^app\/|^common\/|^red\//}, {t: /history|loading view|error page/i}, {wf: /^board\/actionbar\//}]],
  ['present-comments', 'P3', 'Presenting, comments and voting',
   'Presentation mode, comment badges and threads, voting.',
   [{t: /present|comment|voting/i}]],
  ['server-backed', 'P2', 'Server-backed features (our Rust server)',
   'Attachments and images, plans and object limits, account sync and events, access and sharing, templates, AI ideas, and the hosted original\'s pieces we explain instead of port (sandboxes, desktop notices, the template gallery).',
   [{t: /server|plan|limit|sandbox|desktop|AI |template|import|workspace|team|share|visitor|log in|guest|access|member|avatar|notification|thumbnail|account|attachment|image/i}]],
  ['styles', 'P2', 'Default styles and colors',
   'Saved default styles and colors per board, custom theme colors, marks in default styles.',
   [{t: /default style|default color|custom colors/i}]],
  ['misc', 'P3', 'Everything else', 'Unsorted.', []],
];

const todos = [];
for await (const file of walk(ROOT)) {
  const lines = (await readFile(file, 'utf8')).split('\n');
  lines.forEach((l, i) => {
    if (/TODO/.test(l)) todos.push({file: path.relative(ROOT, file), line: i + 1, text: collect(lines, i)});
  });
}

// Three passes: files outside board/ go by area ({f}), then the text decides
// ({t}), then the board file decides ({wf}).
const pass = (t, kind) => ITEMS.find(([, , , , rules]) =>
  rules.some(r => r[kind] && r[kind].test(kind === 't' ? t.text : t.file)));
const byItem = new Map(ITEMS.map(it => [it[0], []]));
for (const t of todos) {
  const it = pass(t, 'f') || pass(t, 't') || pass(t, 'wf') || ITEMS[ITEMS.length - 1];
  byItem.get(it[0]).push(t);
}

const out = [];
out.push('# Port TODO list', '');
out.push(`Every \`TODO(port)\` comment in \`src/cljs\` (${todos.length} now), sorted into work items. Generated by`,
  '`npm run todo:index`; rerun it after closing TODOs. Each TODO appears once: its file decides for areas',
  'outside the board, then its text, then its board file. Priorities: **P1** behavior a person sees while editing a board, **P2** other',
  'app behavior, **P3** chrome and polish. The server-backed work item covers what our Rust server makes possible.',
  'Parity scenarios that would cover an item belong in `parity/scenarios/` (see docs/COVERAGE.md).', '');
out.push('| Work item | Priority | TODOs |', '|---|---|---|');
for (const [id, prio, title] of ITEMS) {
  const n = byItem.get(id).length;
  if (n) out.push(`| [${title}](#${id}) | ${prio} | ${n} |`);
}
out.push('');
for (const [id, prio, title, about] of ITEMS) {
  const list = byItem.get(id);
  if (!list.length) continue;
  out.push(`<a id="${id}"></a>`, `## ${title} (${prio}, ${list.length})`, '', about, '');
  for (const t of list) out.push(`- [ ] \`${t.file}:${t.line}\` ${t.text.replace(/\|/g, '\\|')}`);
  out.push('');
}
await writeFile(path.join(REPO, 'docs/PORT-TODO.md'), out.join('\n'));
console.log(`${todos.length} TODOs →`, ITEMS.map(([id]) => `${id}:${byItem.get(id).length}`).join(' '));
