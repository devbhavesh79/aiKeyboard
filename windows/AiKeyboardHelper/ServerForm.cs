using System;
using System.Drawing;
using System.IO;
using System.Threading;
using System.Windows.Forms;

namespace AiKeyboard
{
    /// <summary>Choose the server: this PC, or an online one with its access code.</summary>
    class ServerForm : Form
    {
        public ServerForm(Settings settings)
        {
            Text = "AI KeyBoard server"; Font = new Font("Segoe UI", 10f); BackColor = Color.White;
            AutoScaleMode = AutoScaleMode.Font; AutoSize = true; AutoSizeMode = AutoSizeMode.GrowAndShrink; Padding = new Padding(14);
            FormBorderStyle = FormBorderStyle.FixedDialog; MaximizeBox = false; MinimizeBox = false; TopMost = true; StartPosition = FormStartPosition.CenterScreen;

            FlowLayoutPanel p = new FlowLayoutPanel { FlowDirection = FlowDirection.TopDown, AutoSize = true, WrapContents = false };
            TextBox server = new TextBox { Width = 380, Text = settings.Server, AccessibleName = "Server address" };
            TextBox code = new TextBox { Width = 380, Text = settings.AccessCode, UseSystemPasswordChar = true, AccessibleName = "Access code" };
            Label result = new Label { AutoSize = true, MaximumSize = new Size(380, 0) };
            Button save = new Button { Text = "Save and test", AutoSize = true };
            p.Controls.Add(new Label { Text = "Server address (this PC: http://localhost:3000)", AutoSize = true });
            p.Controls.Add(server);
            p.Controls.Add(new Label { Text = "Access code (only for an online server)", AutoSize = true });
            p.Controls.Add(code); p.Controls.Add(save); p.Controls.Add(result);
            Controls.Add(p);
            AcceptButton = save;

            save.Click += delegate
            {
                string url = server.Text.Trim().TrimEnd('/');
                string wrong = Api.CheckServer(url + "/");
                if (wrong != null) { result.Text = wrong; return; }
                settings.Server = url; settings.AccessCode = code.Text.Trim();
                try { settings.Save(); } catch (IOException) { } catch (UnauthorizedAccessException) { }
                save.Enabled = false; result.Text = "Testing... an online server that was asleep can take a minute.";
                ThreadPool.QueueUserWorkItem(delegate
                {
                    string text;
                    try
                    {
                        AssistResult r = Api.Ask(settings, Mode.Compose, "kal main 11 baje aaunga", "");
                        text = "Connected. " + (r.Notice ?? (r.Options.Count > 0 ? "kal main 11 baje aaunga = " + r.Options[0].Text : ""));
                    }
                    catch (ApiException e) { text = e.Message; }
                    catch (Exception e) { text = "Something went wrong (" + e.GetType().Name + ")."; }
                    try { BeginInvoke((MethodInvoker)delegate { result.Text = text; save.Enabled = true; }); }
                    catch (InvalidOperationException) { /* window was closed */ }
                });
            };
        }
    }
}
