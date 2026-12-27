package me.champdev.weblock;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * Nextcloud's own sign-in, "Login flow v2": the app asks the server for a sign-in page, the person opens it in any browser (a phone, scanning
 * the code on the TV), signs in there as usual (two-factor and SSO included) and approves, and the app is handed an app password. The real
 * password never reaches the app, and the app password can be revoked in Nextcloud's security settings (or by removing the server here).
 */
final class NextcloudLogin {
    /** A sign-in in progress. */
    static final class Flow {
        String login, endpoint, token, server;
        long until;
    }

    /** What the approval gave: the address of the account's files, and its login. */
    static final class Result {
        String cloud, user, password;
        String folder() {
            try { return cloud + "/remote.php/dav/files/" + URLEncoder.encode(user, "UTF-8").replace("+", "%20") + "/AnantPlay"; }
            catch (java.io.UnsupportedEncodingException e) { throw new IllegalStateException(e); }
        }
    }

    private NextcloudLogin() { }

    /** What a person types for a server ("cloud.example.com", "https://cloud.example.com/index.php/login") as the address of the Nextcloud. */
    static String clean(String typed) {
        String s = typed.trim();
        if (s.isEmpty()) return "";
        if (!s.contains("://")) s = "https://" + s;
        int q = s.indexOf('?');
        if (q > 0) s = s.substring(0, q);
        int h = s.indexOf('#');
        if (h > 0) s = s.substring(0, h);
        for (String tail : new String[]{"/index.php/login", "/login", "/index.php", "/apps/files", "/remote.php/dav", "/remote.php/webdav"}) {
            int i = s.indexOf(tail);
            if (i > s.indexOf("://") + 2) s = s.substring(0, i);
        }
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    /** Asks the server for a sign-in. Off the main thread. */
    static Flow start(String server) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(server + "/index.php/login/v2").openConnection();
        c.setRequestMethod("POST");
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        c.setDoOutput(true);
        c.setFixedLengthStreamingMode(0);
        c.setRequestProperty("User-Agent", "AnantPlay on " + android.os.Build.MODEL);   // what Nextcloud lists the device as
        try {
            int code = c.getResponseCode();
            if (code == 404) throw new IOException(App.t(R.string.nc_not_nextcloud));
            Dav.check(code);
            JSONObject o = new JSONObject(read(c.getInputStream()));
            Flow f = new Flow();
            f.server = server;
            f.login = o.getString("login");
            f.endpoint = o.getJSONObject("poll").getString("endpoint");
            f.token = o.getJSONObject("poll").getString("token");
            f.until = System.currentTimeMillis() + 20 * 60_000L;   // Nextcloud keeps it for 20 minutes
            return f;
        } catch (JSONException e) {
            throw new IOException(App.t(R.string.nc_not_nextcloud));
        } finally {
            c.disconnect();
        }
    }

    /** Asks whether it was approved. Null while it was not (yet). Off the main thread. */
    static Result poll(Flow f) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(f.endpoint).openConnection();
        c.setRequestMethod("POST");
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        c.setDoOutput(true);
        byte[] body = ("token=" + f.token).getBytes(StandardCharsets.UTF_8);
        c.setFixedLengthStreamingMode(body.length);
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        c.setRequestProperty("User-Agent", "AnantPlay on " + android.os.Build.MODEL);
        try {
            try (OutputStream out = c.getOutputStream()) { out.write(body); }
            int code = c.getResponseCode();
            if (code == 404) return null;
            Dav.check(code);
            JSONObject o = new JSONObject(read(c.getInputStream()));
            Result r = new Result();
            r.cloud = clean(o.getString("server"));
            r.user = o.getString("loginName");
            r.password = o.getString("appPassword");
            return r;
        } catch (JSONException e) {
            throw new IOException(App.t(R.string.nc_not_nextcloud));
        } finally {
            c.disconnect();
        }
    }

    private static String read(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toString("UTF-8");
    }
}
