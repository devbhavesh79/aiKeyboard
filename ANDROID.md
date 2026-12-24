# Android

A normal Android keyboard (`InputMethodService`) without external libraries. Main files:

- `ime/LangFlowIME.kt`: Reply, Improve, Undo, voice. Answers that arrive after you changed the text or app are dropped.
- `ime/KeyboardView.kt`: top bar, word strip, "Reply to: ..." after a copy
- `ime/AnswerPanel.kt`: message, meaning and replies; fills up while the server is still writing
- `ui/SelectedTextActivity.kt`: "AI KeyBoard" in the menu for selected text in any app
- `manager/CopiedMessage.kt`: the copied message without WhatsApp's names and times; ignores clips marked as passwords
- `ime/Keypad.kt`: key layout and touch logic (fast typing, slide to correct, long press, space bar cursor), without Android classes so it is fully unit tested
- `ime/KeypadView.kt`: draws the keys
- `manager/InputConnectionManager.kt`: reads and replaces text; Enter makes a new line when the app asks for it
- `manager/SecureFieldDetector.kt`: hides the AI bar in password, PIN and OTP fields
- `manager/WordPredictor.kt`: English and Hinglish word suggestions on the phone. It only offers words and never changes one by itself. Learns a word after two uses; not in password fields or incognito
- `manager/PredictorStore.kt`: loads `assets/words_*.txt`, keeps learned words in private app storage
- `client/AssistClient.kt`: talks to your server; refuses unencrypted http outside your own network

Build: `gradle assembleDebug` in `android/`, or the GitHub Actions workflow.
