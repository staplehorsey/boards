import assert from 'node:assert/strict';
import {auditContrast, backgroundLuminance} from '../lib/contrast.mjs';
import {rest} from '../lib/ui.mjs';
// Every surface follows the color mode (whimsy, pure light, dark): <html>
// carries the mode's theme class, so the chrome, panels, docs and comments
// take their colors from the theme tokens. In each mode the board, a comment
// box, a doc (with its blocks and slash menu), a doc comment and the
// backlinks panel are checked: no text is below 4.5:1 against what is painted
// behind it, the bars and the doc page are dark in dark mode and light in the
// light modes, and the caret of each editor is visible.

// What the original itself draws below 4.5:1 (the reference build shows the
// same text with the same ratio).
const ORIGINAL_EXCEPTIONS = [
  {bg: '38,175,160'}, // white on the teal primary button ("Comment" on a board): 2.7
  {bg: '36,132,212'}, // white on the blue primary button ("Comment" on a doc): 3.9
  {text: /^[A-Z]$/, bg: '196,207,218'}, // an avatar's initial on its grey: 1.6
  {text: /^Paragraph$|^Ctrl$|^\\$/}, // the slash menu's selected (accent blue) row: 3.8
  {fg: '130,145,160'}, // fg-subtler hints in the light modes (the breadcrumb's root): 3.2 on white
  {text: /^Start a discussion…$/} // the discussion prompt under a doc: 3.1
];
const excepted = o => ORIGINAL_EXCEPTIONS.some(e => (!e.text || e.text.test(o.text)) && (!e.bg || e.bg === o.bg));

const THEME = {dark: 'us-theme-dark-eddd5437', light: 'us-theme-light-84dc03b4', whimsy: 'us-theme-whimsy-9711fd03'};

async function setMode(page, settle, mode) {
  await page.evaluate(m => window.__parity.dispatch('color-mode.state/set-color-mode', ':' + m), mode);
  await settle();
  await page.waitForFunction(cls => document.documentElement.classList.contains(cls), THEME[mode]);
  const classes = await page.evaluate(() => [...document.documentElement.classList].filter(c => c.startsWith('us-theme-')));
  assert.deepEqual(classes, [THEME[mode]], `<html> has only the ${mode} theme class`);
}

async function contrast(page, where) {
  // Syntax colors in code are the original's palette (also under 4.5:1 there).
  const offenders = (await auditContrast(page, {skip: '[class*=code-block], code'})).filter(o => !excepted(o));
  assert.deepEqual(offenders, [], `${where}: text below 4.5:1: ${JSON.stringify(offenders)}`);
}

// A dark mode surface is dark, a light mode one light.
async function polarity(page, mode, where, x, y) {
  const l = await backgroundLuminance(page, x, y);
  if (mode === 'dark') assert.ok(l < 0.35, `${where} is dark in dark mode (luminance ${l.toFixed(2)})`);
  else assert.ok(l > 0.75, `${where} is light in ${mode} mode (luminance ${l.toFixed(2)})`);
}

async function caretVisible(page, where) {
  await page.waitForFunction(() => document.querySelector('[class*=display-cursor]'));
  const alpha = await page.evaluate(() => {
    const c = document.createElement('canvas').getContext('2d');
    c.fillStyle = '#0000';
    c.fillStyle = getComputedStyle(document.querySelector('[class*=display-cursor]')).backgroundColor;
    c.fillRect(0, 0, 1, 1);
    return c.getImageData(0, 0, 1, 1).data[3];
  });
  assert.ok(alpha > 200, `${where}: the caret is painted (alpha ${alpha})`);
}

