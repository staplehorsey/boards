// A mention in a sticky's text: the chip with the icon of the item it names.
// Original: board.text.layout/Izh (:ref with its :ref-icon), RPf.
export default {
  fixture: 'mention',
  async run({page, checkpoint, settle}) {
    await checkpoint('loaded');
    // Editing the text draws it again from the content.
    await page.mouse.dblclick(750, 420);
    await settle();
    await page.keyboard.press('Control+End');
    await page.keyboard.type('!');
    await page.keyboard.press('Backspace');
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.waitForTimeout(2500);
    await checkpoint('redrawn');
  }
};
