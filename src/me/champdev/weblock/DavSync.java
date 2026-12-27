package me.champdev.weblock;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Keeps the profiles linked to a server in step with it. A server holds one file per profile ("anantplay-&lt;id&gt;.json") and a list of the
 * profiles ("anantplay-profiles.json": id, name, color), in one folder; only GET, PUT and DELETE are used (and MKCOL once, to make the
 * folder), so any WebDAV server will do: Nextcloud, ownCloud, Synology, rclone, nginx...
 * <p>
 * Only the profile in use is synced, as its data is the live preferences. Each key carries the time it last changed on a device and the
 * newer one wins on a sync; Continue watching is merged title by title instead (the newest position of each title wins), so two
 * devices on one profile don't undo each other. A profile is pulled when it is picked, then on coming back to the app after a while, and
 * pushed when the app leaves the screen and when another profile is picked.
 */
final class DavSync {
    private static final Object LOCK = new Object();   // one sync at a time (held over the network)
    private static final Object META = new Object();   // the change times: also taken on the main thread, so never held over the network
    static final String INDEX = "anantplay-profiles.json";
    private static final long STALE = 120_000;   // coming back to the app syncs again after this long

    private static SharedPreferences cfg;   // when each profile last changed here, and was last synced: this device only
    @SuppressWarnings("FieldCanBeLocal")
    private static SharedPreferences.OnSharedPreferenceChangeListener watcher;   // a listener is held weakly: kept here
    private static long last;

    /** A profile on a server. */
    static final class Remote {
        String id, name;
        int color;
    }

    private DavSync() { }

    static void init() {
        cfg = App.app.getSharedPreferences("davsync", Context.MODE_PRIVATE);
        watcher = (p, key) -> {
            if (key == null || !ProfileData.owns(key, true) || ProfileData.wrote(key, p.getAll().get(key))) return;
            Profiles.Profile a = Profiles.active();
            if (a == null || a.source.isEmpty()) return;
            synchronized (META) {
                try {
                    JSONObject m = meta(a.id);
                    m.put(key, System.currentTimeMillis());
                    cfg.edit().putString("meta:" + a.id, m.toString()).putBoolean("dirty:" + a.id, true).apply();
                } catch (JSONException ignored) { }
            }
        };
        App.prefs.registerOnSharedPreferenceChangeListener(watcher);
    }

    static long lastSync(String id) { return cfg.getLong("last:" + id, 0); }

    private static JSONObject meta(String id) {
        try { return new JSONObject(cfg.getString("meta:" + id, "{}")); } catch (JSONException e) { return new JSONObject(); }
    }

    static String file(String id) { return "anantplay-" + id + ".json"; }

    // ---- sync of the profile in use ----

    /** Pulls, merges and pushes the profile in use, when it is linked to a server. Off the main thread. Null when it worked (or needs nothing). */
    static String sync() {
        Profiles.Profile p = Profiles.active();
        return p == null || p.source.isEmpty() ? null : sync(p);
    }

    /** Pulls and pushes profile `p`, which must be the one in use. Null on success, else what to tell the person. */
    static String sync(Profiles.Profile p) {
        Servers.Server s = Servers.get(p.source);
        if (s == null) return App.t(R.string.dav_server_gone);
        String err;
        synchronized (LOCK) {
            try {
                err = App.t(R.string.dav_busy);
                for (int attempt = 0; attempt < 3; attempt++) {
                    if (once(p, s)) { err = null; break; }
                }
            } catch (IOException e) {
                err = e.getMessage() == null || e.getMessage().isEmpty() ? App.t(R.string.dav_cant_reach) : e.getMessage();
            } catch (JSONException e) {
                err = App.t(R.string.dav_bad_file);
            }
            if (err != null) cfg.edit().putBoolean("dirty:" + p.id, true).apply();
            else { last = System.currentTimeMillis(); cfg.edit().putLong("last:" + p.id, last).apply(); }
        }
        if (err == null) adopt(s);   // a name or color changed on another device
        return err;
    }

    /** Coming back to the app: syncs when the last one is a while ago. */
    static void ifStale() {
        Profiles.Profile p = Profiles.active();
        if (p != null && !p.source.isEmpty() && System.currentTimeMillis() - Math.max(last, lastSync(p.id)) > STALE) App.io.execute(DavSync::sync);
    }

