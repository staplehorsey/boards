import {drawWith, rest} from '../lib/ui.mjs';
// Moving the runs of a five-run elbow connector: the bottom one, a side one,
// and the first one out of its object.
async function dragHandle(page, settle, [x1, y1], [x2, y2]) {
  await page.mouse.move(x1, y1);
  await page.mouse.down();
  await page.mouse.move(x2, y2, {steps: 10});
  await settle();
  await page.mouse.up();
  await settle();
  await rest(page);
}

export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [400, 300], [500, 370]);
    await drawWith(page, settle, 'Diagram shapes', [700, 330], [800, 400]);
    await drawWith(page, settle, 'Connector', [404, 335], [796, 365]);
    await rest(page);
    await checkpoint('drawn');
    await dragHandle(page, settle, [600, 443], [600, 520]);
    await checkpoint('bottom-moved');
    await dragHandle(page, settle, [348, 420], [300, 420]);
    await checkpoint('side-moved');
    await dragHandle(page, settle, [372, 335], [372, 290]);
    await page.mouse.click(300, 850);
    await settle();
    await rest(page);
    await checkpoint('first-moved');
  }
};
