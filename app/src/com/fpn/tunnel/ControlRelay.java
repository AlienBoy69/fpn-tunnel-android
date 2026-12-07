package com.fpn.tunnel;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.net.URL;
import java.net.URLEncoder;
import java.util.Map;

import javax.net.ssl.SSLSocketFactory;

/**
 * Research N18 — control-plane relay fallback.
 *
 * When Mozilla's edge answers HTTP 451 to the user's own IP (a
 * region block), every retry that still originates from that IP
 * fails the same way — including the N12 sibling-host retry and the
 * doubled Guardian path. A relay changes the ORIGIN of the request.
 * Only control-plane requests (FxA sign-in, the Guardian pass, the
 * server list) may cross it; tunnel traffic never does.
 *
 * The relay is a small script the user deploys themselves (see
 * docs/relay/): a single URL carrying a mandatory secret, e.g.
 * https://&lt;worker&gt;.workers.dev/?secret=… — requests are
 * replayed to it as &lt;relay&gt;?secret=…&amp;url=&lt;target&gt;,
 * and an answer counts as a rescue only when it provably crossed
 * the relay: it must carry the {@code X-Fpn-Relay: 1} marker and no
 * {@code X-Relay-Error} header (an edge error generated before the
 * relay script ran — an exhausted quota page, say — carries
 * neither, and must never be mistaken for a Mozilla answer).
 *
 * The relay reads control-plane plaintext, including the
 * password-equivalent FxA authPW — that is why the secret is
 * mandatory, why v1 accepts only relays the user supplies, and why
 * the settings screen warns about it. The full URL (and with it the
 * secret) is NEVER logged; only the relay's host may appear in logs.
 *
 * Callers: FpnEngine.httpTransport (451 leg), FpnEngine's pass
 * fetch (Guardian transport-failure leg) and FxaLogin.request
 * (post-sibling 451 leg). Exactly one relay attempt per logical
 * request; a relay failure never masks the original error.
 */
public final class ControlRelay {
    public static final String PREF_URL = "relay_url";
    public static final String PREF_ENABLED = "relay_enabled";

    private static volatile Context appCtx;

    private ControlRelay() {}

    /** Bind the application context (called from FpnApp.onCreate)
     *  so the engine and the sign-in flow — which hold no Context —
     *  can read the relay setting. */
    public static void bind(Context ctx) {
        if (ctx != null) appCtx = ctx.getApplicationContext();
    }

    private static SharedPreferences prefs() {
        Context c = appCtx;
        return c == null ? null
                : c.getSharedPreferences("fpn", Context.MODE_PRIVATE);
    }

    static boolean isUsableUrl(String u) {
        if (u == null) return false;
        u = u.trim();
        if (u.isEmpty()) return false;
        try {
            URL url = new URL(u);
            return "https".equals(url.getProtocol())
                    && url.getHost() != null && !url.getHost().isEmpty();
        } catch (Exception e) {
            return false;
        }
    }

    private static String storedUrl() {
        SharedPreferences p = prefs();
        if (p == null || !p.getBoolean(PREF_ENABLED, false)) return null;
        String u = p.getString(PREF_URL, "");
        return isUsableUrl(u) ? u.trim() : null;
    }

    /** A relay is set up: enabled AND a syntactically usable URL. */
    public static boolean configured() {
        return storedUrl() != null;
    }

    /** The configured relay's host — the only part of the relay URL
     *  that may ever be written to a log. */
    public static String relayHost() {
        String u = storedUrl();
        if (u == null) return "(no relay)";
        try { return new URL(u).getHost(); }
        catch (Exception e) { return "(bad relay url)"; }
    }

    /** Research S9: shared relay endpoints carried by the signed
     *  remote config, validated to the same bar as a user-supplied
     *  URL. v1 SHIPS AN EMPTY LIST and relayed() does not consult
     *  this yet: putting pooled credentials into traffic stays
     *  gated on the N18 shared-pool bar (health-probe before
     *  credentials, per-build authorization). The channel can
     *  already carry the list; activation is a later, separate
     *  decision. */
    public static java.util.List<String> sharedEndpoints() {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (String u : RemoteConfig.relayEndpoints())
            if (isUsableUrl(u)) out.add(u.trim());
        return out;
    }

    private static String withParam(String base, String param) {
        return base + (base.contains("?") ? "&" : "?") + param;
    }

    /** An answer provably crossed the relay (see class doc). */
    static boolean isRelayedAnswer(FpnNet.Resp r) {
        if (r == null) return false;
        if (r.headers.get("X-Relay-Error") != null) return false;
        String marker = r.headers.get("X-Fpn-Relay");
        return marker != null && marker.trim().equals("1");
    }

    /**
     * One relayed replay of a control-plane request through the
     * configured relay. Returns the response only when it provably
     * crossed the relay; every other outcome — no relay configured,
     * relay refused, relay unreachable, answer unmarked — is null,
     * so the caller keeps its original result or error untouched.
     */
    public static FpnNet.Resp relayed(SSLSocketFactory factory, File logFile,
                                      String method, String targetUrl,
                                      Map<String, String> headers, byte[] body) {
        String base = storedUrl();
        if (base == null) return null;
        try {
            String u = withParam(base,
                    "url=" + URLEncoder.encode(targetUrl, "UTF-8"));
            FpnNet.Resp r = FpnNet.request(factory, logFile, method, u, headers, body);
            return isRelayedAnswer(r) ? r : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** Staged health outcomes for the settings tester and the
     *  Doctor's E10 relay check. */
    public enum Health { READY, INVALID_URL, UNREACHABLE, REFUSED, BAD_ANSWER }

    /**
     * Probe a relay URL against the relay contract's health call
     * ({@code ?health=1}, answered by the relay script itself — no
     * Mozilla request is made). A wrong secret is REFUSED, a relay
     * that answers something else entirely is BAD_ANSWER.
     */
    public static Health probeHealth(SSLSocketFactory factory, File logFile,
                                     String relayUrl) {
        if (!isUsableUrl(relayUrl)) return Health.INVALID_URL;
        try {
            String u = withParam(relayUrl.trim(), "health=1");
            FpnNet.Resp r = FpnNet.request(factory, logFile, "GET", u, null, null);
            if (r.headers.get("X-Relay-Error") != null || r.status == 403)
                return Health.REFUSED;
            if (r.status == 200 && r.body != null
                    && r.body.replace(" ", "").contains("\"ready\":true"))
                return Health.READY;
            return Health.BAD_ANSWER;
        } catch (Exception e) {
            return Health.UNREACHABLE;
        }
    }

    /** Probe the relay from the settings (INVALID_URL when unset). */
    public static Health probeConfigured(SSLSocketFactory factory, File logFile) {
        String u = storedUrl();
        if (u == null) return Health.INVALID_URL;
        return probeHealth(factory, logFile, u);
    }
}
