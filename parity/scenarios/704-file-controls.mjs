import {rest} from '../lib/ui.mjs';
// The context bar of a file on a board: Preview (a PDF only), download, rename
// and replace. Renaming edits the name the card shows (the file's own name is
// then its second line); Preview opens the PDF in a dark dialog over the page.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    const pdf = '%PDF-1.4\n1 0 obj<</Type/Catalog/Pages 2 0 R>>endobj\n2 0 obj<</Type/Pages/Kids[3 0 R]/Count 1>>endobj\n3 0 obj<</Type/Page/Parent 2 0 R/MediaBox[0 0 200 200]>>endobj\ntrailer<</Root 1 0 R>>\n%%EOF';
    await page.waitForTimeout(800);
    await page.locator('input[id^="upload-file-"]').first().setInputFiles({name: 'report.pdf', mimeType: 'application/pdf', buffer: Buffer.from(pdf)});
    await page.waitForTimeout(2000);
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('pdf');
    await page.locator('[aria-description="Rename"]').first().click();
    await settle();
    await rest(page);
    await checkpoint('renaming', {doc: false});
    await page.keyboard.type('Final report');
    await page.keyboard.press('Enter');
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('renamed');
    await page.locator('[aria-description="Preview"]').first().click();
    await page.waitForTimeout(1500);
    await settle();
    await checkpoint('preview', {doc: false, png: false});
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('closed', {doc: false});
  }
};
