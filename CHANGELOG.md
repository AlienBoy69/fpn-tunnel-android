# Changelog

All notable changes to this project are documented here.
The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/).

## [4.11.1]

### Changed — packaging only (split-ABI)
- The app now ships as two per-ABI APKs instead of one universal
  APK: **arm64-v8a is versionCode 34, armeabi-v7a is versionCode
  33**. The universal 4.11.0 APK (39 MB) exceeded the 25 MB
  single-file cap of the GitHub web UI used to update this project's
  own F-Droid repo, so the 4.11.0 F-Droid download could not be
  published; each split APK stays under the cap.
- No functional changes: same guest mode, same Mozilla mode, same
  licence (AGPL-3.0). The GitHub release carries both APKs — pick
  the one matching your device (almost all modern phones are
  arm64-v8a); F-Droid clients pick automatically.

## [4.11.0]

### Added — guest mode (research N19 + N19b)
- "Continue as guest" on the sign-in screen: no account, no email,
  no Firefox sign-in. The app registers an anonymous Cloudflare
  WARP device on-device — a fresh X25519 keypair and one sign-up
  request that carries no identity — and stores the resulting free
  WARP account only on the phone.
- Two guest transports, chosen automatically with the active one
  shown on the main screen: WARP over MASQUE (HTTP/3) via the
  bundled Aether engine, preferred; WARP over WireGuard as the
  fallback. Guest exits are the nearest Cloudflare location —
  there is no country picker in guest mode; the signed-in Mozilla
  mode (countries, accounts, split tunneling) is unchanged, and
  guest state is kept fully separate from the Firefox accounts.
- Guest endpoints (registration hosts, WireGuard endpoint and
  ports, MASQUE host) ride the signed remote-config channel
  (config v2) and can rotate without an app update; the bundled
  defaults are the values verified in research.
- The APK grows by roughly the size of the bundled Aether engine
  (~19 MB arm64 / ~13.5 MB armv7): MASQUE needs a real HTTP/3
  stack, and that is its honest weight.

### Changed — licence
- The project is now licensed under the GNU Affero General Public
  License v3.0 (was MIT), following the AGPL-licensed Aether
  component. See LICENSE and NOTICE.

## [4.10.0]

### Added — signed remote config (research S9)
- The app now receives small data updates between releases: the
  Iranian-app bypass defaults, the failover status codes, a scan
  range for a future gateway scanner, and (empty for now) shared
  relay endpoints. The config is fetched in the background from
  this repository (GitHub Raw, jsDelivr mirror) and is applied
  only when it carries a valid Ed25519 signature and a strictly
  higher version than the one already applied — a bad or stale
  mirror can never push wrong data. A fetch never delays or
  blocks connecting, and the last good config is kept on disk.
- Newly listed Iranian apps are added to your bypass list
  automatically; an app you unchecked yourself is never
  re-checked by an update of the same list.

## [4.9.1]

### Fixed — maintenance
- The diagnostics report now points to the correct issue tracker
  (github.com/AlienBoy69/fpn-tunnel-android/issues); it still carried
  an outdated repository address.
- Source comments cleaned up. No behaviour change.

## [4.9.0]

### Added — proactive update notifications
- The app now tells you when a new version is out, instead of only
  mentioning it when you happen to open it. Silent background checks
  run when the tunnel connects and roughly once a day; when a newer
  release exists, a system notification (in your chosen language)
  names the new version, and tapping it opens the familiar in-app
  download-and-install prompt — the download still happens only on
  your tap, and the downloaded APK is verified against the installed
  app's signing certificate before installing, exactly as before.
- One notification per version: dismissing it never re-posts it, and
  only a still-newer release notifies again. Checks are silent on
  failure, use a few KB, and the daily check rides the device's own
  wakeups (inexact alarm) rather than waking it.
- On Android 13+ the app asks once for the notification permission
  it needs; declining is fine — the launch-time prompt inside the
  app keeps surfacing new versions as it always has.
- The manual "Check for updates" in Settings is unchanged.

## [4.8.1]

### Fixed — sign-in crash on Android 9 and older (API 25–28)
- Native sign-in crashed the moment it was attempted on API < 29:
  the TLS setup in `FpnNet.request` called
  `SSLParameters.setApplicationProtocols` (API 29+) wrapped only in
  `catch (Exception)`, which cannot contain the `NoSuchMethodError`
  (an `Error`) the call throws on older platforms — the process died
  before any network traffic. The call is now gated on API 29+, the
  same guard the engine's upstream TLS code already used.
