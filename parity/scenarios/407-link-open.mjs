import {rest} from '../lib/ui.mjs';
// A link object opens its address in a new tab when its address is clicked
// or the link is double-clicked, but not when the icon is clicked plainly.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.evaluate(() => { window.__opened = []; window.open = (...a) => { window.__opened.push(a[0]); return null; }; });
    await page.mouse.click(1200, 800);
    await page.keyboard.press('k');
    await settle();
    await page.keyboard.type('example.com/page');
    await page.keyboard.press('Enter');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(1200, 800);
    await rest(page);
    // The icon: nothing opens.
    await page.mouse.click(720, 528);
    await settle();
    const afterIcon = await page.evaluate(() => window.__opened.length);
    // The address: a click opens it.
    await page.mouse.move(800, 528);
    await settle();
    await checkpoint('hover', {doc: false});
    await page.mouse.click(800, 528);
    await settle();
    const afterAddress = await page.evaluate(() => window.__opened.slice());
    await checkpoint('clicked', {doc: false});
    // A double click anywhere on it opens it too.
    await page.mouse.dblclick(720, 528);
    await settle();
    const afterDouble = await page.evaluate(() => window.__opened.length);
    await checkpoint('double', {doc: false});
    if (afterDouble !== 2) throw new Error('double click opened ' + afterDouble);
    if (afterIcon !== 0 || afterAddress.length !== 1 || !/example\.com\/page/.test(afterAddress[0])) {
      throw new Error('link opened ' + JSON.stringify([afterIcon, afterAddress]));
    }
  }
};
