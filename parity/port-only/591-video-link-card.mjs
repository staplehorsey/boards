// A link to a YouTube video, once it has its picture (what the server's enrich gives it), is a
// card the size of the video with a play button; the button plays the video in a frame over the
// picture, which goes on Escape. (The page's answer is dispatched as the server's would be.)
import {rest} from '../lib/ui.mjs';

export default {
  async run({page, checkpoint, settle}) {
    await page.route('https://www.youtube.com/**', route => route.fulfill({contentType: 'text/html', body: '<html><body style="background:#123">player</body></html>'}));
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.click(1200, 800);
    await page.keyboard.press('k');
    await settle();
    await rest(page);
    await page.keyboard.type('https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=30');
    await page.keyboard.press('Enter');
    await settle();
    await rest(page);
    // A video link is a card of the player's size even before its picture comes (the original's tZe: a
    // link whose address is a video takes the video's size, whatever the page says).
    await checkpoint('plain', {doc: false});
    const [link] = (await page.evaluate(() => window.__parity.objects())).filter(o => o.type === 'link');
    if (!link) throw new Error('no link object');
    if (link.rect.width !== 576) throw new Error('a video link is a card of the video\'s size: ' + JSON.stringify(link.rect));
    const image = await page.evaluate(() => {
      const canvas = document.createElement('canvas');
      canvas.width = 280; canvas.height = 158;
      const g = canvas.getContext('2d');
      const gradient = g.createLinearGradient(0, 0, 280, 158);
      gradient.addColorStop(0, '#223'); gradient.addColorStop(1, '#a44');
      g.fillStyle = gradient; g.fillRect(0, 0, 280, 158);
      return canvas.toDataURL('image/jpeg', 0.8);
    });
    await page.evaluate(([board, id, image]) => window.__parity.dispatch('board.link.state/enriched', board, id, {title: 'Never Gonna Give You Up', icon: null, image}),
      [link.board, link.id, image]);
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('card', {doc: false});
    const card = (await page.evaluate(() => window.__parity.objects())).find(o => o.id === link.id);
    // The video's size (560 by 315) with the frame (8) round it; the title is under it.
    if (card.rect.width !== 576) throw new Error('the card is not the size of the video: ' + JSON.stringify(card.rect));
    if (card.rect.height < 315 + 16) throw new Error('the card is too short: ' + JSON.stringify(card.rect));
    if (await page.locator('[data-wc=link-player]').count()) throw new Error('the video plays before the button is pressed');
    // Its play button is in the middle of the card, and plays the video.
    const middle = {x: card.window.x + card.window.width / 2, y: card.window.y + card.window.height / 2};
    await page.mouse.move(middle.x, middle.y);
    await settle();
    await page.mouse.click(middle.x, middle.y);
    await settle();
    await page.waitForSelector('[data-wc=link-player] iframe', {timeout: 8000});
    const src = await page.locator('[data-wc=link-player] iframe').getAttribute('src');
    if (!/^https:\/\/www\.youtube\.com\/embed\/dQw4w9WgXcQ\?start=30&autoplay=1$/.test(src)) throw new Error('the player is not YouTube\'s: ' + src);
    await page.waitForTimeout(500);
    await checkpoint('playing', {doc: false});
    // The picture is where the video plays: 560 by 315, inside the frame.
    const box = await page.locator('[data-wc=link-player]').boundingBox();
    if (Math.abs(box.width - 560) > 1 || Math.abs(box.height - 315) > 1) throw new Error('the player is not the picture\'s size: ' + JSON.stringify(box));
    await page.keyboard.press('Escape');
    await settle();
    if (await page.locator('[data-wc=link-player]').count()) throw new Error('Escape did not put the video away');
    await checkpoint('stopped', {doc: false});
  }
};
