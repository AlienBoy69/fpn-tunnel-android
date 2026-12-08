<p align="center"><img src="docs/images/app-icon.png" width="120" alt="FPN Tunnel icon"></p>
# FPN Tunnel for Android

**Use the Mozilla VPN / Firefox Private Network subscription you already paid for — on any Android phone, from anywhere, including networks that filter it.**

[![License: AGPL-3.0](https://img.shields.io/badge/License-AGPL--3.0-green.svg)](LICENSE)
[![Release](https://img.shields.io/github/v/release/AlienBoy69/fpn-tunnel-android)](https://github.com/AlienBoy69/fpn-tunnel-android/releases)
[![Android](https://img.shields.io/badge/Android-7.1%2B-blue.svg)](#requirements)
[![GitHub stars](https://img.shields.io/github/stars/AlienBoy69/fpn-tunnel-android?style=social)](https://github.com/AlienBoy69/fpn-tunnel-android/stargazers)

A whole-phone **Firefox Private Network** (Mozilla's FPN / Mozilla VPN
subscription) client for Android in a **single APK** — no Termux, no Node,
no root, no laptop. Sign in with your own Firefox account inside the app,
pick an exit country (or let **Auto** pick for you), and the whole phone
routes through Mozilla's MASQUE proxies.

![How FPN Tunnel connects you](docs/images/how-it-works.png)

> **Unofficial.** Not affiliated with Mozilla. Use it with your own paid
> Firefox Private Network / Mozilla VPN subscription. Mozilla can change
> or close the underlying service at any time.

## Why this exists

Mozilla sells a perfectly good proxy network — Firefox Private Network /
Mozilla VPN, with MASQUE exits in 33 countries — but if you live outside
the supported regions there is no official way to use the subscription
you paid for on an Android phone: the official apps are region-gated,
and the desktop clients don't help a phone.

FPN Tunnel is the missing client. It signs in with **your own** Firefox
account, mints proxy passes from your own subscription, and routes the
whole phone through Mozilla's own MASQUE servers. There is no middleman,
no third-party server, and no account sharing — the session never leaves
your device, and the app talks only to Mozilla endpoints (plus, only if
you switch it on, a relay you run yourself — see Known limitations).

It was built in Iran, for exactly the conditions users there deal with:
filtered and unreliable DNS, gateways that fail in ways simple probes
can't see, and long routes to overseas exits. That is why connecting is
built around **real connection health checks**, not guesswork — see
Smart Connect below.

## What's new in 4.11.0

- 👤 **Guest mode — no account needed.** "Continue as guest" on the
  sign-in screen connects through **Cloudflare WARP** (free) with no
  sign-up and no email: the app registers an anonymous WARP device
  on-device (fresh keypair, no identity sent) and tunnels through
  **WARP over MASQUE** (via the bundled [Aether](https://github.com/CluvexStudio/Aether)
  engine), falling back automatically to **WARP over WireGuard**; the
  active transport shows on the main screen. Guest exits are the
  nearest Cloudflare location — the country picker and Mozilla exits
  still belong to the signed-in mode, which is unchanged. Guest
  endpoints ride the signed remote-config channel, so they can rotate
  without an app update.
- ⚖️ **Licence: AGPL-3.0.** The app is now licensed under the GNU
  Affero General Public License v3.0 (it was MIT up to 4.10.0) — the
  change comes with the AGPL-licensed Aether component; see
  [NOTICE](NOTICE) for all third-party attributions.

## What's new in 4.9.0

- 🔔 **Update notifications** — the app now checks quietly in the
  background (when the tunnel connects, and about once a day) and
  posts a system notification when a new version is out; tapping it
  opens the in-app download-and-install prompt. One notification per
  version, never repeated.
- 🛰️ **Relay fallback (4.8.0)** — if Mozilla blocks your IP outright
  (HTTP 451), the sign-in / pass / server-list requests can detour
  once through a small relay you run yourself (a Cloudflare Worker or
  PHP script; templates and a self-host guide ship in
  [docs/relay](docs/relay/README.md)). VPN traffic never goes through
  the relay.
- 🧭 **Reconnects that survive broken DNS (4.7.0)** — control-plane
  lookups no longer depend on the system resolver: a persisted
  edge-IP cache first, then DNS-over-HTTPS, then plain UDP, with the
  system resolver only as a last resort. A gateway that hangs is
  recycled automatically, and a 451 answer falls back to Mozilla's
  sibling host before it gives up.
- 🩺 **Connection Doctor, now E1–E10** — the Doctor still diagnoses
  a failed connection (sign-in, network, proxy pass, a real health
  dial, DNS sinkhole checks), attempts repairs in order, and explains
  the result in plain language; the reason codes now also name a
  blocked pass host (E8), a misbehaving DNS resolver (E9), and a
  region block (E10).
- 🔀 **"Apps outside the VPN" (4.5)** — per-app split tunneling is
  entirely your choice: pick exactly which apps bypass the tunnel.
  There are no built-in exceptions.
- And the foundations from 4.2: ⚡ **Smart Connect** (Auto races real
  MASQUE CONNECT health dials and keeps the first exit that actually
  works), 🔑 **native in-app sign-in** (email + password, no browser
  or WebView), connect-health failover, a Quick Settings tile,
  auto-connect on open and after boot, live usage counters, and a
  🦊 fox that breathes while connecting and glows when you're in.

## Features

| | |
|---|---|
| 📦 **One APK, nothing else** | The proxy engine is an original Java implementation inside the app |
| 👤 **Guest mode** | No account? Connect free through Cloudflare WARP (MASQUE, WireGuard fallback) — anonymous on-device registration, no email, no sign-up |
| 🌍 **Whole-phone tunnel** | Every app uses the VPN slot, not just a browser |
| 🗺️ **33-country picker + Auto** | Switch exit country live; Auto races real health dials |
| 🔀 **Split tunneling — "Apps outside the VPN"** | You pick exactly which apps stay on the direct connection; no built-in exceptions |
| ♻️ **Self-healing** | A watchdog rebuilds a dead engine or tunnel in place; the Doctor repairs sick connections |
| 📊 **Real usage numbers** | Live session rate, today and all-time totals — measured on your device (the plan is Unlimited; Mozilla publishes no quota, so the app invents none) |
| ⬆️ **Safe self-updates** | The app notifies you when a new version is out; in-app updates download only from this repo and install only if the package name **and signing certificate** match the installed app |
| 🛡️ **Resolver independence** | Control-plane lookups use a persisted edge-IP cache, then DNS-over-HTTPS, then UDP — the system resolver is only a last resort, so filtered DNS can't strand a reconnect |
| 🛰️ **Relay fallback (opt-in)** | If Mozilla blocks your IP outright (HTTP 451), sign-in / pass / server-list requests can detour once through a relay you run yourself — VPN traffic never does |
| 🔐 **Optional biometric lock** | Seal the stored session behind your fingerprint / lockscreen |
| 🧑‍💻 **Root mode (optional)** | On rooted phones: silent self-updates, a Doctor leak test, battery-whitelist — every root feature is opt-in; the unrooted app is complete |

## Requirements

- A **Firefox account with an active FPN / Mozilla VPN subscription**
  (the app cannot create one for you) — or use **guest mode**, which
  needs no account at all.
- **Android 7.1 (API 25) or newer.**

## Download & install

Grab **`FpnTunnel.apk`** from the
[latest release](https://github.com/AlienBoy69/fpn-tunnel-android/releases/latest)
(currently **v4.9.0**), install it, and follow the quick start below.

**Or use F-Droid:** add this project's own repository in the F-Droid
app (Settings → Repositories → +) and install FPN Tunnel from there.
Its builds are signed with the same key as the GitHub APKs, so
updates work across both:

- Repository: `https://alienboy69.github.io/fdroid-repo/repo`
- Fingerprint: `5F274017AD86EDA19D5FAC1A8D53325A4CBD4FBC01DC2E96335DB9D26E5D5C1E`

**About Android's install warnings:** any APK installed from outside
the Play Store shows Android's standard "unknown source" prompt — that
one is normal and appears for every sideloaded app. What you should
*not* see is a "harmful app" verdict; the app is built to avoid the
things that trigger it: only 8 permissions (listed below), no dynamic
code loading, no SMS/contacts/location access, and one consistent
signing key across releases. Don't take our word for it — verify:

- the **SHA-256** printed on the release page matches your download, and
- the app is **open source and reproducibly buildable** (see
  [Build from source](#build-from-source)).

**Permissions (all of them):** `INTERNET`,
`QUERY_ALL_PACKAGES` (the split-tunneling sheet lists your installed
apps so you can pick which ones bypass the VPN — the list never
leaves the device), `FOREGROUND_SERVICE` +
`FOREGROUND_SERVICE_SPECIAL_USE` (the VPN runs as a foreground
service), `REQUEST_INSTALL_PACKAGES` (self-updates —
signature-verified, see above), `POST_NOTIFICATIONS` (the
update-available notification; on Android 13+ the app asks for it
once), `RECEIVE_BOOT_COMPLETED` (auto-reconnect after reboot, only
if you were connected), `USE_BIOMETRIC` (the optional session lock).

**Persian step-by-step guide (راهنمای فارسی):** [docs/guide-fa.md](docs/guide-fa.md)

## Quick start

1. **Install** the APK and open **FPN Tunnel**.
2. **Sign in** with your Mozilla email + password in the app's own
   form — no browser needed — or use the web sign-in link below it,
   which is required if your account uses Google sign-in. One-time:
   the app keeps the session.
3. Leave the country on **⚡ Auto** (recommended on filtered networks)
   or pick a country in the **Location** menu.
4. **Tap the fox** and grant the Android VPN permission once.
   The fox glows when the tunnel is up.

If anything fails, tap **Diagnose connection** — the Doctor will check,
try to repair it, and explain the result.

## Privacy

- **Your session stays on your device.** Sign-in material never leaves
  the phone except to Mozilla's own endpoints; an optional biometric
  lock encrypts it at rest.
- **Client-metadata minimization:** calls to Mozilla/Fastly APIs use a
  neutral `Accept-Language: en-US` and a generic user agent, and the
  native sign-in keeps your browser fingerprint out of the flow.
  Honest limit: like any VPN, the exit server necessarily sees your
  real source IP when you connect, and your subscription's country is
  Mozilla-side account data. This is minimization, not invisibility —
  and the docs will never claim otherwise.
- **Anonymous error reports (optional, on by default):** if the app
  crashes or the Doctor finds a failure, a small report — app version,
  Android version, device model, the error code, and a sanitized log
  tail (emails, tokens and IPs stripped) — is queued and sent *through
  the tunnel* to the maintainer's report inbox, so your real IP never
  reaches it directly. No account data, no device ID. Turn it off any
  time in Settings; public builds ship with the reporting endpoint
  unconfigured (disabled) unless the builder provides one.
- **Shareable diagnostics** stay manual: one tap composes a sanitized
  bundle you send through any app you choose.

## How it works

```
┌─────────────┐   VpnService (hev-socks5-tunnel)   ┌──────────────────┐
│  all apps   │ ─────────────────────────────────▶ │  in-app engine   │
│  (minus     │        TUN, IPv4 only              │  proxy on        │
│  exclusions)│                                    │  127.0.0.1:11080 │
└─────────────┘                                    └────────┬─────────┘
                                                            │ TLS (CONNECT
                                                            │  + proxy pass)
                                                  ┌─────────▼─────────┐
                                                  │ Mozilla MASQUE    │
                                                  │ *.m1.fastly-      │
                                                  │ masque.net:2499   │
                                                  └───────────────────┘
```

The engine mints short-lived proxy passes from your Firefox session
(FxA token → Guardian API), keeps one alive at all times, and forwards
the local SOCKS5/HTTP proxy through the selected country's MASQUE
server. Server selection probes **real CONNECT health** — a gateway
that accepts TCP but fails CONNECTs is detected, quarantined, and
replaced. A loopback control API on `127.0.0.1:11081` (`/status`,
`/country?c=XX`, `/countries`) connects the UI's location picker to
the engine.

## Build from source

Needs a JDK and the Android SDK (build-tools 34 + platform android-34).
Point `ANDROID_TOOLCHAIN` at a directory containing `sdk/` and `jdk/`
(see the top of `build.sh`), then:

```sh
./prepare-guest.sh   # one-time: fetch + sha256-verify the guest-mode artifacts into third-part/
./build.sh           # signs locally with the key in keys/
```

The signing key is generated locally on first run (`keys/`, gitignored).
Output: `build/out/FpnTunnel.apk`.

## Known limitations

- Mozilla's MASQUE proxies refuse raw-IP destinations and some ports
  (e.g. FCM 5228) — push notifications for some apps can lag, and
  direct-IP connections (some Telegram traffic) fail by Mozilla's
  policy, for every FPN user.
- Mozilla's anti-bot wall can refuse the native sign-in on some
  networks (an HTTP 406 answer, or a CAPTCHA challenge). The app
  detects that answer, says so in plain language, and points you to
  the web sign-in button — the classic in-app web page, which is
  also the only place "Sign in with Google" exists.
- Android may drop the VPN permission when the app is updated; if
  Connect stops working after an update, open the app and tap Connect
  again (re-granting if asked).
- There is no in-app kill switch (Android offers no API for one).
  For fail-closed behaviour use the OS setting: Android Settings →
  Network & internet → VPN → FPN Tunnel → enable **Always-on VPN**
  and **Block connections without VPN**.
- On networks that block Mozilla itself (sign-in / pass requests
  answered HTTP 451, or the pass service unreachable), retries from
  the same IP cannot help. You can run your own tiny **relay** for
  just those sign-in/pass/server-list requests — see
  [docs/relay](docs/relay/README.md) (راهنمای فارسی:
  [docs/relay/README-fa.md](docs/relay/README-fa.md)) and
  Settings → “Relay — only if Mozilla is blocked”. VPN traffic
  itself never goes through the relay.

## Legacy: Termux engine (v1)

The `engine/` folder keeps the original Node/Termux variant: a separate
engine process (`run-fpn.mjs`) driven by a session extracted from
Firefox, with the app as a thin tunnel shell. It still works, but the
single-APK build above is the supported path.

## Credits

FPN Tunnel is an independent implementation, written for this
project. The FPN/MASQUE protocol behaviour was informed by the
open-source [foxhole](https://github.com/DierCodes/foxhole) project
(MIT), and the TUN forwarder is
[hev-socks5-tunnel](https://github.com/heiher/hev-socks5-tunnel) (MIT).

Guest mode (v4.11.0+) bundles two further components — see
[NOTICE](NOTICE) for the full attributions:

- [Aether](https://github.com/CluvexStudio/Aether) (AGPL-3.0) — the
  WARP-over-MASQUE guest transport, run unmodified as a child process.
- The [WireGuard Android tunnel library](https://github.com/WireGuard/wireguard-android)
  (Apache-2.0) — the WARP-over-WireGuard guest transport.

## License

GNU Affero General Public License v3.0 — see [LICENSE](LICENSE) and
[NOTICE](NOTICE). (Releases up to v4.10.0 were MIT; the licence changed
in v4.11.0 when the AGPL-licensed Aether component joined the app.)
