// Pasting drawings copied in Excalidraw: what the port makes of each sample (parity/fixtures/excalidraw-*)
// is what the reference makes of it: the objects' kinds, text, colors and where they lie to each other.
import {checkPastes} from '../lib/clipboard-apps.mjs';

export default {
  run: ctx => checkPastes(ctx, ['excalidraw-basic', 'excalidraw-shapes', 'excalidraw-frame', 'excalidraw-mixed'])
};