    /** The app left the screen: what changed goes to the server. */
    static void ifDirty() {
        Profiles.Profile p = Profiles.active();
        if (p != null && !p.source.isEmpty() && cfg.getBoolean("dirty:" + p.id, false)) App.io.execute(DavSync::sync);
    }

    /** One round; false when the file changed under us (someone else wrote in between) and it has to be done again. */
    private static boolean once(Profiles.Profile p, Servers.Server s) throws IOException, JSONException {
        boolean secrets = s.logins;
        cfg.edit().putBoolean("dirty:" + p.id, false).apply();   // a change from here on is for the next round
        Dav.Reply r = Dav.get(s, file(p.id));
        JSONObject remote = r.body == null ? new JSONObject() : new JSONObject(r.body).optJSONObject("keys");
        if (remote == null) remote = new JSONObject();
        JSONObject local = export(p.id, secrets);
        JSONObject took = new JSONObject();   // the change times of what this round wrote here

        JSONObject merged = new JSONObject();
        android.content.SharedPreferences.Editor ed = App.prefs.edit();
        boolean changedLocal = false, changedRemote = false;
        Set<String> names = new TreeSet<>();
        for (Iterator<String> i = local.keys(); i.hasNext(); ) names.add(i.next());
        for (Iterator<String> i = remote.keys(); i.hasNext(); ) { String k = i.next(); if (ProfileData.owns(k, secrets)) names.add(k); }
        for (String k : names) {
            JSONObject l = local.optJSONObject(k), x = remote.optJSONObject(k);
            JSONObject win = pick(k, l, x);
            merged.put(k, win);
            if (!same(win, x)) changedRemote = true;
            if (!same(win, l)) {
                changedLocal = true;
                ProfileData.apply(ed, k, win);
                took.put(k, win.optLong("m"));
            }
        }
        if (changedLocal) ed.commit();

        if (changedRemote || r.body == null) {
            JSONObject file = new JSONObject().put("app", "AnantPlay").put("v", 2).put("id", p.id).put("name", p.name)
                .put("updated", System.currentTimeMillis()).put("keys", merged);
            if (!Dav.put(s, file(p.id), file.toString(), r.etag, r.body == null)) return false;
        }
        index(s, p, false);   // added when it is not there; a name changed on another device is not undone by this one
        synchronized (META) {
            JSONObject now = meta(p.id);
            for (Iterator<String> i = took.keys(); i.hasNext(); ) { String k = i.next(); now.put(k, took.getLong(k)); }
            cfg.edit().putString("meta:" + p.id, now.toString()).apply();
        }
        return true;
    }

    private static boolean same(JSONObject a, JSONObject b) {
        if (a == null || b == null) return a == b;
        return a.optLong("m") == b.optLong("m") && a.optBoolean("d") == b.optBoolean("d") && String.valueOf(a.opt("v")).equals(String.valueOf(b.opt("v")));
    }

    /** What both sides agree on: the newer change; Continue watching is merged. */
    private static JSONObject pick(String key, JSONObject l, JSONObject x) throws JSONException {
        if (l == null) return x;
        if (x == null) return l;
        if (key.equals("history") && !l.optBoolean("d") && !x.optBoolean("d") && l.optLong("m") != x.optLong("m")) {
            String m = mergeHistory(l.optString("v"), x.optString("v"));
            if (m != null) return new JSONObject().put("t", "s").put("v", m).put("m", Math.max(l.optLong("m"), x.optLong("m")));
        }
        return x.optLong("m") > l.optLong("m") ? x : l;
    }

