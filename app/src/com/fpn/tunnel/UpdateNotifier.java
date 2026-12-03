package com.fpn.tunnel;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.SystemClock;

/**
 * Proactive update layer (v4.9.0) on top of AppUpdate.
 *
 * AppUpdate has always known HOW to check GitHub's latest release and
 * how to download + install it, but only when the user was already
 * looking at the app. This class adds the missing reach: silent
 * background checks (on tunnel connect, and roughly daily via
 * AlarmManager) that post ONE system notification per new version.
 * Tapping the notification opens MainActivity with the release in the
 * intent extras, and MainActivity re-opens AppUpdate's existing
 * download-and-install prompt — the download itself still happens
 * only on the user's tap, exactly as before.
 *
 * Nag discipline: the last notified release tag is persisted; a
 * version is announced at most once, dismissing the notification
 * never re-posts it, and only a still-newer release notifies again.
 * If the notification cannot be posted (permission denied on
 * API 33+), the tag is NOT recorded — the in-app launch prompt still
 * surfaces the update, and a later check can notify once permission
 * exists. All failures are silent.
 */
public class UpdateNotifier {

    static final String CHANNEL_ID = "fpn_updates";
    static final int NOTIF_ID = 4900;
    /** Intent extra marking a MainActivity launch from the notification. */
    public static final String EXTRA_PROMPT = "com.fpn.tunnel.UPDATE_PROMPT";
    public static final String EXTRA_TAG = "upd_tag";
    public static final String EXTRA_NAME = "upd_name";
    public static final String EXTRA_URL = "upd_url";
    public static final String EXTRA_SIZE = "upd_size";

    private static final long CONNECT_THROTTLE_MS = 3 * 60 * 60 * 1000L;

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences("fpn_update", Context.MODE_PRIVATE);
    }

    /** (Re)arm the roughly-daily background check. Inexact and
     *  non-waking: it rides along with the device's own wakeups, so
     *  it costs no battery of its own. Safe to call repeatedly. */
    public static void schedulePeriodic(Context ctx) {
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent i = new Intent(ctx, UpdateAlarmReceiver.class);
            PendingIntent pi = PendingIntent.getBroadcast(ctx, 4901, i,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            am.setInexactRepeating(AlarmManager.ELAPSED_REALTIME,
                    SystemClock.elapsedRealtime() + AlarmManager.INTERVAL_DAY,
                    AlarmManager.INTERVAL_DAY, pi);
        } catch (Exception ignored) {}
    }

    /**
     * Silent background check on a worker thread. With throttle=true
     * (the tunnel-connect trigger) it is skipped when a background
     * check already ran within the last few hours. done, when given,
     * always runs exactly once (the alarm receiver finishes its
     * goAsync() with it).
     */
    public static void checkInBackground(final Context ctx, boolean throttle,
                                         final Runnable done) {
        final Context app = ctx.getApplicationContext();
        if (throttle) {
            long last = prefs(app).getLong("lastBgCheckMs", 0);
            if (System.currentTimeMillis() - last < CONNECT_THROTTLE_MS) {
                if (done != null) done.run();
                return;
            }
        }
        new Thread(() -> {
            try {
                prefs(app).edit()
                        .putLong("lastBgCheckMs", System.currentTimeMillis()).apply();
                AppUpdate.ReleaseInfo rel = AppUpdate.fetchLatest(app);
                if (rel == null || rel.tag == null || rel.tag.isEmpty() || rel.url == null) {
                    AppUpdate.ulog(app, "bgcheck: no result (offline?)");
                    return;
                }
                if (AppUpdate.compare(rel.tag, AppUpdate.currentVersion(app)) <= 0) return;
                String notified = prefs(app).getString("lastNotifiedTag", "");
                if (rel.tag.equals(notified)) return;
                if (notifyUpdate(app, rel)) {
                    prefs(app).edit().putString("lastNotifiedTag", rel.tag).apply();
                    AppUpdate.ulog(app, "bgcheck: notified " + rel.tag);
                } else {
                    AppUpdate.ulog(app, "bgcheck: " + rel.tag
                            + " available; notification not posted (permission?)");
                }
            } catch (Exception ignored) {
            } finally {
                if (done != null) done.run();
            }
        }, "fpn-update-bgcheck").start();
    }

    /** Post the update notification. False when it could not be shown
     *  (notifications blocked for this app on API 33+). */
    private static boolean notifyUpdate(Context ctx, AppUpdate.ReleaseInfo rel) {
        try {
            if (Build.VERSION.SDK_INT >= 33
                    && ctx.checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                            != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
            Context lc = Lang.wrap(ctx);
            NotificationManager nm =
                    (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return false;
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(new NotificationChannel(CHANNEL_ID,
                        lc.getString(R.string.upd_notif_channel),
                        NotificationManager.IMPORTANCE_DEFAULT));
            }
            Intent open = new Intent(ctx, MainActivity.class)
                    .putExtra(EXTRA_PROMPT, true)
                    .putExtra(EXTRA_TAG, rel.tag)
                    .putExtra(EXTRA_NAME, rel.name)
                    .putExtra(EXTRA_URL, rel.url)
                    .putExtra(EXTRA_SIZE, rel.size)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                            | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pi = PendingIntent.getActivity(ctx, NOTIF_ID, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            String version = rel.tag.replaceFirst("^[vV]", "");
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(ctx, CHANNEL_ID)
                    : new Notification.Builder(ctx);
            b.setSmallIcon(R.drawable.ic)
                    .setContentTitle(lc.getString(R.string.upd_notif_title))
                    .setContentText(lc.getString(R.string.upd_notif_text, version))
                    .setContentIntent(pi)
                    .setAutoCancel(true);
            nm.notify(NOTIF_ID, b.build());
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
