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
import com.couchpadvibes.app.net.Proto;

/**
 * Laptop-style touchpad.
 *  1 finger move ........ pointer          1 finger tap ...... left click
 *  tap, then touch+drag . drag (hold left) 2 finger tap ...... right click
 *  2 finger move ........ scroll (+fling)  3 finger tap ...... middle click
 *  pinch ................ zoom (Ctrl+wheel)
 *  3 finger swipe ....... up: Task View, down: desktop, left/right: switch app
 */
public class TouchpadView extends View {
    private static final float BASE_GAIN = 1.6f;      // PC counts per dp at sensitivity 1
    private static final float SCROLL_PER_DP = 3.0f;  // wheel units per dp (120 = one notch)
    private static final long TAP_MS = 280;
    private static final long MULTI_TAP_MS = 400;
    private static final long DRAG_WINDOW_MS = 300;

    private final Connection conn = Connection.get();
    private final float density;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fingerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    // settings
    private float sensitivity = 1f, accel = 0.8f, scrollSpeed = 1f;
    private boolean natural = true, tapToClick = true, momentum = true, gestures = true, haptics = true;

    // gesture state
    private int maxPointers;
    private long downTime;
    private boolean moved;
    private float travelDp;
    private float lastX, lastY;
    private long lastMoveTime;
    private float remX, remY;
    private boolean dragging;
    private long lastTapUp;
    private float lastTapX, lastTapY;

    // multi-finger
    private static final int MULTI_NONE = 0, MULTI_SCROLL = 1, MULTI_ZOOM = 2, MULTI_SWIPE = 3;
    private int multiMode;
    private float startCx, startCy, lastCx, lastCy, startSpread, lastSpread;
    private long lastMultiTime;
    private int scrollAxis; // 0 both, 1 vertical, 2 horizontal
    private float scrollRemX, scrollRemY, velX, velY; // velocity in wheel units per ms
    private boolean swipeDone;

    // momentum
    private float flingVx, flingVy, flingRemX, flingRemY;
    private long flingLast;
    private final Runnable flingTick = new Runnable() {
        @Override
        public void run() {
            long now = System.currentTimeMillis();
            float dt = Math.min(40, Math.max(1, now - flingLast));
            flingLast = now;
            flingRemX += flingVx * dt;
            flingRemY += flingVy * dt;
            int ix = (int) flingRemX, iy = (int) flingRemY;
            flingRemX -= ix;
            flingRemY -= iy;
            conn.scroll(ix, iy);
            float decay = (float) Math.pow(0.996, dt);
            flingVx *= decay;
            flingVy *= decay;
            if (Math.abs(flingVx) + Math.abs(flingVy) > 0.04f) postOnAnimation(this);
        }
    };

    private final float[] fx = new float[10], fy = new float[10];
    private int fingers;

