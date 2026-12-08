package com.fpn.tunnel;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

/**
 * Guest mode (N19): the connection-mode switch and its persisted state.
 *
 * connMode pref: "mozilla" (default — the signed-in Firefox/Mozilla
 * profile, unchanged) or "guest" (anonymous Cloudflare WARP, no account).
 * Guest state lives entirely outside FpnSession: the FxA multi-account
 * store is never read or written by the guest paths, and the guest WARP
 * identity lives in WarpRegister's own file. Guest connect never touches
 * the Guardian/FxA code paths — FpnVpnService branches on isGuest()
 * before any engine work.
 *
 * guestTransport pref: which guest transport last reached ON —
 * "masque" (v2, preferred) or "wireguard" (v1 fallback) — surfaced in
 * the UI so the automatic choice stays visible.
 *
 * Both guest transports are supervised by FpnVpnService (single owner of
 * the shared UI state): MASQUE runs as its hev TUN + the Aether child
 * process; WireGuard runs as GoBackend's own TUN while the service keeps
 * the foreground notification and watchdog.
 */
public final class GuestMode {

    private static final String PREFS = "fpn_prefs";

    private GuestMode() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isGuest(Context ctx) {
        return "guest".equals(prefs(ctx).getString("connMode", "mozilla"));
    }

    public static void setGuest(Context ctx) {
        prefs(ctx).edit().putString("connMode", "guest").apply();
    }

    public static void setMozilla(Context ctx) {
        prefs(ctx).edit().putString("connMode", "mozilla").apply();
    }

    public static String transport(Context ctx) {
        return prefs(ctx).getString("guestTransport", "");
    }

    public static void setTransport(Context ctx, String t) {
        prefs(ctx).edit().putString("guestTransport", t).apply();
    }

    /** Start the (mode-branching) VPN service. Caller has already handled
     *  VpnService.prepare() consent. */
    public static void connect(Context ctx) {
        Intent i = new Intent(ctx, FpnVpnService.class);
        if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i);
        else ctx.startService(i);
    }

    /** Tear down whichever transport is active. */
    public static void disconnect(Context ctx) {
        try {
            ctx.startService(new Intent(ctx, FpnVpnService.class).setAction("stop"));
        } catch (Exception ignored) {}
        GuestWg.down(ctx);
        AetherProcess.stop();
    }
}