- The same defect was found in tunnel setup and fixed the same way:
  `VpnService.Builder.setMetered` (also API 29+) in `FpnVpnService`
  was likewise wrapped only in `catch (Exception)`; it is now gated
  on API 29+. A full audit of the app for further post-minSdk calls
  guarded only by `catch (Exception)` found no other instances.

## [4.8.0]

### Added — control-plane relay fallback (research N18)
- When Mozilla's edge answers **HTTP 451** to the user's own IP (a
  region block), every retry from that IP fails the same way — the
  4.7.0 sibling-host / doubled-path retries included. The app can
  now make **one** attempt through a **relay the user runs
  themselves** (a small Cloudflare Worker or PHP script; templates
  and a self-host guide ship in `docs/relay/`, EN + FA). The relay
  changes the *origin* of the request — and only ever carries
  control-plane requests: Firefox Accounts sign-in, the Guardian
  pass fetch, and the server list. VPN traffic never touches it.
- Coverage: the relay leg sits in the engine's single transport,
  so the pass fetch, both token-mint paths and the server list all
  gain it; a Guardian **transport** failure (the pass host
  blackholed rather than answering 451 — the pattern observed on
  Iranian networks) also gets one relayed pass fetch before the
  cached-pass grace; native sign-in replays through the relay after
  the sibling host still answers 451. Exactly one relay attempt
  per logical request, and a relay failure never masks the
  original error.
- A relayed answer is accepted only when it provably crossed the
  relay (an `X-Fpn-Relay: 1` marker and no `X-Relay-Error`), so an
  edge error page generated before the relay ran can never be
  mistaken for a Mozilla answer.
- Settings gains **“Relay — only if Mozilla is blocked”**: an
  enable switch, the relay URL field, a staged **Test relay**
  button (unreachable / wrong secret / ready), and the warning
  that the relay's operator can see sign-in requests — the relay
  reads control-plane plaintext, including the password-equivalent
  FxA authPW, so the secret is mandatory and only user-supplied
  relays are accepted. The relay URL is never written to any log
  (its host only). Rescues surface as `relayState` in the engine
  status and a `relay:` log line.
- The Connection Doctor keeps code **E10** for the 451 verdict;
  its text now points at the relay setting, and when a relay is
  configured the Doctor probes its health as an extra check —
  naming a dead relay, or noting that a healthy relay under a
  standing 451 means the relay's own egress is region-blocked too.
- `FpnNet` responses now carry a general header map (needed for
  the relay marker check).

## [4.7.0]

### Fixed — reconnects no longer depend on the system DNS resolver
- Research N14 (Kumiho v1.3.0 pattern): control-plane requests
  (Firefox Accounts, Guardian, the server list) now resolve in the
  order **persisted edge IP cache → bootstrap DoH race → UDP DNS →
  system resolver last**. The control plane previously kept only an
  in-memory cache, so after a tunnel drop a reconnect re-resolved
  Mozilla's hosts from scratch — exactly when a filtered network's
  system resolver answers "server misbehaving" or returns block
  addresses. `FpnNet` now seeds from and writes back the same
  on-disk `fpn_dns.json` edge cache the gateway resolver uses.
