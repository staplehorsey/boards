import {rest} from '../lib/ui.mjs';
// In a pane narrower than 500px the titlebar folds every ancestor into the
// ancestors menu.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.setViewportSize({width: 480, height: 800});
    await settle();
    await rest(page);
    await checkpoint('narrow', {doc: false});
    await page.locator('#ancestor-info, [aria-haspopup="menu"][aria-expanded]').first().hover();
    await settle();
    await rest(page);
    await checkpoint('menu', {doc: false});
  }
};
