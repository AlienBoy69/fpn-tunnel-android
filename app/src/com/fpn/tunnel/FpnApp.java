package com.fpn.tunnel;

import android.app.Application;

/**
 * Process entry point: installs the Fix P crash reporter (queue a
 * sanitized crash report, send it later through the tunnel) and tries
 * a flush of anything queued by a previous run.
 */
public class FpnApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        // Fix Q: copy-only migration of a legacy single session.json
        // into the multi-account store (account #1). Runs before any
        // component can read the session; idempotent.
        FpnSession.ensureMigrated(this);
        // Research N18: the control-plane relay reads its setting
        // from prefs; the engine and sign-in flow hold no Context,
        // so bind the application context once, here.
        ControlRelay.bind(this);
        // Research S9: the signed remote-config channel refreshes
        // on its own background thread; it never blocks a connect.
        RemoteConfig.bind(this);
        RemoteConfig.startRefresher();
        ErrorReporter.installCrashHandler(this);
        ErrorReporter.flushAsync(this);
        // Pass resilience (DIAG-2026-11-16): keep a fresh Guardian
        // pass cached on disk while the process lives, so a connect
        // on a network that filters Mozilla's hosts can start from
        // the cache instead of minting a pass on the spot.
        FpnEngine.startPassPrefetcher(this);
    }
}
