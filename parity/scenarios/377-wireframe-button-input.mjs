import {rest} from '../lib/ui.mjs';
// A wireframe button and text input, each typed into on being placed.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 500);
    await page.keyboard.press('w');
    await settle();
    await page.keyboard.press('b');
    await settle();
    await page.mouse.move(350, 300);
    await settle();
    await page.mouse.click(350, 300);
    await settle();
    await page.keyboard.type('Sign up');
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('p');
    await settle();
    await page.mouse.move(350, 500);
    await settle();
    await page.mouse.click(350, 500);
    await settle();
    await page.keyboard.type('Email');
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await page.mouse.move(1000, 850);
    await rest(page);
    await checkpoint('button-input');
  }
};
