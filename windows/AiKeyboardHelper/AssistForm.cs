using System;
using System.Drawing;
using System.Threading;
using System.Windows.Forms;

namespace AiKeyboard
{
    /// <summary>The popup: the text, what it means, and options to put into the chat.</summary>
    class AssistForm : Form
    {
        static readonly Color Green = Color.FromArgb(6, 95, 70), Soft = Color.FromArgb(236, 253, 245), Grey = Color.FromArgb(71, 85, 105),
            Ink = Color.FromArgb(15, 23, 42), Line = Color.FromArgb(203, 213, 225), Amber = Color.FromArgb(146, 64, 14);

        readonly Settings settings;
        readonly TextBox source = new TextBox(), wants = new TextBox();
        readonly Button replyButton = new Button(), composeButton = new Button();
        readonly FlowLayoutPanel results = new FlowLayoutPanel();
        readonly Label status = new Label();
        readonly float scale;

        IntPtr target = IntPtr.Zero;      // the chat window to put the answer into
        string clipboardBefore;           // the user's own clipboard, given back afterwards
        int requestId;                    // answers to older requests are ignored
        AssistResult current;
        Mode mode;

        public AssistForm(Settings settings)
        {
            this.settings = settings;
            using (Graphics g = CreateGraphics()) scale = g.DpiX / 96f;
            Text = "AI KeyBoard";
            Font = new Font("Segoe UI", 10f);
            BackColor = Color.White;
            ForeColor = Ink;
            TopMost = true;
            KeyPreview = true;
            ShowInTaskbar = true;
            MaximizeBox = false;
            StartPosition = FormStartPosition.Manual;
            ClientSize = new Size(S(480), S(600));
            MinimumSize = new Size(S(380), S(420));

            TableLayoutPanel layout = new TableLayoutPanel { Dock = DockStyle.Fill, ColumnCount = 1, RowCount = 5, Padding = new Padding(S(14)) };
            layout.RowStyles.Add(new RowStyle(SizeType.Absolute, S(24)));
            layout.RowStyles.Add(new RowStyle(SizeType.Absolute, S(70)));
            layout.RowStyles.Add(new RowStyle(SizeType.Absolute, S(58)));
            layout.RowStyles.Add(new RowStyle(SizeType.Absolute, S(44)));
            layout.RowStyles.Add(new RowStyle(SizeType.Percent, 100));
            Controls.Add(layout);

            layout.Controls.Add(new Label { Text = "Message", AutoSize = true, ForeColor = Grey });
            source.Multiline = true; source.ScrollBars = ScrollBars.Vertical; source.Dock = DockStyle.Fill; source.MaxLength = Api.MaxText;
            source.AccessibleName = "Message";
            source.KeyDown += delegate(object s, KeyEventArgs e) { if (e.Control && e.KeyCode == Keys.A) { source.SelectAll(); e.SuppressKeyPress = true; } };
            layout.Controls.Add(source);

            TableLayoutPanel wantsRow = new TableLayoutPanel { Dock = DockStyle.Fill, ColumnCount = 1, RowCount = 2, Margin = new Padding(0) };
            wantsRow.Controls.Add(new Label { Text = "What do you want to say? (optional, for replies)", AutoSize = true, ForeColor = Grey, Margin = new Padding(3, S(4), 0, 0) });
            wants.Dock = DockStyle.Top; wants.MaxLength = 500; wants.AccessibleName = "What do you want to say";
            wantsRow.Controls.Add(wants);
            layout.Controls.Add(wantsRow);

            FlowLayoutPanel buttons = new FlowLayoutPanel { Dock = DockStyle.Fill, Margin = new Padding(0), WrapContents = false };
            StyleButton(replyButton, "Suggest replies", delegate { Ask(Mode.Reply); });
            StyleButton(composeButton, "Improve my text", delegate { Ask(Mode.Compose); });
            buttons.Controls.Add(replyButton); buttons.Controls.Add(composeButton);
            layout.Controls.Add(buttons);

            results.Dock = DockStyle.Fill; results.AutoScroll = true; results.FlowDirection = FlowDirection.TopDown; results.WrapContents = false;
            results.Margin = new Padding(0, S(4), 0, 0);
            results.SizeChanged += delegate { if (current != null) ShowResult(current); };
            layout.Controls.Add(results);
            status.AutoSize = true;
        }

        int S(int px) { return (int)Math.Round(px * scale); }

