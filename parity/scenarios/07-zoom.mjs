// Zoom controls change the viewport scale and the zoom label.
export default {
  fixture: 'basic',
  async run({page, checkpoint}) {
    await page.locator('[aria-description="Zoom in"]').click();
    await checkpoint('zoomed-in', {doc: false});
    await page.locator('[aria-description="Zoom out"]').click();
    await page.locator('[aria-description="Zoom out"]').click();
    await checkpoint('zoomed-out');
  }
};
