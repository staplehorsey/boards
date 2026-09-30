import {drag} from '../lib/ui.mjs';
// Select an existing sticky by clicking it, then drag it (sidebar stays open).
export default {
  fixture: 'basic',
  async run({page, checkpoint}) {
    await page.mouse.click(760, 460);
    await checkpoint('selected', {doc: false});
    await drag(page, [760, 460], [900, 700]);
    await checkpoint('moved');
  }
};
