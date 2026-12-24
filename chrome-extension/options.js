const LANGUAGES = [['en', 'English'], ['hi', 'Hindi'], ['gu', 'Gujarati'], ['mr', 'Marathi'], ['es', 'Spanish'], ['fr', 'French'], ['de', 'German']];
const DEFAULTS = { server: 'http://localhost:3000', accessCode: '', replyLang: 'en', meaningLang: 'hi' };
const $ = id => document.getElementById(id);

for (const id of ['replyLang', 'meaningLang']) for (const [code, name] of LANGUAGES) $(id).add(new Option(name, code));
chrome.storage.local.get(Object.keys(DEFAULTS)).then(saved => {
  for (const [key, value] of Object.entries({ ...DEFAULTS, ...saved })) $(key).value = value;
});

// Show the shortcuts Chrome really accepted: another extension may own them, or the user may have changed them.
chrome.commands.getAll().then(all => {
  for (const c of all) {
    const key = $(`key-${c.name}`);
    if (!key) continue;
    key.textContent = c.shortcut || 'no shortcut set';
    if (!c.shortcut) $('no-keys').hidden = false;
  }
});

/** Returns what is wrong with the address, or null. Chat text is never sent unencrypted over the internet. */
function checkServer(url) {
  let u;
  try { u = new URL(url); } catch { return 'The address must look like https://your-app.onrender.com'; }
  if (!/^https?:$/.test(u.protocol) || u.pathname !== '/' || u.search || u.hash) return 'Enter only the address, like https://your-app.onrender.com';
  const n = '\\d{1,3}';
  const home = new RegExp(`^(localhost|127\\.${n}\\.${n}\\.${n}|10\\.${n}\\.${n}\\.${n}|192\\.168\\.${n}\\.${n}|172\\.(1[6-9]|2\\d|3[01])\\.${n}\\.${n})$`);
  if (u.protocol === 'http:' && !home.test(u.hostname)) return 'Use https:// for a server on the internet, so your messages stay private.';
  return null;
}

function show(text, good) { $('result').textContent = text; $('result').className = good ? 'good' : ''; }

$('form').addEventListener('submit', async e => {
  e.preventDefault();
  const url = $('server').value.trim();
  const wrong = checkServer(url);
  if (wrong) return show(wrong);
  const u = new URL(url);
  // Must be the first await: Chrome only shows the permission question directly after a click.
  const allowed = await chrome.permissions.request({ origins: [`${u.protocol}//${u.hostname}/*`] });
  if (!allowed) return show('Chrome needs your permission to contact this server. Press the button again and choose Allow.');

  await chrome.storage.local.set({ server: u.origin, accessCode: $('accessCode').value.trim(), replyLang: $('replyLang').value, meaningLang: $('meaningLang').value });
  $('server').value = u.origin;
  $('save').disabled = true;
  show('Testing… An online server that was asleep can take a minute.');
  const port = chrome.runtime.connect({ name: 'assist' });
  const finish = (text, good) => { show(text, good); $('save').disabled = false; port.disconnect(); };
  port.onDisconnect.addListener(() => { $('save').disabled = false; });
  port.onMessage.addListener(s => {
    if (s.stage === 'error') finish(s.message);
    if (s.stage === 'done') {
      const best = s.data.options[0];
      finish(s.data.notice ? `Connected. ${s.data.notice}` : `Connected. "kal main 11 baje aaunga" → ${best.text}`, !s.data.notice);
    }
  });
  port.postMessage({ mode: 'improve', text: 'kal main 11 baje aaunga' });
});
