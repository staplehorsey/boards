import {rest} from '../lib/ui.mjs';
// The context bar of each wireframe component, selected after being placed.
const ITEMS = [
  ['Button', 'button'], ['Link', 'link'], ['Tag', 'tag'], ['Checkbox', 'checkbox'], ['Radio button', 'radio'],
  ['Text input', 'input'], ['Textarea', 'textarea'], ['Dropdown', 'dropdown'], ['Tabs', 'tabs'],
  ['Tooltip', 'tooltip'], ['Slider', 'slider'], ['Progress bar', 'progress'], ['Switch', 'switch'],
  ['Annotation', 'annotation'], ['Text, lorem', 'lorem'], ['Overlay', 'overlay'], ['Map', 'map'],
  ['Rectangle', 'rect'], ['Line', 'line']
];
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 500);
    await page.keyboard.press('w');
    await settle();
    for (const [name, id] of ITEMS) {
      await page.keyboard.press('e');
      await settle();
      await page.getByText(name, {exact: true}).first().click();
      await settle();
      await page.mouse.move(600, 500);
      await settle();
      if (id === 'line') {
        await page.mouse.down();
        await page.mouse.move(800, 500, {steps: 5});
        await page.mouse.up();
      } else {
        await page.mouse.click(600, 500);
      }
      await settle();
      await page.keyboard.press('Escape');
      await settle();
      await page.mouse.click(1100, 800);
      await settle();
      await page.mouse.click(...({line: [700, 500], annotation: [554, 514]}[id] ?? [612, 508]));
      await settle();
      await page.mouse.move(1000, 900);
      await rest(page);
      await checkpoint(id, {doc: false});
      await page.keyboard.press('Delete');
      await settle();
    }
  }
};
