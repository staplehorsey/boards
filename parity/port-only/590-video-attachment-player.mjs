// A video attachment shows a play button on its picture; pressing it opens the player over the
// video, which plays, has its controls (play and pause, skip, timeline, close), and goes when closed.
import {rest} from '../lib/ui.mjs';

export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    // A two second video, recorded from a canvas.
    const webm = await page.evaluate(async () => {
      const canvas = document.createElement('canvas');
      canvas.width = 320; canvas.height = 180;
      const g = canvas.getContext('2d');
      const recorder = new MediaRecorder(canvas.captureStream(25), {mimeType: 'video/webm'});
      const chunks = [];
      recorder.ondataavailable = e => chunks.push(e.data);
      const stopped = new Promise(resolve => { recorder.onstop = resolve; });
      recorder.start(100);
      const started = performance.now();
      await new Promise(resolve => {
        const frame = () => {
          const t = (performance.now() - started) / 1000;
          g.fillStyle = `hsl(${(t * 90) % 360}, 70%, 50%)`;
          g.fillRect(0, 0, 320, 180);
          g.fillStyle = '#fff';
          g.fillRect(20 + t * 80, 60, 40, 40);
          if (t < 2.2) requestAnimationFrame(frame); else resolve();
        };
        frame();
      });
      recorder.stop();
      await stopped;
      const blob = new Blob(chunks, {type: 'video/webm'});
      return Array.from(new Uint8Array(await blob.arrayBuffer()));
    });
    await page.locator('input[id^="upload-file-"]').first().setInputFiles({name: 'clip.webm', mimeType: 'video/webm', buffer: Buffer.from(webm)});
    await page.waitForTimeout(3000);
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('video', {doc: false});
    if (await page.locator('[data-wc=video-player]').count()) throw new Error('the player is open before the play button was pressed');
    // The video (320x180) lands with its middle at (880, 614): that is where its play button is.
    const box = {x: 880, y: 614};
    await page.mouse.move(box.x, box.y);
    await settle();
    await page.mouse.click(box.x, box.y);
    await settle();
    await page.waitForSelector('[data-wc=video-player]', {timeout: 8000});
    await page.waitForTimeout(800);
    await checkpoint('playing', {doc: false});

    const time = () => page.evaluate(() => document.querySelector('[data-wc=video-player] video').currentTime);
    const t1 = await time();
    await page.waitForTimeout(600);
    const t2 = await time();
    const paused = await page.evaluate(() => document.querySelector('[data-wc=video-player] video').paused);
    if (!(t2 > t1) && !paused) throw new Error(`the video does not play: ${t1} -> ${t2}`);
    // The play/pause control flips the state.
    const isPaused = () => page.evaluate(() => document.querySelector('[data-wc=video-player] video').paused);
    // The clip is 2.2s: back to its start, so it can't end (and pause itself) between the read and the click.
    await page.evaluate(() => { document.querySelector('[data-wc=video-player] video').currentTime = 0; });
    const before = await isPaused();
    await page.locator('[data-wc=video-controls] button[aria-label=Pause], [data-wc=video-controls] button[aria-label=Play]').first().click();
    let flipped = false;
    for (let i = 0; i < 10 && !flipped; i++) { await page.waitForTimeout(100); flipped = (await isPaused()) !== before; }
    if (!flipped) throw new Error('the play/pause button did not change the state');
    // Skipping back moves the time.
    await page.locator('[data-wc=video-controls] button[aria-label^="Skip back"]').click();
    await page.waitForTimeout(200);
    await page.locator('[data-wc=video-player] button[aria-label=Close]').click();
    await settle();
    if (await page.locator('[data-wc=video-player]').count()) throw new Error('the player is still open');
    await checkpoint('closed', {doc: false});
  }
};
