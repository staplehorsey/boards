import {tool, drag, rest} from '../lib/ui.mjs';
// Dragging the Text tool out sizes the text box by the drag's width, and the
// text wraps in it.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Text');
    await drag(page, [600, 400], [800, 440]);
    await settle();
    await page.keyboard.type('A text box dragged out to a fixed width so it wraps');
    await checkpoint('typing', {doc: false});
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('done');
  }
};
