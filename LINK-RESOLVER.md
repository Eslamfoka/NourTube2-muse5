# Link resolver (cobalt) — live instance status and swap procedure

> Verified live 2026-12-04 by probing each instance with the app's exact request
> (`POST /` with `{"url","downloadMode":"auto","videoQuality":"1080","filenameStyle":"basic"}`)
> against a real public Facebook reel, which answered `status:"redirect"` + a direct `fbcdn.net` mp4.
> Probe method is at the bottom — re-run it before trusting this table.

## Why this file exists

The paste/share link resolver (`ResolverEngine` → `CobaltResolver`) calls cobalt instances from
`ResolverSettingsStore.DEFAULT_INSTANCES`. Since cobalt v10 made authentication the default, almost
every public instance now rejects anonymous app traffic (`error.api.auth.jwt.missing`) or sits
behind a Cloudflare/turnstile challenge. When the shipped defaults all rot, **every** paste/share
download (Facebook, Instagram, X, TikTok fallback) stops at once. This file is the standing list of
verified replacements and how to swap them in — no release needed.

## Verified instance status (2026-12-04)

| instance | status | note |
|---|---|---|
| `https://co.otomir23.me` | **WORKS** (anonymous) | current default #1; cobalt v11.x |
| `https://cobaltapi.cjs.nz` | **WORKS** (anonymous) | cobalt v11.5, no turnstile, drop-in compatible |
| `https://downloadapi.stuff.solutions` | works, **not drop-in** | old cobalt v7 API: `POST /api/json` with `{"url","isAudioOnly"}` — the app's client cannot talk to it without a small code path |
| `https://cobalt-api.kwiatekmiki.com` | dead | connection refused (current default #2) |
| `https://cobalt-backend.canine.tools` | auth-walled | `error.api.auth.jwt.missing` (current default #3) |
| ~15 others on cobalt.directory (meowing.de, clxxped.lol, rpkiinval.id, canine omega/alpha, lamps-dev, kittycat.boo, squair.xyz, qwkuns.me, eversiege.network, tame.gg, 3kh0.net, …) | auth-walled | all answer `error.api.auth.jwt.missing` |
| `https://rue-cobalt.xenon.zone` | blocked | Cloudflare "Just a moment" challenge |

Trackers to re-check when this rots: `https://cobalt.directory/` (fresh, per-service status) and
`https://instances.cobalt.best/`. Look for rows with no turnstile, then probe — a green row on the
tracker does NOT mean anonymous API access.

## Swap procedure (no release, no code)

1. Open NourTube2 → **Settings → محلّل الروابط (Link resolver)**.
2. Paste the working instance URL(s), one per line, e.g. `https://cobaltapi.cjs.nz`.
   The field replaces the built-in list; blank restores the defaults.
3. If the instance needs a key, put it in the **Api-Key** field under it
   (`Authorization: Api-Key <key>` is sent automatically).
4. Test by pasting any public video link in **الروابط والمشاركات** (Links & shares).

## The durable fix: self-host

A private cobalt instance is the only option that does not rot:
`docker run -d -p 9000:9000 --name cobalt ghcr.io/imputnet/cobalt:latest` on any small VPS,
front it with HTTPS (Caddy/Traefik), then put its URL (+ optional API key) in Settings as above.
Self-hosted instances answer the app's exact request shape with no auth by default.

## Code-level follow-ups (proposed, NOT merged)

- Branch `fix/resolver-default-instances`: replaces the two dead/auth-walled defaults in
  `DEFAULT_INSTANCES` with `co.otomir23.me` + `cobaltapi.cjs.nz`. Awaiting owner OK to merge.
- Possible later: a v7-API fallback (`/api/json`) so `downloadapi.stuff.solutions`-class instances
  become usable; and turnstile/JWT support is deliberately out of scope (it exists to keep
  third-party apps out).

## Probe recipe (re-verify any candidate in one command)

```sh
curl -s --connect-timeout 6 --max-time 15 -X POST "https://<instance>/" \
  -H "Accept: application/json" -H "Content-Type: application/json" -H "User-Agent: NourTube" \
  -d '{"url":"https://www.facebook.com/reel/2092260961496816/","downloadMode":"auto","videoQuality":"1080","filenameStyle":"basic"}'
```

- `"status":"redirect"` or `"status":"tunnel"` → usable as-is.
- `error.api.auth.jwt.missing` / `auth.key.missing` → needs a key the app does not ship; skip.
- HTML or Cloudflare page → not an API endpoint / bot-walled; skip.
