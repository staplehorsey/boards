// A stroke just drawn, with the pen still the tool and the pointer on the stroke's end: it shows
// no hover outline (the original's freehand-tool check, zMc, is on the tool's namespace:
// :freehand/pen).
import {drag, rest} from '../lib/ui.mjs';

// Whether a purple hover outline shows on the stroke's crop.
const outlined = async page => {
  const png = await page.screenshot({clip: {x: 480, y: 380, width: 340, height: 140}});
  return page.evaluate(async b64 => {
    const img = new Image(); img.src = 'data:image/png;base64,' + b64; await img.decode();
    const c = Object.assign(document.createElement('canvas'), {width: img.width, height: img.height}).getContext('2d');
    c.drawImage(img, 0, 0);
    const d = c.getImageData(0, 0, img.width, img.height).data;
    for (let i = 0; i < d.length; i += 4) if (d[i] > 140 && d[i + 1] < 150 && d[i + 2] > 220) return true;
    return false;
  }, png.toString('base64'));
};

export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click({timeout: 5000}).catch(() => {});
    await settle();
    await page.locator('[aria-description="Freehand drawing"]').first().click();
    await settle();
    await drag(page, [500, 400], [800, 500]);
    await settle();
    await rest(page);
    await checkpoint('drawn');
    if (await outlined(page)) throw new Error('the stroke just drawn shows a hover outline');
  }
};
