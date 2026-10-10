// The table tool's placeholder, before the click that places it, shows the table's header row
// (in silver) as the placed table does.
import {rest} from '../lib/ui.mjs';

const pixel = async (page, x, y) => {
  const png = await page.screenshot({clip: {x, y, width: 1, height: 1}});
  return page.evaluate(async b64 => {
    const img = new Image(); img.src = 'data:image/png;base64,' + b64; await img.decode();
    const c = Object.assign(document.createElement('canvas'), {width: 1, height: 1}).getContext('2d');
    c.drawImage(img, 0, 0);
    return [...c.getImageData(0, 0, 1, 1).data.slice(0, 3)].join();
  }, png.toString('base64'));
};

export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click({timeout: 5000}).catch(() => {});
    await settle();
    await page.mouse.move(500, 400);
    await page.keyboard.press('e');
    await settle();
    await page.mouse.move(520, 410);
    await settle();
    await rest(page);
    await checkpoint('placeholder', {doc: false});
    // The placeholder's corner is at the pointer: its header row is above its body row.
    const header = await pixel(page, 560, 427), body = await pixel(page, 560, 467);
    if (header === body) throw new Error(`the placeholder's header looks like its body (${header})`);
  }
};
