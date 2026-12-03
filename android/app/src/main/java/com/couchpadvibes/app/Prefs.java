package com.couchpadvibes.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import com.couchpadvibes.app.net.Proto;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** All saved settings, including the list of saved PCs. */
final class Prefs {

    /** A PC this phone has connected to before. */
    static final class SavedPc {
        final String host;
        final int port;
        String pin;
        String name;
        boolean customName;

        SavedPc(String host, int port, String pin, String name, boolean customName) {
            this.host = host;
            this.port = port;
            this.pin = pin;
            this.name = name;
            this.customName = customName;
        }

        String key() { return host + ":" + port; }

        String address() { return port == Proto.TCP_PORT ? host : host + ":" + port; }

        String label() { return name == null || name.isEmpty() ? address() : name; }
    }

    private final Context ctx;
    private final SharedPreferences sp;

    Prefs(Context c) {
        ctx = c.getApplicationContext();
        sp = ctx.getSharedPreferences("couchpadvibes", Context.MODE_PRIVATE);
    }

    // ------------------------------------------------------------------ current PC

    String host() { return sp.getString("host", ""); }
    int port() { return sp.getInt("port", Proto.TCP_PORT); }
    String pin() { return sp.getString("pin", ""); }
    boolean hasServer() { return !host().isEmpty() && pin().length() == 6; }

    /** Display name of the current PC (custom name if the user renamed it). */
    String serverName() {
        SavedPc p = find(host(), port());
        if (p != null) return p.label();
        return sp.getString("serverName", "");
    }

    /** Makes this the current PC and remembers it in the saved list. */
    void setServer(String host, int port, String pin, String reportedName) {
        sp.edit().putString("host", host).putInt("port", port).putString("pin", pin)
                .putString("serverName", reportedName == null ? "" : reportedName).apply();
        remember(host, port, pin, reportedName);
    }

    void forgetServer() {
        sp.edit().remove("host").remove("pin").remove("serverName").apply();
    }

    // ------------------------------------------------------------------ saved PCs

    /** Saved PCs, most recently used first. */
    List<SavedPc> savedPcs() {
        List<SavedPc> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(sp.getString("pcs", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new SavedPc(o.getString("host"), o.optInt("port", Proto.TCP_PORT), o.optString("pin"),
                        o.optString("name"), o.optBoolean("custom")));
            }
        } catch (JSONException ignored) {
            // corrupt list: start over
        }
        if (out.isEmpty() && hasServer() && !sp.getBoolean("pcsMigrated", false)) {
            // first run after the update that added saved PCs
            out.add(new SavedPc(host(), port(), pin(), sp.getString("serverName", ""), false));
            sp.edit().putBoolean("pcsMigrated", true).apply();
            store(out);
        }
        return out;
    }

    SavedPc find(String host, int port) {
        for (SavedPc p : savedPcs()) if (p.host.equals(host) && p.port == port) return p;
        return null;
    }

    private void store(List<SavedPc> list) {
        JSONArray a = new JSONArray();
        try {
            for (SavedPc p : list) {
                a.put(new JSONObject().put("host", p.host).put("port", p.port).put("pin", p.pin)
                        .put("name", p.name == null ? "" : p.name).put("custom", p.customName));
            }
        } catch (JSONException ignored) {
            return;
        }
        sp.edit().putString("pcs", a.toString()).putBoolean("pcsMigrated", true).apply();
        Shortcuts.update(ctx, list);
    }

    /** Adds or refreshes a PC and moves it to the top. A name the user chose is kept. */
    void remember(String host, int port, String pin, String reportedName) {
        List<SavedPc> list = savedPcs();
        SavedPc found = null;
        for (SavedPc p : list) if (p.host.equals(host) && p.port == port) found = p;
        if (found != null) {
            list.remove(found);
            found.pin = pin;
            if (!found.customName && reportedName != null && !reportedName.isEmpty()) found.name = reportedName;
        } else {
            found = new SavedPc(host, port, pin, reportedName == null ? "" : reportedName, false);
        }
        list.add(0, found);
        store(list);
    }

    void rename(SavedPc pc, String newName) {
        List<SavedPc> list = savedPcs();
        for (SavedPc p : list) {
            if (p.key().equals(pc.key())) {
                String n = newName == null ? "" : newName.trim();
                p.name = n;
                p.customName = !n.isEmpty();
            }
        }
        store(list);
    }

    void forget(SavedPc pc) {
        List<SavedPc> list = savedPcs();
        List<SavedPc> keep = new ArrayList<>();
        for (SavedPc p : list) if (!p.key().equals(pc.key())) keep.add(p);
        store(keep);
        if (pc.host.equals(host()) && pc.port == port()) forgetServer();
    }

    static String deviceName() {
        String m = Build.MODEL == null ? "Android" : Build.MODEL;
        return m.length() > 40 ? m.substring(0, 40) : m;
    }

    // ------------------------------------------------------------------ pointer & general

    float sensitivity() { return sp.getFloat("sensitivity", 1.0f); }
    float acceleration() { return sp.getFloat("acceleration", 0.8f); }
    float scrollSpeed() { return sp.getFloat("scrollSpeed", 1.0f); }
    boolean naturalScroll() { return sp.getBoolean("naturalScroll", true); }
    boolean tapToClick() { return sp.getBoolean("tapToClick", true); }
    boolean momentum() { return sp.getBoolean("momentum", true); }
    boolean gestures() { return sp.getBoolean("gestures", true); }
    boolean haptics() { return sp.getBoolean("haptics", true); }
    boolean keepScreenOn() { return sp.getBoolean("keepScreenOn", true); }
    boolean autocorrect() { return sp.getBoolean("autocorrect", true); }
    boolean keyboardMode() { return sp.getBoolean("keyboardMode", false); }

    void putFloat(String k, float v) { sp.edit().putFloat(k, v).apply(); }
    void putBool(String k, boolean v) { sp.edit().putBoolean(k, v).apply(); }
}
