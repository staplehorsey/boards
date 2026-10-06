import {rest} from '../lib/ui.mjs';
// The All tools menu's Components item lists the wireframe components, a
// search narrows them (and finds the Table tool and the frames), and enter
// picks the focused one.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 500);
    await page.keyboard.press('/');
    await settle();
    await page.getByText('Components', {exact: true}).click();
    await settle();
    await rest(page);
    await checkpoint('components', {doc: false});
    await page.keyboard.type('but');
    await settle();
    await checkpoint('search', {doc: false});
    await page.keyboard.press('Escape');
    await page.keyboard.press('Escape');
    await page.mouse.move(700, 500);
    await page.keyboard.press('/');
    await settle();
    await page.keyboard.type('tab');
    await settle();
    await checkpoint('tab', {doc: false});
    await page.keyboard.press('Enter');
    await settle();
    await rest(page);
    await checkpoint('table-tool', {doc: false});
  }
};