    /** Continue watching of both: one entry per title, the one touched last, newest first. Null when it can't be read. */
    private static String mergeHistory(String a, String b) {
        try {
            Map<String, JSONObject> best = new java.util.LinkedHashMap<>();
            for (String text : new String[]{a, b}) {
                JSONArray arr = new JSONArray(text);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    String id = History.same(o.optString("title"));
                    JSONObject old = best.get(id);
                    if (old == null || stamp(o) > stamp(old)) best.put(id, o);
                }
            }
            List<JSONObject> all = new ArrayList<>(best.values());
            java.util.Collections.sort(all, (p, q) -> Long.compare(q.optLong("time"), p.optLong("time")));
            JSONArray out = new JSONArray();
            for (int i = 0; i < Math.min(History.MAX, all.size()); i++) out.put(all.get(i));
            return out.toString();
        } catch (JSONException e) {
            return null;
        }
    }

    private static long stamp(JSONObject o) { return Math.max(o.optLong("time"), o.optLong("posAt")); }

    /** Every synced key on this device: {"t": type, "v": value, "m": changed at}, and {"d": 1, "m"} for one removed since. */
    private static JSONObject export(String id, boolean secrets) throws JSONException {
        JSONObject out = new JSONObject(), meta = meta(id);
        for (Map.Entry<String, ?> e : App.prefs.getAll().entrySet()) {
            if (!ProfileData.owns(e.getKey(), secrets)) continue;
            JSONObject o = ProfileData.encode(e.getValue());
            if (o != null) out.put(e.getKey(), o.put("m", meta.optLong(e.getKey())));
        }
        for (Iterator<String> i = meta.keys(); i.hasNext(); ) {
            String k = i.next();
            if (!out.has(k) && ProfileData.owns(k, secrets)) out.put(k, new JSONObject().put("d", true).put("m", meta.optLong(k)));
        }
        return out;
    }

    // ---- the list of profiles on a server ----

    /** The profiles on a server. Off the main thread. */
    static List<Remote> list(Servers.Server s) throws IOException {
        Dav.Reply r = Dav.get(s, INDEX);
        List<Remote> out = new ArrayList<>();
        if (r.body == null) return out;
        try {
            JSONArray a = new JSONObject(r.body).getJSONArray("profiles");
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Remote x = new Remote();
                x.id = o.getString("id");
                x.name = o.optString("name", x.id);
                x.color = o.optInt("color");
                out.add(x);
            }
        } catch (JSONException e) {
            throw new IOException(App.t(R.string.dav_bad_file));
        }
        return out;
    }

    /** Puts a profile's name and color in the server's list (adds it, or updates it). */
    private static void index(Servers.Server s, Profiles.Profile p, boolean update) throws IOException {
        for (int attempt = 0; attempt < 3; attempt++) {
            Dav.Reply r = Dav.get(s, INDEX);
            JSONArray out = new JSONArray();
            boolean found = false, changed = false;
            try {
                if (r.body != null) {
                    JSONArray a = new JSONObject(r.body).getJSONArray("profiles");
                    for (int i = 0; i < a.length(); i++) {
                        JSONObject o = a.getJSONObject(i);
                        if (o.getString("id").equals(p.id)) {
                            found = true;
                            if (update && (!o.optString("name").equals(p.name) || o.optInt("color") != p.color)) { o.put("name", p.name).put("color", p.color); changed = true; }
                        }
                        out.put(o);
                    }
                }
                if (!found) { out.put(new JSONObject().put("id", p.id).put("name", p.name).put("color", p.color)); changed = true; }
                if (!changed) return;
                if (Dav.put(s, INDEX, new JSONObject().put("profiles", out).toString(), r.etag, r.body == null)) return;
            } catch (JSONException e) {
                throw new IOException(App.t(R.string.dav_bad_file));
            }
        }
    }

    /** Takes a profile out of the server's list. */
    private static void unindex(Servers.Server s, String id) throws IOException {
        Dav.Reply r = Dav.get(s, INDEX);
        if (r.body == null) return;
        try {
            JSONArray a = new JSONObject(r.body).getJSONArray("profiles"), kept = new JSONArray();
            for (int i = 0; i < a.length(); i++) if (!a.getJSONObject(i).getString("id").equals(id)) kept.put(a.getJSONObject(i));
            Dav.put(s, INDEX, new JSONObject().put("profiles", kept).toString(), r.etag, false);
        } catch (JSONException e) {
            throw new IOException(App.t(R.string.dav_bad_file));
        }
    }

    // ---- profiles and servers ----

    /** Checks the address and login: the profile list is read (a folder with none yet is fine). Off the main thread. Null when it works. */
    static String test(Servers.Server s) {
        try {
            Dav.Reply r = Dav.get(s, INDEX);
            if (r.body == null) Dav.ensureFolder(s);   // its folder is there, or it is made now
            return null;
        } catch (IOException e) {
            return e.getMessage() == null ? App.t(R.string.dav_cant_reach) : e.getMessage();
        }
    }

    /** Sends a profile to a server for the first time, from its data (the profile in use, or the one put away). Off the main thread. Null on success. */
    static String upload(Profiles.Profile p, Servers.Server s, JSONObject data) {
        synchronized (LOCK) {
            try {
                long now = System.currentTimeMillis();
                JSONObject keys = new JSONObject();
                for (Iterator<String> i = data.keys(); i.hasNext(); ) {
                    String k = i.next();
                    if (!ProfileData.owns(k, s.logins)) continue;
                    JSONObject o = data.getJSONObject(k);
                    keys.put(k, new JSONObject().put("t", o.optString("t")).put("v", o.opt("v")).put("m", now));
                }
                JSONObject file = new JSONObject().put("app", "AnantPlay").put("v", 2).put("id", p.id).put("name", p.name).put("updated", now).put("keys", keys);
                Dav.Reply r = Dav.get(s, file(p.id));
                if (r.body != null) return null;   // it is there already: the next sync of the profile merges
                Dav.put(s, file(p.id), file.toString(), null, true);
                index(s, p, true);
                return null;
            } catch (IOException e) {
                return e.getMessage() == null ? App.t(R.string.dav_cant_reach) : e.getMessage();
            } catch (JSONException e) {
                return App.t(R.string.dav_bad_file);
            }
        }
    }

    /** A profile of a server as data for this device ({key: {t, v}}), and the times its keys changed (stored, so a sync knows they match). */
    static JSONObject download(Servers.Server s, String id) throws IOException {
        Dav.Reply r = Dav.get(s, file(id));
        JSONObject data = new JSONObject(), m = new JSONObject();
        if (r.body == null) return data;
        try {
            JSONObject keys = new JSONObject(r.body).getJSONObject("keys");
            for (Iterator<String> i = keys.keys(); i.hasNext(); ) {
                String k = i.next();
                JSONObject o = keys.getJSONObject(k);
                if (o.optBoolean("d") || !ProfileData.owns(k, s.logins)) continue;
                data.put(k, new JSONObject().put("t", o.optString("t")).put("v", o.opt("v")));
                m.put(k, o.optLong("m"));
            }
        } catch (JSONException e) {
            throw new IOException(App.t(R.string.dav_bad_file));
        }
        synchronized (META) { cfg.edit().putString("meta:" + id, m.toString()).apply(); }
        return data;
    }

    /** Takes a profile off a server. Off the main thread. Null on success. */
    static String deleteRemote(Servers.Server s, String id) {
        synchronized (LOCK) {
            try {
                Dav.delete(s, file(id));
                unindex(s, id);
                return null;
            } catch (IOException e) {
                return e.getMessage() == null ? App.t(R.string.dav_cant_reach) : e.getMessage();
            }
        }
    }

    /** A name or color changed on this device: the server's list follows. Best effort, off the main thread. */
    static void renamed(Profiles.Profile p) {
        Servers.Server s = Servers.get(p.source);
        if (s == null) return;
        synchronized (LOCK) { try { index(s, p, true); } catch (IOException ignored) { } }
    }

    /** A profile here takes the name and color the server's list has for it (changed on another device). */
    static void adopt(Servers.Server s) {
        try {
            for (Remote x : list(s)) {
                Profiles.Profile p = Profiles.get(x.id);
                if (p != null && p.source.equals(s.id) && (!p.name.equals(x.name) || p.color != x.color)) { p.name = x.name; p.color = x.color; Profiles.update(p); }
            }
        } catch (IOException ignored) { }
    }

    static void forget(String id) {
        synchronized (META) { cfg.edit().remove("meta:" + id).remove("dirty:" + id).remove("last:" + id).apply(); }
    }

    static String encodeName(String s) {
        try { return URLEncoder.encode(s, "UTF-8").replace("+", "%20"); } catch (java.io.UnsupportedEncodingException e) { throw new IllegalStateException(e); }
    }
}
