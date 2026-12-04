package com.vibecouchpad.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Build;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.vibecouchpad.app.net.Connection;
import com.vibecouchpad.app.net.Discovery;
import com.vibecouchpad.app.net.Proto;

import java.util.List;

/** Saved PCs (one tap to connect), PCs found on the Wi-Fi, or type an address + PIN. */
public class ConnectActivity extends Activity {
    static final String EXTRA_ERROR = "error";

    private Prefs prefs;
    private LinearLayout savedSection, savedList, foundList;
    private TextView foundEmpty, errorText, connectBtn;
    private ProgressBar scanning;
    private EditText hostField, pinField;
    private volatile boolean destroyed;
    private boolean busy;
    private String chosenName = "";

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
        scroll.setFillViewport(true);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 22);
        col.setPadding(p, p, p, p);
        scroll.addView(col);

        col.addView(Ui.bold(this, "Connect to your PC", 26, Ui.FG));

        // saved PCs
        savedSection = new LinearLayout(this);
        savedSection.setOrientation(LinearLayout.VERTICAL);
        savedSection.addView(heading("Saved PCs"));
        savedList = new LinearLayout(this);
        savedList.setOrientation(LinearLayout.VERTICAL);
        savedSection.addView(savedList);
        TextView savedHint = Ui.text(this, "Tap to connect. ⋮ to rename, add to home screen or forget.", 12, Ui.DIM);
        savedHint.setPadding(0, Ui.dp(this, 2), 0, 0);
        savedSection.addView(savedHint);
        col.addView(savedSection);

        // add a new PC
        TextView addHead = heading("Add a PC");
        col.addView(addHead);
        TextView steps = Ui.text(this,
                "1.  On the PC, start VibeCouchpad Server.\n" +
                "2.  Keep the phone and the PC on the same network.\n" +
                "3.  Pick the PC below and type the PIN it shows.", 14, Ui.DIM);
        steps.setLineSpacing(0, 1.25f);
        steps.setPadding(0, 0, 0, Ui.dp(this, 14));
        col.addView(steps);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Ui.bold(this, "PCs on this Wi-Fi", 15, Ui.FG), new LinearLayout.LayoutParams(0, -2, 1f));
        scanning = new ProgressBar(this);
        scanning.setIndeterminate(true);
        head.addView(scanning, new LinearLayout.LayoutParams(Ui.dp(this, 22), Ui.dp(this, 22)));
        TextView rescan = Ui.chip(this, "Search again");
        rescan.setOnClickListener(v -> scan());
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-2, Ui.dp(this, 36));
        rl.leftMargin = Ui.dp(this, 10);
        head.addView(rescan, rl);
        col.addView(head);

        foundList = new LinearLayout(this);
        foundList.setOrientation(LinearLayout.VERTICAL);
        foundList.setPadding(0, Ui.dp(this, 8), 0, 0);
        col.addView(foundList);
        foundEmpty = Ui.text(this, "Searching…", 13, Ui.DIM);
        foundEmpty.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        col.addView(foundEmpty);

        col.addView(label("PC address"));
        hostField = field("e.g. 192.168.1.20", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        col.addView(hostField);

        col.addView(label("PIN (shown on the PC)"));
        pinField = field("6 digits", InputType.TYPE_CLASS_NUMBER);
        pinField.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6)});
        pinField.setTextSize(22);
        pinField.setLetterSpacing(0.3f);
        pinField.setImeOptions(EditorInfo.IME_ACTION_GO);
        pinField.setOnEditorActionListener((v, a, e) -> {
            connect();
            return true;
        });
        col.addView(pinField);

        errorText = Ui.text(this, "", 14, Ui.BAD);
        errorText.setPadding(0, Ui.dp(this, 12), 0, 0);
        col.addView(errorText);

        connectBtn = Ui.primaryButton(this, "Connect");
        connectBtn.setOnClickListener(v -> connect());
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2);
        cl.topMargin = Ui.dp(this, 18);
        col.addView(connectBtn, cl);

        TextView help = Ui.text(this,
                "Can't find the PC? On the PC click \"Allow through firewall\" in VibeCouchpad Server, " +
                "and check that both devices are on the same network (not a guest Wi-Fi). " +
                "You can always type the address shown in the server window.", 12, Ui.DIM);
        help.setPadding(0, Ui.dp(this, 18), 0, 0);
        help.setLineSpacing(0, 1.2f);
        col.addView(help);

        setContentView(scroll);
        MainActivity.applyInsets(scroll);

        String err = getIntent().getStringExtra(EXTRA_ERROR);
        if (err != null) {
            // the saved PIN stopped working: let the user type the new one
            errorText.setText(err);
            hostField.setText(prefs.port() == Proto.TCP_PORT ? prefs.host() : prefs.host() + ":" + prefs.port());
            pinField.requestFocus();
        }
        showSaved();
        scan();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        super.onDestroy();
    }

    private TextView heading(String s) {
        TextView t = Ui.bold(this, s, 18, Ui.FG);
        t.setPadding(0, Ui.dp(this, 22), 0, Ui.dp(this, 10));
        return t;
    }

    private TextView label(String s) {
        TextView t = Ui.text(this, s, 13, Ui.DIM);
        t.setPadding(0, Ui.dp(this, 18), 0, Ui.dp(this, 6));
        return t;
    }

    private EditText field(String hint, int type) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(type);
        e.setSingleLine(true);
        e.setTextColor(Ui.FG);
        e.setHintTextColor(0xFF6E6985);
        e.setTextSize(17);
        e.setBackground(Ui.round(Ui.SURFACE, Ui.dp(this, 12)));
        int p = Ui.dp(this, 14);
        e.setPadding(p, p, p, p);
        return e;
    }

    // ------------------------------------------------------------------ saved PCs

    private void showSaved() {
        List<Prefs.SavedPc> pcs = prefs.savedPcs();
        savedList.removeAllViews();
        savedSection.setVisibility(pcs.isEmpty() ? View.GONE : View.VISIBLE);
        for (Prefs.SavedPc pc : pcs) {
            boolean current = pc.host.equals(prefs.host()) && pc.port == prefs.port();
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(current
                    ? Ui.outline(Ui.SURFACE, Ui.ACCENT, Ui.dp(this, 14), Ui.dp(this, 2))
                    : Ui.round(Ui.SURFACE, Ui.dp(this, 14)));
            row.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 4), Ui.dp(this, 12));
            row.setClickable(true);

            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            TextView name = Ui.bold(this, "🖥  " + pc.label(), 17, Ui.FG);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(name);
            texts.addView(Ui.text(this, current ? pc.address() + "  ·  last used" : pc.address(), 13, Ui.DIM));
            row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));

            TextView more = Ui.text(this, "⋮", 24, Ui.DIM);
            more.setGravity(Gravity.CENTER);
            more.setClickable(true);
            more.setContentDescription("More options for " + pc.label());
            more.setOnClickListener(v -> showMenu(v, pc));
            row.addView(more, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));

            row.setOnClickListener(v -> quickConnect(pc));
            row.setOnLongClickListener(v -> {
                showMenu(more, pc);
                return true;
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = Ui.dp(this, 8);
            savedList.addView(row, lp);
        }
    }

    private void showMenu(View anchor, Prefs.SavedPc pc) {
        PopupMenu m = new PopupMenu(this, anchor);
        m.getMenu().add(0, 1, 0, "Rename");
        m.getMenu().add(0, 2, 1, "Add to home screen");
        m.getMenu().add(0, 3, 2, "Forget");
        m.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1:
                    rename(pc);
                    return true;
                case 2:
                    if (!Shortcuts.pin(this, pc))
                        Toast.makeText(this, "Your home screen doesn't support adding shortcuts", Toast.LENGTH_LONG).show();
                    return true;
                case 3:
                    prefs.forget(pc);
                    showSaved();
                    return true;
                default:
                    return false;
            }
        });
        m.show();
    }

    private void rename(Prefs.SavedPc pc) {
        EditText e = field(pc.address(), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        e.setText(pc.customName ? pc.name : "");
        e.setHint(pc.label());
        LinearLayout box = new LinearLayout(this);
        int p = Ui.dp(this, 20);
        box.setPadding(p, Ui.dp(this, 8), p, 0);
        box.addView(e, new LinearLayout.LayoutParams(-1, -2));
        new AlertDialog.Builder(this)
                .setTitle("Rename PC")
                .setView(box)
                .setPositiveButton("Save", (d, which) -> {
                    prefs.rename(pc, e.getText().toString());
                    showSaved();
                })
                .setNeutralButton("Use PC's name", (d, which) -> {
                    prefs.rename(pc, "");
                    showSaved();
                })
                .setNegativeButton("Cancel", null)
                .show();
        e.requestFocus();
    }

    /** One tap: connect with the saved PIN. */
    private void quickConnect(Prefs.SavedPc pc) {
        if (busy) return;
        busy = true;
        errorText.setTextColor(Ui.DIM);
        errorText.setText("Connecting to " + pc.label() + "…");
        new Thread(() -> {
            Connection.Probe r = Connection.probe(pc.host, pc.port, pc.pin, Prefs.deviceName());
            runOnUiThread(() -> {
                if (destroyed) return;
                busy = false;
                errorText.setTextColor(Ui.BAD);
                if (r.state == Connection.State.CONNECTED) {
                    prefs.setServer(pc.host, pc.port, pc.pin, r.detail);
                    finish();
                } else if (r.state == Connection.State.WRONG_PIN) {
                    hostField.setText(pc.address());
                    pinField.setText("");
                    pinField.requestFocus();
                    errorText.setText("The PIN on " + pc.label() + " changed. Type the new PIN below.");
                } else {
                    errorText.setText(pc.label() + ": " + r.detail);
                }
            });
        }, "vibecouchpad-probe").start();
    }

    // ------------------------------------------------------------------ discovery

    private void scan() {
        scanning.setVisibility(View.VISIBLE);
        foundEmpty.setText("Searching…");
        foundEmpty.setVisibility(View.VISIBLE);
        new Thread(() -> {
            List<Discovery.Found> found;
            try {
                found = Discovery.scan(2000);
            } catch (Exception e) {
                found = null;
            }
            final List<Discovery.Found> result = found;
            runOnUiThread(() -> {
                if (!destroyed) showFound(result);
            });
        }, "vibecouchpad-scan").start();
    }

    private void showFound(List<Discovery.Found> found) {
        scanning.setVisibility(View.GONE);
        foundList.removeAllViews();
        if (found == null || found.isEmpty()) {
            foundEmpty.setText("No PC found yet. Is VibeCouchpad Server running? You can also type the address below.");
            return;
        }
        foundEmpty.setVisibility(View.GONE);
        for (Discovery.Found f : found) {
            Prefs.SavedPc saved = prefs.find(f.host, f.port);
            String addr = f.port == Proto.TCP_PORT ? f.host : f.host + ":" + f.port;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setBackground(Ui.round(Ui.SURFACE, Ui.dp(this, 14)));
            int p = Ui.dp(this, 14);
            row.setPadding(p, p, p, p);
            row.setClickable(true);
            row.addView(Ui.bold(this, "🖥  " + (saved != null ? saved.label() : f.name), 16, Ui.FG));
            row.addView(Ui.text(this, saved != null ? addr + "  ·  saved, tap to connect" : addr, 13, Ui.DIM));
            row.setOnClickListener(v -> {
                if (saved != null) {
                    quickConnect(saved);
                    return;
                }
                hostField.setText(addr);
                chosenName = f.name;
                for (int i = 0; i < foundList.getChildCount(); i++)
                    foundList.getChildAt(i).setBackground(Ui.round(Ui.SURFACE, Ui.dp(this, 14)));
                v.setBackground(Ui.outline(Ui.SURFACE2, Ui.ACCENT, Ui.dp(this, 14), Ui.dp(this, 2)));
                pinField.requestFocus();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = Ui.dp(this, 8);
            foundList.addView(row, lp);
        }
        if (found.size() == 1 && hostField.getText().length() == 0 && prefs.find(found.get(0).host, found.get(0).port) == null)
            foundList.getChildAt(0).performClick();
    }

    // ------------------------------------------------------------------ manual

    private void connect() {
        if (busy) return;
        String raw = hostField.getText().toString().trim();
        String pin = pinField.getText().toString().trim();
        errorText.setTextColor(Ui.BAD);
        if (raw.isEmpty()) {
            errorText.setText("Pick a PC above or type its address.");
            return;
        }
        if (pin.length() != 6) {
            errorText.setText("The PIN has 6 digits. It's shown in the VibeCouchpad Server window on the PC.");
            return;
        }
        String host = raw;
        int port = Proto.TCP_PORT;
        int colon = raw.lastIndexOf(':');
        if (colon > 0 && raw.indexOf(':') == colon) {
            try {
                port = Integer.parseInt(raw.substring(colon + 1));
                host = raw.substring(0, colon);
            } catch (NumberFormatException e) {
                errorText.setText("The port after ':' must be a number.");
                return;
            }
        }
        busy = true;
        errorText.setText("");
        connectBtn.setText("Connecting…");
        final String h = host;
        final int pt = port;
        new Thread(() -> {
            Connection.Probe r = Connection.probe(h, pt, pin, Prefs.deviceName());
            runOnUiThread(() -> {
                if (destroyed) return;
                busy = false;
                connectBtn.setText("Connect");
                if (r.state == Connection.State.CONNECTED) {
                    prefs.setServer(h, pt, pin, r.detail.isEmpty() ? chosenName : r.detail);
                    finish();
                } else {
                    errorText.setText(r.detail);
                }
            });
        }, "vibecouchpad-probe").start();
    }
}
