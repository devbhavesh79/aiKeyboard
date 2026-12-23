# Android

A normal Android keyboard (`InputMethodService`) without external libraries. Main files:

- `ime/LangFlowIME.kt`: Reply, Improve, Undo, voice. Answers that arrive after you changed the text or app are dropped.
- `ime/KeyboardView.kt`: keys, top bar, answers panel
- `manager/InputConnectionManager.kt`: reads and replaces text; Enter makes a new line when the app asks for it
- `manager/SecureFieldDetector.kt`: hides the AI bar in password, PIN and OTP fields
- `client/AssistClient.kt`: talks to your server; refuses unencrypted http outside your own network

Build: `gradle assembleDebug` in `android/`, or the GitHub Actions workflow.
