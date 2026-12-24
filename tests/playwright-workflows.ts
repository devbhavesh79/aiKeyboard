import './use-temp-db';
import assert from 'assert';
import { ChildProcess, execSync, spawn } from 'child_process';
import fs from 'fs';
import path from 'path';
import { chromium, Page } from 'playwright';
import { startFakes } from './fake-services';

/**
 * End-to-end test in a real browser against a real copy of the server.
 * AI and translation are stand-ins (see fake-services.ts) so failures can be forced.
 *   npm run test:playwright            run quietly
 *   npm run test:playwright -- --show  watch it happen in a browser window
 */
const show = process.argv.includes('--show');
const PORT = 3977;
const URL = `http://127.0.0.1:${PORT}`;
const shots = path.resolve('tests/screenshots');
fs.mkdirSync(shots, { recursive: true });

function startServer(env: Record<string, string>): ChildProcess {
  const clean = Object.fromEntries(Object.entries(process.env).filter(([k]) => !/_(API_KEY|MODEL|URL)$/.test(k)));
  // Empty keys here stop a real .env key from being used by the test.
  const blank: Record<string, string> = Object.fromEntries(['GEMINI', 'GROQ', 'NVIDIA', 'OPENAI', 'OPENROUTER', 'DEEPSEEK'].map(k => [`${k}_API_KEY`, '']));
  blank.ACCESS_CODE = '';
  return spawn(process.execPath, ['--import', 'tsx', 'server.ts', '--production'], { env: { ...clean, ...blank, PORT: String(PORT), ...env } as any, stdio: 'ignore' });
}
async function waitForServer() {
  for (let i = 0; i < 120; i++) {
    try { if ((await fetch(`${URL}/health`)).ok) return; } catch { /* not up yet */ }
    await new Promise(r => setTimeout(r, 250));
  }
  throw new Error('server did not start');
}
const stop = (p: ChildProcess) => new Promise<void>(r => { p.once('exit', () => r()); p.kill(); });

