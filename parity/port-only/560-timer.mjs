import {strict as assert} from 'node:assert';
// The Timer tool (All tools > Timer): pick a preset, start it, pause, resume,
// add time, stop and close. Original: board.timer.state / board.timer.views.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    page.on('console', m => { if (m.type() === 'error') console.log('console:', m.text().slice(0, 600)); });
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.locator('[aria-description="All tools"]').first().click();
    await settle();
    await page.getByText('Timer', {exact: true}).first().click();
    await settle();
    await page.mouse.move(1200, 800);
    await page.waitForTimeout(500);
    await checkpoint('presets', {doc: false});
    // Five presets and Custom.
    for (const label of ['1 min', '2 min', '5 min', '10 min', '15 min', 'Custom'])
      assert.ok(await page.getByRole('button', {name: label, exact: true}).count(), `preset ${label}`);
    await page.getByRole('button', {name: '2 min', exact: true}).click();
    await settle();
    await checkpoint('chosen', {doc: false});
    assert.ok(await page.getByText('02:00', {exact: true}).count(), 'the chosen time reads 02:00');
    // Start: the timer is on the board, with its pause button.
    await page.getByRole('button', {name: 'Start timer', exact: true}).click();
    await settle();
    await page.waitForTimeout(1500);
    await checkpoint('running', {doc: false});
    assert.ok(await page.getByRole('button', {name: 'Pause timer', exact: true}).count(), 'pause button');
    assert.ok(await page.getByRole('button', {name: 'Stop timer', exact: true}).count(), 'stop button');
    await page.getByText(/^01:5\d$/).first().waitFor({timeout: 3000}); // a second or more went by
    // Pause freezes it and says so.
    await page.getByRole('button', {name: 'Pause timer', exact: true}).click();
    await settle();
    assert.ok(await page.getByText('Paused', {exact: true}).count(), 'paused badge');
    const clock = () => page.getByText(/^\d\d:\d\d$/).first().textContent();
    const frozen = await clock();
    await page.waitForTimeout(1500);
    assert.equal(await clock(), frozen, 'a paused timer does not count down');
    await checkpoint('paused', {doc: false});
    // Resume, add three minutes.
    await page.getByRole('button', {name: 'Resume timer', exact: true}).click();
    await settle();
    await page.getByRole('button', {name: '+3 min', exact: true}).click();
    await settle();
    await page.getByText(/^0[45]:\d\d$/).first().waitFor({timeout: 3000});
    // Collapse folds it to a pill, which expands again.
    await page.getByRole('button', {name: 'Collapse', exact: true}).click();
    await settle();
    await checkpoint('collapsed', {doc: false});
    assert.ok(await page.getByRole('button', {name: 'Expand timer', exact: true}).count(), 'pill');
    await page.getByRole('button', {name: 'Expand timer', exact: true}).click();
    await settle();
    // Stop leaves the full time; closing takes the timer down.
    await page.getByRole('button', {name: 'Stop timer', exact: true}).click();
    await settle();
    await checkpoint('stopped', {doc: false});
    await page.getByRole('button', {name: 'Close', exact: true}).click();
    await settle();
    assert.equal(await page.getByRole('button', {name: 'Stop timer', exact: true}).count(), 0, 'timer closed');
  }
};
