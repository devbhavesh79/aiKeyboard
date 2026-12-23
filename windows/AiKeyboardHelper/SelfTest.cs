using System;
using System.Collections.Generic;
using System.IO;
using System.Text;
using System.Threading;
using System.Windows.Forms;

namespace AiKeyboard
{
    /// <summary>
    /// Proves the real thing on this PC: a stand-in chat window, the real keyboard, clipboard, shortcuts and server.
    /// Writes windows-selftest.txt next to the program. Starts when the user clicks the button, because Windows only gives focus to a window the user clicked.
    /// </summary>
    static class SelfTest
    {
        static readonly StringBuilder log = new StringBuilder();
        static int failed;
        static readonly List<Mode> pressed = new List<Mode>();

        static void Check(string name, bool ok, string detail)
        {
            if (!ok) failed++;
            log.AppendLine((ok ? "PASS  " : "FAIL  ") + name + (ok || detail == null ? "" : "  -> " + detail));
        }

        static void Pump(int ms)
        {
            DateTime end = DateTime.Now.AddMilliseconds(ms);
            while (DateTime.Now < end) { Application.DoEvents(); Thread.Sleep(10); }
        }

        /// <summary>Runs keyboard work on another thread while the test windows keep responding, as separate programs would.</summary>
        static T Off<T>(Func<T> work)
        {
            T result = default(T); Exception error = null;
            Thread t = new Thread(delegate() { try { result = work(); } catch (Exception e) { error = e; } });
            t.SetApartmentState(ApartmentState.STA);
            t.Start();
            while (t.IsAlive) { Application.DoEvents(); Thread.Sleep(5); }
            if (error != null) throw error;
            return result;
        }

        public static int Run(Settings settings)
        {
            log.AppendLine("AI KeyBoard Windows self-test  " + DateTime.Now.ToString("yyyy-MM-dd HH:mm") + "  " + Environment.OSVersion);
            string mine = Clip.Read();
            try { Steps(settings); }
            catch (Exception e) { Check("Test ran to the end", false, e.ToString()); }
            finally { if (mine != null) Clip.Write(mine); }
            log.AppendLine(failed == 0 ? "ALL PASSED" : failed + " FAILED");
            File.WriteAllText(Path.Combine(AppDomain.CurrentDomain.BaseDirectory, "windows-selftest.txt"), log.ToString(), Encoding.UTF8);
            MessageBox.Show(log.ToString(), "AI KeyBoard self-test");
            return failed == 0 ? 0 : 1;
        }

        static void Steps(Settings settings)
        {
            using (Form chat = new Form { Text = "Self-test chat window", Width = 520, Height = 260, StartPosition = FormStartPosition.CenterScreen, TopMost = true })
            {
                TextBox message = new TextBox { Dock = DockStyle.Top, ReadOnly = true, Text = "Please send the report by 5 PM." };
                TextBox box = new TextBox { Dock = DockStyle.Bottom, Multiline = true, Height = 90 };
                bool enter = false;
                box.KeyDown += delegate(object s, KeyEventArgs e) { if (e.KeyCode == Keys.Enter) enter = true; if (e.Control && e.KeyCode == Keys.A) box.SelectAll(); }; // this kind of box has no Ctrl+A of its own
                chat.Controls.Add(message); chat.Controls.Add(box);
                Button start = new Button { Dock = DockStyle.Fill, Text = "Click here to start the test\n(then do not touch keyboard or mouse for 10 seconds)" };
                bool clicked = false;
                start.Click += delegate { clicked = true; };
                chat.Controls.Add(start); start.BringToFront();
                chat.Show(); chat.Activate();
                DateTime limit = DateTime.Now.AddMinutes(3);
                while (!clicked && !chat.IsDisposed && DateTime.Now < limit) Pump(50);
                if (!clicked) { Check("Test was started", false, "the start button was not clicked"); return; }
                start.Text = "Testing..."; start.Enabled = false;
                Pump(300);
                IntPtr h = chat.Handle;
                Check("Test window is in front", Native.GetForegroundWindow() == h, "another window took the focus");
                using (HotkeyWindow hk = new HotkeyWindow())
                {
                    List<string> taken = hk.Register();
                    pressed.Clear();
                    hk.Pressed += delegate(Mode m) { pressed.Add(m); };
                    Check("Shortcuts Ctrl+Alt+R and Ctrl+Alt+E are free", taken.Count == 0, string.Join(", ", taken.ToArray()) + " used by another program (or AI KeyBoard is already running)");
                    if (taken.Count == 0)
                    {
                        Native.PressShortcut('R'); Pump(300); Native.PressShortcut('E'); Pump(300);
                        Check("Shortcuts really work when pressed", pressed.Count == 2 && pressed[0] == Mode.Reply && pressed[1] == Mode.Compose, "received " + pressed.Count + " of 2");
                    }
                }

                message.Focus(); message.SelectAll(); Pump(100);
                string got = Off(delegate { return AssistForm.Grab(h, Mode.Reply, "old clipboard"); });
                Check("Reads the selected message", got == "Please send the report by 5 PM.", "got: " + got);

                message.Select(0, 0); Pump(100);
                got = Off(delegate { return AssistForm.Grab(h, Mode.Reply, "message copied earlier"); });
                Check("Nothing selected: uses the message copied earlier", got == "message copied earlier", "got: " + got);

                box.Text = "kal main 11 baje aaunga"; box.Focus(); box.Select(box.TextLength, 0); Pump(100);
                got = Off(delegate { return AssistForm.Grab(h, Mode.Compose, null); });
                Check("Reads the whole typed text without selecting it", got == "kal main 11 baje aaunga", "got: " + got);

                const string answer = "I will come tomorrow at 11 o'clock. \u0939\u093F\u0928\u094D\u0926\u0940 \U0001F600";
                bool ok = Off(delegate { return AssistForm.Paste(h, answer); });
                Pump(400);
                Check("Replaces typed text with the chosen version (Hindi and emoji too)", ok && box.Text == answer, "box has: " + box.Text);
                Check("Never presses Enter", !enter, null);

                using (Form other = new Form { Text = "Another program", Width = 300, Height = 120, TopMost = true })
                {
                    TextBox otherBox = new TextBox { Dock = DockStyle.Fill, Text = "private" };
                    other.Controls.Add(otherBox); other.Show(); other.Activate(); otherBox.SelectAll(); Pump(300);
                    got = Off(delegate { return AssistForm.Grab(h, Mode.Compose, null); });
                    Check("Leaves other windows alone", got == null && otherBox.Text == "private", "got: " + got);
                }
                chat.Hide();
            }

            try
            {
                AssistResult r = Off(delegate { return Api.Ask(settings, Mode.Compose, "kal main 11 baje aaunga", ""); });
                Check("Server answers at " + settings.Server, r.Options.Count > 0, r.Notice);
                log.AppendLine("      type of answer: " + r.Basis + (r.Notice != null ? "  (" + r.Notice + ")" : ""));
                foreach (Option o in r.Options) log.AppendLine("      - " + o.Label + ": " + o.Text + "  |  " + (o.Meaning ?? "(Hindi missing)") + (o.Warnings.Count > 0 ? "  |  " + string.Join(" ", o.Warnings.ToArray()) : ""));
                Check("Every version has its meaning", r.Options.TrueForAll(delegate(Option o) { return o.Meaning != null; }), null);
            }
            catch (ApiException e) { Check("Server answers at " + settings.Server, false, e.Message); }
        }
    }
}
