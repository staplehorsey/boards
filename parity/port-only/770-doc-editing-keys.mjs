// Editing a doc with the keyboard as the original does (parity/lib/doc-cases.mjs, recorded from the
// reference build; `node parity/doc-keys.mjs --target reference` replays them there): Enter,
// Backspace and Delete at the edges of headings, list items, quotes and code blocks, the markdown
// shortcuts, moving up and down between blocks, select all, undo and redo, and the caret drawn where
// the selection is after each key.
import {CASES} from '../lib/doc-cases.mjs';
import {playCase} from '../lib/doc-editor.mjs';

export default {
  fixture: 'basic',
  async run({page, settle}) {
    const failed = [];
    for (const c of CASES) {
      const diffs = await playCase(page, settle, c);
      if (diffs.length) failed.push(`${c.name}: ${diffs[0]}`);
    }
    if (failed.length) throw new Error(`${failed.length} of ${CASES.length} cases differ from the original: ${failed.join(' | ')}`);
  }
};
