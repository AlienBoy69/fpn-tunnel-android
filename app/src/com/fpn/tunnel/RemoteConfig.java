package com.fpn.tunnel;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Research S9 — the signed remote-config channel.
 *
 * Three queued features need updatable DATA, not new code: the
 * N17 Iranian-app bypass list, the N18 shared relay endpoints and
 * the N16 gateway scan range. This channel delivers them as one
 * small JSON file served from the app's own GitHub repo, mirrored
 * by GitHub Raw and jsDelivr (proven byte-identical, ~0.5 s, with
 * working ETags — lab/s9-remote-config.md). The mirrors are
 * UNTRUSTED transport: every applied config is verified against
 * the Ed25519 signature published next to it, with the public key
 * bundled in the APK (Ed25519Verify). Unsigned or badly signed
 * content is refused — the channel fails closed, always.
 *
 * Protocol (spec a–f):
 *  (a) discovery fetch from GitHub Raw first, jsDelivr on failure,
 *      each with If-None-Match from that mirror's cached ETag
 *      (304 = no news, no bytes, no parse);
 *  (b) the last-good config lives on disk (fpn_config.json, the
 *      fpn_dns.json / fpn_pass.json pattern) and is the fallback
 *      for every read; a fetch runs only on a background thread
 *      and NEVER blocks or delays a connect;
 *  (c) the config carries an integer version; only a strictly
 *      higher version is ever applied — no downgrades;
 *  (d) discovery reads @main, but a newer version is APPLIED only
 *      from a pinned re-fetch at the exact commit SHA (jsDelivr's
 *      @main cache can lag up to 12 h; a poisoned or stale mirror
 *      must not be able to present wrong bytes as the new config);
 *  (e) the pinned bytes must carry a valid Ed25519 signature from
 *      config.json.sig at the same pinned ref;
 *  (f) v1 payloads: bypassApps (N17), relays (N18 — ships EMPTY,
 *      user-supplied relays only), scanRange (N16), failoverCodes.
 *      An absent or empty section changes nothing.
 *
 * Consumers: SplitTunnel (bypass defaults are delta-seeded into
 * the user's own set — only additions, only packages that newly
 * appear in the remote list, so a package the user unchecks is
 * never silently re-checked), ControlRelay.sharedEndpoints
 * (parsed and ready; activation stays gated on the N18
 * shared-pool bar), the engine's failover decision
 * (failoverApplies) and scanRange() for the future N16 scanner.
 */
public final class RemoteConfig {
    private RemoteConfig() {}

    private static final String REPO = "AlienBoy69/fpn-tunnel-android";
    private static final String CONFIG_PATH = "config/config.json";
    private static final String RAW_MAIN =
            "https://raw.githubusercontent.com/" + REPO + "/main/" + CONFIG_PATH;
    private static final String CDN_MAIN =
            "https://cdn.jsdelivr.net/gh/" + REPO + "@main/" + CONFIG_PATH;
    private static final String COMMITS_API =
            "https://api.github.com/repos/" + REPO
                    + "/commits?path=" + CONFIG_PATH + "&per_page=1";
    /** Ed25519 public key for config signatures (the private half
     *  is never in the repo or the APK). */
    private static final String PUBKEY_B64 =
            "KWaDIW53JeVLazGK6bWB+aWC74n12aZ7/SG+Uj6rF8U=";

    static final String PREF_VERSION = "remoteConfigVersion";
    private static final String PREF_ETAG_RAW = "remoteConfigEtagRaw";
    private static final String PREF_ETAG_CDN = "remoteConfigEtagCdn";
    private static final String PREF_BYPASS_APPLIED = "remoteBypassApplied";
    private static final String FILE_NAME = "fpn_config.json";

    public static final String DEFAULT_SCAN_RANGE = "23.235.42.0/24";

    private static volatile Context appCtx;
    private static volatile JSONObject cached;   // parsed last-good config
    private static volatile boolean cacheLoaded;
    private static final AtomicBoolean REFRESH_ON = new AtomicBoolean(false);
    /** Discovery checks are cheap (usually a 304); six hours keeps
     *  a config change same-day without polling storms (W8). */
    private static final long REFRESH_INTERVAL_MS = 6 * 60 * 60 * 1000L;

