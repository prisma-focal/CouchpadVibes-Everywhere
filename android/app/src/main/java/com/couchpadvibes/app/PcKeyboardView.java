package com.couchpadvibes.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import com.couchpadvibes.app.net.Connection;

import java.util.ArrayList;
import java.util.List;

/**
 * A full-size PC keyboard (US labels). Every key sends real key-down / key-up, so holding keys,
 * combos and games work. Modifiers are sticky (tap = next key, double-tap = lock).
 * Note: letters/digits are layout-independent; symbol keys follow the PC's keyboard layout.
 */
public class PcKeyboardView extends View implements StickyMods.Listener {

    private static final class Key {
        final String label, shiftLabel;
        final int vk;
        final float width;
        final RectF rect = new RectF();

        Key(String label, String shiftLabel, int vk, float width) {
            this.label = label;
            this.shiftLabel = shiftLabel;
            this.vk = vk;
            this.width = width;
        }
    }

    private final List<List<Key>> rows = new ArrayList<>();
    private final Connection conn = Connection.get();
    private final StickyMods mods = StickyMods.get();
    private final float density;
    private final Paint keyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint smallPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lockPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Key[] keyOfPointer = new Key[32];
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Key repeatKey;
    private boolean haptics = true;

    private final Runnable repeat = new Runnable() {
        @Override
        public void run() {
            if (repeatKey == null) return;
            conn.key(repeatKey.vk, true);
            handler.postDelayed(this, 45);
        }
    };

    public PcKeyboardView(Context c) {
        super(c);
        density = getResources().getDisplayMetrics().density;
        textPaint.setColor(Ui.FG);
        textPaint.setTextAlign(Paint.Align.CENTER);
        smallPaint.setColor(Ui.DIM);
        smallPaint.setTextAlign(Paint.Align.LEFT);
        lockPaint.setColor(0xFFFFFFFF);
        buildLayout();
    }

    void applyPrefs(Prefs p) {
        haptics = p.haptics();
    }

    private List<Key> row(Object... spec) {
        // spec: label, shiftLabel, vk, width ...
        List<Key> r = new ArrayList<>();
        for (int i = 0; i < spec.length; i += 4)
            r.add(new Key((String) spec[i], (String) spec[i + 1], (Integer) spec[i + 2], ((Number) spec[i + 3]).floatValue()));
        rows.add(r);
        return r;
    }

    private void buildLayout() {
        List<Key> f = new ArrayList<>();
        f.add(new Key("Esc", null, Vk.ESCAPE, 1));
        for (int i = 1; i <= 12; i++) f.add(new Key("F" + i, null, Vk.F1 + i - 1, 1));
        f.add(new Key("Ins", null, Vk.INSERT, 1));
        f.add(new Key("Del", null, Vk.DELETE, 1));
        rows.add(f);
        row("`", "~", Vk.OEM_3, 1, "1", "!", (int) '1', 1, "2", "@", (int) '2', 1, "3", "#", (int) '3', 1,
                "4", "$", (int) '4', 1, "5", "%", (int) '5', 1, "6", "^", (int) '6', 1, "7", "&", (int) '7', 1,
                "8", "*", (int) '8', 1, "9", "(", (int) '9', 1, "0", ")", (int) '0', 1, "-", "_", Vk.OEM_MINUS, 1,
                "=", "+", Vk.OEM_PLUS, 1, "⌫", null, Vk.BACK, 2);
        row("Tab", null, Vk.TAB, 1.5, "q", "Q", (int) 'Q', 1, "w", "W", (int) 'W', 1, "e", "E", (int) 'E', 1,
                "r", "R", (int) 'R', 1, "t", "T", (int) 'T', 1, "y", "Y", (int) 'Y', 1, "u", "U", (int) 'U', 1,
                "i", "I", (int) 'I', 1, "o", "O", (int) 'O', 1, "p", "P", (int) 'P', 1, "[", "{", Vk.OEM_4, 1,
                "]", "}", Vk.OEM_6, 1, "\\", "|", Vk.OEM_5, 1.5);
        row("Caps", null, Vk.CAPITAL, 1.75, "a", "A", (int) 'A', 1, "s", "S", (int) 'S', 1, "d", "D", (int) 'D', 1,
                "f", "F", (int) 'F', 1, "g", "G", (int) 'G', 1, "h", "H", (int) 'H', 1, "j", "J", (int) 'J', 1,
                "k", "K", (int) 'K', 1, "l", "L", (int) 'L', 1, ";", ":", Vk.OEM_1, 1, "'", "\"", Vk.OEM_7, 1,
                "Enter", null, Vk.RETURN, 2.25);
        row("Shift", null, Vk.LSHIFT, 2.25, "z", "Z", (int) 'Z', 1, "x", "X", (int) 'X', 1, "c", "C", (int) 'C', 1,
                "v", "V", (int) 'V', 1, "b", "B", (int) 'B', 1, "n", "N", (int) 'N', 1, "m", "M", (int) 'M', 1,
                ",", "<", Vk.OEM_COMMA, 1, ".", ">", Vk.OEM_PERIOD, 1, "/", "?", Vk.OEM_2, 1, "↑", null, Vk.UP, 1,
                "Shift", null, Vk.RSHIFT, 1.75);
        row("Ctrl", null, Vk.LCONTROL, 1.5, "Win", null, Vk.LWIN, 1.25, "Alt", null, Vk.LMENU, 1.25,
                "", null, Vk.SPACE, 5.5, "AltGr", null, Vk.RMENU, 1.25, "Ctrl", null, Vk.RCONTROL, 1.25,
                "←", null, Vk.LEFT, 1, "↓", null, Vk.DOWN, 1, "→", null, Vk.RIGHT, 1);
    }

