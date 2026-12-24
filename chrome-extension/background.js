// Talks to the AI KeyBoard server and opens the panel in the page the user is on.
const DEFAULTS = { server: 'http://localhost:3000', accessCode: '', replyLang: 'en', meaningLang: 'hi' };

chrome.runtime.onInstalled.addListener(({ reason }) => {
  chrome.contextMenus.removeAll(() => {
    chrome.contextMenus.create({ id: 'reply', title: 'AI KeyBoard: suggest replies', contexts: ['selection'] });
    chrome.contextMenus.create({ id: 'improve', title: 'AI KeyBoard: improve my text', contexts: ['editable'] });
  });
  if (reason === 'install') chrome.runtime.openOptionsPage();
});

chrome.contextMenus.onClicked.addListener((info, tab) => open(tab, info.menuItemId, info.selectionText));
chrome.commands.onCommand.addListener((command, tab) => open(tab, command));
chrome.action.onClicked.addListener(tab => open(tab, 'empty'));

/** On WhatsApp Web the script is already there. Elsewhere it is added only when the user asks for it. */
async function open(tab, mode, selectionText) {
  const message = { type: 'open', mode, selectionText };
  try {
    await chrome.tabs.sendMessage(tab.id, message, { frameId: 0 });
  } catch {
    try {
      await chrome.scripting.executeScript({ target: { tabId: tab.id }, files: ['content.js'] });
      await chrome.tabs.sendMessage(tab.id, message, { frameId: 0 });
    } catch {
      chrome.runtime.openOptionsPage(); // Chrome's own pages do not allow extensions
    }
  }
}

chrome.runtime.onMessage.addListener(message => {
  if (message.type === 'settings') chrome.runtime.openOptionsPage();
  if (message.type === 'wake') wake();
});

let lastWake = 0;
async function wake() {
  const { server = DEFAULTS.server } = await chrome.storage.local.get('server');
  if (isLocal(server) || Date.now() - lastWake < 240000 || !(await chrome.permissions.contains({ origins: [originPattern(server)] }))) return;
  lastWake = Date.now();
  fetch(`${server}/health`, { cache: 'no-store' }).catch(() => { lastWake = 0; });
}

// One connection per question. Closing the panel closes the connection and cancels the request.
chrome.runtime.onConnect.addListener(port => {
  if (port.name !== 'assist') return;
  const abort = new AbortController();
  let open = true;
  port.onDisconnect.addListener(() => { open = false; abort.abort(); });
  port.onMessage.addListener(async question => {
    const send = stage => { if (open) port.postMessage(stage); };
    try {
      await ask(question, abort.signal, send);
    } catch (e) {
      send({ stage: 'error', message: e instanceof UserError ? e.message : 'Something went wrong. Please try again.' });
    }
  });
});

class UserError extends Error {}

async function ask({ mode, text, wantsToSay }, signal, send) {
  const s = { ...DEFAULTS, ...(await chrome.storage.local.get(Object.keys(DEFAULTS))) };
  if (!(await chrome.permissions.contains({ origins: [originPattern(s.server)] }))) {
    throw new UserError('Open the settings and press "Save and test" first.');
  }
  const body = mode === 'reply'
    ? { message: text, wantsToSay: wantsToSay || '', replyLang: s.replyLang, meaningLang: s.meaningLang }
    : { draft: text, targetLang: s.replyLang, meaningLang: s.meaningLang };
  const headers = { 'Content-Type': 'application/json', Accept: 'application/x-ndjson' };
  if (s.accessCode) headers['X-Access-Code'] = encodeURIComponent(s.accessCode);

  let res;
  try {
    res = await fetch(`${s.server}/api/v1/assist/${mode === 'reply' ? 'reply' : 'compose'}`, {
      method: 'POST', headers, body: JSON.stringify(body), signal: AbortSignal.any([signal, AbortSignal.timeout(80000)])
    });
  } catch {
    throw new UserError(isLocal(s.server)
      ? 'The server on this PC is not running. Double-click START_HERE.bat, wait until it is ready, then try again.'
      : 'Cannot reach your server. Check the internet connection, or try again in a minute if it was asleep.');
  }
  if (!res.ok) {
    const json = await res.json().catch(() => null);
    throw new UserError(json?.error?.message || `Your server is not ready (error ${res.status}). Try again in a minute.`);
  }
  if (!(res.headers.get('content-type') || '').includes('ndjson')) throw new UserError('This address is not an AI KeyBoard server, or it is still starting.');

  const reader = res.body.pipeThrough(new TextDecoderStream()).getReader();
  let rest = '', finished = false;
  for (;;) {
    const { value, done } = await reader.read();
    if (done) break;
    const lines = (rest + value).split('\n');
    rest = lines.pop();
    for (const line of lines) {
      const stage = JSON.parse(line);
      if (stage.stage === 'done' || stage.stage === 'error') finished = true;
      send(stage);
    }
  }
  if (!finished) throw new UserError('The connection was cut off. Please try again.');
}

const isLocal = server => ['localhost', '127.0.0.1'].includes(new URL(server).hostname);
const originPattern = server => { const u = new URL(server); return `${u.protocol}//${u.hostname}/*`; };
