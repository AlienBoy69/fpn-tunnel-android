package com.fpn.tunnel;

import android.content.Context;
import android.content.Intent;

import com.wireguard.android.backend.GoBackend;
import com.wireguard.android.backend.Tunnel;
import com.wireguard.config.Config;
import com.wireguard.config.InetAddresses;
import com.wireguard.config.InetEndpoint;
import com.wireguard.config.InetNetwork;
import com.wireguard.config.Interface;
import com.wireguard.config.Peer;
import com.wireguard.crypto.Key;
import com.wireguard.crypto.KeyPair;

import java.util.ArrayList;
import java.util.TreeSet;

/**
 * Guest v1 transport (N19): the persisted anonymous WARP registration
 * driven through the WireGuard userspace library (GoBackend, Apache-2.0).
 * GoBackend runs its own VpnService and TUN — an alternative profile to
 * FpnVpnService's Mozilla/hev TUN, never simultaneous (Android allows a
 * single VPN; the FpnVpnService supervisor tears this down before its own
 * establish and vice versa).
 *
 * Exclusions mirror the Mozilla profile's semantics: the user's split-
 * tunnel exclusions plus the app itself (FpnVpnService.SELF) — the app
 * must stay out of its own tunnel or its control-plane calls loop.
 */
public final class GuestWg {

    private static GoBackend backend;
    private static Context appCtx;
    private static volatile boolean userStopped = true;

    private static final Tunnel TUNNEL = new Tunnel() {
        @Override public String getName() { return "fpn-guest"; }

        @Override public void onStateChange(State newState) {
            // External teardown (system VPN revoke, always-on change):
            // mirror it into the shared UI state and stop the supervisor
            // so nothing resurrects a tunnel the user/system just killed.
            if (newState == State.DOWN && !userStopped && appCtx != null) {
                FpnVpnService.noteExternalState(appCtx, FpnVpnService.ST_OFF);
                try {
                    appCtx.startService(new Intent(appCtx, FpnVpnService.class).setAction("stop"));
                } catch (Exception ignored) {}
            }
        }
    };

    private GuestWg() {}

    public static synchronized void up(Context ctx) throws Exception {
        appCtx = ctx.getApplicationContext();
        WarpRegister.Account a = WarpRegister.ensure(ctx);

        Interface.Builder ib = new Interface.Builder();
        ib.setKeyPair(new KeyPair(Key.fromBase64(a.privateKeyB64)));
        ib.addAddress(InetNetwork.parse(a.addrV4 + "/32"));
        boolean v6 = a.addrV6 != null && !a.addrV6.isEmpty();
        if (v6) ib.addAddress(InetNetwork.parse(a.addrV6 + "/128"));
        ib.addDnsServer(InetAddresses.parse("1.1.1.1"));
        ib.addDnsServer(InetAddresses.parse("1.0.0.1"));
        TreeSet<String> excluded = new TreeSet<>(SplitTunnel.userExcluded(ctx));
        excluded.add(FpnVpnService.SELF);
        ib.excludeApplications(new ArrayList<>(excluded));

        Peer.Builder pb = new Peer.Builder();
        pb.setPublicKey(Key.fromBase64(a.peerKeyB64));
        pb.addAllowedIp(InetNetwork.parse("0.0.0.0/0"));
        if (v6) pb.addAllowedIp(InetNetwork.parse("::/0"));
        pb.setEndpoint(InetEndpoint.parse(
                WarpRegister.bareHost(a.endpointHost) + ":" + RemoteConfig.guestWgPort()));
        pb.setPersistentKeepalive(25);

        Config config = new Config.Builder()
                .setInterface(ib.build())
                .addPeer(pb.build())
                .build();

        if (backend == null) backend = new GoBackend(appCtx);
        userStopped = false;
        backend.setState(TUNNEL, Tunnel.State.UP, config);
    }

    public static synchronized void down(Context ctx) {
        userStopped = true;
        if (backend != null) {
            try { backend.setState(TUNNEL, Tunnel.State.DOWN, null); }
            catch (Exception ignored) {}
        }
    }

    public static synchronized boolean isUp() {
        try {
            return backend != null && backend.getState(TUNNEL) == Tunnel.State.UP;
        } catch (Exception e) {
            return false;
        }
    }
}
