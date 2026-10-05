import {rest} from '../lib/ui.mjs';
// Text composed with an input method (here through the DevTools protocol)
// goes into a sticky's text where the composition started.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.locator('[aria-description="Sticky note"]').first().click();
    await page.mouse.click(600, 450);
    await settle();
    await page.keyboard.type('ab');
    const cdp = await page.context().newCDPSession(page);
    await cdp.send('Input.imeSetComposition', {text: 'k', selectionStart: 1, selectionEnd: 1});
    await cdp.send('Input.imeSetComposition', {text: 'か', selectionStart: 1, selectionEnd: 1});
    await cdp.send('Input.insertText', {text: 'か'});
    await settle();
    await page.keyboard.type('c');
    await settle();
    await checkpoint('composed', {doc: false});
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('done');
  }
};
