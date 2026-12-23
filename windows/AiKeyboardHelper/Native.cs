using System;
using System.Collections.Generic;
using System.Runtime.InteropServices;
using System.Text;
using System.Threading;
using System.Windows.Forms;

namespace AiKeyboard
{
    static class Native
    {
        [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
        [DllImport("user32.dll", SetLastError = true)] public static extern bool RegisterHotKey(IntPtr hWnd, int id, uint mods, uint vk);
        [DllImport("user32.dll")] public static extern bool UnregisterHotKey(IntPtr hWnd, int id);
        [DllImport("user32.dll")] public static extern IntPtr GetForegroundWindow();
        [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr hWnd);
        [DllImport("user32.dll")] public static extern bool IsWindow(IntPtr hWnd);
        [DllImport("user32.dll")] public static extern uint GetClipboardSequenceNumber();
        [DllImport("user32.dll")] static extern short GetAsyncKeyState(int vk);
        [DllImport("user32.dll", CharSet = CharSet.Unicode)] static extern int GetClassName(IntPtr hWnd, StringBuilder name, int max);
        [DllImport("user32.dll", SetLastError = true)] static extern uint SendInput(uint count, INPUT[] inputs, int size);

        [StructLayout(LayoutKind.Sequential)]
        struct INPUT { public uint type; public InputUnion u; }
        [StructLayout(LayoutKind.Explicit)]
        struct InputUnion { [FieldOffset(0)] public MOUSEINPUT mi; [FieldOffset(0)] public KEYBDINPUT ki; }
        [StructLayout(LayoutKind.Sequential)]
        struct MOUSEINPUT { public int dx, dy; public uint mouseData, dwFlags, time; public IntPtr dwExtraInfo; }
        [StructLayout(LayoutKind.Sequential)]
        struct KEYBDINPUT { public ushort wVk, wScan; public uint dwFlags, time; public IntPtr dwExtraInfo; }

        const int VK_SHIFT = 0x10, VK_CONTROL = 0x11, VK_ALT = 0x12, VK_LWIN = 0x5B, VK_RWIN = 0x5C;

        static INPUT Key(int vk, bool up)
        {
            INPUT i = new INPUT { type = 1 };
            i.u.ki = new KEYBDINPUT { wVk = (ushort)vk, dwFlags = up ? 2u : 0u };
            return i;
        }

        /// <summary>Presses Ctrl + a letter. Only ever used for A, C and V: this program never presses Enter.
        /// Does nothing unless the expected window is in front, so keys can never land in another program.</summary>
        public static bool SendCtrl(char letter, IntPtr expected)
        {
            if (GetForegroundWindow() != expected) return false;
            INPUT[] keys = { Key(VK_CONTROL, false), Key(letter, false), Key(letter, true), Key(VK_CONTROL, true) };
            return SendInput((uint)keys.Length, keys, Marshal.SizeOf(typeof(INPUT))) == keys.Length;
        }

        /// <summary>Self-test only: presses one of our own shortcuts, as the user would.</summary>
        public static void PressShortcut(char letter)
        {
            INPUT[] keys = { Key(VK_CONTROL, false), Key(VK_ALT, false), Key(letter, false), Key(letter, true), Key(VK_ALT, true), Key(VK_CONTROL, true) };
            SendInput((uint)keys.Length, keys, Marshal.SizeOf(typeof(INPUT)));
        }

        /// <summary>The hotkey itself holds Ctrl+Alt. Wait until the user lets go, or Ctrl+C would arrive as Ctrl+Alt+C.</summary>
        public static bool WaitForKeysUp()
        {
            for (int i = 0; i < 150; i++)
            {
                bool down = false;
                foreach (int vk in new[] { VK_SHIFT, VK_CONTROL, VK_ALT, VK_LWIN, VK_RWIN }) if ((GetAsyncKeyState(vk) & 0x8000) != 0) down = true;
                if (!down) return true;
                Thread.Sleep(20);
            }
            return false;
        }

        /// <summary>In a terminal, Ctrl+C stops the running program instead of copying.</summary>
        public static bool IsTerminal(IntPtr hWnd)
        {
            StringBuilder name = new StringBuilder(256);
            GetClassName(hWnd, name, name.Capacity);
            string n = name.ToString();
            return n == "ConsoleWindowClass" || n == "CASCADIA_HOSTING_WINDOW_CLASS" || n == "mintty" || n == "PuTTY";
        }

        public static bool Focus(IntPtr hWnd)
        {
            if (!IsWindow(hWnd)) return false;
            SetForegroundWindow(hWnd);
            for (int i = 0; i < 50; i++)
            {
                if (GetForegroundWindow() == hWnd) { Thread.Sleep(60); return true; }
                Thread.Sleep(20);
            }
            return false;
        }
    }

    /// <summary>Clipboard access that survives another program briefly holding the clipboard.</summary>
    static class Clip
    {
        public static string Read()
        {
            try { return Clipboard.ContainsText() ? Clipboard.GetText() : null; }
            catch (ExternalException) { return null; }
        }

        public static bool Write(string text)
        {
            try { Clipboard.SetDataObject(text, true, 10, 50); return true; }
            catch (ExternalException) { return false; }
        }

        /// <summary>Copies the current selection of the window in front. Returns null if nothing was selected.</summary>
        public static string CopySelection(IntPtr window)
        {
            uint before = Native.GetClipboardSequenceNumber();
            if (!Native.SendCtrl('C', window)) return null;
            for (int i = 0; i < 40; i++)
            {
                Thread.Sleep(20);
                if (Native.GetClipboardSequenceNumber() == before) continue;
                Thread.Sleep(40); // let the other program finish writing
                string text = Read();
                return string.IsNullOrWhiteSpace(text) ? null : text;
            }
            return null;
        }
    }

    class HotkeyWindow : NativeWindow, IDisposable
    {
        public event Action<Mode> Pressed;
        const uint CtrlAltNoRepeat = 0x0002 | 0x0001 | 0x4000;

        public HotkeyWindow() { CreateHandle(new CreateParams()); }

        /// <returns>Shortcuts that another program already owns.</returns>
        public List<string> Register()
        {
            List<string> taken = new List<string>();
            if (!Native.RegisterHotKey(Handle, 1, CtrlAltNoRepeat, 'R')) taken.Add("Ctrl+Alt+R");
            if (!Native.RegisterHotKey(Handle, 2, CtrlAltNoRepeat, 'E')) taken.Add("Ctrl+Alt+E");
            return taken;
        }

        protected override void WndProc(ref Message m)
        {
            if (m.Msg == 0x0312 && Pressed != null) Pressed(m.WParam.ToInt32() == 1 ? Mode.Reply : Mode.Compose);
            base.WndProc(ref m);
        }

        public void Dispose()
        {
            Native.UnregisterHotKey(Handle, 1);
            Native.UnregisterHotKey(Handle, 2);
            DestroyHandle();
        }
    }
}
