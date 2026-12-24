# Put the server online (Render, free)

1. Push the project to GitHub. `.env` is never uploaded.
2. render.com: sign in with GitHub, **New > Web Service**, choose this repository.
3. Settings:
   - Language: Node
   - Build command: `npm install && npm run build`
   - Start command: `npm start`
   - Instance type: Free
   - Health check path (under Advanced): `/health`
4. Environment variables:
   - `GEMINI_API_KEY`: your key
   - `ACCESS_CODE`: a code you make up, at least 8 characters. Without it the server refuses every request.
5. Keep it awake: on uptimerobot.com add an HTTP monitor for `https://YOUR-APP.onrender.com/health`, every 5 minutes.
6. Phone: AI KeyBoard app, step 3: enter `https://YOUR-APP.onrender.com` and the access code, then **Save and test**.
7. Windows: run `WINDOWS_KEYBOARD.bat`, right-click the icon near the clock, **Server...**, enter the same two values.

Limits of the free plan: 750 hours per month for all free services together, the server can restart at any time, and the list of names to never translate is lost at a restart.

On another public host, also set `PUBLIC_SERVER=1`, so it can never run without an access code.
