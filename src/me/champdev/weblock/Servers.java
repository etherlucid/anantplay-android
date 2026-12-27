package me.champdev.weblock;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The servers profiles can be kept on, besides this device: a WebDAV server or a Nextcloud account. Each holds the profiles linked to it;
 * one device can use any number of servers, and each server any number of profiles. Kept on this device only.
 */
final class Servers {
    static final class Server {
        String id, type = "webdav", name, url, user = "", pass = "";
        /** The Nextcloud address (for taking the app password back when the server is removed); "" for plain WebDAV. */
        String cloud = "";
        /** Whether logins (Simkl, Trakt, subtitle keys, IPTV logins) go to this server too: off, they stay on the device. */
        boolean logins;
        boolean nextcloud() { return type.equals("nextcloud"); }
    }

    private static SharedPreferences store;

    private Servers() { }

    static void init() { store = App.app.getSharedPreferences("servers", Context.MODE_PRIVATE); }

    static List<Server> all() {
        List<Server> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(store.getString("list", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Server s = new Server();
                s.id = o.getString("id");
                s.type = o.optString("type", "webdav");
                s.name = o.optString("name");
                s.url = o.getString("url");
                s.user = o.optString("user");
                s.pass = o.optString("pass");
                s.cloud = o.optString("cloud");
                s.logins = o.optBoolean("logins");
                out.add(s);
            }
        } catch (JSONException ignored) { }
        return out;
    }

    static Server get(String id) {
        if (id == null || id.isEmpty()) return null;
        for (Server s : all()) if (s.id.equals(id)) return s;
        return null;
    }

    private static void save(List<Server> list) {
        JSONArray a = new JSONArray();
        try {
            for (Server s : list)
                a.put(new JSONObject().put("id", s.id).put("type", s.type).put("name", s.name).put("url", s.url).put("user", s.user)
                    .put("pass", s.pass).put("cloud", s.cloud).put("logins", s.logins));
        } catch (JSONException ignored) { }
        store.edit().putString("list", a.toString()).apply();
    }

    /** Keeps a new server (the address without a trailing slash). */
    static Server add(String type, String name, String url, String user, String pass, String cloud) {
        Server s = new Server();
        s.id = UUID.randomUUID().toString().substring(0, 8);
        s.type = type;
        s.url = url.trim();
        while (s.url.endsWith("/")) s.url = s.url.substring(0, s.url.length() - 1);
        s.name = name.trim().isEmpty() ? android.net.Uri.parse(s.url).getHost() : name.trim();
        s.user = user.trim();
        s.pass = pass;
        s.cloud = cloud;
        List<Server> list = all();
        list.add(s);
        save(list);
        return s;
    }

    static void update(Server edited) {
        List<Server> list = all();
        for (int i = 0; i < list.size(); i++) if (list.get(i).id.equals(edited.id)) list.set(i, edited);
        save(list);
    }

    static void remove(String id) {
        List<Server> list = all();
        for (int i = 0; i < list.size(); i++) if (list.get(i).id.equals(id)) list.remove(i--);
        save(list);
    }
}