export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    const modes = ['dark', 'light', 'whimsy'];
    // Pure Light is a regular choice of the command menu (the original hides it
    // behind a feature flag), and picking it puts the light theme on <html>.
    await page.mouse.move(900, 700);
    await page.keyboard.press('ControlOrMeta+k');
    await page.locator('[data-wc="command-menu"]').waitFor();
    await page.keyboard.type('Pure Light color mode');
    await page.locator('[data-wc="command-menu"]').getByText('Pure Light color mode', {exact: true}).waitFor();
    await page.keyboard.press('Enter');
    await page.waitForFunction(cls => document.documentElement.classList.contains(cls), THEME.light);
    await settle();
    // System follows the OS: dark, or whimsy when it is light, as it changes.
    await page.evaluate(() => window.__parity.dispatch('color-mode.state/set-color-mode', ':system'));
    for (const [scheme, cls] of [['dark', THEME.dark], ['light', THEME.whimsy], ['dark', THEME.dark]]) {
      await page.emulateMedia({colorScheme: scheme});
      await page.waitForFunction(c => document.documentElement.classList.contains(c), cls);
    }
    await page.emulateMedia({colorScheme: 'light'});
    // The board.
    for (const mode of modes) {
      await setMode(page, settle, mode);
      await rest(page);
      await contrast(page, `board (${mode})`);
      await polarity(page, mode, 'the titlebar', 900, 30);
      await polarity(page, mode, 'the canvas', 1000, 800);
      // A comment box: the editor's text and caret on the box's colors.
      await page.mouse.move(450, 350);
      await page.keyboard.press('Control+Alt+m');
      await settle();
      await page.keyboard.type('Why this colour?');
      await settle();
      await rest(page);
      await contrast(page, `comment box (${mode})`);
      await caretVisible(page, `comment box (${mode})`);
      await checkpoint(`board-${mode}`, {doc: false});
      await page.keyboard.press('Escape');
      await settle();
      await page.keyboard.press('Escape');
      await settle();
    }
    // A doc with a few kinds of block.
    await page.locator('[aria-label="Open sidebar"]').first().click().catch(() => {});
    await page.locator('[aria-label="Create new..."]').first().click({force: true});
    await settle();
    await page.getByText('Doc', {exact: true}).first().click();
    await page.waitForFunction(() => document.querySelector('[data-wc=editor-page] [contenteditable=true]'));
    await settle();
    await page.keyboard.type('Colours');
    await page.keyboard.press('Enter');
    await page.keyboard.type('Some text with a ');
    await page.keyboard.type('`code`');
    await page.keyboard.press('Enter');
    await page.keyboard.type('```');
    await page.keyboard.type('let x = 1');
    await settle();
    for (const mode of modes) {
      await setMode(page, settle, mode);
      await page.getByText('Some text with a').first().click();
      await page.keyboard.press('End');
      await settle();
      await rest(page);
      await contrast(page, `doc (${mode})`);
      await polarity(page, mode, 'the doc page', 1100, 700);
      await polarity(page, mode, 'the doc titlebar', 900, 30);
      await caretVisible(page, `doc (${mode})`);
      await checkpoint(`doc-${mode}`, {doc: false});
      // The slash menu (fixed dark, like the original's).
      await page.keyboard.press('Enter');
      await page.keyboard.type('/');
      await settle();
      await rest(page);
      await contrast(page, `slash menu (${mode})`);
      await page.keyboard.press('Escape');
      await page.keyboard.press('Backspace');
      await page.keyboard.press('Backspace');
      await settle();
      // A doc comment: the page's colors.
      await page.getByText('Start a discussion…').first().click();
      await settle();
      await page.keyboard.type('A doc comment');
      await settle();
      await rest(page);
      await contrast(page, `doc comment (${mode})`);
      await caretVisible(page, `doc comment (${mode})`);
      await checkpoint(`doc-comment-${mode}`, {doc: false});
      await page.keyboard.press('Escape');
      await settle();
      // The backlinks panel.
      await page.locator('[data-wc=backlinks-button]').first().click();
      await settle();
      await page.locator('[data-wc=backlinks]').waitFor();
      await contrast(page, `backlinks (${mode})`);
      await page.locator('[data-wc=backlinks-button]').first().click();
      await settle();
    }
    // A doc table's cell editor shows the theme's caret (dark mode).
    await setMode(page, settle, 'dark');
    await page.getByText('Some text with a').first().click();
    await page.keyboard.press('End');
    await page.keyboard.press('Enter');
    await page.keyboard.type('/table');
    await settle();
    await page.keyboard.press('Enter');
    await settle();
    await page.keyboard.type('Head');
    const cell = page.locator('[data-wc=table-cell-editor]');
    await cell.waitFor();
    const caret = await cell.evaluate(el => {
      const c = document.createElement('canvas').getContext('2d');
      c.fillStyle = '#0000';
      c.fillStyle = getComputedStyle(el).caretColor;
      c.fillRect(0, 0, 1, 1);
      return c.getImageData(0, 0, 1, 1).data[3];
    });
    assert.ok(caret > 200, `a table cell's caret is painted (alpha ${caret})`);
    await checkpoint('doc-table-dark', {doc: false});
  }
};
