package me.champdev.weblock;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * What belongs to a profile: Continue watching, favorites, My list, the sources and IPTV lists you added, searches, subtitle and player
 * settings, and the logins (Simkl, Trakt, subtitle keys...). What belongs to the device (cursor, downloads folder, WARP, updates, the 18+
 * lock) is not in here and stays when the profile changes. A profile's data is read from the preferences as JSON and written back.
 */
final class ProfileData {
    /** Kept in the preferences, part of a profile. */
    static final Set<String> PLAIN = new HashSet<>(java.util.Arrays.asList(
        "history", "favs", "mylist", "sources", "indexes", "searches", "sitePlays", "cats", "region",
        "iptvfav", "iptvPins", "iptvnames", "iptvhist", "hideDead",
        "subLang", "subAuto", "subSize", "subColor", "subBg", "subOffset", "subShows", "subPicks", "subTracks", "subTiming", "subBase20",
        "autoSkip", "maxQuality", "dialogLevel", "dialogBoost", "boost", "playerMode", "swipeControls", "ambient", "cleanvideo"));
    static final String[] PREFIXES = {"siteOrder:", "siteAudio:"};
    /** Part of a profile too, but they open accounts or carry a password: a server only gets them when asked to. */
    static final Set<String> SECRET = new HashSet<>(java.util.Arrays.asList(
        "simklToken", "simklRefresh", "simklUntil", "ppToken", "ppRefresh", "ppUntil", "ppDevice", "traktToken", "traktRefresh", "traktUntil",
        "malToken", "malRefresh", "malUntil", "aniToken", "subdlKey", "subsourceKey", "subAddonUrl", "aioUrl", "extrasUrl", "iptvmine"));

    /** What this app wrote into the preferences itself, by key: the preferences tell their listeners later, on the main thread, and that is no change. */
    static final Map<String, String> applied = java.util.Collections.synchronizedMap(new java.util.HashMap<>());

    private ProfileData() { }

    static boolean owns(String key, boolean secrets) {
        if (PLAIN.contains(key) || (secrets && SECRET.contains(key))) return true;
        for (String p : PREFIXES) if (key.startsWith(p)) return true;
        return false;
    }

    /** The profile's data on this device: {key: {"t": type, "v": value}}. With `secrets` the logins too. */
    static JSONObject read(boolean secrets) {
        JSONObject out = new JSONObject();
        try {
            for (Map.Entry<String, ?> e : App.prefs.getAll().entrySet()) {
                if (!owns(e.getKey(), secrets)) continue;
                JSONObject o = encode(e.getValue());
                if (o != null) out.put(e.getKey(), o);
            }
        } catch (JSONException ignored) { }
        return out;
    }

    /** Removes the profile's data (and the logins) from this device. */
    static void clear() {
        SharedPreferences.Editor ed = App.prefs.edit();
        for (String k : App.prefs.getAll().keySet()) if (owns(k, true)) remove(ed, k);
        ed.commit();
    }

    /** Puts `data` (as read() made it) in place of what is on this device. */
    static void replace(JSONObject data) {
        SharedPreferences.Editor ed = App.prefs.edit();
        for (String k : App.prefs.getAll().keySet()) if (owns(k, true) && !data.has(k)) remove(ed, k);
        for (Iterator<String> i = data.keys(); i.hasNext(); ) {
            String k = i.next();
            if (owns(k, true)) apply(ed, k, data.optJSONObject(k));
        }
        ed.commit();
    }

    static void remove(SharedPreferences.Editor ed, String key) {
        applied.put(key, sig(null));
        ed.remove(key);
    }

    static JSONObject encode(Object v) throws JSONException {
        JSONObject o = new JSONObject();
        if (v instanceof String) return o.put("t", "s").put("v", v);
        if (v instanceof Boolean) return o.put("t", "b").put("v", v);
        if (v instanceof Integer) return o.put("t", "i").put("v", v);
        if (v instanceof Long) return o.put("t", "l").put("v", v);
        if (v instanceof Float) return o.put("t", "f").put("v", (double) (Float) v);
        if (v instanceof Set) return o.put("t", "set").put("v", new JSONArray((Set<?>) v));
        return null;
    }

    /** A value as text, to tell whether the preference holds what was written here. "\0" for a removed key. */
    static String sig(Object v) {
        if (v == null) return "\0";
        if (v instanceof Set) return "set" + new TreeSet<Object>((Set<?>) v);
        return v.getClass().getSimpleName() + v;
    }

    /** Whether `value` is what this app itself wrote to `key` last (so it is no change made by the user). */
    static boolean wrote(String key, Object value) {
        String w = applied.get(key);
        return w != null && w.equals(sig(value));
    }

    static void apply(SharedPreferences.Editor ed, String key, JSONObject o) {
        if (o == null) return;
        try {
            if (o.optBoolean("d")) { remove(ed, key); return; }
            switch (o.optString("t")) {
                case "s": applied.put(key, sig(o.getString("v"))); ed.putString(key, o.getString("v")); break;
                case "b": applied.put(key, sig(o.getBoolean("v"))); ed.putBoolean(key, o.getBoolean("v")); break;
                case "i": applied.put(key, sig(o.getInt("v"))); ed.putInt(key, o.getInt("v")); break;
                case "l": applied.put(key, sig(o.getLong("v"))); ed.putLong(key, o.getLong("v")); break;
                case "f": applied.put(key, sig((float) o.getDouble("v"))); ed.putFloat(key, (float) o.getDouble("v")); break;
                case "set": {
                    Set<String> s = new HashSet<>();
                    JSONArray a = o.getJSONArray("v");
                    for (int i = 0; i < a.length(); i++) s.add(a.getString(i));
                    applied.put(key, sig(s));
                    ed.putStringSet(key, s);
                    break;
                }
                default: break;
            }
        } catch (JSONException ignored) { }
    }
}