- The system resolver's answer is validated on both resolver paths:
  a non-public (sinkhole) answer or no answer at all is now a
  distinct failure — `ResolverMisbehavingException` — instead of an
  address the app would try to use. The Connection Doctor names it
  with the new code **E9** ("the network's DNS resolver is
  misbehaving") instead of folding it into a generic failure, and
  the cached-pass grace is unaffected: a reconnect can still ride a
  cached pass while the resolver is broken.

### Fixed — a hung gateway is recycled instead of hanging forever
- Research N15 (Kumiho v1.3.0 rule): a gateway that accepts the TLS
  session but never answers CONNECTs was invisible to the existing
  health logic, which only quarantines 5xx answers. The engine now
  counts **destination timeouts** (the CONNECT leg timing out after
  the session is up; DNS and gateway-setup timeouts never count):
  **10 in a row with no successful CONNECT in between** close the
  upstream session — pooled sockets are drained and a fresh upstream
  is picked. Any successful CONNECT, or a new session/upstream,
  resets the count. The current run is visible in the engine status
  as `destTimeoutRun`.

### Fixed — HTTP 451 (blocked region) falls back instead of failing
- Research N12 (Kumiho v1.1.1 pattern): when Mozilla's edge answers
  **HTTP 451**, the app now retries automatically — FxA requests
  (sign-in steps and both token-mint paths) retry on the sibling
  host (`oauth.accounts.firefox.com` ↔ `api.accounts.firefox.com`),
  and a Guardian pass fetch retries the doubled `/api/v1/fpn/`
  path (probed live 2026-12-03: the doubled route reaches Guardian
  — it answers 401 unauthenticated, not 404). If every route still
  answers 451, the failure is named plainly as a blocked region:
  the sign-in screen says so, and the Connection Doctor reports the
  new code **E10** instead of a generic error.

### Added — kill-switch guidance
- Research N13: the "How it works" screen, the README and the
  Persian guide now point at Android's own fail-closed setting —
  **Always-on VPN** + **Block connections without VPN** (Android
  Settings → Network & internet → VPN → FPN Tunnel). Android gives
  apps no kill-switch API; the OS setting is the real one.

## [4.6.0]

### Changed — VPN token mint uses the OAuth authorization-code flow
- The engine now mints its Mozilla VPN access token primarily via
  the authorization-code flow: `POST /oauth/authorization`
  (Hawk + PKCE S256, Firefox for Android client) redeemed at
  `POST /v1/token`, trying the api.accounts.firefox.com host first
  and the oauth.accounts.firefox.com sibling on an edge hard block
  (HTTP 406) or transport failure. The legacy `fxa-credentials`
  exchange at `/oauth/token` — reported hard-blocked at Mozilla's
  edge in the sign-in context (research 2026-11-16) — remains as a
  fallback. The stored session token stays the only credential;
  no account-data migration.

### Fixed — anti-bot blocks during in-app sign-in explain themselves
- When Mozilla's edge answers a native sign-in step with HTTP 406
  (an image-CAPTCHA challenge or a hard block), the sign-in screen
  now says so and points to the web sign-in button instead of
  showing an opaque "Sign-in failed (HTTP 406)".

### Fixed — a filtered pass host no longer hard-fails every connect
- Diagnosis (2026-11-16): on ISPs that blackhole Fastly's
  151.101.0.0/16, the pre-connect pass fetch to vpn.mozilla.org
  timed out and every connect failed before the tunnel was even
  attempted — while the MASQUE gateways (a different Fastly range)
  were reachable and the pass TTL is only ~10 minutes. Three
  changes decouple the connect from a live pass fetch:
  - The Guardian pass is now cached on disk (per account, keyed by
    the session uid) and a background prefetcher — started at app
    start, 45 s tick, 5 min backoff on failure — keeps it fresh
    whenever the app process is alive, not only while connected.
  - When a pass fetch fails in transport (or Guardian answers
    5xx), the connect proceeds with the cached pass while it is
    valid or up to 15 minutes past expiry ("cached-grace"); the
    gateway remains the judge — a rejected pass still answers 407
    and force-refreshes. A definitive Mozilla refusal (Guardian
    4xx, dead sign-in) is never masked by a stale pass, and with
    no usable cached pass the connect fails as before. The engine
    log and the status API record which path each pass took
    (fresh / cached / cached-grace).
  - The Connection Doctor names this exact failure: when the
    pass fetch dies in transport while a gateway answers TCP, the
    report is the new code E8 — "Mozilla's sign-in host is blocked
    on this network — try mobile data" — instead of E3's
    misleading "exit server unreachable".

## [4.5.1]

### Changed — split tunneling is now entirely the user's choice
- The four built-in bypasses that 4.5.0 pinned at the top of the
  "Apps outside the VPN" list — Termux, FPN Tunnel, the Muse app
  and Sina Bank, always checked and locked — are gone as defaults.
  Every installed app is now an ordinary row in the one list, and
  every row can be checked or unchecked.
- The tunnel applies exactly the user's stored set
  (addDisallowedApplication), nothing more.
- One-time migration: on the first run of 4.5.1 the previous
  effective state (your existing picks plus the old built-ins that
  are installed) is seeded into your list, so no app's routing
  changes until you edit the list yourself. The old defaults simply
  start out checked.
- The single structural exception is not a product default: the app
  always keeps ITSELF out of its own tunnel, because its engine's
  upstream sockets are created without VpnService.protect() (and
  its HTTP control-plane fetches cannot be protected at all) —
  routing its own traffic into the tunnel would loop the gateway
  connection back into the engine and the tunnel could never
  connect. Its list row toggles the stored set like any other;
  the self-exclusion itself is not optional.

## [4.5.0]

### Added — per-app split tunneling ("Apps outside the VPN")
- Settings gains an "Apps outside the VPN" entry: a searchable,
  scrollable list of installed user apps (icon + name + checkbox,
  sorted by name, loaded on demand when the sheet opens).
  Checked apps connect directly, bypassing the tunnel; the choice
  is stored on the device and applied every time the tunnel starts.
- The built-in bypasses that protect the phone's own lifelines —
  Termux, FPN Tunnel itself, the Muse app and Sina Bank — are
  pinned at the top of the list, always checked and locked: they
  can never be removed.
- Changing the selection while the tunnel is running restarts the
  tunnel so the new set takes effect immediately (the settings
  screen says so); with the tunnel down it simply applies on the
  next connect. The engine log records how many apps are outside
  the VPN on every start.
- Under the hood this is Android's per-app VPN exclusion
  (addDisallowedApplication) fed from the union of the built-in
  set and the user's set; uninstalled packages are skipped
  silently.

## [4.4.1]

### Changed — optimization pass: faster connects, smaller, gentler
- Connect path (from the 2026-11-12 connect-path research):
  - The gateway resolver now RACES the DoH set (first public answer
    wins, 2.5 s bound) instead of walking serial resolvers with 6 s
    timeouts — one black-holed resolver can no longer stall a
    connect for ~24 s. Last-good gateway IPs persist on disk and
    seed the next connect (a stale seed fails the TCP probe and
    re-resolves, as before). The serial UDP/system chain remains
    as the fallback.
  - The server list persists on disk: a fresh engine seeds from
    the snapshot instantly and refreshes it in the background
    (every successful fetch rewrites it; the winning gateway is
    recorded with it). A bundled snapshot ships in the APK for the
    first ever run. The 502/503 quarantine, 407 pass-refresh and
    cross-country failover logic are untouched.
  - Upstream socket hygiene: TCP_NODELAY + keepalive on the
    gateway socket (the CONNECT request is tiny and
    latency-critical), and pooled TLS sockets now carry a 120 s
    max age — a NAT-killed pooled socket used to be invisible to
    isClosed() and cost a full retry.
  - The tunnel core caps concurrent sessions (hev
    max-session-count: 1024; ~200 observed live).
- Halo fix: during CONNECTING (and the connected flare) the light
  halo around the fox could read as SQUARE — its disc reached
  ~95% of the small view's half-width at the pulse peak and past
  the bounds during the flare, so the still-visible gradient was
  clipped by the square view bounds. The falloff now completes at
  0.85 of the radius, the flare no longer scales the halo, and a
  circular clip bounds the glow — the halo is circular in every
  state, at every animation frame.
- Size: the APK drops from 1,527,476 to 1,137,992 bytes (−25%):
  launcher icons and the how-it-works graphic are palette-quantized
  (visually verified), six unreferenced drawables are removed.
- Battery: the notification/usage updater ticks every 10 s instead
  of 4 s; the TLS pool warmer idles at 1.5 s instead of 0.4 s.
  Measured on the reference device (same conditions, medians of
  10 connects): cold connect 5.28 s → 4.57 s, with the
  resolve/list phase itself down from ~1.6–2.7 s to ~0.3 s; warm
  connect unchanged (4.62 s → 4.65 s); app cold start ~0.3 s,
  unchanged.

## [4.4.0]

### Added — bilingual UI (English / فارسی) and a Settings screen
- The whole interface is now bilingual: every screen, dialog, the
  Connection Doctor's report, notifications and the updater render
  in English or Persian from string resources, with full RTL layout
  in Persian. A language switcher lives in Settings; the first-run
  default follows the device locale.
- New Settings screen (gear on the main page): language, accounts,
  Connection Doctor, How-it-works, diagnostics, full usage details,
  biometric lock, error reports, root mode and updates.
- The fox got a new look: an original glossy, dimensional
  ("3D-style") render replaces the flat low-poly fox — as the
  launcher icon (adaptive icon with legacy fallbacks) and as the
  main-screen hero, where the halo, orbit ring and state behaviour
  of the old orb carry over (dim/desaturated when off, warm while
  connecting, full glow when connected).

### Changed — one fixed main page
- The main screen no longer scrolls: fox + state, the connect
  button, location and the account pill fit a single page in both
  languages and every state; everything else moved to Settings.
- Dialogs (accounts, Doctor results, root mode) are styled to match
  the app — dark sheets with a verdict header for the Doctor —
  instead of the stock white system dialogs.
- Sign-in form rebuilt on the same design kit: dark fields (the old
  stock fields rendered black text on the navy background), proper
  labels, one primary action.
- The connection state still renders purely from `FpnVpnService`
  (the 4.3.1 single source of truth); transitions get a subtle fade.

## [4.3.1]

### Fixed — the UI could show the wrong connection state
- The main screen and the Quick Settings tile read connection state
  from the engine's loopback status API, which only proves an engine
  process exists — not that a tunnel is up. That source could show
  "Connected" with no tunnel at all (the Connection Doctor's
  diagnostic engine binds the same ports and answers the same status
  calls) or "Disconnected" on a live tunnel when a status fetch
  timed out. `FpnVpnService` is now the single source of truth: it
  publishes every transition (a package-scoped broadcast, a
  preferences mirror, and a poke to the tile), and the connect
  button, the status label, the fox animation and the tile all
  render from that one state.
- Reopening the app while connected restarted the tunnel (the
  activity's auto-connect fired unconditionally). Auto-connect now
  only fires from a genuinely off state, and the first frame renders
  the service's actual state instead of the layout defaults.
- Verified on a real device with a full transition matrix — connect
  and disconnect button, QS tile both ways, process kill + reopen
  while connected, Doctor while disconnected — against `tun0` as
  ground truth; the reported contradiction (a Doctor dialog saying
  "Result: CONNECTED" over a main card reading "Disconnected") no
  longer occurs.
- Live-tested on Mokhaberat (TCI) home Wi-Fi and Irancell LTE.
- Carries the 4.2.1 fix: running the Connection Doctor can no longer
  wedge later connects with EADDRINUSE — the diagnostic engine is
  released before any tunnel start.

## [4.3.0]

### Added — multiple accounts (Fix Q)
- Sign in with several of your own Mozilla accounts and switch
  between them. Each account lives in its own file under
  `files/accounts/<uid>.json`; the prefs hold only which one is
  active. Sign-in (native and WebView) now ADDS the account to the
  store — signing in again with an already-stored account refreshes
  that entry instead of overwriting the others.
- The account button opens the account list: tap to switch (a
  running tunnel restarts on the new account and fetches a fresh,
  per-account proxy pass), "Add account" signs another one in, and
  "Remove…" deletes one from this device after a confirmation.
  Removing the active account moves you to a remaining account, or
  to a clean signed-out state when none remain.
- Migration is copy-only and one-time: your existing session.json
  becomes account #1 (a `session.json.bak-v420` backup is written
  first, the original stays in place, and session.json remains as a
  live mirror of the active account for older readers).
- Usage counters are now per-account — the main screen shows the
  active account's email and its own today / all-time totals.
  (Every account's plan still reads Unlimited: Mozilla's API has no
  per-account data cap, and switching accounts does not pool or
  extend any quota — there is none.)
- The optional biometric lock now seals the WHOLE account store
  (one encrypted bundle) instead of a single session file; the old
  single-session sealed form still unlocks and migrates forward.

## [4.2.1]

### Fixed — the Doctor could wedge every later connect (EADDRINUSE)
- ConnectionDoctor started a diagnostic engine that was not the
  service's engine and, on the health-OK and repair paths, never
  stopped it. The leaked engine held the proxy/control ports
  (127.0.0.1:11080/11081) for the life of the process, so the next
  Connect — and every one after — failed with `bind failed:
  EADDRINUSE`, the tunnel stayed down, and the Doctor misreported
  the collision as E3/E7. Reproduced live in 4.2.0 QA (a manual
  diagnosis while disconnected, then Connect). The Doctor now
  releases its diagnostic engine before any service-level tunnel
  start and unconditionally when a run ends.
- FpnEngine.start() no longer leaks the proxy socket when the
  control-socket bind fails (half-bound engine).
- FpnVpnService.tunnelOn() is serialized (Doctor R5, the watchdog
  and the UI can all request a start) and retries the engine bind
  once after a short wait instead of failing the connect outright.

### Changed
- Minimum Android version lowered to 7.1 (API 25) — verified on a
  Galaxy A3 (2015, LineageOS 14.1): install, launch, sign-in screen
  and the Doctor's E2 path all work. All API 26+ call sites in the
  codebase are version-guarded.

## [4.2.0]

### Fixed — the 502 disconnect (CONNECT-health failover)
- A Mozilla gateway that answers MASQUE CONNECTs with a gateway-side
  5xx is now quarantined for 10 minutes and excluded from server
  picks, and the dial path re-picks across countries (every country
  has exactly one gateway, so cross-country failover is the only
  failover). This is the fix for the 2026-11-12 01:14 incident, where
  one gateway 502'd every CONNECT for a minute while TCP probes still
  elected it. A CONNECT 407 (pass rejected) now force-refreshes the
  pass instead of quarantining the server.
- Destination-policy refusals ("502 Destination IP Prohibited" —
  Mozilla refuses direct IPs and some ports for every user) are NOT
  treated as gateway sickness and no longer trigger repick churn
  (found in live testing of this build).

### Iran-first connection (Fix I)
- New installs default to ⚡ Auto.
- Smart Connect: on first connect, real MASQUE CONNECT health dials
  (not TCP probes) race in Happy-Eyeballs waves of 3 (~300 ms
  stagger) across the Auto country set + CA + US; the first server
  that actually passes a CONNECT becomes the exit.
- FxA and Guardian API calls share the engine's DoH resolver (raced
  resolver set: 8.8.8.8 / 8.8.4.4 / 1.1.1.1 / 1.0.0.1 / 9.9.9.9), so
  poisoned DNS cannot break sign-in or pass fetch either.
