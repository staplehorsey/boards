import {rest} from '../lib/ui.mjs';
// The placeholder text's context bar: its size, bold, italic, alignment,
// blocks, and turning it into text.
const ITEMS = [
  ['Text, lorem', 100, 150, [['Increase']]],
  ['Text, lorem', 500, 150, [['Bold'], ['Italic']]],
  ['Text, lorem', 900, 150, [['Center horizontally']]],
  ['Text, lorem', 100, 450, [['Blocks']]],
  ['Text, lorem', 500, 450, [['Convert To Text']]],
  ['Text, block', 900, 450, [['Lorem Ipsum']]]
];
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 500);
    await page.keyboard.press('w');
    await settle();
    for (const [name, x, y, actions] of ITEMS) {
      await page.keyboard.press('e');
      await settle();
      await page.getByText(name, {exact: true}).first().click();
      await settle();
      await page.mouse.move(x, y);
      await settle();
      await page.mouse.click(x, y);
      await settle();
      await page.keyboard.press('Escape');
      await settle();
      await page.mouse.click(1380, 440);
      await settle();
      await page.mouse.click(x + 10, y + 10);
      await settle();
      for (const [description] of actions) {
        await page.locator(`button[aria-description^="${description}"]`).first().evaluate(el => el.click(), null, {timeout: 4000}).catch(async e => { await page.screenshot({path: '/tmp/claude-0/-home-user-boards/3656aad8-90b0-511b-89e7-b0af47888c22/scratchpad/lane-d/fail501.png'}); throw new Error(`${name} ${description}`); });
        await settle();
      }
    }
    await page.mouse.click(1380, 440);
    await page.mouse.move(1380, 960);
    await rest(page);
    await checkpoint('lorem');
  }
};
