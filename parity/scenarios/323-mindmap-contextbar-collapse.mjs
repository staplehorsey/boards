import {tool, rest} from '../lib/ui.mjs';
// A mind map node's context bar has the Collapse button only when the node
// has children.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Mind map');
    await page.mouse.click(500, 450);
    await settle();
    await checkpoint('new', {doc: false});
    await page.keyboard.type('Rocket launch');
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('alone', {doc: false});
    await tool(page, 'Mind map');
    await page.mouse.click(500, 450);
    await settle();
    await page.keyboard.type('Rocket launch');
    await page.keyboard.press('Tab');
    await settle();
    await page.keyboard.type('Pad');
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(500, 450);
    await settle();
    await rest(page);
    await checkpoint('with-child', {doc: false});
  }
};
