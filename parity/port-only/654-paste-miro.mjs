// Pasting widgets copied in Miro: what the port makes of each sample (parity/fixtures/miro-*, the HTML Miro
// writes with the widgets in a data-meta comment) is what the reference makes of it: the objects' kinds,
// text, colors and where they lie to each other.
import {checkPastes} from '../lib/clipboard-apps.mjs';

export default {
  run: ctx => checkPastes(ctx, ['miro-basic', 'miro-shapes', 'miro-frame', 'miro-lines', 'miro-misc', 'miro-lists', 'miro-grid', 'miro-datatable', 'miro-tsv', 'miro-slides', 'miro-callouts'])
};
