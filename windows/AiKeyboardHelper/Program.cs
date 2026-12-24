// AI KeyBoard helper for Windows.
// Written for C# 5 so it builds with the compiler that is already part of Windows (.NET Framework 4).
using System;
using System.Collections.Generic;
using System.IO;
using System.Threading;
using System.Windows.Forms;

namespace AiKeyboard
{
    static class Program
    {
        [STAThread]
        static int Main(string[] args)
        {
            if (Environment.OSVersion.Platform == PlatformID.Win32NT) Native.SetProcessDPIAware();
            System.Net.ServicePointManager.SecurityProtocol = (System.Net.SecurityProtocolType)3072; // TLS 1.2
            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);

            Settings settings = Settings.Load();
            if (args.Length > 0 && args[0] == "--selftest") return SelfTest.Run(settings);
            if (args.Length > 0 && args[0] == "--window")
            {
                Application.Run(new AssistForm(settings));
                return 0;
            }

            bool first;
            using (new Mutex(true, "AiKeyboardHelper.SingleInstance", out first))
            {
                if (!first)
                {
                    MessageBox.Show("AI KeyBoard is already running. Look for its icon near the clock.", "AI KeyBoard");
                    return 0;
                }
                Application.Run(new TrayApp(settings));
            }
            return 0;
        }
    }

    /// <summary>Plain settings file next to the program: server, accessCode, replyLang, meaningLang.</summary>
    class Settings
    {
        public string Server = "http://localhost:3000";
        public string ReplyLang = "en";
        public string MeaningLang = "hi";
        public string AccessCode = "";

        static string FilePath { get { return Path.Combine(AppDomain.CurrentDomain.BaseDirectory, "settings.txt"); } }

        public static Settings Load()
        {
            Settings s = new Settings();
            try
            {
                foreach (string line in File.ReadAllLines(FilePath))
                {
                    int eq = line.IndexOf('=');
                    if (eq < 1) continue;
                    string key = line.Substring(0, eq).Trim(), value = line.Substring(eq + 1).Trim();
                    if (value.Length == 0) continue;
                    if (key == "server") s.Server = value.TrimEnd('/');
                    if (key == "accessCode") s.AccessCode = value;
                    if (key == "replyLang") s.ReplyLang = value;
                    if (key == "meaningLang") s.MeaningLang = value;
                }
            }
            catch (IOException) { /* first run: use defaults */ }
            return s;
        }

        public void Save()
        {
            File.WriteAllLines(FilePath, new[] { "server=" + Server, "replyLang=" + ReplyLang, "meaningLang=" + MeaningLang, "accessCode=" + AccessCode });
        }
    }

    class TrayApp : ApplicationContext
    {
        readonly NotifyIcon icon;
        readonly HotkeyWindow hotkeys;
        readonly AssistForm form;

        public TrayApp(Settings settings)
        {
            form = new AssistForm(settings) { IsTray = true };
            IntPtr created = form.Handle; // create the window now so background threads can reach it
            hotkeys = new HotkeyWindow();
            hotkeys.Pressed += form.StartFromHotkey;

            ContextMenuStrip menu = new ContextMenuStrip();
            menu.Items.Add("Open", null, delegate { form.OpenEmpty(); });
            menu.Items.Add("Server...", null, delegate { using (ServerForm f = new ServerForm(settings)) f.ShowDialog(); });
            menu.Items.Add(LanguageMenu("Send messages in", settings, true));
            menu.Items.Add(LanguageMenu("Explain to me in", settings, false));
            menu.Items.Add(new ToolStripSeparator());
            menu.Items.Add("Exit", null, delegate { icon.Visible = false; hotkeys.Dispose(); Application.Exit(); });

            icon = new NotifyIcon { Icon = System.Drawing.SystemIcons.Information, Text = "AI KeyBoard", ContextMenuStrip = menu, Visible = true };
            icon.DoubleClick += delegate { form.OpenEmpty(); };

            List<string> taken = hotkeys.Register();
            if (taken.Count == 0)
                icon.ShowBalloonTip(6000, "AI KeyBoard is ready", "Select a message and press Ctrl+Alt+R for replies.\nIn the box you type in, press Ctrl+Alt+E to improve your text.", ToolTipIcon.Info);
            else
                icon.ShowBalloonTip(9000, "Shortcut not available", "Another program already uses " + string.Join(" and ", taken.ToArray()) + ". Double-click this icon to open AI KeyBoard instead.", ToolTipIcon.Warning);
        }

        static ToolStripMenuItem LanguageMenu(string title, Settings settings, bool reply)
        {
            string[,] langs = { { "en", "English" }, { "hi", "Hindi" }, { "gu", "Gujarati" }, { "mr", "Marathi" }, { "es", "Spanish" }, { "fr", "French" }, { "de", "German" } };
            ToolStripMenuItem parent = new ToolStripMenuItem(title);
            for (int i = 0; i < langs.GetLength(0); i++)
            {
                string code = langs[i, 0];
                ToolStripMenuItem item = new ToolStripMenuItem(langs[i, 1]);
                item.Checked = (reply ? settings.ReplyLang : settings.MeaningLang) == code;
                item.Click += delegate
                {
                    if (reply) settings.ReplyLang = code; else settings.MeaningLang = code;
                    foreach (ToolStripMenuItem other in parent.DropDownItems) other.Checked = other == item;
                    try { settings.Save(); } catch (IOException) { } catch (UnauthorizedAccessException) { }
                };
                parent.DropDownItems.Add(item);
            }
            return parent;
        }
    }
}
