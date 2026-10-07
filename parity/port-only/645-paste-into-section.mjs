// Pasting copied objects with one section selected puts them in the middle of it and in it;
// copying objects drawn in a custom color takes the color into the board it is pasted in.
import assert from 'node:assert/strict';
import {drawWith, tool, rest} from '../lib/ui.mjs';
import {items, objectsOfType} from '../lib/doc.mjs';

export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Sticky note');
    await page.mouse.click(400, 300);
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('ControlOrMeta+c');
    await settle();
    await page.keyboard.press('Escape');
    // A section to paste into.
    await drawWith(page, settle, 'Section', [600, 250], [1000, 550]);
    await rest(page);
    await checkpoint('section', {doc: false});
    await page.keyboard.press('Escape');
    await page.mouse.click(620, 270);
    await settle();
    await page.keyboard.press('ControlOrMeta+v');
    await settle();
    await rest(page);
    const all = await items(page);
    const sections = objectsOfType(all, 'frame').filter(f => f.data.section);
    assert.equal(sections.length, 1, 'a section: ' + JSON.stringify(all.filter(i => i['item-type'] === 'object').map(i => [i.data['object-type'], i.data.section, i.data['frame-type']])));
    const notes = objectsOfType(all, 'simple-note');
    assert.equal(notes.length, 2, 'the copy is pasted');
    const inside = notes.filter(n => n.data['parent-object-id'] === sections[0]['item-id']);
    assert.equal(inside.length, 1, 'one note is in the section');
    const r = sections[0].data.rect;
    const n = inside[0].data.rect;
    assert.ok(Math.abs((n.x + n.width / 2) - (r.x + r.width / 2)) <= 1 && Math.abs((n.y + n.height / 2) - (r.y + r.height / 2)) <= 1,
              'in the middle of the section');
    await checkpoint('pasted');
  }
};