(async () => {
  execSync('npm run build', { stdio: 'ignore' }); // test exactly what START_HERE.bat runs
  const fakes = await startFakes();
  const env = { TRANSLATE_URL: fakes.translateUrl, GEMINI_URL: fakes.aiUrl };
  let server = startServer({ ...env, GEMINI_API_KEY: 'test' });
  await waitForServer();
  const browser = await chromium.launch({ headless: !show, slowMo: show ? 500 : 0, executablePath: process.env.CHROME_PATH || undefined });
  const context = await browser.newContext({ viewport: { width: 1200, height: 860 } });
  const page = await context.newPage();
  const pageErrors: string[] = [];
  page.on('pageerror', e => pageErrors.push(e.stack || e.message));

  let failed = 0, passed = 0;
  const test = async (name: string, fn: () => Promise<void>) => {
    try { await fn(); passed++; console.log(`PASS  ${name}`); }
    catch (e: any) {
      failed++; console.log(`FAIL  ${name}\n      ${String(e.message).split('\n').slice(0, 12).join('\n      ')}`);
      await page.screenshot({ path: path.join(shots, `fail-${failed}.png`) });
    }
  };
  const id = (p: Page, x: string) => p.getByTestId(x);
  const draft = () => id(page, 'draft').inputValue();
  const improve = async (text: string) => { await id(page, 'draft').fill(text); await id(page, 'improve').click(); };
  let n = 0;
  const fresh = (s: string) => `${s} no ${++n}`;

  await page.goto(URL);
  await id(page, 'incoming-message').first().waitFor();

  await test('Tap a received message: Hindi meaning and four replies, each with its Hindi', async () => {
    await id(page, 'incoming-message').first().click();
    await id(page, 'option-3').waitFor();
    await id(page, 'option-meaning').nth(3).waitFor();
    assert.match(await id(page, 'meaning').innerText(), /[\u0900-\u097F]/);
    assert.strictEqual(await id(page, 'option-meaning').count(), 4);
    assert.match(await id(page, 'option-0').innerText(), /Best reply/);
    await page.screenshot({ path: path.join(shots, '01-reply.png') });
  });
  await test('Tapping a reply fills the box but does NOT send it', async () => {
    const text = await id(page, 'option-0').getByTestId('option-text').innerText();
    await id(page, 'option-0').click();
    assert.strictEqual(await draft(), text);
    assert.strictEqual(await id(page, 'sent-message').count(), 0);
  });
  await test('Undo brings back what was typed before', async () => {
    await id(page, 'undo').click();
    assert.strictEqual(await draft(), '');
  });
  await test('Say your own point in Hinglish when replying', async () => {
    await id(page, 'incoming-message').first().click();
    await id(page, 'option-0').waitFor();
    await id(page, 'wants').fill('kal bhej dunga');
    await id(page, 'wants-go').click();
    await page.waitForFunction(() => !document.body.innerText.includes('Writing replies'));
    await id(page, 'option-0').waitFor();
    assert.strictEqual(fakes.state.lastUser.wants_to_say, 'kal bhej dunga');
    await page.getByLabel('Close').click();
  });
  await test('Add any new message: it is really used, not a demo sentence', async () => {
    const m = fresh('The parcel reached the wrong address');
    await id(page, 'incoming').fill(m);
    await id(page, 'add-incoming').click();
    await id(page, 'option-0').waitFor();
    assert.strictEqual(fakes.state.lastUser.message, m);
    await page.getByLabel('Close').click();
  });
  await test('Hinglish draft: professional first, plus polite, friendly and short', async () => {
    await improve('kal client ne 25000 nahi diye');
    await id(page, 'option-3').waitFor();
    const labels = await Promise.all([0, 1, 2, 3].map(async i => (await id(page, `option-${i}`).innerText()).split('\n')[0]));
    assert.deepStrictEqual(labels, ['Professional (best)', 'Polite', 'Friendly', 'Short']);
    assert.ok((await id(page, 'option-0').innerText()).includes('25000'));
    await page.screenshot({ path: path.join(shots, '02-compose.png') });
    await id(page, 'option-1').click();
    assert.match(await draft(), /^Polite version/);
    await id(page, 'send').click();
    assert.strictEqual(await id(page, 'sent-message').count(), 1);
  });
  await test('A missing amount is shown as a warning', async () => {
    fakes.state.ai = 'lostnumber';
    await improve(fresh('client ne 25000 nahi diye'));
    await id(page, 'warning').first().waitFor();
    assert.match(await id(page, 'warning').first().innerText(), /25000/);
    await page.screenshot({ path: path.join(shots, '03-warning.png') });
    fakes.state.ai = 'good';
  });
  await test('A slow old answer never replaces a newer one', async () => {
    fakes.state.ai = 'slow';
    await improve('purana 111 nahi aaya');
    await page.waitForTimeout(200);
    fakes.state.ai = 'good';
    await improve('naya 222 nahi aaya');
    await page.waitForTimeout(2200);
    assert.match(await id(page, 'option-0').innerText(), /222/);
  });
  await test('Something useful appears at once while the AI is still writing', async () => {
    fakes.state.ai = 'slow';
    const t = Date.now();
    await improve(fresh('kal client nahi aaya'));
    await id(page, 'quick-translation').waitFor();
    assert.ok(Date.now() - t < 1000, `took ${Date.now() - t} ms`);
    await page.screenshot({ path: path.join(shots, '07-quick.png') });
    await id(page, 'option-3').waitFor();
    await id(page, 'option-meaning').nth(3).waitFor();
    fakes.state.ai = 'good';
  });
  await test('AI down: plain translation, clearly labelled', async () => {
    fakes.state.ai = 'badjson';
    await improve(fresh('kal client nahi aaya'));
    await id(page, 'notice').waitFor();
    assert.match(await id(page, 'notice').innerText(), /plain machine translation/);
    assert.match(await id(page, 'option-0').innerText(), /Plain translation/);
    assert.strictEqual(await page.locator('[data-testid^="option-"][data-testid$="1"]').count(), 0);
  });
  await test('AI and internet down: nothing invented, text kept, retry works', async () => {
    fakes.state.translateUp = false;
    const text = fresh('kal client nahi aaya');
    await improve(text);
    await page.getByText('Check the internet connection').waitFor();
    assert.strictEqual(await id(page, 'option-0').count(), 0);
    assert.strictEqual(await draft(), text);
    await page.screenshot({ path: path.join(shots, '04-offline.png') });
    fakes.state.ai = 'good'; fakes.state.translateUp = true;
    await page.getByRole('button', { name: 'Try again' }).click();
    await id(page, 'option-3').waitFor();
  });
  await test('Protected name is added, used and removed', async () => {
    await id(page, 'word').fill('Zorvexa');
    await id(page, 'add-word').click();
    await page.getByLabel('Remove Zorvexa').waitFor();
    await improve(fresh('Zorvexa nahi aaya'));
    await id(page, 'option-3').waitFor();
    assert.match(await id(page, 'option-0').innerText(), /Zorvexa/);
    await page.getByLabel('Remove Zorvexa').click();
    await page.getByLabel('Remove Zorvexa').waitFor({ state: 'detached' });
  });
  await test('Chosen languages are used and remembered', async () => {
    await id(page, 'meaning-lang').selectOption('gu');
    await page.reload();
    assert.strictEqual(await id(page, 'meaning-lang').inputValue(), 'gu');
    await id(page, 'meaning-lang').selectOption('hi');
  });
  await test('Special characters are shown as text, not run as code', async () => {
    await id(page, 'incoming').fill('<img src=x onerror="window.hacked=1"> 😀 "ok"');
    await id(page, 'add-incoming').click();
    await id(page, 'option-0').waitFor();
    assert.strictEqual(await page.evaluate(() => (window as any).hacked), undefined);
  });
  await test('Phone size: everything reachable, no sideways scrolling', async () => {
    const phone = await browser.newPage({ viewport: { width: 360, height: 700 }, hasTouch: true, isMobile: true });
    await phone.goto(URL);
    await id(phone, 'incoming-message').first().tap();
    await id(phone, 'option-0').waitFor();
    const b = await id(phone, 'option-0').boundingBox();
    assert.ok(b && b.y > 0 && b.y < 650, 'first reply is visible without scrolling');
    assert.ok(await phone.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth));
    await phone.screenshot({ path: path.join(shots, '05-phone.png') });
    await id(phone, 'option-0').tap();
    assert.ok((await id(phone, 'draft').inputValue()).length > 0);
    await phone.close();
  });
  await test('Server stopped: clear message', async () => {
    await stop(server);
    await improve(fresh('kal aaunga'));
    await page.getByText('Cannot reach the server').waitFor();
  });
  await test('No key set: the page says so', async () => {
    server = startServer(env);
    await waitForServer();
    await page.goto(URL);
    await id(page, 'no-key').waitFor();
    await id(page, 'incoming-message').first().click();
    await page.getByText('general replies').waitFor();
    await page.screenshot({ path: path.join(shots, '06-no-key.png') });
  });
  await test('Online server: locked without the code, works with it', async () => {
    await stop(server);
    server = startServer({ ...env, GEMINI_API_KEY: 'test', RENDER: 'true', ACCESS_CODE: 'mango-train-42' });
    await waitForServer(); // also proves /health needs no code
    const refused = await fetch(`${URL}/api/v1/assist/compose`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: '{"draft":"kal aaunga"}' });
    assert.strictEqual(refused.status, 401);
    await page.goto(URL);
    await id(page, 'access-code').fill('wrong-code');
    await id(page, 'unlock').click();
    await page.getByText('The access code is wrong').waitFor();
    await id(page, 'access-code').fill('mango-train-42');
    await id(page, 'unlock').click();
    await id(page, 'access-code').waitFor({ state: 'detached' });
    await improve(fresh('kal aaunga'));
    await id(page, 'option-3').waitFor();
    await page.reload();
    await improve(fresh('kal nahi aaunga'));
    await id(page, 'option-3').waitFor();
    assert.strictEqual(await id(page, 'access-code').count(), 0);
  });
  await test('No script errors on the page', async () => assert.deepStrictEqual(pageErrors, []));

  await browser.close();
  await stop(server);
  fakes.close();
  console.log(`\n${passed} passed, ${failed} failed. Pictures are in tests/screenshots.`);
  process.exit(failed ? 1 : 0);
})().catch(e => { console.error(e); process.exit(1); });
