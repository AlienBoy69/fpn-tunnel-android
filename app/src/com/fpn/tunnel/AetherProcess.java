package com.fpn.tunnel;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Guest v2 transport's engine (N19b): the upstream Aether standalone
 * Android executable (AGPL-3.0, CluvexStudio/Aether v2.4.0), shipped in
 * the APK as libaether.so in the native lib dir (so it lands executable
 * in nativeLibraryDir) and run as a child process — no JNI link. It
 * terminates WARP-over-MASQUE (HTTP/3) and serves a local SOCKS5 proxy;
 * FpnVpnService's hev TUN forwards into that port exactly like it
 * forwards into the Mozilla engine's port in the signed-in profile.
 *
 * Flags are always passed explicitly (with no options the binary prompts
 * interactively): MASQUE, balanced scan, IPv4, ClientHello fragmentation
 * (the Iran lever — the firewall resets ClientHellos it dislikes),
 * quick reconnect, identity files inside files/guest/.
 *
 * Readiness is proven, not assumed: start() returns only after the
 * Cloudflare trace through the SOCKS proxy answers warp=on — the health
 * check upstream documents for exactly this purpose.
 */
public final class AetherProcess {

    public static final int SOCKS_PORT = 11090;
    private static final long READY_DEADLINE_MS = 75_000;

    private static Process proc;

    private AetherProcess() {}

    public static File dir(Context ctx) {
        File d = new File(ctx.getFilesDir(), "guest");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private static File logFile(Context ctx) {
        return new File(dir(ctx), "aether-console.log");
    }

    public static synchronized boolean isAlive() {
        if (proc == null) return false;
        try {
            proc.exitValue();
            return false;
        } catch (IllegalThreadStateException e) {
            return true;
        }
    }

    public static synchronized void start(Context ctx) throws Exception {
        if (isAlive()) return;
        // A previous process whose supervisor died may still hold the port
        // and serve a healthy tunnel — adopt it instead of fighting it.
        if (warpOn()) return;

        File bin = new File(ctx.getApplicationInfo().nativeLibraryDir, "libaether.so");
        if (!bin.exists()) throw new Exception("aether binary missing from native lib dir");
        File d = dir(ctx);
        File log = logFile(ctx);
        if (log.length() > 1_000_000) log.delete();   // bound console log growth

        ProcessBuilder pb = new ProcessBuilder(
                bin.getAbsolutePath(),
                "--masque",
                "--balanced",
                "-4",
                "--bind", "127.0.0.1:" + SOCKS_PORT,
                "--config", new File(d, "aether.toml").getAbsolutePath(),
                "--masque-config", new File(d, "aether-masque.toml").getAbsolutePath(),
                "--fragment",
                "--quick-reconnect",
                "--startup-secs", "45",
                "--log-level", "info");
        pb.directory(d);
        pb.redirectErrorStream(true);
        pb.redirectOutput(ProcessBuilder.Redirect.appendTo(log));
        proc = pb.start();

        long deadline = System.currentTimeMillis() + READY_DEADLINE_MS;
        boolean socksUp = false;
        while (System.currentTimeMillis() < deadline) {
            if (!isAlive()) {
                throw new Exception("aether exited early: " + tail(log));
            }
            if (!socksUp) {
                socksUp = tcpOpen();
                if (!socksUp) {
                    Thread.sleep(400);
                    continue;
                }
            }
            if (warpOn()) return;
            Thread.sleep(1_000);
        }
        throw new Exception("aether did not reach warp=on within "
                + (READY_DEADLINE_MS / 1000) + "s: " + tail(log));
    }

    public static synchronized void stop() {
        if (proc != null) {
            try { proc.destroy(); } catch (Exception ignored) {}
            proc = null;
        }
        killStrays();
    }

    /** Kill any aether child of this app UID we no longer hold a handle to
     *  (e.g. adopted after our supervisor process was restarted). */
    private static void killStrays() {
        try {
            File[] procs = new File("/proc").listFiles();
            if (procs == null) return;
            int self = android.os.Process.myPid();
            for (File p : procs) {
                int pid;
                try { pid = Integer.parseInt(p.getName()); } catch (Exception e) { continue; }
                if (pid == self) continue;
                try {
                    byte[] b = new byte[512];
                    int n;
                    try (FileInputStream in = new FileInputStream(new File(p, "cmdline"))) {
                        n = in.read(b);
                    }
                    if (n > 0 && new String(b, 0, n, StandardCharsets.UTF_8).contains("libaether.so")) {
                        android.os.Process.killProcess(pid);
                    }
                } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
    }

    private static boolean tcpOpen() {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", SOCKS_PORT), 600);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** The documented health check: trace through the SOCKS proxy must
     *  answer warp=on. Also used by MainActivity for the guest exit line. */
    public static boolean warpOn() {
        String trace = fetchTrace();
        return trace != null && trace.contains("warp=on");
    }

    public static String fetchTrace() {
        HttpURLConnection c = null;
        try {
            Proxy proxy = new Proxy(Proxy.Type.SOCKS, new InetSocketAddress("127.0.0.1", SOCKS_PORT));
            c = (HttpURLConnection) new URL("https://www.cloudflare.com/cdn-cgi/trace")
                    .openConnection(proxy);
            c.setConnectTimeout(8_000);
            c.setReadTimeout(8_000);
            c.setRequestProperty("User-Agent", "FPN-Tunnel");
            if (c.getResponseCode() != 200) return null;
            try (InputStream in = c.getInputStream()) {
                byte[] b = new byte[4096];
                int n = 0, r;
                while ((r = in.read(b, n, b.length - n)) > 0) {
                    n += r;
                    if (n >= b.length) break;
                }
                return new String(b, 0, n, StandardCharsets.UTF_8);
            }
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String tail(File f) {
        try {
            if (!f.exists()) return "(no log)";
            byte[] b = new byte[(int) Math.min(f.length(), 8192)];
            try (FileInputStream in = new FileInputStream(f)) {
                if (f.length() > b.length) in.skip(f.length() - b.length);
                int off = 0;
                while (off < b.length) {
                    int n = in.read(b, off, b.length - off);
                    if (n < 0) break;
                    off += n;
                }
            }
            String s = new String(b, StandardCharsets.UTF_8).trim();
            return s.length() > 600 ? s.substring(s.length() - 600) : s;
        } catch (Exception e) {
            return "(log unreadable)";
        }
    }
}
