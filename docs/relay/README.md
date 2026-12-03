# Relay — only if Mozilla is blocked

راهنمای فارسی: [README-fa.md](README-fa.md)

Some networks block Mozilla itself: the sign-in (Firefox Accounts),
the Guardian pass service, or the server list answer **HTTP 451**
(region block) or never answer at all from your IP. Retrying from
the same IP cannot help — every attempt is refused for the same
reason.

A **relay** fixes exactly that one step: a tiny script that runs
somewhere unblocked (a free Cloudflare Worker is enough) and
forwards *only those sign-in/pass/server-list requests* for you, so
they originate from the relay's network instead of yours. Your VPN
traffic — everything you actually browse — **never** goes through
the relay; it always takes the normal encrypted MASQUE path.

> ⚠️ **The relay can read your sign-in requests**, including the
> data used to sign in (a password-equivalent value) and account
> tokens. That is why the relay must be **one you run yourself**,
> protected by a secret only your app knows. Never use a stranger's
> relay, and never share your relay URL — treat it like a password.

## Option A — Cloudflare Worker (free, ~2 minutes)

1. Create a free account at <https://dash.cloudflare.com> (if you
   don't have one) → **Workers & Pages** → **Create** → **Worker**.
2. Name it anything (e.g. `my-fpn-relay`) → **Deploy** once with the
   starter code, then **Edit code**.
3. Replace the whole file with [`worker.js`](worker.js) from this
   folder.
4. Pick a long random secret and set it in the code:
   `const SECRET = "…"` near the top. (Or bind a Worker secret
   named `SECRET` under Settings → Variables — either works.)
5. **Save and deploy.**
6. Your relay URL is the full address **including the secret**:
   `https://<your-worker>.workers.dev/?secret=<your-secret>`

## Option B — PHP hosting

If you already have HTTPS web hosting with PHP 7.3+ and the curl
extension: set `$SECRET` at the top of [`relay.php`](relay.php),
upload it, and your relay URL is
`https://your-host/relay.php?secret=<your-secret>`.

## In the app

1. **Settings → Relay — only if Mozilla is blocked**
2. Paste the full relay URL (with `?secret=…`).
3. Tap **Test relay** — it should say the relay is ready. A
   "refused" result almost always means the secret in the URL does
   not match the one in the script.
4. Turn the switch on.

From then on, whenever Mozilla refuses your region (451) or the
pass service cannot be reached, the app makes **one** attempt
through your relay before giving up. If the relay's own network is
blocked too, nothing changes — the original error is what you see.

## Notes

- The relay only forwards requests to Mozilla hosts
  (`*.mozilla.org`, `*.mozilla.com`, `*.firefox.com`) over HTTPS —
  it cannot be used as a general open proxy.
- Leaked the URL? Change the secret in the script, deploy again,
  paste the new URL in the app. One minute.
- The free Cloudflare tier is far more than this needs: the relay
  is only used when Mozilla blocks you, a handful of small requests
  per sign-in or reconnect.
