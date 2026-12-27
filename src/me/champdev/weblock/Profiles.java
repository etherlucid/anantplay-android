package me.champdev.weblock;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Profiles: each person (or room) has their own Continue watching, lists, sources and settings. The live data of the profile in use is in the
 * app's preferences, as it always was; the others are kept as files and swapped in when you pick them ("Who's watching?"). A device with one
 * profile never shows the picker, and an update from a version without profiles keeps everything in its first profile.
 * A profile has a `source`: "" is this device only.
 */
final class Profiles {
    static final int[] COLORS = {0xFFFF3B5C, 0xFF3B82F6, 0xFF22C55E, 0xFFF59E0B, 0xFFA855F7, 0xFF14B8A6, 0xFFEC4899, 0xFF64748B};

    static final class Profile {
        String id, name, source = "";
        int color;
    }

    private static final Object LOCK = new Object();
    private static SharedPreferences store;
    /** The picker was shown (or skipped) since this process started: it comes once per start, not on every return to Home. */
    static boolean chosen;

    private Profiles() { }

    static void init() {
        store = App.app.getSharedPreferences("profiles", Context.MODE_PRIVATE);
        if (store.contains("list")) return;
        // First start with profiles: everything that is here so far is the first profile's
        Profile p = new Profile();
        p.id = newId();
        p.name = App.t(R.string.profile_first);
        p.color = 0;
        List<Profile> one = new ArrayList<>();
        one.add(p);
        save(one);
        store.edit().putString("active", p.id).apply();
    }

    private static String newId() { return UUID.randomUUID().toString().substring(0, 8); }

    static List<Profile> all() {
        List<Profile> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(store.getString("list", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Profile p = new Profile();
                p.id = o.getString("id");
                p.name = o.getString("name");
                p.color = o.optInt("color");
                p.source = o.optString("source");
                out.add(p);
            }
        } catch (JSONException ignored) { }
        return out;
    }

    static void save(List<Profile> list) {
        JSONArray a = new JSONArray();
        try {
            for (Profile p : list) a.put(new JSONObject().put("id", p.id).put("name", p.name).put("color", p.color).put("source", p.source));
        } catch (JSONException ignored) { }
        store.edit().putString("list", a.toString()).apply();
    }

    static Profile get(String id) {
        for (Profile p : all()) if (p.id.equals(id)) return p;
        return null;
    }

    static Profile active() {
        Profile p = get(store.getString("active", ""));
        if (p != null) return p;
        List<Profile> all = all();
        return all.isEmpty() ? null : all.get(0);
    }

    /** Ask "Who's watching?" at every start (the default) when there is more than one profile. */
    static boolean ask() { return store.getBoolean("ask", true); }
    static void setAsk(boolean on) { store.edit().putBoolean("ask", on).apply(); }

    /** What is shown under a profile's name: the server it is kept on, nothing for a profile of this device only. */
    static String sourceName(String source) {
        if (source.isEmpty()) return "";
        Servers.Server s = Servers.get(source);
        return s == null ? App.t(R.string.dav_server_gone) : s.name;
    }

    /** Set by switchTo: why the server could not be reached (the saved copy is used then), null when it could or there is no server. */
    static volatile String syncNote;

    /** A profile's data ({key: {t, v}}): live in the preferences for the one in use, else the file it was put away in. */
    static JSONObject data(String id) throws IOException, JSONException {
        synchronized (LOCK) {
            Profile a = active();
            return a != null && a.id.equals(id) ? ProfileData.read(true) : read(id);
        }
    }

    static void putData(String id, JSONObject data) throws IOException {
        synchronized (LOCK) { write(id, data); }
    }

    /** A profile that already exists elsewhere (on a server), added here with its data. */
    static Profile addExisting(String id, String name, int color, String source, JSONObject data) throws IOException {
        synchronized (LOCK) {
            Profile p = new Profile();
            p.id = id;
            p.name = name;
            p.color = color;
            p.source = source;
            List<Profile> list = all();
            list.add(p);
            save(list);
            write(id, data);
            return p;
        }
    }

    static boolean needsPicker() { return !chosen && ask() && all().size() > 1; }

    /** A new profile with no data of its own yet. */
    static Profile add(String name, int color, String source) {
        synchronized (LOCK) {
            Profile p = new Profile();
            p.id = newId();
            p.name = name.trim();
            p.color = color;
            p.source = source;
            List<Profile> list = all();
            list.add(p);
            save(list);
            try { write(p.id, new JSONObject()); } catch (IOException ignored) { }
            return p;
        }
    }

    static void update(Profile edited) {
        synchronized (LOCK) {
            List<Profile> list = all();
            for (Profile p : list) if (p.id.equals(edited.id)) { p.name = edited.name.trim(); p.color = edited.color; p.source = edited.source; }
            save(list);
        }
    }

    /** Removes a profile and what it holds on this device. The profile in use can't be removed, nor the last one. */
    static boolean remove(String id) {
        synchronized (LOCK) {
            List<Profile> list = all();
            if (list.size() < 2 || id.equals(active().id)) return false;
            for (int i = 0; i < list.size(); i++) if (list.get(i).id.equals(id)) list.remove(i--);
            save(list);
            file(id).delete();
            DavSync.forget(id);
            return true;
        }
    }

    /** Makes `id` the profile in use: the current one is put away, this one's data takes its place. Off the main thread. */
    static boolean switchTo(String id) {
        synchronized (LOCK) {
            Profile now = active(), next = get(id);
            if (next == null) return false;
            if (now != null && now.id.equals(id)) return true;
            syncNote = null;
            Dav.quick = true;   // a server that is away must not hold the picker up
            try {
                if (now != null && !now.source.isEmpty()) DavSync.sync(now);   // what changed goes to the server first (kept for later if it can't)
                try {
                    if (now != null) write(now.id, ProfileData.read(true));   // put away: if this fails nothing was changed
                    JSONObject data = read(next.id);
                    ProfileData.replace(data);
                } catch (IOException | JSONException e) {
                    return false;
                }
                store.edit().putString("active", id).apply();
                Catalog.memo.clear();   // the AIOMetadata catalogs are the profile's
                if (!next.source.isEmpty()) syncNote = DavSync.sync(next);   // and what the server has comes in
                return true;
            } finally {
                Dav.quick = false;
            }
        }
    }

    // ---- the files of profiles that are not in use ----

    private static File file(String id) {
        File dir = new File(App.app.getFilesDir(), "profiles");
        dir.mkdirs();
        return new File(dir, id + ".json");
    }

    private static void write(String id, JSONObject data) throws IOException {
        File tmp = new File(file(id).getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) { out.write(data.toString().getBytes(StandardCharsets.UTF_8)); out.getFD().sync(); }
        if (!tmp.renameTo(file(id))) throw new IOException("rename");
    }

    private static JSONObject read(String id) throws IOException, JSONException {
        File f = file(id);
        if (!f.exists()) return new JSONObject();
        try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return new JSONObject(out.toString("UTF-8"));
        }
    }
}
