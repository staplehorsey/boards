import {rest} from '../lib/ui.mjs';
// The choices on the context bars of the wireframe components: the looks
// buttons, states, tab directions, arrows and shapes.
const X = [100, 420, 740, 1060];
const Y = [110, 260, 410, 560, 710, 860];
const at = (col, row) => [X[col], Y[row]];
// [component, [column, row], what to choose on its bar]
const ITEMS = [
  ['Button', at(0, 0), [['press', 'Outline']]],
  ['Button', at(1, 0), [['press', 'Link']]],
  ['Button', at(2, 0), [['menu', 'State', 'Disabled']]],
  ['Tag', at(3, 0), [['press', 'Outline']]],
  ['Text input', at(0, 1), [['menu', 'State', 'Focused']]],
  ['Text input', at(1, 1), [['menu', 'State', 'Error']]],
  ['Text input', at(2, 1), [['menu', 'State', 'Disabled']]],
  ['Text input', at(3, 1), [['menu', 'State', 'Placeholder']]],
  ['Dropdown', at(0, 2), [['menu', 'State', 'Disabled']]],
  ['Dropdown', at(1, 2), [['menu', 'State', 'Focused']]],
  ['Tabs', at(2, 2), [['press', 'Vertical tabs']]],
  ['Tooltip', at(3, 2), [['menu', 'Arrow', 'Top']]],
  ['Tooltip', at(0, 3), [['menu', 'Arrow', 'Left']]],
  ['Tooltip', at(1, 3), [['menu', 'Arrow', 'Right']]],
  ['Switch', at(2, 3), [['menu', 'State', 'Off']]],
  ['Switch', at(3, 3), [['menu', 'State', 'Disabled (On)']]],
  ['Switch', at(0, 4), [['menu', 'State', 'Disabled']]],
  ['Rectangle', at(1, 4), [['press', 'Dash']]],
  ['Rectangle', at(2, 4), [['shape', 'Pill']]],
  ['Line', at(3, 4), [['press', 'Dash']]],
  ['Annotation', at(2, 5), [['press', 'Fill']]],
  ['Annotation', at(3, 5), [['press', 'Show author']]]
];
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 500);
    await page.keyboard.press('w');
    await settle();
    const bar = page.locator('[data-wc="contextbar"]');
    const select = async (x, y, dx = 10, dy = 8) => {
      await page.mouse.click(1380, 440);
      await settle();
      await page.mouse.click(x + dx, y + dy);
      await settle();
    };
    for (const [name, [x, y], actions] of ITEMS) {
     try {
      await page.keyboard.press('e');
      await settle();
      await page.getByText(name, {exact: true}).first().click();
      await settle();
      await page.mouse.move(x, y);
      await settle();
      if (name === 'Line') {
        await page.mouse.down();
        await page.mouse.move(x + 200, y, {steps: 5});
        await page.mouse.up();
      } else {
        await page.mouse.click(x, y);
      }
      await settle();
      await page.keyboard.press('Escape');
      await settle();
      if (name === 'Line') await select(x, y, 100, 0);
      else if (name === 'Annotation') await select(x, y, -45, 0);
      else await select(x, y);
      for (const [kind, a, b] of actions) {
        if (kind === 'press') {
          await page.locator(`button[aria-description="${a}"]`).first().evaluate(el => el.click());
        } else if (kind === 'menu') {
          await bar.getByText(a, {exact: true}).first().click();
          await settle();
          await bar.getByText(b === 'Disabled (On)' ? /^Disabled \(.On\)$/ : b, {exact: true}).first().click();
        } else if (kind === 'shape') {
          await page.locator('button[aria-description="Change shape"]').first().evaluate(el => el.click());
          await settle();
          await page.locator('.us-b714648c svg').nth(1).click();
        }
        await settle();
      }
     } catch (e) {
      await page.screenshot({path: '/tmp/claude-0/-home-user-boards/3656aad8-90b0-511b-89e7-b0af47888c22/scratchpad/lane-d/fail458.png'});
      throw new Error(`${name} ${x},${y}: ${String(e).slice(0, 160)}`);
     }
    }
    await page.mouse.click(1380, 440);
    await page.mouse.move(1380, 960);
    await rest(page);
    await checkpoint('bars');
  }
};
