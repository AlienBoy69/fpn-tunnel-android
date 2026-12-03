package com.fpn.tunnel;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Daily alarm target for the proactive update check (v4.9.0).
 * AlarmManager fires this roughly once a day (inexact, non-waking —
 * see UpdateNotifier.schedulePeriodic); the check itself runs on a
 * worker thread and stays silent unless a new version exists.
 */
public class UpdateAlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        final PendingResult pr = goAsync();
        UpdateNotifier.checkInBackground(ctx, false, () -> {
            try { pr.finish(); } catch (Exception ignored) {}
        });
    }
}
