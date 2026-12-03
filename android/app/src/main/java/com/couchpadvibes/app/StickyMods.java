package com.couchpadvibes.app;

import com.couchpadvibes.app.net.Connection;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Modifier keys that behave like an accessibility "sticky keys" keyboard:
 *  - hold it while pressing another key: normal combo
 *  - tap it: it stays pressed for the next key / click (one-shot)
 *  - double-tap it: locked on until tapped again
 * The modifier is really held down on the PC while active, so Ctrl+click etc. work.
 */
final class StickyMods {
    static final int NONE = 0, HELD = 1, LATCHED = 2, LOCKED = 3, RELEASING = 4;
    private static final long DOUBLE_TAP_MS = 350;

    interface Listener { void onModsChanged(); }

    private static final StickyMods INSTANCE = new StickyMods();
    static StickyMods get() { return INSTANCE; }

    private final Map<Integer, Integer> state = new HashMap<>();
    private final Map<Integer, Boolean> used = new HashMap<>();
    private final Map<Integer, Long> latchTime = new HashMap<>();
    private final List<Listener> listeners = new ArrayList<>();
    private final Connection conn = Connection.get();

    void addListener(Listener l) { listeners.add(l); }
    void removeListener(Listener l) { listeners.remove(l); }

    private void changed() {
        for (Listener l : new ArrayList<>(listeners)) l.onModsChanged();
    }

    int state(int vk) {
        Integer s = state.get(vk);
        return s == null ? NONE : s;
    }

    boolean isActive(int vk) { return state(vk) != NONE; }

    boolean anyActive() {
        for (int s : state.values()) if (s != NONE) return true;
        return false;
    }

    boolean shiftActive() {
        return isActive(Vk.LSHIFT) || isActive(Vk.RSHIFT);
    }

    void onDown(int vk) {
        int s = state(vk);
        long now = System.currentTimeMillis();
        if (s == NONE) {
            conn.key(vk, true);
            state.put(vk, HELD);
            used.put(vk, false);
        } else if (s == LATCHED) {
            Long t = latchTime.get(vk);
            state.put(vk, (t != null && now - t < DOUBLE_TAP_MS) ? LOCKED : RELEASING);
        } else if (s == LOCKED) {
            state.put(vk, RELEASING);
        }
        changed();
    }

    void onUp(int vk) {
        int s = state(vk);
        if (s == HELD) {
            Boolean u = used.get(vk);
            if (u != null && u) {
                conn.key(vk, false);
                state.put(vk, NONE);
            } else {
                state.put(vk, LATCHED);
                latchTime.put(vk, System.currentTimeMillis());
            }
        } else if (s == RELEASING) {
            conn.key(vk, false);
            state.put(vk, NONE);
        }
        changed();
    }

    /** Call after any non-modifier key or click was sent: one-shot modifiers let go. */
    void consumed() {
        boolean any = false;
        for (Map.Entry<Integer, Integer> e : state.entrySet()) {
            int vk = e.getKey();
            if (e.getValue() == HELD) {
                used.put(vk, true);
            } else if (e.getValue() == LATCHED) {
                conn.key(vk, false);
                e.setValue(NONE);
                any = true;
            }
        }
        if (any) changed();
    }

    /** Forget everything (the PC releases held keys itself when the connection drops). */
    void reset() {
        state.clear();
        used.clear();
        changed();
    }
}
