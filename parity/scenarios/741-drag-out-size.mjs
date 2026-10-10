// Dragging out a sticky note sizes it freely (its aspect isn't locked), and a short drag gives
// the sticky's smallest size, 48 by 48 (the original's lock-aspect? and min-object-size).
import {tool, drag, rest} from '../lib/ui.mjs';
import {readItems} from '../lib/items.mjs';

const stickies = async page => (await readItems(page)).filter(i => i.data?.['object-type'] === ':simple-note').map(i => i.data.rect);

export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click({timeout: 5000}).catch(() => {});
    await settle();
    await tool(page, 'Sticky note');
    await drag(page, [400, 300], [650, 500]);
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await tool(page, 'Sticky note');
    await drag(page, [900, 300], [940, 330]);
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('dragged');
    const rects = (await stickies(page)).map(r => `${r.width}x${r.height}`).sort();
    if (rects.join() !== ['252x204', '48x48'].sort().join()) throw new Error('sticky sizes ' + rects.join());
  }
};
