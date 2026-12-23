# Windows

`windows/AiKeyboardHelper` is a small tray program (C#, no installation, built by `WINDOWS_KEYBOARD.bat` with the compiler that is part of Windows).
It registers two shortcuts with Windows, copies the selection, shows a popup, and pastes the option you choose with Ctrl+V. It has no keyboard logger and never presses Enter.

Settings are in `windows/build/settings.txt`: `server`, `replyLang`, `meaningLang`.

`windows/LangFlowIME` is an older C++ sketch whose insert function does nothing. It is not used.