        void StyleButton(Button b, string text, EventHandler click)
        {
            b.Text = text; b.AutoSize = true; b.FlatStyle = FlatStyle.Flat; b.BackColor = Green; b.ForeColor = Color.White;
            b.Font = new Font(Font, FontStyle.Bold); b.Padding = new Padding(S(6), S(2), S(6), S(2)); b.Margin = new Padding(3, 3, S(8), 3);
            b.Click += click;
        }

        // --- Opening -------------------------------------------------------

        public void OpenEmpty() { target = IntPtr.Zero; clipboardBefore = null; PlaceNearMouse(); Show(); Activate(); source.Focus(); }

        /// <summary>Runs when Ctrl+Alt+R or Ctrl+Alt+E is pressed in any program.</summary>
        public void StartFromHotkey(Mode m)
        {
            IntPtr front = Native.GetForegroundWindow();
            if (front == Handle) { Ask(m); return; }
            string before = Clip.Read();
            string text = Grab(front, m, before);

            target = front; clipboardBefore = before;
            wants.Clear(); Reset();
            source.Text = text ?? "";
            PlaceNearMouse(); Show(); Native.SetForegroundWindow(Handle); Activate();

            if (text == null) { Say(m == Mode.Reply ? "Nothing is selected. Select or copy the message first, or paste it above." : "No text found. Click in the box you type in, or type above.", Amber); source.Focus(); }
            else if (text.Length > Api.MaxText) Say("This text is too long. Select a shorter part.", Amber);
            else Ask(m);
        }

        public static string Grab(IntPtr front, Mode m, string clipboardText)
        {
            if (Native.IsTerminal(front) || !Native.WaitForKeysUp()) return null;
            string text = Clip.CopySelection(front);
            if (text == null && m == Mode.Compose && Native.SendCtrl('A', front)) { Thread.Sleep(80); text = Clip.CopySelection(front); }
            if (text == null && m == Mode.Reply) text = clipboardText; // the user copied the message beforehand
            return string.IsNullOrWhiteSpace(text) ? null : text.Trim();
        }

        void PlaceNearMouse()
        {
            Rectangle area = Screen.FromPoint(Cursor.Position).WorkingArea;
            Height = Math.Min(Height, area.Height);
            Location = new Point(Math.Max(area.Left, Math.Min(Cursor.Position.X + S(20), area.Right - Width)), Math.Max(area.Top, Math.Min(Cursor.Position.Y - Height / 2, area.Bottom - Height)));
        }

        // --- Asking --------------------------------------------------------

        void Ask(Mode m)
        {
            string text = source.Text.Trim();
            if (text.Length == 0) { Say("Type or paste a message first.", Amber); source.Focus(); return; }
            mode = m;
            int id = ++requestId;
            string want = wants.Text.Trim();
            current = null;
            Say(m == Mode.Reply ? "Translating and writing replies..." : "Writing correct versions...", Grey);
            ThreadPool.QueueUserWorkItem(delegate
            {
                AssistResult r = null; string error = null;
                try { r = Api.Ask(settings, m, text, want); }
                catch (ApiException e) { error = e.Message; }
                catch (Exception e) { error = "Something went wrong (" + e.GetType().Name + "). Please try again."; }
                try { BeginInvoke((MethodInvoker)delegate { if (id != requestId) return; if (error != null) Say(error, Amber); else { current = r; ShowResult(r); results.Focus(); } }); }
                catch (InvalidOperationException) { /* window was closed */ }
            });
        }

        // --- Showing -------------------------------------------------------

        void Reset() { requestId++; current = null; ClearResults(); }

        void ClearResults()
        {
            while (results.Controls.Count > 0) { Control c = results.Controls[0]; results.Controls.RemoveAt(0); if (c != status) c.Dispose(); }
        }

        void Say(string text, Color color)
        {
            ClearResults();
            status.Text = text; status.ForeColor = color; status.MaximumSize = new Size(Width0(), 0);
            results.Controls.Add(status);
        }

        int Width0() { return Math.Max(S(200), results.ClientSize.Width - SystemInformation.VerticalScrollBarWidth - S(8)); }

        void ShowResult(AssistResult r)
        {
            results.SuspendLayout();
            ClearResults();
            if (r.Meaning != null) results.Controls.Add(Box(mode == Mode.Reply ? "Meaning" : "Understood as", r.Meaning, null, null, Color.FromArgb(241, 245, 249), null));
            if (r.Notice != null) results.Controls.Add(Box(null, r.Notice, null, null, Color.FromArgb(255, 251, 235), null));
            for (int i = 0; i < r.Options.Count; i++)
            {
                Option o = r.Options[i];
                string warnings = o.Warnings.Count > 0 ? string.Join("\n", o.Warnings.ToArray()) : null;
                results.Controls.Add(Box((i + 1) + ".  " + o.Label, o.Text, o.Meaning ?? "(meaning check not available)", warnings, i == 0 ? Soft : Color.White, delegate { BeginInvoke((MethodInvoker)delegate { Use(o.Text); }); }));
            }
            if (r.Options.Count > 0) results.Controls.Add(new Label { Text = "Click one, or press its number. It is never sent for you.", AutoSize = true, ForeColor = Grey, MaximumSize = new Size(Width0(), 0) });
            results.ResumeLayout();
        }

