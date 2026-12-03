// FPN Tunnel — control-plane relay (Cloudflare Worker template).
//
// Shipped template for the relay the app can use when Mozilla's
// sign-in (FxA), Guardian, or the server list answer HTTP 451 — or
// cannot be reached — from the user's own network. The design follows
// the relay contract proven by two other open-source clients
// (arman-vpn-client's relay and FoxyVPN's relayer).
//
// What it does: the app may send THOSE control-plane requests only
// through this relay:
//   GET/POST  https://<your-worker>.workers.dev/?secret=<redacted>&url=<target>
// The relay replays the same method, headers and body to the target and
// returns its response. VPN tunnel traffic NEVER crosses the relay.
//
// Deploy: Cloudflare dashboard > Workers & Pages > Create > Worker, paste
// this file, set SECRET below (or bind a Worker secret named SECRET),
// Deploy. Then put the full URL — including ?secret=… — in the app:
// Settings > Relay — only if Mozilla is blocked. Full guide: README.md
// in this folder (راهنمای فارسی: README-fa.md).
//
// The secret is mandatory: sign-in material and account tokens cross the
// relay, so a relay without a secret relays nothing.

// A secret only your app knows. Required — leave empty and the relay
// refuses every request.
const SECRET = "";

export default {
  async fetch(request, env = {}) {
    const here = new URL(request.url);
    const secret = env.SECRET || SECRET;
    const probe = here.searchParams.get("health") === "1";
    const hasTarget = here.searchParams.has("url");

    if (!secret) return fail(503, "no secret is set in the relay");
    if (here.searchParams.get("secret") !== secret) {
      return fail(403, "wrong secret");
    }
    if (probe) {
      if (request.method !== "GET") return fail(405, "health requires GET");
      return health();
    }
    if (!hasTarget) return health(); // bare authenticated URL = liveness

    let target;
    try {
      target = new URL(here.searchParams.get("url") || "");
    } catch {
      return fail(400, "url must be an https URL");
    }
    if (target.protocol !== "https:") return fail(400, "url must be an https URL");
    if (target.username || target.password || target.hash ||
        (target.port && target.port !== "443")) {
      return fail(400, "target must not contain credentials, a fragment or a non-HTTPS port");
    }
    if (!isAllowedHost(target.hostname)) {
      return fail(403, "host not allowed: " + target.hostname);
    }

    const headers = new Headers();
    for (const [name, value] of request.headers) {
      const lower = name.toLowerCase();
      if (DROP_REQUEST_HEADERS.has(lower) || lower.startsWith("cf-")) continue;
      headers.set(name, value);
    }
    headers.set("Host", target.host);

    const hasBody = request.method !== "GET" && request.method !== "HEAD";
    const body = hasBody ? await request.arrayBuffer() : undefined;

    let upstream;
    try {
      // Redirects go back to the client, which follows them through the
      // relay (the FxA OAuth flow depends on this).
      upstream = await fetch(target, {
        method: request.method, headers, body, redirect: "manual",
      });
    } catch {
      return fail(502, "upstream request failed");
    }

    const responseHeaders = new Headers(upstream.headers);
    responseHeaders.delete("content-encoding");
    responseHeaders.delete("content-length");
    // Bind cookies to the relay host so the client's jar accepts them
    // (FoxyVPN's relayer does the same).
    if (typeof responseHeaders.getSetCookie === "function") {
      const cookies = responseHeaders.getSetCookie();
      if (cookies.length > 0) {
        responseHeaders.delete("set-cookie");
        for (const c of cookies) {
          responseHeaders.append("set-cookie",
            c.replace(/;\s*domain=[^;]+/gi, ""));
        }
      }
    }
    // Proof the response really crossed this relay (a Cloudflare edge
    // error generated before the Worker runs cannot carry it). The client
    // refuses relayed responses without it.
    responseHeaders.set("X-Fpn-Relay", "1");

    const nullBody = [101, 204, 205, 304].includes(upstream.status);
    return new Response(nullBody ? null : upstream.body, {
      status: upstream.status,
      statusText: upstream.statusText,
      headers: responseHeaders,
    });
  },
};

// Only Mozilla's control plane is relayed — the relay must never become
// an open proxy. Subdomains of these three roots cover every endpoint
// the app uses: vpn.mozilla.org (Guardian), api.accounts.firefox.com and
// oauth.accounts.firefox.com (FxA), accounts.firefox.com (OAuth pages),
// firefox.settings.services.mozilla.com (server list).
const ALLOWED_ROOTS = ["mozilla.org", "mozilla.com", "firefox.com"];

function isAllowedHost(hostname) {
  const host = hostname.toLowerCase();
  return ALLOWED_ROOTS.some(
    (root) => host === root || host.endsWith("." + root));
}

// Headers that describe this hop, not the request (both reference
// implementations strip the same set).
const DROP_REQUEST_HEADERS = new Set([
  "host", "connection", "content-length", "keep-alive",
  "proxy-authenticate", "proxy-authorization", "te", "trailer",
  "transfer-encoding", "upgrade", "via", "forwarded",
  "x-forwarded-for", "x-forwarded-proto", "x-forwarded-host",
  "x-forwarded-client-cert", "x-real-ip", "true-client-ip",
]);

function health() {
  return new Response(
    JSON.stringify({ relay: "fpn-tunnel", version: 1, ready: true }),
    { status: 200, headers: {
      "Content-Type": "application/json", "Cache-Control": "no-store" } });
}

function fail(status, why) {
  return new Response(why, { status, headers: {
    "X-Relay-Error": why, "Content-Type": "text/plain" } });
}
