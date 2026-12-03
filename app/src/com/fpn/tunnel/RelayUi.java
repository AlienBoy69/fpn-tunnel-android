package com.fpn.tunnel;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import java.io.File;
import java.util.function.Consumer;

/**
 * Research N18 — the Settings sheet for the control-plane relay:
 * an enable switch, the relay URL field (the full URL, secret
 * included — it is a credential and is never shown anywhere else),
 * a Test button running the staged health probe, and the warning
 * that the relay's operator can see sign-in requests. Mirrors the
 * SplitTunnel.show / AccountsUi.show pattern.
 */
public final class RelayUi {
    private RelayUi() {}

    /** The row's value: ON only when the relay is enabled AND its
     *  URL is usable (ControlRelay.configured()'s own test, run
     *  against an explicit Context). */
    public static boolean isOn(Context c) {
        SharedPreferences p = c.getSharedPreferences("fpn", Context.MODE_PRIVATE);
        return p.getBoolean(ControlRelay.PREF_ENABLED, false)
                && ControlRelay.isUsableUrl(p.getString(ControlRelay.PREF_URL, ""));
    }

    public static void show(final Activity a, final Consumer<String> status,
                            final Runnable onChanged) {
        final SharedPreferences p = a.getSharedPreferences("fpn", Context.MODE_PRIVATE);
        Ui.Sheet s = Ui.sheet(a, R.string.relay_title);

        final Switch sw = new Switch(a);
        sw.setText(R.string.relay_enable);
        sw.setTextColor(Ui.HI);
        sw.setTextSize(14);
        sw.setPadding(0, Ui.dp(a, 10), 0, Ui.dp(a, 10));
        sw.setChecked(p.getBoolean(ControlRelay.PREF_ENABLED, false));
        s.body.addView(sw);

        TextView lab = Ui.fieldLabel(a, R.string.relay_url_label);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(a, 10);
        s.body.addView(lab, lp);

        final EditText url = new EditText(a);
        Ui.styleField(a, url);
        url.setSingleLine(true);
        url.setHint(R.string.relay_url_hint);
        url.setText(p.getString(ControlRelay.PREF_URL, ""));
        url.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_URI
                | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        LinearLayout.LayoutParams up = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        up.topMargin = Ui.dp(a, 6);
        s.body.addView(url, up);

        TextView warn = new TextView(a);
        warn.setText(R.string.relay_warn);
        warn.setTextColor(Ui.AMBER);
        warn.setTextSize(12.5f);
        warn.setLineSpacing(0, 1.35f);
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        wp.topMargin = Ui.dp(a, 12);
        s.body.addView(warn, wp);

        final TextView result = new TextView(a);
        result.setTextColor(Ui.MID);
        result.setTextSize(13.5f);
        result.setMinHeight(Ui.dp(a, 20));
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        rp.topMargin = Ui.dp(a, 10);
        s.body.addView(result, rp);

        s.action(a.getString(R.string.relay_test), 0, v -> {
            result.setText(R.string.relay_testing);
            final String u = url.getText().toString().trim();
            new Thread(() -> {
                File log = new File(a.getFilesDir(), "engine_log.txt");
                ControlRelay.Health h = ControlRelay.probeHealth(
                        FpnEngine.buildUpstreamFactory(a, log), log, u);
                final String msg = healthText(a, h);
                final int color = h == ControlRelay.Health.READY ? Ui.GREEN : Ui.RED;
                a.runOnUiThread(() -> {
                    result.setText(msg);
                    result.setTextColor(color);
                });
            }, "fpn-relay-test").start();
        });
        s.action(a.getString(R.string.btn_done), 1, v -> {
            p.edit()
                    .putBoolean(ControlRelay.PREF_ENABLED, sw.isChecked())
                    .putString(ControlRelay.PREF_URL, url.getText().toString().trim())
                    .apply();
            if (status != null) status.accept(a.getString(R.string.relay_saved));
            if (onChanged != null) onChanged.run();
            s.dismiss();
        });
        s.show();
    }

    private static String healthText(Activity a, ControlRelay.Health h) {
        switch (h) {
            case READY:       return a.getString(R.string.relay_ready);
            case INVALID_URL: return a.getString(R.string.relay_invalid);
            case UNREACHABLE: return a.getString(R.string.relay_unreachable);
            case REFUSED:     return a.getString(R.string.relay_refused);
            default:          return a.getString(R.string.relay_bad_answer);
        }
    }
}