    /** Bind the application context (FpnApp.onCreate), like
     *  ControlRelay — the consumers hold no Context of their own. */
    public static void bind(Context ctx) {
        if (ctx != null) appCtx = ctx.getApplicationContext();
    }

    private static SharedPreferences prefs() {
        Context c = appCtx;
        return c == null ? null
                : c.getSharedPreferences("fpn", Context.MODE_PRIVATE);
    }

    // ── background refresher ─────────────────────────────────────

    /** Start the refresh loop (idempotent): first check ~30 s
     *  after process start, then every REFRESH_INTERVAL_MS. The
     *  loop is best-effort — every failure keeps the last-good
     *  config and is retried next cycle. */
    public static void startRefresher() {
        if (!REFRESH_ON.compareAndSet(false, true)) return;
        Thread t = new Thread(() -> {
            try { Thread.sleep(30_000); }
            catch (InterruptedException e) { return; }
            while (true) {
                try { refreshOnce(); } catch (Throwable ignored) { }
                try { Thread.sleep(REFRESH_INTERVAL_MS); }
                catch (InterruptedException e) { return; }
            }
        }, "fpn-config-refresh");
        t.setDaemon(true);
        t.start();
    }

    /** One discovery → pin → verify → apply cycle. Package-visible
     *  for off-device tests. Never throws. */
    static void refreshOnce() {
        if (appCtx == null) return;
        int discovered = discoverVersion();
        if (discovered <= appliedVersion()) return;
        String sha = fetchHeadSha();
        if (sha == null) return;
        String body = fetchText(rawAt(sha), null);
        if (body == null) body = fetchText(cdnAt(sha), null);
        if (body == null) return;
        String sigB64 = fetchText(rawAt(sha) + ".sig", null);
        if (sigB64 == null) sigB64 = fetchText(cdnAt(sha) + ".sig", null);
        if (sigB64 == null) return;
        byte[] sig;
        try { sig = Base64.decode(sigB64.trim(), Base64.DEFAULT); }
        catch (Exception e) { return; }
        byte[] pub;
        try { pub = Base64.decode(PUBKEY_B64, Base64.DEFAULT); }
        catch (Exception e) { return; }
        // The config file is pure ASCII by construction, so the
        // UTF-8 re-encode of the decoded body is byte-exact.
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        if (!Ed25519Verify.verify(pub, bytes, sig)) return;
        int v;
        try { v = new JSONObject(body).getInt("version"); }
        catch (Exception e) { return; }
        if (v != discovered || v <= appliedVersion()) return;
        apply(body, v);
    }

    /** Discovery: the version visible at @main, or -1 for "no
     *  news" (304, transport failure, unparsable). Raw first,
     *  jsDelivr on failure; each mirror's ETag is cached apart —
     *  they are different validators for different caches. */
    private static int discoverVersion() {
        SharedPreferences p = prefs();
        if (p == null) return -1;
        int v = discoverFrom(RAW_MAIN, p.getString(PREF_ETAG_RAW, null),
                PREF_ETAG_RAW);
        if (v != -2) return v;   // answered (200 or 304): authoritative
        v = discoverFrom(CDN_MAIN, p.getString(PREF_ETAG_CDN, null),
                PREF_ETAG_CDN);
        return v == -2 ? -1 : v;
    }

    /** @return the version at the mirror, -1 on 304, -2 on
     *  transport failure (the caller may try the other mirror). */
    private static int discoverFrom(String url, String etag, String etagKey) {
        FpnNet.Resp r;
        try {
            java.util.Map<String, String> h = new java.util.HashMap<>();
            if (etag != null) h.put("If-None-Match", etag);
            r = FpnNet.request(null, null, "GET", url, h, null);
        } catch (Exception e) {
            return -2;
        }
        if (r.status == 304) return -1;
        if (r.status != 200) return -2;
        SharedPreferences p = prefs();
        String newEtag = r.headers.get("ETag");
        if (p != null && newEtag != null)
            p.edit().putString(etagKey, newEtag).apply();
        try { return new JSONObject(r.body).getInt("version"); }
        catch (Exception e) { return -1; }
    }

