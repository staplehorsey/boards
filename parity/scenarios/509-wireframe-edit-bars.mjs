import {rest} from '../lib/ui.mjs';
// The context bar while a component's text is edited again (Enter on it), by
// component, and a tab's state chosen from it.
const ITEMS = [['Button', 'Go on'], ['Tag', 'New'], ['Text input', 'Name'], ['Dropdown', 'Pick'], ['Checkbox', 'Agree'],
  ['Tabs', 'Home'], ['Tooltip', 'Hint'], ['Annotation', 'Note']];
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 500);
    await page.keyboard.press('w');
    await settle();
    let i = 0;
    for (const [name, text] of ITEMS) {
      const x = 200 + (i % 4) * 300, y = 200 + Math.floor(i / 4) * 300;
      i++;
      await page.keyboard.press('e');
      await settle();
      await page.getByText(name, {exact: true}).first().click();
      await settle();
      await page.mouse.move(x, y);
      await settle();
      await page.mouse.click(x, y);
      await settle();
      await page.keyboard.press('Control+a');
      await page.keyboard.type(text);
      await settle();
      await page.keyboard.press('Escape');
      await settle();
      await page.keyboard.press('Enter');
      await settle();
      await page.mouse.move(1000, 900);
      await rest(page);
      await checkpoint('again-' + name.replace(' ', '-'), {dom: false, doc: false});
      await page.keyboard.press('Escape');
      await settle();
      await page.mouse.click(1380, 440);
      await settle();
    }
    // Three tabs, one of them chosen from its own bar.
    await page.keyboard.press('e');
    await settle();
    await page.getByText('Tabs', {exact: true}).first().click();
    await settle();
    await page.mouse.move(200, 700);
    await settle();
    await page.mouse.click(200, 700);
    await settle();
    await page.keyboard.press('Control+a');
    for (const [i, t] of ['Home', 'Settings', 'Help'].entries()) {
      await page.keyboard.type(t);
      if (i < 2) await page.keyboard.press('Enter');
      await settle();
    }
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(300, 724);
    await settle();
    await page.mouse.move(1000, 900);
    await rest(page);
    await checkpoint('tab-editing');
    await page.getByText('State', {exact: true}).first().click();
    await settle();
    await page.getByText('Selected', {exact: true}).first().click();
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(1000, 900);
    await rest(page);
    await checkpoint('tab-selected');
    // The dot at the end of the tabs, while they are edited, adds one.
    await page.keyboard.press('Enter');
    await settle();
    await page.mouse.click(407, 724);
    await settle();
    await page.keyboard.type('More');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(1000, 900);
    await rest(page);
    await checkpoint('option-added');
  }
};
