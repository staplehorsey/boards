import {tool, rest} from '../lib/ui.mjs';
// Picking the active triangle tool again turns it a quarter turn (its button
// shows the rotate badge); placed triangles come turned. Rotating the placed
// triangle all the way round brings it back to where it was.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Diagram shapes');
    await settle();
    await tool(page, 'Triangle');
    await settle();
    await tool(page, 'Triangle');
    await settle();
    await page.mouse.move(500, 300);
    await settle();
    await rest(page);
    await checkpoint('turned-tool');
    await page.mouse.click(500, 300);
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('placed');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(560, 380);
    await settle();
    await page.waitForTimeout(400);
    for (let i = 0; i < 4; i++) {
      await page.locator('[data-wc="contextbar"] [aria-description="Rotate"]').first().click();
      await settle();
      // Off the button, so its tooltip doesn't take its description.
      await page.mouse.move(1100, 800);
      await settle();
      if (i === 0) {
        await rest(page);
        await checkpoint('rotated');
      }
    }
    await rest(page);
    await checkpoint('rotated-round');
  }
};
