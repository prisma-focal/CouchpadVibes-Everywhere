package com.couchpadvibes.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.couchpadvibes.app.net.Connection;
import com.couchpadvibes.app.net.Proto;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity implements Connection.Listener, StickyMods.Listener {

    private final Connection conn = Connection.get();
    private final StickyMods mods = StickyMods.get();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Prefs prefs;

    private View statusDot, topBar, strip;
    private LinearLayout content;
    private boolean keyboardMode, started;
    private TextView statusText, statusDetail, tabPad, tabKeys;
    private TouchpadView pad;
    private MouseButtonsView buttons;
    private PcKeyboardView keyboard;
    private LinearLayout typeRow;
    private EditText input;
    private final List<TextView> modChips = new ArrayList<>();
    private boolean haptics = true;

    private String lastText = "";
    private boolean ignoreWatcher;
    private Connection.State lastState;
    private boolean pinPromptShown;

    // ------------------------------------------------------------------ setup

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new Prefs(this);
        setupWindow();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        topBar = buildTopBar();
        root.addView(topBar, new LinearLayout.LayoutParams(-1, topBarHeight()));
        strip = buildStrip();
        root.addView(strip, new LinearLayout.LayoutParams(-1, Ui.dp(this, 46)));
        typeRow = buildTypeRow();
        LinearLayout.LayoutParams trp = new LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT);
        trp.setMargins(Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10), 0);
        root.addView(typeRow, trp);

        // Touchpad, buttons and keyboard share this area. In keyboard mode the keyboard keeps its
        // natural key shape and the touchpad only appears if there's room left above it.
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.BOTTOM);
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1f));

        pad = new TouchpadView(this);
        buttons = new MouseButtonsView(this);
        keyboard = new PcKeyboardView(this);
        int m = Ui.dp(this, 10);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, 0, 1f);
        pp.setMargins(m, Ui.dp(this, 8), m, Ui.dp(this, 6));
        content.addView(pad, pp);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, Ui.dp(this, 58));
        bp.setMargins(m, 0, m, Ui.dp(this, 8));
        content.addView(buttons, bp);
        LinearLayout.LayoutParams kp = new LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT);
        kp.setMargins(Ui.dp(this, KB_SIDE_MARGIN_DP), 0, Ui.dp(this, KB_SIDE_MARGIN_DP), Ui.dp(this, 4));
        content.addView(keyboard, kp);
        content.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> fitKeyboardMode());

        setContentView(root);
        applyInsets(root);
        setKeyboardMode(prefs.keyboardMode());

        handleConnectIntent(getIntent());
        if (!prefs.hasServer()) startActivity(new Intent(this, ConnectActivity.class));
    }

    private static final int KB_SIDE_MARGIN_DP = 4;
    private static final int MIN_PAD_DP = 150;

    private int topBarHeight() {
        boolean landscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        return Ui.dp(this, landscape ? 46 : 58);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        ViewGroup.LayoutParams lp = topBar.getLayoutParams();
        lp.height = topBarHeight();
        topBar.setLayoutParams(lp);
    }

    /** Keyboard mode: show the touchpad above the keyboard only when it can be a usable size. */
    private void fitKeyboardMode() {
        if (!keyboardMode) return;
        int w = content.getWidth() - 2 * Ui.dp(this, KB_SIDE_MARGIN_DP);
        int kbH = keyboard.desiredHeight(w) + Ui.dp(this, 4);
        int padSpace = content.getHeight() - kbH - Ui.dp(this, 14);
        int vis = padSpace >= Ui.dp(this, MIN_PAD_DP) ? View.VISIBLE : View.GONE;
        if (pad.getVisibility() != vis) content.post(() -> {
            if (keyboardMode) pad.setVisibility(vis);
        });
    }

    private void setupWindow() {
        Window w = getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
        } else {
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
    }

    static void applyInsets(View root) {
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int l, t, r, b;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets i = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                l = i.left;
                t = i.top;
                r = i.right;
                b = i.bottom;
            } else {
                l = insets.getSystemWindowInsetLeft();
                t = insets.getSystemWindowInsetTop();
                r = insets.getSystemWindowInsetRight();
                b = insets.getSystemWindowInsetBottom();
            }
            v.setPadding(l, t, r, b);
            return insets;
        });
    }

    private View buildTopBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 6), 0);

        LinearLayout status = new LinearLayout(this);
        status.setOrientation(LinearLayout.VERTICAL);
        status.setClickable(true);
        status.setOnClickListener(v -> startActivity(new Intent(this, ConnectActivity.class)));
        LinearLayout line = new LinearLayout(this);
        line.setGravity(Gravity.CENTER_VERTICAL);
        statusDot = new View(this);
        statusDot.setBackground(Ui.round(Ui.DIM, Ui.dp(this, 5)));
        LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(Ui.dp(this, 10), Ui.dp(this, 10));
        dp.rightMargin = Ui.dp(this, 8);
        line.addView(statusDot, dp);
        statusText = Ui.bold(this, "Not connected", 15, Ui.FG);
        statusText.setSingleLine(true);
        statusText.setEllipsize(TextUtils.TruncateAt.END);
        line.addView(statusText);
        status.addView(line);
        statusDetail = Ui.text(this, "Tap here to pick your PC", 12, Ui.DIM);
        statusDetail.setSingleLine(true);
        statusDetail.setEllipsize(TextUtils.TruncateAt.END);
        status.addView(statusDetail);
        bar.addView(status, new LinearLayout.LayoutParams(0, -2, 1f));

        LinearLayout tabs = new LinearLayout(this);
        tabs.setBackground(Ui.round(Ui.SURFACE, Ui.dp(this, 12)));
        tabs.setPadding(Ui.dp(this, 3), Ui.dp(this, 3), Ui.dp(this, 3), Ui.dp(this, 3));
        tabPad = tab("Touchpad", false);
        tabKeys = tab("Keyboard", true);
        tabs.addView(tabPad, new LinearLayout.LayoutParams(-2, Ui.dp(this, 34)));
        tabs.addView(tabKeys, new LinearLayout.LayoutParams(-2, Ui.dp(this, 34)));
        bar.addView(tabs);

        TextView gear = Ui.text(this, "⚙", 22, Ui.DIM);
        gear.setGravity(Gravity.CENTER);
        gear.setClickable(true);
        gear.setContentDescription("Settings");
        gear.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        bar.addView(gear, new LinearLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 46)));
        return bar;
    }

    private TextView tab(String label, boolean keyboardTab) {
        TextView t = Ui.text(this, label, 13, Ui.DIM);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), 0);
        t.setClickable(true);
        t.setOnClickListener(v -> setKeyboardMode(keyboardTab));
        return t;
    }

    private void setKeyboardMode(boolean kb) {
        keyboardMode = kb;
        prefs.putBool("keyboardMode", kb);
        keyboard.setVisibility(kb ? View.VISIBLE : View.GONE);
        typeRow.setVisibility(kb ? View.GONE : View.VISIBLE);
        strip.setVisibility(kb ? View.GONE : View.VISIBLE);
        buttons.setVisibility(kb ? View.GONE : View.VISIBLE);
        pad.setVisibility(View.VISIBLE);
        if (kb) content.post(this::fitKeyboardMode);
        tabPad.setBackground(kb ? null : Ui.round(Ui.ACCENT, Ui.dp(this, 10)));
        tabPad.setTextColor(kb ? Ui.DIM : 0xFFFFFFFF);
        tabKeys.setBackground(kb ? Ui.round(Ui.ACCENT, Ui.dp(this, 10)) : null);
        tabKeys.setTextColor(kb ? 0xFFFFFFFF : Ui.DIM);
        if (kb) hideIme();
    }

    // ------------------------------------------------------------------ shortcut strip

    private View buildStrip() {
        HorizontalScrollView sv = new HorizontalScrollView(this);
        sv.setHorizontalScrollBarEnabled(false);
        sv.setFillViewport(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 8), 0);
        sv.addView(row);

        keyChip(row, "Esc", Vk.ESCAPE, false);
        keyChip(row, "Tab", Vk.TAB, false);
        modChip(row, "Ctrl", Vk.LCONTROL);
        modChip(row, "Shift", Vk.LSHIFT);
        modChip(row, "Alt", Vk.LMENU);
        modChip(row, "Win", Vk.LWIN);
        keyChip(row, "←", Vk.LEFT, true);
        keyChip(row, "↑", Vk.UP, true);
        keyChip(row, "↓", Vk.DOWN, true);
        keyChip(row, "→", Vk.RIGHT, true);
        keyChip(row, "Home", Vk.HOME, false);
        keyChip(row, "End", Vk.END, false);
        keyChip(row, "PgUp", Vk.PRIOR, true);
        keyChip(row, "PgDn", Vk.NEXT, true);
        keyChip(row, "Del", Vk.DELETE, true);
        combo(row, "Copy", 'C', Proto.MOD_CTRL);
        combo(row, "Paste", 'V', Proto.MOD_CTRL);
        combo(row, "Cut", 'X', Proto.MOD_CTRL);
        combo(row, "Undo", 'Z', Proto.MOD_CTRL);
        combo(row, "Redo", 'Y', Proto.MOD_CTRL);
        combo(row, "Select all", 'A', Proto.MOD_CTRL);
        combo(row, "Save", 'S', Proto.MOD_CTRL);
        combo(row, "Find", 'F', Proto.MOD_CTRL);
        combo(row, "Alt+Tab", Vk.TAB, Proto.MOD_ALT);
        combo(row, "Alt+F4", Vk.F1 + 3, Proto.MOD_ALT);
        combo(row, "Desktop", 'D', Proto.MOD_WIN);
        combo(row, "Task view", Vk.TAB, Proto.MOD_WIN);
        combo(row, "Start", Vk.LWIN, 0);
        combo(row, "Snip", 'S', Proto.MOD_WIN | Proto.MOD_SHIFT);
        combo(row, "Task Mgr", Vk.ESCAPE, Proto.MOD_CTRL | Proto.MOD_SHIFT);
        combo(row, "Explorer", 'E', Proto.MOD_WIN);
        keyChip(row, "Vol −", Vk.VOLUME_DOWN, true);
        keyChip(row, "Vol +", Vk.VOLUME_UP, true);
        keyChip(row, "Mute", Vk.VOLUME_MUTE, false);
        keyChip(row, "⏮", Vk.MEDIA_PREV, false);
        keyChip(row, "⏯", Vk.MEDIA_PLAY_PAUSE, false);
        keyChip(row, "⏭", Vk.MEDIA_NEXT, false);
        for (int i = 1; i <= 12; i++) keyChip(row, "F" + i, Vk.F1 + i - 1, false);
        keyChip(row, "PrtSc", Vk.SNAPSHOT, false);
        keyChip(row, "Ins", Vk.INSERT, false);
        return sv;
    }

    private TextView addChip(LinearLayout row, String label) {
        TextView c = Ui.chip(this, label);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, Ui.dp(this, 36));
        lp.setMargins(Ui.dp(this, 3), 0, Ui.dp(this, 3), 0);
        row.addView(c, lp);
        return c;
    }

    private void tick(View v) {
        if (haptics) v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    /** Ctrl/Shift/Alt/Win chips: tap = next key only, double-tap = lock. */
    private void modChip(LinearLayout row, String label, int vk) {
        TextView c = addChip(row, label);
        c.setTag(vk);
        c.setOnClickListener(v -> {
            tick(v);
            mods.onDown(vk);
            mods.onUp(vk);
        });
        modChips.add(c);
    }

    /** Shortcut chips: one press with modifiers. */
    private void combo(LinearLayout row, String label, int vk, int modMask) {
        TextView c = addChip(row, label);
        c.setOnClickListener(v -> {
            tick(v);
            conn.press(vk, modMask);
            mods.consumed();
        });
    }

    /**
     * Single-key chips. A tap sends one press. Repeatable keys auto-repeat while held.
     * Keys fire on release so that swiping the strip sideways doesn't type anything.
     */
    private void keyChip(LinearLayout row, String label, int vk, boolean repeatable) {
        TextView c = addChip(row, label);
        attachKeyTouch(c, vk, repeatable);
    }

    private void attachKeyTouch(View c, int vk, boolean repeatable) {
        final boolean[] repeating = {false};
        final Runnable[] rep = new Runnable[1];
        rep[0] = () -> {
            repeating[0] = true;
            conn.key(vk, true);
            ui.postDelayed(rep[0], 50);
        };
        c.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    v.setBackground(Ui.round(Ui.ACCENT, Ui.dp(this, 10)));
                    repeating[0] = false;
                    if (repeatable) ui.postDelayed(rep[0], 420);
                    return true;
                case MotionEvent.ACTION_UP:
                    ui.removeCallbacks(rep[0]);
                    v.setBackground(Ui.round(Ui.SURFACE2, Ui.dp(this, 10)));
                    if (repeating[0]) {
                        conn.key(vk, false);
                    } else {
                        tick(v);
                        conn.key(vk, true);
                        conn.key(vk, false);
                    }
                    mods.consumed();
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    ui.removeCallbacks(rep[0]);
                    v.setBackground(Ui.round(Ui.SURFACE2, Ui.dp(this, 10)));
                    if (repeating[0]) {
                        conn.key(vk, false);
                        mods.consumed();
                    }
                    return true;
                default:
                    return true;
            }
        });
    }

    @Override
    public void onModsChanged() {
        for (TextView c : modChips) {
            int s = mods.state((Integer) c.getTag());
            int color = s == StickyMods.LATCHED ? Ui.ACCENT_DIM
                    : (s == StickyMods.LOCKED || s == StickyMods.HELD) ? Ui.ACCENT : Ui.SURFACE2;
            c.setBackground(Ui.round(color, Ui.dp(this, 10)));
            String base = c.getText().toString().replace(" 🔒", "");
            c.setText(s == StickyMods.LOCKED ? base + " 🔒" : base);
        }
    }

    // ------------------------------------------------------------------ live typing box

    private LinearLayout buildTypeRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        input = new EditText(this);
        input.setHint("Tap to type on the PC");
        input.setHintTextColor(Ui.DIM);
        input.setTextColor(Ui.FG);
        input.setTextSize(16);
        input.setBackground(Ui.round(Ui.SURFACE, Ui.dp(this, 12)));
        input.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 10));
        input.setMaxLines(2);
        input.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        applyInputType();
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int a) { }
            @Override public void onTextChanged(CharSequence s, int st, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { onTyped(s); }
        });
        input.setOnKeyListener(this::onInputKey);
        row.addView(input, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView back = Ui.chip(this, "⌫");
        attachKeyTouch(back, Vk.BACK, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 52), Ui.dp(this, 46));
        lp.leftMargin = Ui.dp(this, 6);
        row.addView(back, lp);

        TextView enter = Ui.chip(this, "↵");
        attachKeyTouch(enter, Vk.RETURN, false);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(Ui.dp(this, 52), Ui.dp(this, 46));
        lp2.leftMargin = Ui.dp(this, 6);
        row.addView(enter, lp2);
        return row;
    }

    private void applyInputType() {
        int type = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE;
        if (prefs.autocorrect()) type |= InputType.TYPE_TEXT_FLAG_AUTO_CORRECT;
        else type |= InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        if (input.getInputType() != type) {
            input.setInputType(type);
            input.setMaxLines(2);
        }
    }

    /** Sends the difference between what the box held before and what it holds now. */
    private void onTyped(Editable s) {
        if (ignoreWatcher) return;
        String now = s.toString();
        String before = lastText;
        int p = 0, max = Math.min(before.length(), now.length());
        while (p < max && before.charAt(p) == now.charAt(p)) p++;
        if (p > 0 && Character.isHighSurrogate(now.charAt(p - 1))) p--;
        int deleted = before.codePointCount(p, before.length());
        String added = now.substring(p);
        lastText = now;

        for (int i = 0; i < deleted; i++) {
            conn.key(Vk.BACK, true);
            conn.key(Vk.BACK, false);
        }
        if (!added.isEmpty()) {
            if (mods.anyActive() && added.length() == 1 && Vk.fromChar(added.charAt(0)) > 0) {
                int vk = Vk.fromChar(added.charAt(0));
                conn.key(vk, true);
                conn.key(vk, false);
                mods.consumed();
                ui.post(this::clearInput);
                return;
            }
            conn.text(added);
            if (mods.anyActive()) mods.consumed();
        }
        if (now.indexOf('\n') >= 0 || now.length() > 200) ui.post(this::clearInput);
    }

    private void clearInput() {
        ignoreWatcher = true;
        input.setText("");
        lastText = "";
        ignoreWatcher = false;
    }

    private boolean onInputKey(View v, int keyCode, KeyEvent e) {
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (keyCode == KeyEvent.KEYCODE_DEL) {
            if (input.length() > 0) return false; // the box deletes; the watcher sends Backspace
            if (down) {
                conn.key(Vk.BACK, true);
                conn.key(Vk.BACK, false);
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            if (down) {
                conn.key(Vk.RETURN, true);
                conn.key(Vk.RETURN, false);
                mods.consumed();
                clearInput();
            }
            return true;
        }
        int vk = Vk.fromKeyCode(keyCode);
        if (vk < 0) return false;
        // hardware keyboard shortcuts such as Ctrl+C
        if (e.isCtrlPressed() || e.isAltPressed() || e.isMetaPressed()) {
            if (down) {
                int m = (e.isCtrlPressed() ? Proto.MOD_CTRL : 0) | (e.isShiftPressed() ? Proto.MOD_SHIFT : 0)
                        | (e.isAltPressed() ? Proto.MOD_ALT : 0) | (e.isMetaPressed() ? Proto.MOD_WIN : 0);
                conn.press(vk, m);
            }
            return true;
        }
        if (Vk.isNonText(keyCode)) {
            conn.key(vk, down);
            if (!down) mods.consumed();
            return true;
        }
        return false;
    }

    private void hideIme() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null && input != null) imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
        if (input != null) input.clearFocus();
    }

    // ------------------------------------------------------------------ lifecycle & status

    @Override
    protected void onStart() {
        super.onStart();
        haptics = prefs.haptics();
        pad.applyPrefs(prefs);
        buttons.applyPrefs(prefs);
        keyboard.applyPrefs(prefs);
        applyInputType();
        if (prefs.keepScreenOn()) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        mods.addListener(this);
        conn.addListener(this);
        pinPromptShown = false;
        started = true;
        if (prefs.hasServer()) {
            conn.connect(prefs.host(), prefs.port(), prefs.pin(), Prefs.deviceName());
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (handleConnectIntent(intent) && started) {
            pinPromptShown = false;
            conn.connect(prefs.host(), prefs.port(), prefs.pin(), Prefs.deviceName());
        }
    }

    /** "Connect to <PC>" launcher / home-screen shortcut: switch to that PC. */
    private boolean handleConnectIntent(Intent intent) {
        if (intent == null || !Shortcuts.ACTION_CONNECT.equals(intent.getAction())) return false;
        String host = intent.getStringExtra(Shortcuts.EXTRA_HOST);
        int port = intent.getIntExtra(Shortcuts.EXTRA_PORT, Proto.TCP_PORT);
        intent.setAction(Intent.ACTION_MAIN); // don't handle it again on recreation
        Prefs.SavedPc pc = host == null ? null : prefs.find(host, port);
        if (pc == null) {
            Toast.makeText(this, "That PC isn't saved anymore", Toast.LENGTH_LONG).show();
            return false;
        }
        prefs.setServer(pc.host, pc.port, pc.pin, pc.customName ? "" : pc.name);
        return true;
    }

    @Override
    protected void onStop() {
        started = false;
        conn.removeListener(this);
        mods.removeListener(this);
        if (!isChangingConfigurations()) {
            conn.disconnect();
            mods.reset();
        }
        super.onStop();
    }

    @Override
    public void onConnectionState(Connection.State state, String detail) {
        runOnUiThread(() -> showState(state, detail));
    }

    private void showState(Connection.State state, String detail) {
        String name = prefs.serverName().isEmpty() ? prefs.host() : prefs.serverName();
        int dot;
        switch (state) {
            case CONNECTED:
                dot = Ui.GOOD;
                if (lastState != Connection.State.CONNECTED) {
                    mods.reset();
                    // keep the saved list fresh (moves this PC to the top, keeps a custom name)
                    prefs.remember(prefs.host(), prefs.port(), prefs.pin(), detail);
                }
                String shown = prefs.serverName();
                statusText.setText(shown.isEmpty() ? detail : shown);
                statusDetail.setText("Connected · " + prefs.host());
                break;
            case CONNECTING:
                dot = Ui.WARN;
                statusText.setText("Connecting…");
                statusDetail.setText(name);
                break;
            case UNREACHABLE:
                dot = Ui.BAD;
                statusText.setText("Can't reach " + name);
                statusDetail.setText(detail + " Retrying…");
                break;
            case WRONG_PIN:
                dot = Ui.BAD;
                statusText.setText("Wrong PIN");
                statusDetail.setText("Tap to enter the PIN shown on the PC");
                if (!pinPromptShown) {
                    pinPromptShown = true;
                    startActivity(new Intent(this, ConnectActivity.class).putExtra(ConnectActivity.EXTRA_ERROR, detail));
                }
                break;
            case LOCKED:
                dot = Ui.BAD;
                statusText.setText("Blocked for 5 minutes");
                statusDetail.setText(detail);
                break;
            default:
                dot = Ui.DIM;
                statusText.setText("Not connected");
                statusDetail.setText(prefs.hasServer() ? name : "Tap here to pick your PC");
                break;
        }
        statusDot.setBackground(Ui.round(dot, Ui.dp(this, 5)));
        lastState = state;
    }
}
