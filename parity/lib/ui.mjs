// Shared human-input helpers for scenarios. Selectors use the original
// accessible names so the same script drives both implementations.
export const tool = (page, name) => page.locator(`[aria-description="${name}"]`).first().click();

export async function place(page, settle, toolName, x, y, text) {
  await tool(page, toolName);
  await page.mouse.click(x, y);
  await settle();
  if (text) await page.keyboard.type(text);
  await page.keyboard.press('Escape');
  await settle();
}

export async function drag(page, [x1, y1], [x2, y2], steps = 12) {
  await page.mouse.move(x1, y1);
  await page.mouse.down();
  await page.mouse.move(x2, y2, {steps});
  await page.mouse.up();
}

// Picks a drawing tool by its accessible name and drags out an object.
export async function drawWith(page, settle, toolName, from, to) {
  await tool(page, toolName);
  await drag(page, from, to);
  await page.waitForTimeout(500);
  await page.keyboard.press('Escape');
  await settle();
  await page.waitForTimeout(300);
}

// Waits out delayed UI (the context bar and selection handles appear after
// short animations and debounced recalculations) before a checkpoint.
export const rest = page => page.waitForTimeout(800);
