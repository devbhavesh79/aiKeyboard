# Known limitations

- **No AI is 100% right.** That is why every option shows its meaning and number changes are flagged. Read it before you send it.
- Without an AI key only plain translation works. Replies are then general ones and are labelled as such.
- Free AI keys allow only a few requests per minute. When the limit is reached the app says so.
- AI companies retire models. If answers stop, set a current model name in `.env`.
- Translation uses Google Translate's public web address, which has no guarantee. Without it the Hindi check under each option is missing, and the app says so.
- WhatsApp on Android does not let a keyboard read chat bubbles. The message must be copied first.
- On your PC the server is open to everyone on the same Wi-Fi, unless you set `ACCESS_CODE` in `.env`. Online it always needs the code (see DEPLOYMENT.md).
- The Android keyboard suggests words but has no swipe typing and no automatic correction.
- iOS and macOS folders, and `windows/LangFlowIME`, are unfinished sketches. They do not work.

## What is sent where
Only the text you use with Reply or Improve is sent: to your server, from there to the AI company whose key you use, and to Google Translate. Normal typing is not sent. The server log and database store lengths and timings, not the text. Free AI plans may use text to improve their products, so do not use them for confidential messages.
