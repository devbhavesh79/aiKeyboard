import './use-temp-db';
import assert from 'assert';
import { execSync, spawn } from 'child_process';
import fs from 'fs';
import os from 'os';
import path from 'path';
import { chromium, Page } from 'playwright';
import { startFakes } from './fake-services';

/** Real Chrome + the real extension + the real server (locked with an access code). Only the AI and the websites are stand-ins. */
const PORT = 3978;
const SERVER = `http://localhost:${PORT}`;
const CODE = 'mango-train-42';
const ext = path.resolve('chrome-extension');
const shots = path.resolve('tests/screenshots');
fs.mkdirSync(shots, { recursive: true });

(async () => {
  const fakes = await startFakes();
  const env: any = { ...process.env, PORT, ACCESS_CODE: CODE, GEMINI_API_KEY: 'test', GEMINI_URL: fakes.aiUrl, TRANSLATE_URL: fakes.translateUrl };
  for (const k of ['GROQ', 'NVIDIA', 'OPENAI', 'OPENROUTER', 'DEEPSEEK']) env[`${k}_API_KEY`] = '';
  const server = spawn(process.execPath, ['--import', 'tsx', 'server.ts', '--production'], { env, stdio: 'ignore' });
  for (let i = 0; i < 80; i++) { try { if ((await fetch(`${SERVER}/health`)).ok) break; } catch { /* starting */ } await new Promise(r => setTimeout(r, 250)); }

  const ctx = await chromium.launchPersistentContext(fs.mkdtempSync(path.join(os.tmpdir(), 'ext-')), {
    headless: !process.env.DISPLAY, channel: process.env.CHROME_PATH ? undefined : 'chromium', executablePath: process.env.CHROME_PATH || undefined,
    viewport: { width: 1100, height: 760 }, args: [`--disable-extensions-except=${ext}`, `--load-extension=${ext}`]
  });
  const chat = fs.readFileSync('tests/fixtures/chat.html', 'utf8');
  await ctx.route('https://web.whatsapp.com/**', r => r.request().url().endsWith('editor.js')
    ? r.fulfill({ contentType: 'text/javascript', path: 'tests/fixtures/lexical-editor.js' }) : r.fulfill({ contentType: 'text/html', body: chat }));
  const site = `<!doctype html><title>Other site</title><p id="m">Please confirm the 3 items.</p><textarea id="t" rows="3" cols="50"></textarea><input id="otp" name="otp">
    <div id="mail" contenteditable="true"><div>kal nahi aaunga</div><div>--</div><div>Bhavesh, Sales</div></div>`;
  await ctx.route('https://example.com/**', r => r.fulfill({ contentType: 'text/html', body: site }));

  let passed = 0, failed = 0;
  const pages: Page[] = [];
  const test = async (name: string, fn: () => Promise<void>) => {
    try { await fn(); passed++; console.log(`PASS  ${name}`); }
    catch (e: any) { failed++; console.log(`FAIL  ${name}\n      ${String(e.message).split('\n').slice(0, 8).join('\n      ')}`); await pages.at(-1)?.screenshot({ path: path.join(shots, `ext-fail-${failed}.png`) }).catch(() => {}); }
  };
  const worker = ctx.serviceWorkers()[0] || await ctx.waitForEvent('serviceworker');
  const id = new URL(worker.url()).host;
  const text = (p: Page) => p.evaluate(() => (window as any).editorText());
  const sent = (p: Page) => p.evaluate(() => (window as any).sent.length);

  await test('Settings: wrong and unsafe addresses are refused, a wrong code is reported, the right one connects', async () => {
    // The extension opens this page by itself after installation.
    const url = `chrome-extension://${id}/options.html`;
    for (let i = 0; i < 50 && !ctx.pages().some(x => x.url() === url); i++) await new Promise(r => setTimeout(r, 100));
    const p = ctx.pages().find(x => x.url() === url)!; pages.push(p);
    await p.waitForLoadState();
    await p.waitForTimeout(200);
    assert.strictEqual(await p.innerText('#key-reply'), 'Alt+Q');
    assert.strictEqual(await p.innerText('#key-improve'), 'Alt+W');
    await p.fill('#server', 'http://example.com'); await p.click('#save');
    await p.getByText('Use https://').waitFor();
    await p.fill('#server', SERVER); await p.fill('#accessCode', 'wrong-code'); await p.click('#save');
    await p.getByText('The access code is wrong').waitFor();
    await p.fill('#accessCode', CODE); await p.click('#save');
    await p.locator('#result.good').waitFor();
    await p.screenshot({ path: path.join(shots, 'ext-1-settings.png') });
    await ctx.newPage(); // keep the browser open
    await p.close();
  });

  const wa = await ctx.newPage(); pages.push(wa);
  await wa.goto('https://web.whatsapp.com/');
  await test('WhatsApp: point at a received message, click, get the Hindi meaning and four replies', async () => {
    await wa.hover('.message-in .copyable-text');
    await wa.click('#reply-pill');
    await wa.locator('.option').nth(3).waitFor();
    await wa.locator('.meaning').nth(3).waitFor();
    assert.ok((await wa.locator('#source').boundingBox())!.height > 50, 'the message is readable');
    assert.strictEqual(fakes.state.lastUser.message, 'Can you send 4500 rupees today? 🙏');
    assert.match(await wa.locator('#meaning').innerText(), /[\u0900-\u097F]/);
    await wa.screenshot({ path: path.join(shots, 'ext-2-reply.png') });
  });
  await test('WhatsApp: a click puts the reply in the message box and does not send it', async () => {
    const reply = await wa.locator('.option .text').first().innerText();
    await wa.locator('.option').first().click();
    await wa.locator('#panel').waitFor({ state: 'hidden' });
    assert.strictEqual(await text(wa), reply);
    assert.strictEqual(await sent(wa), 0);
  });
  await test('WhatsApp: an AI reply left in the box is not mixed into the next answer', async () => {
    await wa.hover('.message-in .copyable-text');
    await wa.click('#reply-pill');
    await wa.locator('.option').nth(3).waitFor();
    assert.strictEqual(await wa.locator('#wants').inputValue(), '');
    await wa.click('#close');
  });
  await test('WhatsApp: Improve replaces the whole draft; Ctrl+Z brings it back', async () => {
    await wa.click('#box'); await wa.keyboard.press('Control+A'); await wa.keyboard.type('client ne 25000 nahi diye');
    await wa.click('#improve-pill');
    await wa.locator('.option').nth(3).waitFor();
    assert.strictEqual(fakes.state.lastUser.draft, 'client ne 25000 nahi diye');
    await wa.screenshot({ path: path.join(shots, 'ext-3-improve.png') });
    await wa.locator('.option').nth(1).click();
    await wa.locator('#panel').waitFor({ state: 'hidden' });
    assert.strictEqual(await text(wa), 'Polite version, please. 25000');
    await wa.keyboard.press('Control+Z');
    await wa.waitForFunction(() => (window as any).editorText().includes('client ne 25000'));
    assert.strictEqual(await sent(wa), 0);
  });
  await test('WhatsApp: text already typed is used as what you want to answer', async () => {
    await wa.click('#box'); await wa.keyboard.press('Control+A'); await wa.keyboard.type('kal bhej dunga');
    await wa.hover('.message-in .copyable-text');
    await wa.click('#reply-pill');
    await wa.locator('.option').nth(3).waitFor();
    assert.strictEqual(fakes.state.lastUser.wants_to_say, 'kal bhej dunga');
  });
  await test('Text changed meanwhile: nothing is overwritten, the answer is copied', async () => {
    await wa.click('#box'); await wa.keyboard.press('End'); await wa.keyboard.type(' pakka');
    await wa.locator('.option').first().click();
    await wa.getByText('Copied.').waitFor();
    assert.strictEqual(await text(wa), 'kal bhej dunga pakka');
    await wa.click('#close');
  });
  await test('No button on your own messages', async () => {
    await wa.hover('.message-out .copyable-text');
    assert.ok(await wa.locator('#reply-pill').isHidden());
  });
  await test('A website cannot press the buttons by script', async () => {
    const before = fakes.state.aiCalls;
    await wa.evaluate(() => (document.getElementById('ai-keyboard-root')!.shadowRoot!.getElementById('improve-pill') as HTMLElement).click());
    await wa.waitForTimeout(500);
    assert.strictEqual(fakes.state.aiCalls, before);
    assert.ok(await wa.locator('#panel').isHidden());
  });

  if (process.env.DISPLAY) {
    // Real key presses through the operating system: page.keyboard cannot trigger extension shortcuts.
    const press = (keys: string) => execSync(`xdotool key --clearmodifiers ${keys}`);
    const p = await ctx.newPage(); pages.push(p);
    await p.goto('https://example.com/');
    await p.bringToFront();
    // A bare test screen has no window manager, so give Chrome the keyboard explicitly.
    execSync('xdotool search --onlyvisible --name "Other site" windowfocus --sync');
    await p.waitForTimeout(300);
    await test('Other sites: the extension is not in the page until you ask', async () => {
      assert.strictEqual(await p.locator('#ai-keyboard-root').count(), 0);
    });
    await test('Other sites: select a message, Alt+Q', async () => {
      await p.click('#m', { clickCount: 3 });
      press('alt+q');
      await p.locator('.option').nth(3).waitFor();
      assert.strictEqual(fakes.state.lastUser.message, 'Please confirm the 3 items.');
      await p.click('#close');
      await p.fill('#t', 'my draft '); // a reply is added at the cursor, a draft is never wiped
      await p.click('#m', { clickCount: 3 });
      press('alt+q');
      await p.locator('.option').nth(3).waitFor();
      await p.locator('.option').nth(1).click();
      await p.getByText('Copied.').or(p.locator('#panel[hidden]')).first().waitFor({ state: 'attached' });
      assert.ok((await p.inputValue('#t')).startsWith('my draft'));
      if (await p.locator('#panel').isVisible()) await p.click('#close');
    });
    await test('Other sites: Alt+W improves a text box', async () => {
      await p.fill('#t', 'kal 7 baje aaunga'); await p.focus('#t');
      press('alt+w');
      await p.locator('.option').nth(3).waitFor();
      await p.locator('.option').first().click();
      await p.locator('#panel').waitFor({ state: 'hidden' });
      assert.strictEqual(await p.inputValue('#t'), 'Professional version. 7');
    });
    await test('Email: only the selected part changes, the signature stays', async () => {
      await p.click('#mail > div:first-child');
      press('alt+w');
      await p.getByText('Select the part you want').waitFor();
      await p.click('#close');
      await p.click('#mail > div:first-child', { clickCount: 3 });
      press('alt+w');
      await p.locator('.option').nth(3).waitFor();
      await p.locator('.option').nth(3).click();
      await p.locator('#panel').waitFor({ state: 'hidden' });
      const mail = await p.innerText('#mail');
      assert.ok(mail.includes('Short.') && mail.includes('Bhavesh, Sales') && !mail.includes('kal nahi'), mail);
    });
    await test('OTP and password fields are never read', async () => {
      await p.fill('#otp', '482913'); await p.focus('#otp');
      const before = fakes.state.aiCalls;
      press('alt+w');
      await p.getByText('Click in the box you type in first').waitFor();
      assert.strictEqual(await p.inputValue('#source'), '');
      assert.strictEqual(fakes.state.aiCalls, before);
    });
  } else console.log('SKIP  shortcut tests (need a screen)');

  await test('Server stopped: clear message', async () => {
    server.kill(); await new Promise(r => server.once('exit', r));
    await wa.bringToFront();
    await wa.hover('.message-in .copyable-text');
    await wa.click('#reply-pill');
    await wa.getByText('server on this PC is not running').waitFor();
  });

  await ctx.close(); fakes.close();
  console.log(`\n${passed} passed, ${failed} failed.`);
  process.exit(failed ? 1 : 0);
})().catch(e => { console.error(e); process.exit(1); });