    /** The newest commit touching the config file — the pin for
     *  the re-fetch. First "sha" in the commits response is the
     *  commit's own. */
    private static String fetchHeadSha() {
        String body = fetchText(COMMITS_API, null);
        if (body == null) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\"sha\"\\s*:\\s*\"([0-9a-f]{40})\"").matcher(body);
        return m.find() ? m.group(1) : null;
    }

    private static String rawAt(String ref) {
        return "https://raw.githubusercontent.com/" + REPO + "/" + ref
                + "/" + CONFIG_PATH;
    }

    private static String cdnAt(String ref) {
        return "https://cdn.jsdelivr.net/gh/" + REPO + "@" + ref
                + "/" + CONFIG_PATH;
    }

    /** Plain GET through FpnNet (DoH-resolved raw TLS — the same
     *  poison-proof path as the Mozilla control plane). Returns
     *  the body on HTTP 200, else null. etagKey is unused today;
     *  pinned fetches are immutable and need no validator. */
    private static String fetchText(String url, String etagKey) {
        try {
            FpnNet.Resp r = FpnNet.request(null, null, "GET", url, null, null);
            return r.status == 200 ? r.body : null;
        } catch (Exception e) {
            return null;
        }
    }

    // ── apply + storage ──────────────────────────────────────────

    private static void apply(String body, int version) {
        Context c = appCtx;
        if (c == null) return;
        try {
            File f = new File(c.getFilesDir(), FILE_NAME);
            File tmp = new File(c.getFilesDir(), FILE_NAME + ".tmp");
            FileOutputStream fos = new FileOutputStream(tmp);
            fos.write(body.getBytes(StandardCharsets.UTF_8));
            fos.close();
            if (!tmp.renameTo(f)) {
                try { f.delete(); } catch (Exception ignored) { }
                tmp.renameTo(f);
            }
        } catch (Exception e) {
            return;   // keep last-good; consumers keep reading it
        }
        JSONObject parsed;
        try { parsed = new JSONObject(body); }
        catch (Exception e) { return; }
        SharedPreferences p = prefs();
        if (p != null) p.edit().putInt(PREF_VERSION, version).apply();
        cached = parsed;
        cacheLoaded = true;
        seedBypassDefaults(c, parsed);
    }

    /** N17 consumer: seed the packages that NEWLY appear in the
     *  remote bypass list into the user's own exclusion set. Only
     *  additions, computed against the previously applied remote
     *  list — a package the user later unchecks stays unchecked
     *  unless it disappears from the remote list and returns. */
    private static void seedBypassDefaults(Context c, JSONObject cfg) {
        SharedPreferences p = prefs();
        if (p == null) return;
        Set<String> now = stringSet(cfg.optJSONArray("bypassApps"));
        Set<String> prev = p.getStringSet(PREF_BYPASS_APPLIED, null);
        Set<String> delta = new HashSet<>(now);
        if (prev != null) delta.removeAll(prev);
        if (!delta.isEmpty()) SplitTunnel.addUserExcluded(c, delta);
        p.edit().putStringSet(PREF_BYPASS_APPLIED, now).apply();
    }

    private static JSONObject load() {
        if (cacheLoaded) return cached;
        cacheLoaded = true;
        Context c = appCtx;
        if (c == null) return null;
        try {
            File f = new File(c.getFilesDir(), FILE_NAME);
            if (!f.exists()) return null;
            FileInputStream in = new FileInputStream(f);
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) bos.write(buf, 0, n);
            in.close();
            cached = new JSONObject(new String(
                    bos.toByteArray(), StandardCharsets.UTF_8));
        } catch (Exception ignored) {
            cached = null;
        }
        return cached;
    }

    private static Set<String> stringSet(JSONArray arr) {
        Set<String> out = new HashSet<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            String s = arr.optString(i, "").trim();
            if (!s.isEmpty()) out.add(s);
        }
        return out;
    }

    // ── consumers ────────────────────────────────────────────────

    /** The applied config version (0 = none ever applied). */
    public static int appliedVersion() {
        SharedPreferences p = prefs();
        return p == null ? 0 : p.getInt(PREF_VERSION, 0);
    }

    /** N17: the remote bypass defaults (empty when no config). */
    public static Set<String> bypassDefaults() {
        JSONObject cfg = load();
        return cfg == null ? new HashSet<>()
                : stringSet(cfg.optJSONArray("bypassApps"));
    }

    /** N18: shared relay endpoints from the config. v1 ships an
     *  empty list; the values are parsed and validated by
     *  ControlRelay.sharedEndpoints but not yet used for traffic. */
    public static List<String> relayEndpoints() {
        List<String> out = new ArrayList<>();
        JSONObject cfg = load();
        if (cfg == null) return out;
        JSONArray arr = cfg.optJSONArray("relays");
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            String s = arr.optString(i, "").trim();
            if (!s.isEmpty()) out.add(s);
        }
        return out;
    }

    /** N16: the gateway scan range the future edge scanner will
     *  walk; the bundled default until a config says otherwise. */
    public static String scanRange() {
        JSONObject cfg = load();
        if (cfg == null) return DEFAULT_SCAN_RANGE;
        String s = cfg.optString("scanRange", "").trim();
        return s.isEmpty() ? DEFAULT_SCAN_RANGE : s;
    }

    /** Failover decision shared by the engine: HTTP 451 always
     *  qualifies (the N12/N18 region-block floor — a config can
     *  never un-teach it); the config's failoverCodes (default
     *  406 + 451, FoxyConfig's pair) add any further codes. */
    public static boolean failoverApplies(int status) {
        if (status == 451) return true;
        JSONObject cfg = load();
        if (cfg == null) return status == 406;
        JSONArray arr = cfg.optJSONArray("failoverCodes");
        if (arr == null) return status == 406;
        for (int i = 0; i < arr.length(); i++)
            if (arr.optInt(i, -1) == status) return true;
        return false;
    }

    // ── guest mode (N19, config v2) ──────────────────────────────
    // The guest section is optional: with no config (or a v1 config)
    // the bundled defaults below apply, which are exactly the values
    // the 2026-12-08 lab proved. Rotation = sign a new config.

    public static final List<String> DEFAULT_REG_HOSTS =
            Arrays.asList("api.devices.cloudflare.com", "api.cloudflareclient.com");
    public static final String DEFAULT_WG_HOST = "engage.cloudflareclient.com";
    public static final int DEFAULT_WG_PORT = 2408;
    public static final String DEFAULT_MASQUE_HOST = "consumer-masque.cloudflareclient.com";

    private static JSONObject guestSection() {
        JSONObject cfg = load();
        return cfg == null ? null : cfg.optJSONObject("guest");
    }

    /** WARP registration hosts, primary first. */
    public static List<String> guestRegHosts() {
        JSONObject g = guestSection();
        if (g == null) return DEFAULT_REG_HOSTS;
        JSONArray arr = g.optJSONArray("regHosts");
        if (arr == null || arr.length() == 0) return DEFAULT_REG_HOSTS;
        List<String> out = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            String s = arr.optString(i, "").trim();
            if (!s.isEmpty()) out.add(s);
        }
        return out.isEmpty() ? DEFAULT_REG_HOSTS : out;
    }

    /** WARP WireGuard endpoint host. */
    public static String guestWgHost() {
        JSONObject g = guestSection();
        if (g == null) return DEFAULT_WG_HOST;
        String s = g.optString("wgHost", "").trim();
        return s.isEmpty() ? DEFAULT_WG_HOST : s;
    }

    /** WARP WireGuard endpoint port (first of the config's list). */
    public static int guestWgPort() {
        JSONObject g = guestSection();
        if (g == null) return DEFAULT_WG_PORT;
        JSONArray arr = g.optJSONArray("wgPorts");
        if (arr == null || arr.length() == 0) return DEFAULT_WG_PORT;
        int p = arr.optInt(0, DEFAULT_WG_PORT);
        return (p > 0 && p < 65536) ? p : DEFAULT_WG_PORT;
    }

    /** MASQUE gateway host (informational — Aether keeps its own
     *  provisioned gateway list; this documents the expected host and
     *  reserves the rotation point). */
    public static String guestMasqueHost() {
        JSONObject g = guestSection();
        if (g == null) return DEFAULT_MASQUE_HOST;
        String s = g.optString("masqueHost", "").trim();
        return s.isEmpty() ? DEFAULT_MASQUE_HOST : s;
    }
}