        Control Box(string label, string text, string meaning, string warnings, Color back, EventHandler click)
        {
            int inner = Width0() - S(22);
            FlowLayoutPanel p = new FlowLayoutPanel { FlowDirection = FlowDirection.TopDown, WrapContents = false, AutoSize = true, BackColor = back, Padding = new Padding(S(8)), Margin = new Padding(3, 3, 3, S(6)), MinimumSize = new Size(Width0(), 0) };
            if (label != null) p.Controls.Add(Line0(label, click != null ? Green : Grey, new Font(Font.FontFamily, 8.5f, FontStyle.Bold), inner));
            p.Controls.Add(Line0(text, Ink, new Font(Font.FontFamily, 10.5f), inner));
            if (meaning != null) p.Controls.Add(Line0(meaning, Grey, Font, inner));
            if (warnings != null) p.Controls.Add(Line0(warnings, Amber, new Font(Font, FontStyle.Bold), inner));
            if (click != null)
            {
                p.Paint += delegate(object s, PaintEventArgs e) { ControlPaint.DrawBorder(e.Graphics, p.ClientRectangle, Line, ButtonBorderStyle.Solid); };
                p.Cursor = Cursors.Hand; p.Click += click;
                foreach (Control c in p.Controls) { c.Cursor = Cursors.Hand; c.Click += click; }
            }
            return p;
        }

        static Label Line0(string text, Color color, Font font, int width)
        {
            return new Label { Text = text, ForeColor = color, Font = font, AutoSize = true, MaximumSize = new Size(width, 0), Margin = new Padding(3, 1, 3, 2), UseMnemonic = false };
        }

        // --- Using an option -----------------------------------------------

        void Use(string text)
        {
            IntPtr to = target;
            if (to == IntPtr.Zero)
            {
                Say(Clip.Write(text) ? "Copied. Click in your message box and press Ctrl+V." : "Could not copy. Please try again.", Green);
                return;
            }
            Hide();
            bool pasted = Paste(to, text);
            if (mode == Mode.Compose && pasted)
            {
                // The user's own clipboard comes back once the paste has been read.
                string old = clipboardBefore;
                System.Windows.Forms.Timer t = new System.Windows.Forms.Timer { Interval = 900 };
                t.Tick += delegate { t.Stop(); t.Dispose(); if (old != null) Clip.Write(old); };
                t.Start();
            }
            // For replies the text stays on the clipboard: if the chat's message box was not active, one Ctrl+V puts it there.
            if (!pasted) { Show(); Say("Copied. Click in your message box and press Ctrl+V.", Green); }
        }

        /// <summary>Puts text into the window the user came from. It presses Ctrl+V only, never Enter.</summary>
        public static bool Paste(IntPtr to, string text)
        {
            if (!Clip.Write(text)) return false;
            return Native.Focus(to) && Native.WaitForKeysUp() && Native.SendCtrl('V', to);
        }

        // --- Window behaviour ----------------------------------------------

        protected override bool ProcessCmdKey(ref Message msg, Keys key)
        {
            if (key == Keys.Escape) { requestId++; if (IsTray) Hide(); else Close(); return true; }
            bool typing = source.Focused || wants.Focused;
            if (typing && key == Keys.Enter && wants.Focused) { Ask(Mode.Reply); return true; }
            int n = key >= Keys.D1 && key <= Keys.D4 ? key - Keys.D1 : key >= Keys.NumPad1 && key <= Keys.NumPad4 ? key - Keys.NumPad1 : -1;
            if (!typing && current != null && n >= 0 && n < current.Options.Count) { Use(current.Options[n].Text); return true; }
            return base.ProcessCmdKey(ref msg, key);
        }

        protected override void OnFormClosing(FormClosingEventArgs e)
        {
            if (e.CloseReason == CloseReason.UserClosing && IsTray) { e.Cancel = true; Hide(); }
            base.OnFormClosing(e);
        }

        /// <summary>True when the tray icon owns this window, so closing it only hides it.</summary>
        public bool IsTray;
    }
}
