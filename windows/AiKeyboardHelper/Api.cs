using System;
using System.Collections;
using System.Collections.Generic;
using System.IO;
using System.Net;
using System.Text;
using System.Web.Script.Serialization;

namespace AiKeyboard
{
    enum Mode { Reply, Compose }

    class Option { public string Label, Text, Meaning; public List<string> Warnings = new List<string>(); }

    class AssistResult
    {
        public string Meaning, Notice, Basis;
        public List<Option> Options = new List<Option>();
    }

    /// <summary>Error whose message is written for the user.</summary>
    class ApiException : Exception { public ApiException(string message) : base(message) { } }

    static class Api
    {
        /// <returns>What is wrong with the address, or null. Chat text is never sent unencrypted over the internet.</returns>
        public static string CheckServer(string url)
        {
            Uri u;
            if (!Uri.TryCreate(url, UriKind.Absolute, out u) || (u.Scheme != "http" && u.Scheme != "https") || u.AbsolutePath != "/") return "The address must look like https://my-keyboard.onrender.com";
            if (u.Scheme == "http" && !System.Text.RegularExpressions.Regex.IsMatch(u.Host, @"^(localhost|127\.\d+\.\d+\.\d+|10\.\d+\.\d+\.\d+|192\.168\.\d+\.\d+|172\.(1[6-9]|2\d|3[01])\.\d+\.\d+)$")) return "Use https:// for a server on the internet, so your messages stay private.";
            return null;
        }

        public const int MaxText = 2000;

        public static AssistResult Ask(Settings s, Mode mode, string text, string wantsToSay)
        {
            Dictionary<string, object> body = new Dictionary<string, object>();
            body["meaningLang"] = s.MeaningLang;
            if (mode == Mode.Reply) { body["message"] = text; body["replyLang"] = s.ReplyLang; body["wantsToSay"] = wantsToSay ?? ""; }
            else { body["draft"] = text; body["targetLang"] = s.ReplyLang; }
            string json = Post(s.Server + "/api/v1/assist/" + (mode == Mode.Reply ? "reply" : "compose"), new JavaScriptSerializer().Serialize(body), s.AccessCode);
            return Parse(json);
        }

        public static AssistResult Parse(string json)
        {
            Dictionary<string, object> root;
            try { root = new JavaScriptSerializer().DeserializeObject(json) as Dictionary<string, object>; }
            catch (ArgumentException) { root = null; }
            if (root == null) throw new ApiException("The server sent something unexpected. Is the address right?");
            if (!(root.ContainsKey("success") && root["success"] is bool && (bool)root["success"]))
            {
                Dictionary<string, object> err = Get(root, "error") as Dictionary<string, object>;
                throw new ApiException(err == null ? "The server reported an error." : Str(err, "message") ?? "The server reported an error.");
            }
            Dictionary<string, object> data = (Dictionary<string, object>)root["data"];
            AssistResult r = new AssistResult { Meaning = Str(data, "meaning"), Notice = Str(data, "notice"), Basis = Str(data, "basis") };
            foreach (object o in (IEnumerable)data["options"])
            {
                Dictionary<string, object> d = (Dictionary<string, object>)o;
                Option opt = new Option { Label = Str(d, "label"), Text = Str(d, "text"), Meaning = Str(d, "meaning") };
                IEnumerable warnings = Get(d, "warnings") as IEnumerable;
                if (warnings != null) foreach (object w in warnings) opt.Warnings.Add(Convert.ToString(w));
                r.Options.Add(opt);
            }
            return r;
        }

        static object Get(Dictionary<string, object> d, string key) { object v; return d.TryGetValue(key, out v) ? v : null; }
        static string Str(Dictionary<string, object> d, string key) { string v = Get(d, key) as string; return string.IsNullOrEmpty(v) ? null : v; }

        static string Post(string url, string json, string accessCode)
        {
            HttpWebRequest req = (HttpWebRequest)WebRequest.Create(url);
            req.Method = "POST";
            req.ContentType = "application/json; charset=utf-8";
            req.Timeout = req.ReadWriteTimeout = 80000; // a sleeping free server needs about a minute to wake up
            if (accessCode.Length > 0) req.Headers["X-Access-Code"] = Uri.EscapeDataString(accessCode);
            req.Proxy = req.RequestUri.IsLoopback ? null : req.Proxy;
            byte[] bytes = Encoding.UTF8.GetBytes(json);
            try
            {
                using (Stream s = req.GetRequestStream()) s.Write(bytes, 0, bytes.Length);
                using (WebResponse res = req.GetResponse()) return ReadAll(res);
            }
            catch (WebException e)
            {
                if (e.Response != null) return ReadAll(e.Response); // our server explains the problem in the body
                if (e.Status == WebExceptionStatus.Timeout) throw new ApiException("The answer took too long. Please try again.");
                throw new ApiException(req.RequestUri.IsLoopback
                    ? "The AI KeyBoard server is not running. Double-click START_HERE.bat, wait until it is ready, then try again."
                    : "Cannot reach the server. Check the internet connection and the address (icon near the clock > Server...).");
            }
        }

        static string ReadAll(WebResponse res)
        {
            using (StreamReader r = new StreamReader(res.GetResponseStream(), Encoding.UTF8)) return r.ReadToEnd();
        }
    }
}
