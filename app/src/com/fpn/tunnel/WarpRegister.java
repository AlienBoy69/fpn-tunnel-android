package com.fpn.tunnel;

import android.content.Context;
import android.os.Build;
import android.util.Base64;

import com.wireguard.crypto.KeyPair;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Guest mode's anonymous Cloudflare WARP registration (N19).
 *
 * One POST to the consumer WARP API with a fresh X25519 keypair and NO
 * identity of any kind — the exact shape proven in the 2026-12-08 lab
 * (fpn-research/lab/guest-mode-warp.md, mirroring Aether's account.rs):
 * no email, no FxA, no device identifiers; the "serial_number" is random
 * hex generated per registration, the model string is the generic device
 * model every app can read. The returned free account + our private key
 * are persisted in the app-private files dir (fpn_warp.json, same
 * tmp+rename care as the pass cache) and never leave the device.
 *
 * HTTP goes through FpnNet (pinned public DNS resolution + raw TLS), the
 * same transport the Guardian calls use, so registration works on networks
 * where plain DNS is poisoned. Host order and fallbacks ride the S9
 * signed remote config (RemoteConfig.guestRegHosts).
 */
public final class WarpRegister {

    public static final class Account {
        public String privateKeyB64;
        public String publicKeyB64;
        public String deviceId;
        public String token;
        public String peerKeyB64;
        public String endpointHost;   // as issued (may carry ":port")
        public String addrV4;
        public String addrV6;
        public String clientId;
    }

    private static final String API_VERSION = "v0a4471";
    private static final String UA = "WARP for Android";
    private static final String CF_CLIENT_VERSION = "a-6.35-4471";

    private WarpRegister() {}

    private static File file(Context ctx) {
        return new File(ctx.getFilesDir(), "fpn_warp.json");
    }

    public static Account load(Context ctx) {
        try {
            File f = file(ctx);
            if (!f.exists()) return null;
            byte[] b = new byte[(int) f.length()];
            try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                int off = 0;
                while (off < b.length) {
                    int n = in.read(b, off, b.length - off);
                    if (n < 0) break;
                    off += n;
                }
            }
            JSONObject o = new JSONObject(new String(b, StandardCharsets.UTF_8));
            Account a = new Account();
            a.privateKeyB64 = o.getString("privateKey");
            a.publicKeyB64 = o.optString("publicKey", "");
            a.deviceId = o.getString("deviceId");
            a.token = o.optString("token", "");
            a.peerKeyB64 = o.getString("peerKey");
            a.endpointHost = o.getString("endpointHost");
            a.addrV4 = o.getString("addrV4");
            a.addrV6 = o.optString("addrV6", "");
            a.clientId = o.optString("clientId", "");
            if (a.privateKeyB64.isEmpty() || a.peerKeyB64.isEmpty() || a.addrV4.isEmpty()) return null;
            return a;
        } catch (Exception e) {
            return null;
        }
    }

    private static void save(Context ctx, Account a) throws Exception {
        JSONObject o = new JSONObject();
        o.put("v", 1);
        o.put("privateKey", a.privateKeyB64);
        o.put("publicKey", a.publicKeyB64);
        o.put("deviceId", a.deviceId);
        o.put("token", a.token);
        o.put("peerKey", a.peerKeyB64);
        o.put("endpointHost", a.endpointHost);
        o.put("addrV4", a.addrV4);
        o.put("addrV6", a.addrV6);
        o.put("clientId", a.clientId);
        o.put("ts", System.currentTimeMillis());
        File tmp = new File(ctx.getFilesDir(), "fpn_warp.json.tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(o.toString().getBytes(StandardCharsets.UTF_8));
        }
        if (!tmp.renameTo(file(ctx))) throw new Exception("warp save rename failed");
    }

    /** Forget the guest WARP identity; the next guest connect re-registers. */
    public static void reset(Context ctx) {
        try { file(ctx).delete(); } catch (Exception ignored) {}
    }

    /** Load the persisted account, registering a fresh one if none exists. */
    public static Account ensure(Context ctx) throws Exception {
        Account a = load(ctx);
        if (a != null) return a;
        a = register(ctx);
        save(ctx, a);
        return a;
    }

    private static String randomHex(int bytes) {
        byte[] b = new byte[bytes];
        new SecureRandom().nextBytes(b);
        StringBuilder sb = new StringBuilder(bytes * 2);
        for (byte x : b) sb.append(String.format("%02x", x & 0xff));
        return sb.toString();
    }

    private static Account register(Context ctx) throws Exception {
        KeyPair kp = new KeyPair();
        String pubB64 = kp.getPublicKey().toBase64();
        String privB64 = kp.getPrivateKey().toBase64();

        JSONObject body = new JSONObject();
        body.put("key", pubB64);
        body.put("install_id", "");
        body.put("fcm_token", "");
        body.put("tos", new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US)
                .format(new Date()));
        body.put("model", Build.MODEL == null ? "" : Build.MODEL);
        body.put("serial_number", randomHex(8));
        body.put("os_version", "");
        body.put("key_type", "curve25519");
        body.put("tunnel_type", "wireguard");
        body.put("locale", Locale.getDefault().toString());
        byte[] bodyBytes = body.toString().getBytes(StandardCharsets.UTF_8);

        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/json; charset=UTF-8");
        headers.put("User-Agent", UA);
        headers.put("CF-Client-Version", CF_CLIENT_VERSION);
        headers.put("Accept", "application/json");

        List<String> hosts = RemoteConfig.guestRegHosts();
        Exception last = null;
        for (String host : hosts) {
            try {
                String url = "https://" + host + "/" + API_VERSION + "/reg";
                FpnNet.Resp r = FpnNet.request(null, null, "POST", url, headers, bodyBytes);
                if (r.status != 200) throw new Exception("reg HTTP " + r.status + " via " + host);
                JSONObject root = new JSONObject(r.body);
                JSONObject cfg = root.getJSONObject("config");
                JSONObject addrs = cfg.getJSONObject("interface").getJSONObject("addresses");
                JSONObject peer = cfg.getJSONArray("peers").getJSONObject(0);
                JSONObject ep = peer.getJSONObject("endpoint");
                Account a = new Account();
                a.privateKeyB64 = privB64;
                a.publicKeyB64 = pubB64;
                a.deviceId = root.getString("id");
                a.token = root.optString("token", "");
                a.peerKeyB64 = peer.getString("public_key");
                a.endpointHost = ep.optString("host", RemoteConfig.guestWgHost());
                a.addrV4 = addrs.getString("v4");
                a.addrV6 = addrs.optString("v6", "");
                a.clientId = cfg.optString("client_id", "");
                enableWarp(hosts, a);
                return a;
            } catch (Exception e) {
                last = e;
            }
        }
        throw last != null ? last : new Exception("warp registration failed");
    }

    /**
     * PATCH warp_enabled=true against the account. Best-effort: the lab
     * showed the issued config is usable exactly as returned, and the
     * fallback host refuses this call with 403 — a failure here must not
     * fail the registration.
     */
    private static void enableWarp(List<String> hosts, Account a) {
        if (a.token == null || a.token.isEmpty()) return;
        try {
            byte[] body = "{\"warp_enabled\":true}".getBytes(StandardCharsets.UTF_8);
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("Content-Type", "application/json; charset=UTF-8");
            headers.put("User-Agent", UA);
            headers.put("CF-Client-Version", CF_CLIENT_VERSION);
            headers.put("Accept", "application/json");
            headers.put("Authorization", "Bearer " + a.token);
            for (String host : hosts) {
                try {
                    String url = "https://" + host + "/" + API_VERSION + "/reg/" + a.deviceId;
                    FpnNet.Resp r = FpnNet.request(null, null, "PATCH", url, headers, body);
                    if (r.status >= 200 && r.status < 300) return;
                } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
    }

    /** Bare endpoint host (no port) for the WireGuard config. */
    public static String bareHost(String endpointHost) {
        if (endpointHost == null || endpointHost.isEmpty()) return RemoteConfig.guestWgHost();
        String h = endpointHost;
        if (!h.startsWith("[")) {
            int colon = h.lastIndexOf(':');
            if (colon > 0) h = h.substring(0, colon);
        }
        return h;
    }

    static String b64(byte[] b) {
        return Base64.encodeToString(b, Base64.NO_WRAP);
    }
}
