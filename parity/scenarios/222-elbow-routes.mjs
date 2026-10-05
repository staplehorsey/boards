import {drawWith, rest} from '../lib/ui.mjs';
// Elbow connectors that have to go around their objects: ends on facing
// away sides, on the same side, one object above the other, and overlapping.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [400, 300], [500, 370]);
    await drawWith(page, settle, 'Diagram shapes', [700, 330], [800, 400]);
    await drawWith(page, settle, 'Diagram shapes', [450, 600], [560, 680]);
    await drawWith(page, settle, 'Diagram shapes', [900, 620], [1000, 690]);
    // Left side of the first to the right side of the second.
    await drawWith(page, settle, 'Connector', [404, 335], [796, 365]);
    await rest(page);
    await checkpoint('away');
    // Top of the first to the top of the second.
    await drawWith(page, settle, 'Connector', [450, 304], [750, 334]);
    // Bottom of the third to the bottom of the fourth.
    await drawWith(page, settle, 'Connector', [505, 676], [950, 686]);
    await rest(page);
    await checkpoint('same-side');
    // Right of the first down to the top of the third.
    await drawWith(page, settle, 'Connector', [496, 335], [505, 604]);
    // Left of the fourth to the bottom of the second.
    await drawWith(page, settle, 'Connector', [904, 655], [750, 396]);
    await page.mouse.click(300, 850);
    await rest(page);
    await checkpoint('crossing');
  }
};
