package me.champdev.weblock;

import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** WebDAV over plain HTTP: GET, PUT and DELETE for the files, and MKCOL (which HttpURLConnection can't send) for the folder. */
final class Dav {
    static final class Reply {
        int code;
        String body, etag;
    }

    private Dav() { }

    /** A short wait, for a profile switch where the server may be away; the sync is tried again later. */
    static volatile boolean quick;

    static Reply get(Servers.Server s, String file) throws IOException {
        HttpURLConnection c = open(s, "GET", file);
        try {
            Reply r = new Reply();
            r.code = c.getResponseCode();
            if (r.code == 404 || r.code == 410) return r;
            check(r.code);
            r.etag = c.getHeaderField("ETag");
            try (InputStream in = c.getInputStream()) { r.body = read(in); }
            return r;
        } finally {
            c.disconnect();
        }
    }

    /** False when the file was changed by someone else since it was read: the caller starts again. */
    static boolean put(Servers.Server s, String file, String body, String etag, boolean isNew) throws IOException {
        for (int attempt = 0; ; attempt++) {
            HttpURLConnection c = open(s, "PUT", file);
            try {
                if (etag != null && !etag.startsWith("W/")) c.setRequestProperty("If-Match", etag);
                else if (isNew) c.setRequestProperty("If-None-Match", "*");
                byte[] b = body.getBytes(StandardCharsets.UTF_8);
                c.setDoOutput(true);
                c.setFixedLengthStreamingMode(b.length);
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                try (OutputStream out = c.getOutputStream()) { out.write(b); }
                int code = c.getResponseCode();
                if (code == 412) return false;
                if (code == 409 && attempt == 0) { ensureFolder(s); continue; }   // the folder isn't there yet: made, and once more
                check(code);
                return true;
            } finally {
                c.disconnect();
            }
        }
    }

    static void delete(Servers.Server s, String file) throws IOException {
        HttpURLConnection c = open(s, "DELETE", file);
        try {
            int code = c.getResponseCode();
            if (code != 404) check(code);
        } finally {
            c.disconnect();
        }
    }

    /** Makes the server's folder (and the ones above it that are missing). */
    static void ensureFolder(Servers.Server s) throws IOException { mkcols(s, s.url, 0); }

    private static void mkcols(Servers.Server s, String url, int depth) throws IOException {
        int code = mkcol(s, url);
        if (code == 409 && depth < 4) {   // the folder above is missing too
            int cut = url.lastIndexOf('/');
            if (cut > url.indexOf("://") + 2) { mkcols(s, url.substring(0, cut), depth + 1); code = mkcol(s, url); }
        }
        if (code != 201 && code != 405 && code != 301) check(code);   // 405: it is there already
    }

    /** MKCOL by hand: HttpURLConnection only knows the standard methods. */
    private static int mkcol(Servers.Server s, String url) throws IOException {
        URL u = new URL(url);
        boolean https = u.getProtocol().equals("https");
        int port = u.getPort() > 0 ? u.getPort() : https ? 443 : 80;
        Socket sock = https ? javax.net.ssl.SSLSocketFactory.getDefault().createSocket(u.getHost(), port) : new Socket(u.getHost(), port);
        try {
            sock.setSoTimeout(quick ? 8000 : 20000);
            if (https) {
                javax.net.ssl.SSLSocket ss = (javax.net.ssl.SSLSocket) sock;
                ss.startHandshake();
                if (!javax.net.ssl.HttpsURLConnection.getDefaultHostnameVerifier().verify(u.getHost(), ss.getSession())) throw new IOException(App.t(R.string.dav_cant_reach));
            }
            String path = u.getPath().isEmpty() ? "/" : u.getPath();
            StringBuilder q = new StringBuilder("MKCOL ").append(path.endsWith("/") ? path : path + "/").append(" HTTP/1.1\r\nHost: ").append(u.getHost());
            if (u.getPort() > 0) q.append(':').append(u.getPort());
            q.append("\r\nUser-Agent: AnantPlay/").append(Update.installed()).append("\r\nContent-Length: 0\r\nConnection: close\r\n");
            String auth = auth(s);
            if (auth != null) q.append("Authorization: ").append(auth).append("\r\n");
            q.append("\r\n");
            sock.getOutputStream().write(q.toString().getBytes(StandardCharsets.UTF_8));
            sock.getOutputStream().flush();
            java.io.BufferedReader in = new java.io.BufferedReader(new java.io.InputStreamReader(sock.getInputStream(), StandardCharsets.UTF_8));
            String status = in.readLine();   // HTTP/1.1 201 Created
            if (status == null || status.split(" ").length < 2) throw new IOException(App.t(R.string.dav_cant_reach));
            return Integer.parseInt(status.split(" ")[1]);
        } catch (NumberFormatException e) {
            throw new IOException(App.t(R.string.dav_cant_reach));
        } finally {
            try { sock.close(); } catch (IOException ignored) { }
        }
    }

    /** Takes a Nextcloud app password back, so it can't be used any more. Best effort. */
    static void revoke(Servers.Server s) {
        if (!s.nextcloud() || s.cloud.isEmpty()) return;
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(s.cloud + "/ocs/v2.php/core/apppassword").openConnection();
            c.setRequestMethod("DELETE");
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            c.setRequestProperty("OCS-APIRequest", "true");
            c.setRequestProperty("Authorization", auth(s));
            c.getResponseCode();
            c.disconnect();
        } catch (IOException ignored) { }
    }

    static void check(int code) throws IOException {
        if (code >= 200 && code < 300) return;
        if (code == 401 || code == 403) throw new IOException(App.t(R.string.dav_login_wrong));
        if (code == 404) throw new IOException(App.t(R.string.dav_no_folder));
        throw new IOException(App.t(R.string.dav_server_error, code));
    }

    private static String auth(Servers.Server s) {
        if (s.user.isEmpty() && s.pass.isEmpty()) return null;
        return "Basic " + Base64.encodeToString((s.user + ":" + s.pass).getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
    }

    private static HttpURLConnection open(Servers.Server s, String method, String file) throws IOException {
        if (!s.url.startsWith("http://") && !s.url.startsWith("https://")) throw new IOException(App.t(R.string.dav_bad_url));
        // The server is yours, often on the home network: no WARP route
        HttpURLConnection c = (HttpURLConnection) new URL(s.url + "/" + file).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(quick ? 6000 : 15000);
        c.setReadTimeout(quick ? 10000 : 30000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "AnantPlay/" + Update.installed());
        String auth = auth(s);
        if (auth != null) c.setRequestProperty("Authorization", auth);
        return c;
    }

    private static String read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
            if (out.size() > 16 * 1024 * 1024) throw new IOException(App.t(R.string.dav_bad_file));
        }
        return out.toString("UTF-8");
    }
}
