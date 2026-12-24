# AI KeyBoard

Understand a message in Hindi, and answer it in correct, polite English. Works on Windows and Android, on top of WhatsApp or any other app.

- **Reply**: take a message you received. You get its Hindi meaning and four replies: best, yes, no, ask for details.
- **Improve**: type in Hinglish, Hindi or broken English. You get professional (best), polite, friendly and short versions.
- Every option shows its Hindi meaning, so you can check it. Missing or added numbers get a warning.
- Nothing is ever sent for you. An option only goes into the message box.

## Start

1. Double-click `START_HERE.bat`. The first time, Notepad opens `.env`: put in one AI key (Gemini, Groq or NVIDIA) and save.
2. The practice page opens at http://localhost:3000. Keep the black window open: Windows and the phone use this server.

### Windows
Double-click `WINDOWS_KEYBOARD.bat`. In any app:
- select a message, press **Ctrl+Alt+R** for replies
- click in the box you type in, press **Ctrl+Alt+E** to improve your text
- click an option or press 1 to 4

If a message cannot be selected, copy it first and then press Ctrl+Alt+R.

### Chrome or Edge extension
1. Open `chrome://extensions` (Edge: `edge://extensions`) and switch on **Developer mode**.
2. **Load unpacked**, choose the `chrome-extension` folder.
3. The settings page opens: enter the server address (and access code if it is online), then **Save and test**.
4. Reload WhatsApp Web. Point at a message and click **Reply with AI**, or type and click **Improve**.

On other sites: select a message and press **Alt+Q**, or press **Alt+W** in the box you type in, or right-click.
The extension reads WhatsApp Web only to show its buttons; other sites only when you ask. Text goes to your server only when you ask.

### Android
1. Copy `AI-KeyBoard.apk` to the phone and install it. Remove an older version first.
2. Open the app and follow its steps. The server window on the PC shows the address to enter, for example `http://192.168.1.5:3000`. Phone and PC must be on the same Wi-Fi. If Windows Firewall asks, allow private networks.
3. In WhatsApp: press and hold a message, tap **Copy**, tap the message box, tap **Reply to: ...** above the keys. Or type and tap **Improve**. In apps where text can be selected, choose **AI KeyBoard** in the menu of the selected text.

To use the phone away from home, run the server on a VPS behind https and enter that address.

## Tests

| Command | What it proves |
|---|---|
| `npm test` | Rules of the engine, including every way the AI can fail |
| `npm run test:playwright` | The whole page in a real browser. Add `-- --show` to watch. First time: `npx playwright install chromium` |
| `npm run test:extension` | The extension in a real Chrome, with a stand-in for WhatsApp Web |
| `TEST_WINDOWS.bat` | Shortcuts, copy, paste and server on this PC |
| `CHECK_LIVE.bat` | Real AI answers to 12 difficult messages. Read the report yourself too |

The first two use stand-in AI answers, so they say nothing about language quality. Only `CHECK_LIVE.bat` does.

See [KNOWN_LIMITATIONS.md](KNOWN_LIMITATIONS.md).
