package com.couchpadvibes.app;

import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.util.Locale;

public class SettingsActivity extends Activity {
    private Prefs prefs;
    private LinearLayout col;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new Prefs(this);
        Window w = getWindow();
        if (Build.VERSION.SDK_INT >= 30) w.setDecorFitsSystemWindows(false);
        else w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.BG);
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 22);
        col.setPadding(p, p, p, p);
        scroll.addView(col);

        col.addView(Ui.bold(this, "Settings", 26, Ui.FG));

        section("Touchpad");
        slider("Pointer speed", "sensitivity", prefs.sensitivity(), 0.3f, 3f);
        slider("Pointer acceleration", "acceleration", prefs.acceleration(), 0f, 2f);
        slider("Scroll speed", "scrollSpeed", prefs.scrollSpeed(), 0.3f, 3f);
        toggle("Natural scrolling", "Content follows your fingers, like on a phone", "naturalScroll", prefs.naturalScroll());
        toggle("Tap to click", "Tap = left click, two-finger tap = right click", "tapToClick", prefs.tapToClick());
        toggle("Scroll momentum", "Flick with two fingers to keep scrolling", "momentum", prefs.momentum());
        toggle("Three-finger swipes", "Up: Task View · Down: desktop · Sideways: switch app", "gestures", prefs.gestures());

        section("Keyboard");
        toggle("Autocorrect & suggestions", "Turn off for passwords, code or terminals", "autocorrect", prefs.autocorrect());

        section("General");
        toggle("Vibrate on taps", null, "haptics", prefs.haptics());
        toggle("Keep screen on", "While CouchpadVibes is open", "keepScreenOn", prefs.keepScreenOn());

        section("PC");
        TextView pc = Ui.text(this, prefs.hasServer()
                ? (prefs.serverName().isEmpty() ? prefs.host() : prefs.serverName() + "  ·  " + prefs.host())
                : "No PC saved", 14, Ui.FG);
        col.addView(pc);
        TextView forget = Ui.chip(this, "Forget this PC");
        forget.setOnClickListener(v -> {
            Prefs.SavedPc cur = prefs.find(prefs.host(), prefs.port());
            if (cur != null) prefs.forget(cur);
            else prefs.forgetServer();
            pc.setText("No PC selected. Saved PCs are on the connect screen.");
        });
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(-2, Ui.dp(this, 40));
        fl.topMargin = Ui.dp(this, 10);
        col.addView(forget, fl);

        section("Gestures");
        TextView g = Ui.text(this,
                "Move one finger: move the pointer\n" +
                "Tap: left click  ·  Two-finger tap: right click  ·  Three-finger tap: middle click\n" +
                "Tap, then touch again and drag: drag / select text\n" +
                "Two fingers: scroll  ·  Pinch: zoom\n" +
                "Buttons under the pad can be held while you move with another finger.\n" +
                "Drag on the middle strip to scroll.\n\n" +
                "Ctrl / Shift / Alt / Win: tap = applies to the next key or click; double-tap = locked on.",
                13, Ui.DIM);
        g.setLineSpacing(0, 1.3f);
        col.addView(g);

        TextView ver = Ui.text(this, "CouchpadVibes Everywhere " + BuildConfig.VERSION_NAME, 12, 0xFF6E6985);
        ver.setPadding(0, Ui.dp(this, 24), 0, 0);
        col.addView(ver);

        setContentView(scroll);
        MainActivity.applyInsets(scroll);
    }

    private void section(String title) {
        TextView t = Ui.bold(this, title.toUpperCase(Locale.ROOT), 12, Ui.ACCENT);
        t.setLetterSpacing(0.08f);
        t.setPadding(0, Ui.dp(this, 26), 0, Ui.dp(this, 6));
        col.addView(t);
    }

    private void slider(String title, String key, float value, float min, float max) {
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(0, Ui.dp(this, 10), 0, 0);
        head.addView(Ui.text(this, title, 16, Ui.FG), new LinearLayout.LayoutParams(0, -2, 1f));
        TextView val = Ui.text(this, String.format(Locale.ROOT, "%.1f×", value), 14, Ui.DIM);
        head.addView(val);
        col.addView(head);
        SeekBar sb = new SeekBar(this);
        sb.setMax(100);
        sb.setProgress(Math.round((value - min) / (max - min) * 100));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int progress, boolean fromUser) {
                float v = min + (max - min) * progress / 100f;
                val.setText(String.format(Locale.ROOT, "%.1f×", v));
                prefs.putFloat(key, v);
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        col.addView(sb);
    }

    private void toggle(String title, String subtitle, String key, boolean value) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 4));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(Ui.text(this, title, 16, Ui.FG));
        if (subtitle != null) texts.addView(Ui.text(this, subtitle, 12, Ui.DIM));
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
        Switch sw = new Switch(this);
        sw.setChecked(value);
        sw.setOnCheckedChangeListener((b, on) -> prefs.putBool(key, on));
        row.addView(sw);
        row.setOnClickListener(v -> sw.toggle());
        col.addView(row);
    }
}
