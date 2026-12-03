package com.couchpadvibes.app;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.drawable.Icon;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * "Connect to <PC>" shortcuts: shown when you long-press the app icon, and can be pinned to the
 * home screen for one-tap connect.
 */
final class Shortcuts {
    static final String ACTION_CONNECT = "com.couchpadvibes.app.CONNECT";
    static final String EXTRA_HOST = "host";
    static final String EXTRA_PORT = "port";
    private static final int MAX_DYNAMIC = 4;

    private Shortcuts() {}

    private static String id(Prefs.SavedPc pc) {
        return "pc:" + pc.key();
    }

    private static ShortcutInfo info(Context c, Prefs.SavedPc pc) {
        Intent i = new Intent(ACTION_CONNECT)
                .setClass(c, MainActivity.class)
                .putExtra(EXTRA_HOST, pc.host)
                .putExtra(EXTRA_PORT, pc.port)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
        String label = pc.label();
        String shortLabel = label.length() > 12 ? label.substring(0, 11) + "…" : label;
        return new ShortcutInfo.Builder(c, id(pc))
                .setShortLabel(shortLabel)
                .setLongLabel("Connect to " + label)
                .setIcon(Icon.createWithResource(c, R.drawable.ic_shortcut_pc))
                .setIntent(i)
                .build();
    }

    /** Keeps launcher shortcuts in sync with the saved list. Never throws. */
    static void update(Context c, List<Prefs.SavedPc> pcs) {
        try {
            ShortcutManager sm = c.getSystemService(ShortcutManager.class);
            if (sm == null) return;
            int max = Math.min(MAX_DYNAMIC, sm.getMaxShortcutCountPerActivity());
            List<ShortcutInfo> all = new ArrayList<>();
            Set<String> ids = new HashSet<>();
            for (Prefs.SavedPc pc : pcs) {
                all.add(info(c, pc));
                ids.add(id(pc));
            }
            sm.setDynamicShortcuts(all.subList(0, Math.min(max, all.size())));
            sm.updateShortcuts(all); // refresh names on pinned home-screen shortcuts
            List<String> gone = new ArrayList<>();
            for (ShortcutInfo s : sm.getPinnedShortcuts()) if (!ids.contains(s.getId())) gone.add(s.getId());
            if (!gone.isEmpty()) sm.disableShortcuts(gone, "This PC was removed from CouchpadVibes");
            if (!all.isEmpty()) sm.enableShortcuts(new ArrayList<>(ids));
        } catch (RuntimeException ignored) {
            // rate limits or launcher quirks must never break the app
        }
    }

    /** Asks the launcher to put a shortcut on the home screen. Returns false if it can't. */
    static boolean pin(Context c, Prefs.SavedPc pc) {
        try {
            ShortcutManager sm = c.getSystemService(ShortcutManager.class);
            if (sm == null || !sm.isRequestPinShortcutSupported()) return false;
            return sm.requestPinShortcut(info(c, pc), null);
        } catch (RuntimeException e) {
            return false;
        }
    }
}
