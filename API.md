# API

`POST /api/v1/assist/reply` with `{ "message", "wantsToSay"?, "replyLang"? = "en", "meaningLang"? = "hi" }`
`POST /api/v1/assist/compose` with `{ "draft", "targetLang"? = "en", "meaningLang"? = "hi" }`

Both return `{ "success": true, "data": AssistResponse }` (see `shared/types.ts`):
`meaning`, `options[] { label, text, meaning, warnings[] }`, `notice`, and `basis`: `ai`, `translation` (AI not available) or `template` (general replies).
Always show `notice` and `warnings`.

Older endpoints `translate`, `reply`, `rewrite`, `grammar`, `summarize`, `explain`, `transliterate` still exist. When no service can answer they return 503, never a made-up result.
Also: `GET /health`, `GET /api/v1/providers`, `GET|POST|DELETE /api/v1/dictionary`.