    public TouchpadView(Context c) {
        super(c);
        density = getResources().getDisplayMetrics().density;
        fill.setColor(Ui.SURFACE);
        dotPaint.setColor(0x14FFFFFF);
        hintPaint.setColor(0x55FFFFFF);
        hintPaint.setTextAlign(Paint.Align.CENTER);
        hintPaint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 13, getResources().getDisplayMetrics()));
        fingerPaint.setColor(0x337C5CFF);
        setHapticFeedbackEnabled(true);
    }

    void applyPrefs(Prefs p) {
        sensitivity = p.sensitivity();
        accel = p.acceleration();
        scrollSpeed = p.scrollSpeed();
        natural = p.naturalScroll();
        tapToClick = p.tapToClick();
        momentum = p.momentum();
        gestures = p.gestures();
        haptics = p.haptics();
    }

    // ------------------------------------------------------------------ drawing

    @Override
    protected void onDraw(Canvas c) {
        float r = 18 * density;
        rect.set(0, 0, getWidth(), getHeight());
        c.drawRoundRect(rect, r, r, fill);
        float step = 22 * density;
        float dr = 1.2f * density;
        for (float y = step; y < getHeight(); y += step)
            for (float x = step; x < getWidth(); x += step)
                c.drawCircle(x, y, dr, dotPaint);
        if (fingers == 0) {
            float cy = getHeight() / 2f;
            float lh = hintPaint.getTextSize() * 1.5f;
            if (getHeight() > 260 * density) {
                c.drawText("Tap: click  ·  Two-finger tap: right click", getWidth() / 2f, cy - lh, hintPaint);
                c.drawText("Two fingers: scroll  ·  Pinch: zoom", getWidth() / 2f, cy, hintPaint);
                c.drawText("Double-tap & drag: select / move", getWidth() / 2f, cy + lh, hintPaint);
            } else {
                c.drawText("Touchpad", getWidth() / 2f, cy, hintPaint);
            }
        } else {
            for (int i = 0; i < fingers; i++) c.drawCircle(fx[i], fy[i], 26 * density, fingerPaint);
        }
    }

    private void trackFingers(MotionEvent e, int skipIndex) {
        int n = 0;
        for (int i = 0; i < e.getPointerCount() && n < fx.length; i++) {
            if (i == skipIndex) continue;
            fx[n] = e.getX(i);
            fy[n] = e.getY(i);
            n++;
        }
        fingers = n;
        invalidate();
    }

    // ------------------------------------------------------------------ input

    private void feedback() {
        if (haptics) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    private void click(String b) {
        conn.click(b);
        StickyMods.get().consumed();
        feedback();
    }

    private float centroidX(MotionEvent e, int skip) {
        float s = 0;
        int n = 0;
        for (int i = 0; i < e.getPointerCount(); i++) if (i != skip) { s += e.getX(i); n++; }
        return n == 0 ? 0 : s / n;
    }

    private float centroidY(MotionEvent e, int skip) {
        float s = 0;
        int n = 0;
        for (int i = 0; i < e.getPointerCount(); i++) if (i != skip) { s += e.getY(i); n++; }
        return n == 0 ? 0 : s / n;
    }

    private float spread(MotionEvent e, int skip) {
        float cx = centroidX(e, skip), cy = centroidY(e, skip), s = 0;
        int n = 0;
        for (int i = 0; i < e.getPointerCount(); i++) {
            if (i == skip) continue;
            s += (float) Math.hypot(e.getX(i) - cx, e.getY(i) - cy);
            n++;
        }
        return n == 0 ? 0 : s / n;
    }

    private void startMulti(MotionEvent e, int skip) {
        startCx = lastCx = centroidX(e, skip);
        startCy = lastCy = centroidY(e, skip);
        startSpread = lastSpread = spread(e, skip);
        lastMultiTime = e.getEventTime();
        multiMode = MULTI_NONE;
        scrollRemX = scrollRemY = 0;
        velX = velY = 0;
        swipeDone = false;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        long t = e.getEventTime();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                removeCallbacks(flingTick);
                maxPointers = 1;
                downTime = t;
                moved = false;
                travelDp = 0;
                lastX = e.getX();
                lastY = e.getY();
                lastMoveTime = t;
                remX = remY = 0;
                multiMode = MULTI_NONE;
                if (tapToClick && t - lastTapUp < DRAG_WINDOW_MS
                        && Math.hypot(e.getX() - lastTapX, e.getY() - lastTapY) < 60 * density) {
                    dragging = true;
                    conn.button("L", true);
                }
                getParent().requestDisallowInterceptTouchEvent(true);
                trackFingers(e, -1);
                return true;
            }
            case MotionEvent.ACTION_POINTER_DOWN: {
                maxPointers = Math.max(maxPointers, e.getPointerCount());
                startMulti(e, -1);
                trackFingers(e, -1);
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                int n = e.getPointerCount();
                if (n == 1) {
                    float x = e.getX(), y = e.getY();
                    float dx = x - lastX, dy = y - lastY;
                    lastX = x;
                    lastY = y;
                    long dt = Math.max(1, t - lastMoveTime);
                    lastMoveTime = t;
                    if (maxPointers == 1) {
                        travelDp += (float) Math.hypot(dx, dy) / density;
                        if (!moved && travelDp > 7) moved = true;
                        if (moved) pointerMove(dx, dy, dt);
                    }
                } else if (n == 2 && maxPointers == 2) {
                    twoFingers(e, t);
                } else if (n >= 3) {
                    threeFingers(e);
                }
                trackFingers(e, -1);
                return true;
            }
            case MotionEvent.ACTION_POINTER_UP: {
                int idx = e.getActionIndex();
                if (e.getPointerCount() - 1 >= 2) {
                    startMulti(e, idx);
                    multiMode = MULTI_SWIPE == multiMode ? MULTI_SWIPE : MULTI_NONE;
                } else {
                    int keep = idx == 0 ? 1 : 0;
                    lastX = e.getX(keep);
                    lastY = e.getY(keep);
                    lastMoveTime = t;
                }
                trackFingers(e, idx);
                return true;
            }
            case MotionEvent.ACTION_UP: {
                long dur = t - downTime;
                if (dragging) {
                    conn.button("L", false);
                    StickyMods.get().consumed();
                    dragging = false;
                    lastTapUp = 0;
                } else if (tapToClick && !moved && dur < (maxPointers == 1 ? TAP_MS : MULTI_TAP_MS)) {
                    if (maxPointers == 1) {
                        click("L");
                        lastTapUp = t;
                        lastTapX = e.getX();
                        lastTapY = e.getY();
                    } else if (maxPointers == 2) {
                        click("R");
                    } else {
                        click("M");
                    }
                } else if (multiMode == MULTI_SCROLL && momentum && t - lastMultiTime < 80) {
                    startFling();
                }
                fingers = 0;
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_CANCEL: {
                if (dragging) {
                    conn.button("L", false);
                    dragging = false;
                }
                fingers = 0;
                invalidate();
                return true;
            }
            default:
                return super.onTouchEvent(e);
        }
    }

    private void pointerMove(float dx, float dy, long dt) {
        float ddx = dx / density, ddy = dy / density;
        float speed = (float) Math.hypot(ddx, ddy) / dt; // dp per ms
        float gain = BASE_GAIN * sensitivity * (1f + accel * Math.min(speed, 2.5f));
        float mx = ddx * gain + remX, my = ddy * gain + remY;
        int ix = (int) mx, iy = (int) my;
        remX = mx - ix;
        remY = my - iy;
        conn.move(ix, iy);
    }

    private void twoFingers(MotionEvent e, long t) {
        float cx = centroidX(e, -1), cy = centroidY(e, -1), sp = spread(e, -1);
        float dcx = cx - lastCx, dcy = cy - lastCy;
        lastCx = cx;
        lastCy = cy;
        long dt = Math.max(1, t - lastMultiTime);
        lastMultiTime = t;

        if (multiMode == MULTI_NONE) {
            float moveDp = (float) Math.hypot(cx - startCx, cy - startCy) / density;
            float spreadDp = Math.abs(sp - startSpread) / density;
            if (spreadDp > 14 && spreadDp > moveDp * 1.3f) {
                multiMode = MULTI_ZOOM;
                lastSpread = sp;
                moved = true;
            } else if (moveDp > 8) {
                multiMode = MULTI_SCROLL;
                moved = true;
                float ax = Math.abs(cx - startCx), ay = Math.abs(cy - startCy);
                scrollAxis = ay > ax * 2 ? 1 : (ax > ay * 2 ? 2 : 0);
            }
            return;
        }
        if (multiMode == MULTI_SCROLL) {
            float k = SCROLL_PER_DP * scrollSpeed / density;
            float sy = (natural ? dcy : -dcy) * k;
            float sx = (natural ? -dcx : dcx) * k;
            if (scrollAxis == 1) sx = 0;
            if (scrollAxis == 2) sy = 0;
            scrollRemX += sx;
            scrollRemY += sy;
            int ix = (int) scrollRemX, iy = (int) scrollRemY;
            scrollRemX -= ix;
            scrollRemY -= iy;
            conn.scroll(ix, iy);
            velX = 0.5f * velX + 0.5f * (sx / dt);
            velY = 0.5f * velY + 0.5f * (sy / dt);
        } else if (multiMode == MULTI_ZOOM && lastSpread > 0) {
            float ratio = sp / lastSpread;
            if (ratio > 1.15f) {
                conn.zoom(120);
                lastSpread = sp;
            } else if (ratio < 1f / 1.15f) {
                conn.zoom(-120);
                lastSpread = sp;
            }
        }
    }

    private void threeFingers(MotionEvent e) {
        float cx = centroidX(e, -1), cy = centroidY(e, -1);
        float dx = (cx - startCx) / density, dy = (cy - startCy) / density;
        if (Math.hypot(dx, dy) > 10) moved = true;
        if (!gestures || swipeDone || Math.hypot(dx, dy) < 70) return;
        multiMode = MULTI_SWIPE;
        swipeDone = true;
        if (Math.abs(dy) > Math.abs(dx)) {
            if (dy < 0) conn.press(Vk.TAB, Proto.MOD_WIN);      // Task View
            else conn.press('D', Proto.MOD_WIN);                // show desktop
        } else {
            conn.press(Vk.TAB, Proto.MOD_ALT);                  // previous app
        }
        feedback();
    }

    private void startFling() {
        flingVx = velX;
        flingVy = velY;
        if (Math.abs(flingVx) + Math.abs(flingVy) < 0.3f) return;
        flingRemX = flingRemY = 0;
        flingLast = System.currentTimeMillis();
        postOnAnimation(flingTick);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(flingTick);
        super.onDetachedFromWindow();
    }
}
