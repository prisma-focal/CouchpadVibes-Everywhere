package com.couchpadvibes.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.TypedValue;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import com.couchpadvibes.app.net.Connection;

/**
 * Left | wheel | Right buttons under the touchpad. Buttons are really held while touched,
 * so you can hold Left with one finger and move the pointer with another (drag).
 * The middle strip is a scroll wheel: drag up/down to scroll, tap for middle click.
 */
public class MouseButtonsView extends View {
    private static final int LEFT = 0, MID = 1, RIGHT = 2;
    private static final float MID_WEIGHT = 0.5f;

    private final Connection conn = Connection.get();
    private final float density;
    private final Paint key = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final int[] pressCount = new int[3];
    private final int[] zoneOfPointer = new int[32];
    private boolean haptics = true;
    private boolean natural = true;
    private float scrollSpeed = 1f;

    // middle wheel
    private int wheelPointer = -1;
    private float wheelLastY, wheelTravel, wheelRem;

    public MouseButtonsView(Context c) {
        super(c);
        density = getResources().getDisplayMetrics().density;
        label.setColor(Ui.DIM);
        label.setTextAlign(Paint.Align.CENTER);
        label.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 13, getResources().getDisplayMetrics()));
        for (int i = 0; i < zoneOfPointer.length; i++) zoneOfPointer[i] = -1;
    }

    void applyPrefs(Prefs p) {
        haptics = p.haptics();
        natural = p.naturalScroll();
        scrollSpeed = p.scrollSpeed();
    }

    private float unit() {
        return getWidth() / (2f + MID_WEIGHT);
    }

    private int zoneAt(float x) {
        float u = unit();
        if (x < u) return LEFT;
        if (x < u * (1 + MID_WEIGHT)) return MID;
        return RIGHT;
    }

    @Override
    protected void onDraw(Canvas c) {
        float u = unit(), gap = 4 * density, rad = 14 * density, h = getHeight();
        float[] x0 = {0, u, u * (1 + MID_WEIGHT)};
        float[] x1 = {u, u * (1 + MID_WEIGHT), getWidth()};
        String[] names = {"Left", "⋮", "Right"};
        for (int z = 0; z < 3; z++) {
            r.set(x0[z] + (z == 0 ? 0 : gap / 2), 0, x1[z] - (z == 2 ? 0 : gap / 2), h);
            key.setColor(pressCount[z] > 0 ? Ui.ACCENT : (z == MID ? Ui.SURFACE2 : Ui.SURFACE));
            c.drawRoundRect(r, rad, rad, key);
            label.setColor(pressCount[z] > 0 ? 0xFFFFFFFF : Ui.DIM);
            c.drawText(names[z], r.centerX(), r.centerY() - (label.descent() + label.ascent()) / 2, label);
        }
    }

    private void feedback() {
        if (haptics) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    private static String btn(int zone) {
        return zone == LEFT ? "L" : "R";
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                int idx = e.getActionIndex();
                int id = e.getPointerId(idx);
                if (id >= zoneOfPointer.length) return true;
                int z = zoneAt(e.getX(idx));
                zoneOfPointer[id] = z;
                pressCount[z]++;
                if (z == MID) {
                    wheelPointer = id;
                    wheelLastY = e.getY(idx);
                    wheelTravel = 0;
                    wheelRem = 0;
                } else if (pressCount[z] == 1) {
                    conn.button(btn(z), true);
                    feedback();
                }
                getParent().requestDisallowInterceptTouchEvent(true);
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (wheelPointer >= 0) {
                    int idx = e.findPointerIndex(wheelPointer);
                    if (idx >= 0) {
                        float y = e.getY(idx), dy = y - wheelLastY;
                        wheelLastY = y;
                        wheelTravel += Math.abs(dy) / density;
                        float units = (natural ? dy : -dy) / density * 4f * scrollSpeed + wheelRem;
                        int iu = (int) units;
                        wheelRem = units - iu;
                        if (wheelTravel > 6) conn.scroll(0, iu);
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (action == MotionEvent.ACTION_CANCEL) {
                    for (int i = 0; i < e.getPointerCount(); i++) release(e.getPointerId(i), true);
                } else {
                    release(e.getPointerId(e.getActionIndex()), false);
                }
                invalidate();
                return true;
            }
            default:
                return super.onTouchEvent(e);
        }
    }

    private void release(int id, boolean cancel) {
        if (id >= zoneOfPointer.length || zoneOfPointer[id] < 0) return;
        int z = zoneOfPointer[id];
        zoneOfPointer[id] = -1;
        pressCount[z] = Math.max(0, pressCount[z] - 1);
        if (z == MID) {
            if (id == wheelPointer) {
                if (!cancel && wheelTravel <= 6) {
                    conn.click("M");
                    StickyMods.get().consumed();
                    feedback();
                }
                wheelPointer = -1;
            }
        } else if (pressCount[z] == 0) {
            conn.button(btn(z), false);
            StickyMods.get().consumed();
        }
    }
}
