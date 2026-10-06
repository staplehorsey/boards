// Pasting an image file from outside the app adds an image to the board.
const PNG = 'iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAYAAADED76LAAAAFklEQVQY02P8z8Dwn4EIwDiqkL4KAcT9GO0U4BxoAAAAAElFTkSuQmCC';
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.waitForTimeout(1000);
    await page.mouse.move(700, 600);
    await page.mouse.click(700, 600);
    await settle();
    await page.evaluate(async b64 => {
      const bytes = Uint8Array.from(atob(b64), c => c.charCodeAt(0));
      const dt = new DataTransfer();
      dt.items.add(new File([bytes], 'dot.png', {type: 'image/png'}));
      const target = document.activeElement && document.activeElement !== document.body ? document.activeElement : document.body;
      target.dispatchEvent(new ClipboardEvent('paste', {clipboardData: dt, bubbles: true, cancelable: true}));
    }, PNG);
    await page.waitForTimeout(2500);
    await checkpoint('pasted');
  }
};