- Initial upstream TLS+CONNECT is bounded to ~6 s so a filtered
  server is abandoned fast.
- fa-IR devices get a one-line Persian hint under the status card on
  first run.

### Native Mozilla sign-in (Fix H, beta)
- Sign in with email + password in the app's own form — no browser,
  no WebView. Implements Mozilla's onepw protocol including the v2
  credential upgrade (PBKDF2 650,000 iterations with the per-account
  clientSalt from /account/credentials/status), email-code and TOTP
  verification, recovery codes, and the unblock-code flow. Password
  Manager autofill hints are set, so saved credentials are offered.
  The password exists only in memory and is never logged or stored.
  Labeled beta: the key derivation is byte-verified against Mozilla's
  reference algorithm and the endpoints were live-checked against
  Mozilla's stage environment, whose edge WAF refuses scripted
  logins (HTTP 406) — the first full run is with your real account.
- The WebView sign-in stays as the fallback (and is the only place
  "Sign in with Google" exists — Google federation lives inside
  Mozilla's web page; there is no native Google→FxA token exchange).
  It is also streamlined (Fix E): persistent cookies + form data make
  it one-time, and the account email is pre-filled on return visits.
- A completed sign-in now connects immediately — no extra tap.
- Optional biometric lock: seal the stored session with an
  AndroidKeyStore key that requires your fingerprint/lockscreen.

### Self-diagnostics (Fix G)
- ConnectionDoctor: when a connect fails to reach "tunnel up" within
  ~15 s — or on demand via "Diagnose connection" — it checks sign-in,
  device network, pass fetch, a real CONNECT health dial and DNS
  sinkholing, then repairs in order (refresh pass → re-pick server →
  Auto fallback → Smart Connect → restart engine → restart service)
  and shows a plain-language report with a stable code (E1–E7) you
  can quote in a GitHub issue.

### Easier everyday connection (Fixes B, C)
- Auto-connect: if you left the VPN on, opening the app reconnects
  with no tap; after a reboot the service restarts by itself
  (skipped while the biometric lock seals the session). Signed-out
  users go straight to the sign-in screen.
- Quick Settings tile: toggle the tunnel from the notification shade.

### Live usage (Fix L)
- The main screen shows this session's ↓/↑ bytes with a live rate,
  plus today's and all-time totals for THIS device, next to the plan
  line ("Plan: Unlimited"). Mozilla exposes no per-user usage meter
  for FPN and the plan carries no quota, so there is deliberately no
  "remaining balance" — only real, local numbers. The foreground
  notification mirrors the session totals.

### Privacy (Fix K)
- All app-originated calls to Mozilla/Fastly endpoints send neutral
  client metadata (Accept-Language: en-US, a generic user agent, no
  locale/timezone headers). The native sign-in removes the WebView
  JavaScript fingerprint (Intl timezone/locale/screen) entirely.
  This minimizes client-side metadata leaks; it cannot hide your
  source IP from the VPN server itself (no VPN can) or change
  account-side records held by Mozilla.

### Root mode (Fix N, optional)
- On rooted phones, a Root mode panel offers: silent self-update
  (pm install via su), a battery-optimization whitelist, and a
  read-only Doctor leak test (tun interface + route check). The
  kernel kill switch is NOT shipped: an app-owned iptables chain can
  outlive the app and block all traffic, so the toggle stays disabled
  until a design with a cleanup guarantee exists. Root is probed only
  when the panel is opened — never at app start. The unrooted app is
  complete without any of this.

### Automatic anonymous error reports (Fix P)
- Crashes, Doctor failures and fatal engine errors can be reported
  automatically and anonymously: payload is only app/Android version,
  device model, error code/class, a sanitized message and a sanitized
  log tail (emails, tokens and IP addresses stripped; no device or
  install ID — a random per-report nonce only). Reports queue on disk
  and are sent ONLY while the tunnel is up, so your real IP never
  reaches the relay; the same error is sent at most once per day.
  Toggle on the main screen, default on, with a first-run notice.
  The relay credentials live in a gitignored config file; builds
  without it (including all public builds) have reporting disabled.

### Install trust (Fix M)
- The APK now actually targets SDK 34 (previous builds silently
  shipped without a targetSdk, which made Android attach legacy
  implied permissions like READ_PHONE_STATE). Declared permissions
  are only the six the code uses; there are no SMS/contacts/
  location/call-log permissions. The self-updater additionally
  verifies, before installing, that a downloaded APK is this same
  package signed with this same certificate, and only downloads from
  GitHub's own release hosts over HTTPS. No dynamic code loading
  exists anywhere in the app.

### Interface (Fix O)
- The connect button is now a low-poly fox (Firefox's animal) drawn
  on Canvas: dim and slow when disconnected, warming up while
  connecting, and glowing — warm halo, teal-lit eyes, shine sweep —
  when connected, over its orbit ring.

### Not shipped
- FxA pairing-code sign-in was cancelled on evidence: pairing yields
  only a Sync-scoped OAuth code, never a sessionToken, and the
  channel must be created by a signed-in Firefox Desktop (research
  notes in the project's research log, 2026-11-12).

## [4.1.2]

### Fixed
- In-app update stalled silently after the download: the PackageInstaller
  status callback was sent as an action-only broadcast, which a manifest
  receiver without an intent-filter never receives, so the system install
  prompt never appeared. The callback intent is now component-explicit

## [4.1.1]

### Fixed
- In-app update could dead-end on the one-time "Install unknown apps"
  permission prompt on some devices (notably Samsung), where the system
  keeps reporting the permission as missing even after it was granted.
  The prompt is now advisory and shown at most once; afterwards the
  update proceeds and Android's installer makes the final call
- Update events (check result, permission state, download and installer
  status) are now written to the app log, so they appear in diagnostics
  bundles and failures are diagnosable

## [4.1.0]

### In-app updates
- The app now checks the latest GitHub release on start-up
- When a newer version exists, a dialog offers to download the APK and
  install it in place via Android's PackageInstaller — no browser, no
  manual download
- "Check for updates" button (shows the current version) for manual checks
- First use asks for Android's one-time "Install unknown apps" permission
  for FPN Tunnel, with a shortcut to the right settings page

## [4.0.0] - 2026-11-12

### Added

- **Shareable diagnostics:** a "Send diagnostics" button composes a
  sanitized bundle (app/Android/device info, connection state, tails of
  the service and engine logs) with emails, JWTs, session tokens and
  long hex strings redacted, and offers it through the system share
  sheet. If a connect attempt fails (30 s without a tunnel), the
  button lights up and asks for the report. Nothing is ever sent
  automatically — a VPN app must not phone home.
- **Self-healing tunnel:** a watchdog in the VPN service checks the
  engine and the TUN every 25 s and rebuilds whichever half died
  (in-place engine swap under a live TUN, full rebuild otherwise),
  giving up after 6 restarts.
- Session uptime ("up M:SS") on the status card.

### Changed

- The client now stands fully on its own: the sign-in WebChannel shim
  and FxA entrypoint carry the app's own names, the Mozilla root bundle
  is vendored in the repo (no build-time download), and the docs
  describe the engine as what it is — an independent implementation
  (protocol behaviour informed by the MIT-licensed foxhole project,
  credited in the README).
- Notification text no longer hardcodes an exit country.

## [3.2.0] - 2026-11-11

### Changed

- Full visual redesign: deep-navy gradient background, glassy gradient
  cards, a ring-style connect button with a soft state-coloured halo
  (blue when off, green when connected), cyan→violet accent bar and
  account pill, letter-spaced section labels, and no legacy title bar —
  the window now uses a matching dark status bar.

## [3.1.0] - 2026-11-11

### Added

- **Fastest-server selection:** on start and on every country change the
  engine probes all of the country's MASQUE servers in parallel (TCP
  connect time) and uses the fastest — previously the pick was random.
- **⚡ Auto mode:** a new "Auto (fastest)" location that probes the
  Iran-nearby set (DE/NL/AT/FR/BE/IT/DK/ES/GB/SE) and exits via the
  globally fastest server; the status API reports the effective country.
- **TLS connection pool:** up to 3 pre-handshaked upstream sockets are
  kept warm, so a new flow pays only the CONNECT round-trip.
- **Failure re-pick:** if dials keep failing, the engine re-probes and
  switches upstream (at most once per 30 s).
- Status API and UI show the active server and its measured RTT.

## [3.0.0] - 2026-11-11

### Added

- New UI: dark card layout, big round connect button (orange →
  green when connected), live status polling, exit IP + country shown
  through the tunnel itself, flag-prefixed country list, pass countdown.

## [2.0.0] - 2026-11-11

### Added

- Single-APK architecture: the proxy engine now runs **inside the app**
  (`FpnEngine.java`, a Java port of the foxhole core) — no Termux, no
  Node, no root required.
- In-app sign-in via Mozilla's own page in a WebView speaking WebChannel
  (the first-party mobile flow); one-time login, session kept on-device.
- In-engine upstream resolution: MASQUE hosts are resolved over
  DNS-over-HTTPS (8.8.8.8 / 1.1.1.1) with UDP-DNS fallback; non-public
  answers are rejected, and TLS connects by IP with SNI + hostname
  verification.
- Resilient upstream TLS validation: system trust store first, then a
  JCA PKIX validation anchored in the union of the system issuers and a
  bundled Mozilla root store (`cacert.pem`, downloaded at build time),
  with a Collection CertStore for cross-signed issuers.

### Changed

- The single APK is now the primary distribution; the Termux/Node
  engine (`engine/`) is kept as a legacy variant for rooted devices.

### Fixed

- Upstream TLS failures (`Trust anchor for certification path not
  found`) on devices whose system store cannot anchor the current
  GlobalSign ECC MASQUE chain.
- The Mozilla bundle parsing silently yielding zero roots on
  Conscrypt (`generateCertificates` over the multi-root PEM); the
  bundle is now parsed certificate block by block.

## [1.0.0] - 2026-11-11

### Added

- Termux engine (`engine/run-fpn.mjs`): Firefox Accounts auth (HAWK/onepw,
  HKDF-SHA256), Guardian proxy-pass minting, local SOCKS5 + HTTP proxy on
  `127.0.0.1:11080` forwarding through Mozilla MASQUE servers.
- Loopback control API on `127.0.0.1:11081` (`/status`, `/country`,
  `/countries`) with the country persisted in `country.txt`.
- Android tunnel app: `VpnService` + hev-socks5-tunnel, IPv4-only TUN,
  split tunneling via a configurable exclusion list, Connect/Disconnect UI.
- Location picker with 33 countries in the app; selection applied live
  to the engine.
- Session extraction from Firefox Android (`extract_session.py`, root)
  and a desktop-profile fallback; durable engine launch through Termux
  `RUN_COMMAND` (`launch_engine.sh`); `keepalive.sh` for Termux:Boot
  with about-daily session refresh.
- Prebuilt `FpnTunnel.apk` attached to the GitHub release.
- Persian step-by-step guide (`docs/guide-fa.md`).

### Known limitations

- Mozilla's proxies refuse raw-IP destinations and some ports
  (e.g. FCM 5228); some apps' push notifications can lag.
- One Android VPN slot: replaces any other VPN while connected.