    /** Key height / key width. Real keyboards are about 1:1; a bit flatter saves space. */
    private static final float KEY_RATIO = 0.9f;
    private static final float UNITS_PER_ROW = 15f;

    /** Height that keeps keys at their natural shape for the given width. */
    int desiredHeight(int width) {
        return Math.round(rows.size() * (width / UNITS_PER_ROW) * KEY_RATIO);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getSize(widthSpec);
        setMeasuredDimension(w, resolveSize(desiredHeight(w), heightSpec));
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        float pad = 2 * density;
        float rowH = (h - pad) / rows.size();
        for (int ri = 0; ri < rows.size(); ri++) {
            List<Key> r = rows.get(ri);
            float total = 0;
            for (Key k : r) total += k.width;
            float unit = (w - pad) / total, x = pad / 2;
            float y = pad / 2 + ri * rowH;
            for (Key k : r) {
                k.rect.set(x + pad, y + pad, x + k.width * unit - pad, y + rowH - pad);
                x += k.width * unit;
            }
        }
        float keyH = rowH - 2 * pad;
        textPaint.setTextSize(Math.min(keyH * 0.42f, 18 * density));
        smallPaint.setTextSize(Math.min(keyH * 0.26f, 11 * density));
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        mods.addListener(this);
    }

    @Override
    protected void onDetachedFromWindow() {
        mods.removeListener(this);
        stopRepeat();
        super.onDetachedFromWindow();
    }

    @Override
    public void onModsChanged() {
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        boolean shift = mods.shiftActive();
        float rad = 6 * density;
        for (List<Key> r : rows) {
            for (Key k : r) {
                boolean pressed = isPressed(k);
                int ms = Vk.isModifier(k.vk) ? mods.state(k.vk) : StickyMods.NONE;
                int color;
                if (pressed || ms == StickyMods.HELD || ms == StickyMods.LOCKED) color = Ui.ACCENT;
                else if (ms == StickyMods.LATCHED) color = Ui.ACCENT_DIM;
                else if (k.width > 1 || k.label.length() > 1 && k.vk != Vk.SPACE) color = Ui.SURFACE2;
                else color = Ui.SURFACE3;
                keyPaint.setColor(color);
                c.drawRoundRect(k.rect, rad, rad, keyPaint);

                String main = k.label;
                if (k.shiftLabel != null && shift) main = k.shiftLabel;
                float ty = k.rect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2;
                boolean small = main.length() > 2;
                float saved = textPaint.getTextSize();
                if (small) textPaint.setTextSize(saved * 0.72f);
                if (small) ty = k.rect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2;
                c.drawText(main, k.rect.centerX(), ty, textPaint);
                textPaint.setTextSize(saved);

                if (k.shiftLabel != null && !shift && !Character.isLetter(k.label.charAt(0))) {
                    c.drawText(k.shiftLabel, k.rect.left + 3 * density, k.rect.top + smallPaint.getTextSize() + 1 * density, smallPaint);
                }
                if (ms == StickyMods.LOCKED) {
                    float w = k.rect.width() * 0.3f;
                    c.drawRect(k.rect.centerX() - w / 2, k.rect.bottom - 4 * density, k.rect.centerX() + w / 2, k.rect.bottom - 2.5f * density, lockPaint);
                }
            }
        }
    }

    private boolean isPressed(Key k) {
        for (Key p : keyOfPointer) if (p == k) return true;
        return false;
    }

    private Key keyAt(float x, float y) {
        Key best = null;
        float bestD = Float.MAX_VALUE;
        for (List<Key> r : rows)
            for (Key k : r) {
                if (k.rect.contains(x, y)) return k;
                float dx = Math.max(Math.max(k.rect.left - x, 0), x - k.rect.right);
                float dy = Math.max(Math.max(k.rect.top - y, 0), y - k.rect.bottom);
                float d = dx * dx + dy * dy;
                if (d < bestD) { bestD = d; best = k; }
            }
        return bestD < (12 * density) * (12 * density) ? best : null;
    }

    private void stopRepeat() {
        repeatKey = null;
        handler.removeCallbacks(repeat);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                int idx = e.getActionIndex();
                int id = e.getPointerId(idx);
                if (id >= keyOfPointer.length) return true;
                Key k = keyAt(e.getX(idx), e.getY(idx));
                if (k == null) return true;
                keyOfPointer[id] = k;
                if (haptics) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                if (Vk.isModifier(k.vk)) {
                    mods.onDown(k.vk);
                } else {
                    conn.key(k.vk, true);
                    stopRepeat();
                    if (k.vk != Vk.CAPITAL) {
                        repeatKey = k;
                        handler.postDelayed(repeat, 450);
                    }
                }
                getParent().requestDisallowInterceptTouchEvent(true);
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (action == MotionEvent.ACTION_CANCEL) {
                    for (int i = 0; i < e.getPointerCount(); i++) release(e.getPointerId(i));
                } else {
                    release(e.getPointerId(e.getActionIndex()));
                }
                invalidate();
                return true;
            }
            default:
                return true;
        }
    }

    private void release(int id) {
        if (id >= keyOfPointer.length) return;
        Key k = keyOfPointer[id];
        keyOfPointer[id] = null;
        if (k == null) return;
        if (Vk.isModifier(k.vk)) {
            mods.onUp(k.vk);
        } else {
            if (repeatKey == k) stopRepeat();
            conn.key(k.vk, false);
            mods.consumed();
        }
    }
}
