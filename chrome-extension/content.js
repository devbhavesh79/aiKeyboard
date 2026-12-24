// The panel and buttons inside the page. Runs on WhatsApp Web; on other sites only after the user asks for it.
(() => {
  if (window.__aiKeyboard) return;
  window.__aiKeyboard = true;

  const MAX_TEXT = 2000;
  const TOO_LONG = `This text is too long, so only the first ${MAX_TEXT} characters are shown above. Select a shorter part.`;
  const onWhatsApp = location.hostname === 'web.whatsapp.com';

  // --- Look -------------------------------------------------------------------------
  const host = document.createElement('div');
  host.id = 'ai-keyboard-root';
  const root = host.attachShadow({ mode: 'open' });
  root.innerHTML = `<style>
    :host { all: initial; }
    * { box-sizing: border-box; font-family: "Segoe UI", system-ui, sans-serif; }
    [hidden] { display: none !important; }
    button { font-size: 14px; cursor: pointer; }
    .pill { position: fixed; z-index: 2147483646; border: 0; border-radius: 999px; background: #065f46; color: #fff; font-weight: 600; font-size: 13px; padding: 6px 12px; box-shadow: 0 2px 8px #0004; }
    .panel { position: fixed; z-index: 2147483647; right: 20px; bottom: 84px; width: min(420px, calc(100vw - 24px)); max-height: min(640px, calc(100vh - 110px)); display: flex; flex-direction: column; background: #fff; color: #0f172a; border-radius: 14px; box-shadow: 0 10px 40px #0006; font-size: 15px; line-height: 1.4; }
    header { display: flex; align-items: center; gap: 4px; padding: 10px 10px 8px 16px; border-bottom: 1px solid #e2e8f0; }
    header b { flex: 1; }
    header button { border: 0; background: none; color: #334155; padding: 6px 8px; border-radius: 6px; }
    header button:hover { background: #f1f5f9; }
    .body { overflow-y: auto; padding: 12px 16px; display: grid; grid-auto-rows: max-content; gap: 10px; }
    #source { min-height: 58px; }
    textarea, input { width: 100%; font-size: 15px; padding: 8px 10px; border: 1px solid #94a3b8; border-radius: 8px; background: #fff; color: #0f172a; resize: vertical; }
    .row { display: flex; gap: 8px; }
    .main { border: 0; border-radius: 8px; background: #065f46; color: #fff; font-weight: 600; padding: 8px 12px; }
    .plain { border: 1px solid #065f46; border-radius: 8px; background: #fff; color: #065f46; font-weight: 600; padding: 8px 12px; white-space: nowrap; }
    .box { background: #f1f5f9; border-radius: 8px; padding: 10px 12px; }
    .note { background: #fffbeb; color: #78350f; border-radius: 8px; padding: 10px 12px; font-size: 14px; }
    .small { color: #475569; font-size: 13px; }
    .option { text-align: left; background: #fff; color: inherit; border: 1px solid #cbd5e1; border-radius: 10px; padding: 10px 12px; font-size: 15px; line-height: 1.4; }
    .option.best { border-color: #059669; background: #ecfdf5; }
    .option:hover { border-color: #065f46; }
    .option span { display: block; } .label { color: #065f46; font-weight: 600; font-size: 12px; } .meaning { color: #475569; font-size: 14px; margin-top: 2px; } .warn { color: #92400e; font-weight: 600; font-size: 13px; margin-top: 4px; }
    :focus-visible { outline: 2px solid #059669; outline-offset: 1px; }
  </style>
  <button class="pill" id="reply-pill" hidden>Reply with AI</button>
  <button class="pill" id="improve-pill" hidden>Improve</button>
  <section class="panel" id="panel" role="dialog" aria-label="AI KeyBoard" hidden>
    <header><b id="title">AI KeyBoard</b><button id="settings">Settings</button><button id="close" aria-label="Close">✕</button></header>
    <div class="body">
      <textarea id="source" rows="2" maxlength="${MAX_TEXT}" aria-label="Message" placeholder="Message you received, or your own text"></textarea>
      <div class="row"><button class="main" id="do-reply">Suggest replies</button><button class="main" id="do-improve">Improve my text</button></div>
      <div class="row" id="wants-row"><input id="wants" maxlength="500" aria-label="What do you want to say?" placeholder="What do you want to say? e.g. kal bhej dunga"><button class="plain" id="do-wants">Write it</button></div>
      <div id="results" aria-live="polite" style="display:grid;gap:10px"></div>
    </div>
  </section>`;
  document.documentElement.append(host);
  const $ = id => root.getElementById(id);
  const make = (tag, className, text) => { const e = document.createElement(tag); e.className = className; e.textContent = text; return e; };
  /** Real clicks only: a website must not be able to press these buttons by script. */
  const onClick = (el, fn) => el.addEventListener('click', e => { if (e.isTrusted) fn(e); });
  // Typing in the panel must not trigger the website's own shortcuts.
  for (const type of ['keydown', 'keyup', 'keypress', 'input', 'paste']) host.addEventListener(type, e => e.stopPropagation());

  // --- Reading the page ---------------------------------------------------------------

  /** Text as the user sees it. WhatsApp shows emoji as pictures with the emoji in "alt". */
  function readText(node) {
    let out = '';
    for (const n of node.childNodes) {
      if (n.nodeType === Node.TEXT_NODE) out += n.data;
      else if (n.nodeName === 'IMG') out += n.alt || '';
      else if (n.nodeName === 'BR') out += '\n';
      else if (n.nodeType === Node.ELEMENT_NODE) {
        if (/^(P|DIV|LI)$/.test(n.nodeName) && out && !out.endsWith('\n')) out += '\n';
        out += readText(n);
      }
    }
    return out;
  }

  const isField = e => e instanceof HTMLTextAreaElement || (e instanceof HTMLInputElement && /^(text|search|)$/.test(e.getAttribute('type') || ''));
  const looksSecret = e => /password|passwd|otp|cvv|cvc|card.?num|one-time-code|cc-|(^|[^a-z])pin([^a-z]|$)/i.test([e.name, e.id, e.autocomplete, e.placeholder, e.getAttribute?.('aria-label')].join(' '));

  function editableAround(e) {
    if (!e) return null;
    if (isField(e)) return e.readOnly || e.disabled || looksSecret(e) ? null : e;
    let top = e.isContentEditable ? e : null;
    while (top?.parentElement?.isContentEditable) top = top.parentElement;
    return top;
  }
  const whatsAppBox = () => document.querySelector('footer [contenteditable="true"]');

  /** Remembers where the answer has to go, because the panel itself takes the focus. */
  function snapshot(box) {
    if (!box) return null;
    if (isField(box)) {
      const { selectionStart: a, selectionEnd: b, value } = box;
      return { box, full: value, selected: value.slice(a, b), a, b };
    }
    const sel = getSelection();
    const range = sel.rangeCount && box.contains(sel.getRangeAt(0).commonAncestorContainer) ? sel.getRangeAt(0).cloneRange() : null;
    return { box, full: readText(box), selected: range && !range.collapsed ? sel.toString() : '', range };
  }
  const textNow = box => (isField(box) ? box.value : readText(box));
  const same = (a, b) => a.replace(/\s+/g, ' ').trim() === b.replace(/\s+/g, ' ').trim();
  const pause = ms => new Promise(r => setTimeout(r, ms));

  // --- Putting text in -------------------------------------------------------------------

  /** Returns true only after checking that the text really arrived. Never presses Enter or Send. */
  async function insert(target, text, whole) {
    const { box } = target;
    if (!box.isConnected || !same(textNow(box), target.full)) return false; // the user changed it meanwhile
    box.focus();
    if (isField(box)) {
      if (whole) box.select(); else box.setSelectionRange(target.a, target.b);
      document.execCommand('insertText', false, text);
      return box.value.includes(text);
    }
    const sel = getSelection();
    const range = whole || !target.range ? document.createRange() : target.range;
    if (whole) range.selectNodeContents(box);
    else if (!target.range) { range.selectNodeContents(box); range.collapse(false); }
    sel.removeAllRanges();
    sel.addRange(range);
    await pause(60); // editors like WhatsApp's notice a new selection a moment later
    document.execCommand('insertText', false, text);
    await pause(120);
    const now = textNow(box);
    return whole ? same(now, text) : now.replace(/\s+/g, ' ').includes(text.replace(/\s+/g, ' '));
  }

  async function copy(text) {
    try { await navigator.clipboard.writeText(text); return true; } catch { return false; }
  }

  async function use(text) {
    const target = state.target;
    // Replace everything only where the whole field is the user's own message. In an email that would delete the signature.
    const inWhatsAppBox = Boolean(target) && onWhatsApp && target.box === whatsAppBox();
    const whole = Boolean(target) && !target.selected && (inWhatsAppBox || (state.mode === 'improve' && isField(target.box)));
    const canInsert = target && (whole || target.selected || state.mode === 'reply');
    if (canInsert && await insert(target, text, whole)) { state.inserted = text; close(); updatePills(); return; }
    const copied = await copy(text);
    results(make('div', 'box', copied ? 'Copied. Click in your message box and press Ctrl+V.' : 'Could not put it in the box. Select and copy this text:'), ...(copied ? [] : [make('div', 'box', text)]));
  }

  // --- Asking ------------------------------------------------------------------------------

  const state = { mode: 'reply', target: null, port: null, inserted: '' };

  function results(...nodes) { $('results').replaceChildren(...nodes); }

  function show(mode, text, target) {
    stop();
    state.target = target;
    $('source').value = text;
    $('wants').value = '';
    results();
    setMode(mode);
    $('panel').hidden = false;
    $('reply-pill').hidden = $('improve-pill').hidden = true;
  }
  function setMode(mode) {
    state.mode = mode;
    $('title').textContent = mode === 'reply' ? 'How to reply' : 'Ways to say it';
    $('wants-row').hidden = mode !== 'reply';
  }
  function stop() { state.port?.disconnect(); state.port = null; }
  function close() { stop(); $('panel').hidden = true; }

  function ask(mode, wantsToSay = '') {
    const text = $('source').value.trim();
    stop();
    setMode(mode);
    if (!text) { results(make('div', 'note', 'Type or paste a message first.')); $('source').focus(); return; }
    results(make('div', 'small', mode === 'reply' ? 'Translating and writing replies…' : 'Writing correct versions…'));
    let port;
    try { port = chrome.runtime.connect({ name: 'assist' }); } catch {
      results(make('div', 'note', 'The extension was updated. Reload this page (F5) and try again.'));
      return;
    }
    state.port = port;
    port.onMessage.addListener(s => { if (state.port === port) render(s, mode); });
    port.onDisconnect.addListener(() => { if (state.port === port) { state.port = null; if (!$('results').querySelector('.option,.note')) results(make('div', 'note', 'The connection was lost. Please try again.')); } });
    port.postMessage({ mode, text, wantsToSay });
  }

  function render(s, mode) {
    const meaningBox = text => { const b = make('div', 'box', ''); b.append(make('div', 'small', mode === 'reply' ? 'Meaning' : 'Understood as'), make('div', '', text)); b.id = 'meaning'; return b; };
    if (s.stage === 'error') return results(make('div', 'note', s.message));
    if (s.stage === 'quick') {
      const wait = make('div', 'small', mode === 'reply' ? 'Writing replies…' : 'Writing better versions…');
      return results(...(s.meaning ? [meaningBox(s.meaning)] : []), ...(s.translation ? [card({ label: 'Quick translation', text: s.translation, meaning: '', warnings: [] }, false)] : []), wait);
    }
    const { meaning, notice, options, basis } = s.data;
    results(
      ...(meaning ? [meaningBox(meaning)] : []),
      ...(notice ? [make('div', 'note', notice)] : []),
      ...options.map((o, i) => card({ ...o, meaning: o.meaning ?? (s.stage === 'done' ? '(meaning check not available)' : 'Checking the meaning…') }, i === 0)),
      ...(options.length ? [make('div', 'small', `Click one to put it in the message box. You send it yourself.${basis === 'ai' ? ' AI can be wrong, so check the meaning.' : ''}`)] : [])
    );
  }

  function card(o, best) {
    const b = make('button', `option${best ? ' best' : ''}`, '');
    b.append(make('span', 'label', o.label), make('span', 'text', o.text));
    if (o.meaning) b.append(make('span', 'meaning', o.meaning));
    for (const w of o.warnings) b.append(make('span', 'warn', `⚠ ${w}`));
    onClick(b, () => use(o.text));
    return b;
  }

  // --- Starting points -------------------------------------------------------------------------

  function startReply(text) {
    const active = editableAround(document.activeElement);
    const target = snapshot(onWhatsApp ? whatsAppBox() : active);
    if (target) target.selected = ''; // the selection is the received message, not something to replace
    const typed = onWhatsApp && target ? target.full.trim() : '';
    const own = same(typed, state.inserted) ? '' : typed; // an earlier AI reply that is still in the box says nothing about this message
    show('reply', text.trim().slice(0, MAX_TEXT), target);
    $('wants').value = own.slice(0, 500); // text already typed is what the user wants to answer
    if (!text.trim()) results(make('div', 'note', 'Select the message first, or paste it above.'));
    else if (text.trim().length > MAX_TEXT) results(make('div', 'note', TOO_LONG));
    else ask('reply', own);
  }

  function startImprove() {
    const active = editableAround(document.activeElement);
    const box = active || (onWhatsApp ? whatsAppBox() : null);
    const target = snapshot(box);
    if (!target) { show('improve', '', null); results(make('div', 'note', 'Click in the box you type in first, or type above.')); return; }
    const wholeAllowed = isField(box) || box === whatsAppBox();
    const text = target.selected || (wholeAllowed ? target.full : '');
    show('improve', text.trim().slice(0, MAX_TEXT), target);
    if (text.trim().length > MAX_TEXT) results(make('div', 'note', TOO_LONG));
    else if (text.trim()) ask('improve');
    else results(make('div', 'note', wholeAllowed ? 'Type something first. Hinglish is fine.' : 'Select the part you want to improve first.'));
  }

  chrome.runtime.onMessage.addListener(m => {
    if (m.type !== 'open') return;
    if (m.mode === 'improve') startImprove();
    else if (m.mode === 'reply') startReply(getSelection().toString() || m.selectionText || '');
    else if ($('panel').hidden) { show('reply', '', snapshot(onWhatsApp ? whatsAppBox() : editableAround(document.activeElement))); $('source').focus(); }
    else close();
  });

  onClick($('close'), close);
  onClick($('settings'), () => chrome.runtime.sendMessage({ type: 'settings' }));
  onClick($('do-reply'), () => ask('reply', $('wants').value.trim()));
  onClick($('do-improve'), () => ask('improve'));
  onClick($('do-wants'), () => ask('reply', $('wants').value.trim()));
  $('wants').addEventListener('keydown', e => { if (e.key === 'Enter' && e.isTrusted) ask('reply', $('wants').value.trim()); });
  root.addEventListener('keydown', e => { if (e.key === 'Escape') close(); });

  // --- WhatsApp Web: buttons at the message and at the message box ---------------------------------

  function updatePills() {
    if (!onWhatsApp) return;
    const box = whatsAppBox();
    const pill = $('improve-pill');
    if (!box || !$('panel').hidden || !readText(box).trim()) { pill.hidden = true; return; }
    const r = box.getBoundingClientRect();
    pill.hidden = false;
    pill.style.left = `${r.left}px`;
    pill.style.top = `${r.top - 42}px`;
  }

  if (onWhatsApp) {
    // Wakes a sleeping free server while the user is still reading. No text is sent.
    const wake = () => { if (!document.hidden) try { chrome.runtime.sendMessage({ type: 'wake' }).catch(() => {}); } catch { /* the extension was updated */ } };
    wake();
    document.addEventListener('visibilitychange', wake);
    let hovered = null;
    const messageText = m => { const t = m.querySelector('[data-pre-plain-text] .selectable-text, .selectable-text'); return t ? readText(t).trim() : ''; };
    document.addEventListener('mouseover', e => {
      if (e.target === host || !$('panel').hidden) return;
      const m = e.target.closest?.('.message-in');
      if (m === hovered && !$('reply-pill').hidden) return;
      hovered = m && messageText(m) ? m : null;
      const pill = $('reply-pill');
      pill.hidden = !hovered;
      if (!hovered) return;
      const bubble = (m.querySelector('.copyable-text') || m).getBoundingClientRect();
      pill.style.left = `${Math.min(bubble.right + 6, innerWidth - 130)}px`;
      pill.style.top = `${Math.max(8, bubble.top)}px`;
    });
    document.addEventListener('scroll', () => { $('reply-pill').hidden = true; updatePills(); }, true);
    document.addEventListener('input', updatePills);
    addEventListener('resize', updatePills);
    setInterval(updatePills, 700); // another chat was opened, or the message was sent
    for (const id of ['reply-pill', 'improve-pill']) $(id).addEventListener('mousedown', e => e.preventDefault()); // keep the cursor in the message box
    onClick($('reply-pill'), () => { if (hovered) startReply(messageText(hovered)); });
    onClick($('improve-pill'), startImprove);
  }
})();
