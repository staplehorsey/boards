import {rest} from '../lib/ui.mjs';
// Text pasted into a sticky's editor is read as markdown (marks, links,
// list and checklist items); a pasted URL becomes a link.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    const paste = async (x, text) => {
      await page.evaluate(t => navigator.clipboard.writeText(t), text);
      await page.locator('[aria-description="Sticky note"]').first().click();
      await page.mouse.click(x, 450);
      await settle();
      await page.keyboard.type('A ');
      await page.keyboard.press('ControlOrMeta+v');
      await settle();
      await page.keyboard.press('Escape');
      await settle();
      await page.keyboard.press('Escape');
      await settle();
    };
    await paste(300, 'Some **bold**, *it*, `code`, ~~gone~~ and [docs](https://d.com)\n- one\n1. first\n- [x] done\nplain');
    await paste(700, 'https://example.com/page');
    await rest(page);
    await checkpoint('pasted');
  }
};
