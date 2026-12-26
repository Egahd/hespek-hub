// Browser smoke test for the PC radar page: node smoke_test.js
// Starts radar.py in demo mode, opens the page headless and fails on any
// script error or if the main parts of the page don't come alive.
const { spawn } = require('child_process');
const { chromium } = require('playwright');

const PORT = 8799;
const fail = msg => { console.error('SMOKE TEST FAILED:', msg); process.exitCode = 1; };

(async () => {
  const py = process.env.PYTHON || (process.platform === 'win32' ? 'python' : 'python3');
  const server = spawn(py, ['radar.py', '--demo', '--no-browser', '--no-update-check', '--port', String(PORT)],
    { cwd: __dirname, stdio: 'inherit' });
  const browser = await chromium.launch();
  try {
    const page = await browser.newPage({ viewport: { width: 1200, height: 900 } });
    const errors = [];
    page.on('pageerror', e => errors.push(e.message));
    page.on('console', m => m.type() === 'error' && errors.push(m.text()));
    for (let i = 0; i < 20; i++) {
      try { await page.goto(`http://localhost:${PORT}`); break; } catch (e) { await page.waitForTimeout(500); }
    }
    let rows = 0;
    for (let i = 0; i < 40 && rows < 5; i++) {         // wait for the first scans
      await page.waitForTimeout(250);
      rows = await page.locator('.row').count();
    }
    await page.waitForTimeout(500);
    if (rows < 5) fail(`expected networks in the list, got ${rows}`);
    if (!(await page.textContent('#ver')).includes('WiFi Radar for PC')) fail('version footer never filled in');
    const painted = await page.evaluate(() => {
      const c = document.getElementById('radar'), d = c.getContext('2d').getImageData(0, 0, c.width, c.height).data;
      for (let i = 3; i < d.length; i += 4000) if (d[i]) return true;
      return false;
    });
    if (!painted) fail('radar canvas is blank');

    await page.click('.row:has-text("CONNECTED")');
    await page.click('#findDir');
    if (!(await page.isVisible('#finder'))) fail('direction finder did not open');
    await page.click('#fGo');
    let step = 0;
    for (let i = 0; i < 40 && !(step >= 1); i++) {   // up to 10 s on a slow machine
      await page.waitForTimeout(250);
      step = await page.evaluate(() => finder && finder.step);
    }
    if (!(step >= 1)) fail(`direction finder took no reading (step=${step})`);

    await page.click('#close');
    await page.click('#iTest');                        // one click from the start page to an answer
    await page.waitForSelector('#rOut .find:has-text("All good here")', { timeout: 30000 }).catch(() => fail('the test gave no answer'));
    if (!(await page.isVisible('.room:has-text("Spot 1")'))) fail('the result was not saved');
    if (!/channel/i.test(await page.textContent('#cAdvice'))) fail('no channel advice');
    await page.click('#cMore summary');
    if (!(await page.isVisible('#cChart'))) fail('channel chart did not open');
    await page.click('#tab-radar');
    if (!(await page.isVisible('#radar'))) fail('radar did not come back');

    if (errors.length) fail('page errors: ' + errors.join(' | '));
    if (!process.exitCode) console.log(`smoke test passed: ${rows} networks, radar drawn, finder and tabs work`);
  } finally {
    await browser.close();
    server.kill();
  }
})().catch(e => { fail(e.message); process.exit(1); });
