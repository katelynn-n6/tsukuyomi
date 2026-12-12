# Tsukuyomi explain Worker

One endpoint: POST a subtitle line, get a grammar breakdown back.
Runs on Workers AI (Qwen3 by default, see `vars.MODEL` in wrangler.jsonc);
the app never sees a model key.

## Deploy

```
npx wrangler login
npx wrangler deploy
```

Then paste the printed URL (`https://tsukuyomi-explain.<subdomain>.workers.dev`)
into Tsukuyomi's settings as the "AI explain URL".

## Optional shared secret

```
npx wrangler secret put KEY
```

When set, requests must carry it as the `x-key` header. (The app does
not send one yet — wire it in AiExplainer.kt if you want this.)

## Swap models

Edit `vars.MODEL` and redeploy. Good Japanese-capable options:
`@cf/qwen/qwen3-30b-a3b-fp8` (default), `@cf/meta/llama-3.3-70b-instruct-fp8-fast`.
