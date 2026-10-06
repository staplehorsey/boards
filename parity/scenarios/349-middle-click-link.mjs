import {rest} from '../lib/ui.mjs';
// A middle click on a link in a sticky's text opens it in a new tab (it does
// not pan the board); a middle drag on the empty canvas still pans.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.locator('[aria-description="Sticky note"]').first().click();
    await page.mouse.click(600, 450);
    await settle();
    await page.keyboard.type('see docs');
    for (let i = 0; i < 4; i++) await page.keyboard.press('Shift+ArrowLeft');
    await settle();
    await page.keyboard.press('ControlOrMeta+Shift+u');
    await settle();
    await page.keyboard.type('example.com');
    await page.keyboard.press('Enter');
    await settle();
    await page.keyboard.press('Escape');
    await page.mouse.click(1100, 300);
    await settle();
    await rest(page);
    await checkpoint('linked', {doc: false});
    const popup = page.context().waitForEvent('page', {timeout: 3000}).catch(() => null);
    await page.mouse.click(685, 490, {button: 'middle'});
    const opened = await popup;
    await opened?.close();
    await settle();
    await rest(page);
    await checkpoint('middle-clicked', {doc: false});
  }
};
