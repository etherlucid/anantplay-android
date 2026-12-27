package me.champdev.weblock;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** The server screens: the list of servers, adding a WebDAV server, and what is on each. */
final class DavUi {
    private DavUi() { }

    /** The value on the Settings row. */
    static String value() {
        int n = Servers.all().size();
        return n == 0 ? App.t(R.string.dav_none) : n == 1 ? Servers.all().get(0).name : App.t(R.string.dav_count, n);
    }

    private static void toast(Activity a, String s) { Toast.makeText(a, s, Toast.LENGTH_LONG).show(); }

    static void servers(Activity a, Runnable done) {
        List<Servers.Server> all = Servers.all();
        List<String> items = new ArrayList<>();
        for (Servers.Server s : all) items.add(s.name);
        items.add(App.t(R.string.dav_add_webdav));
        new AlertDialog.Builder(a).setTitle(App.t(R.string.dav_title)).setItems(items.toArray(new String[0]), (d, i) -> {
            if (i < all.size()) menu(a, all.get(i), done);
            else webdav(a, done);
        }).setNegativeButton(android.R.string.cancel, (d, i) -> done.run()).setOnCancelListener(d -> done.run()).show();
    }

    // ---- one server ----

    private static void menu(Activity a, Servers.Server s, Runnable done) {
        String[] items = {App.t(R.string.dav_profiles_on), App.t(R.string.dav_logins, App.t(s.logins ? R.string.home_on : R.string.home_off)), App.t(R.string.dav_remove)};
        new AlertDialog.Builder(a).setTitle(s.name).setItems(items, (d, i) -> {
            if (i == 0) remoteProfiles(a, s, done);
            else if (i == 1) new AlertDialog.Builder(a).setTitle(App.t(R.string.dav_logins_title)).setMessage(App.t(R.string.dav_logins_msg))
                .setPositiveButton(App.t(R.string.home_on), (x, j) -> { s.logins = true; Servers.update(s); done.run(); })
                .setNegativeButton(App.t(R.string.home_off), (x, j) -> { s.logins = false; Servers.update(s); done.run(); }).show();
            else new AlertDialog.Builder(a).setTitle(App.t(R.string.dav_remove)).setMessage(App.t(R.string.dav_remove_msg))
                .setPositiveButton(android.R.string.ok, (x, j) -> App.io.execute(() -> {
                    for (Profiles.Profile p : Profiles.all()) if (p.source.equals(s.id)) { p.source = ""; Profiles.update(p); }
                    Servers.remove(s.id);
                    App.main.post(() -> { toast(a, App.t(R.string.dav_removed)); done.run(); });
                })).setNegativeButton(android.R.string.cancel, null).show();
        }).setNegativeButton(android.R.string.cancel, (d, i) -> done.run()).setOnCancelListener(d -> done.run()).show();
    }

    /** The profiles on the server that are not on this device yet: picking one adds it here, with its data. */
    private static void remoteProfiles(Activity a, Servers.Server s, Runnable done) {
        Toast.makeText(a, R.string.dav_checking, Toast.LENGTH_SHORT).show();
        App.io.execute(() -> {
            List<DavSync.Remote> fresh = new ArrayList<>();
            try {
                for (DavSync.Remote r : DavSync.list(s)) if (Profiles.get(r.id) == null) fresh.add(r);
            } catch (java.io.IOException e) {
                App.main.post(() -> { toast(a, e.getMessage()); done.run(); });
                return;
            }
            App.main.post(() -> {
                if (a.isFinishing()) return;
                if (fresh.isEmpty()) { toast(a, App.t(R.string.dav_nothing_new)); done.run(); return; }
                String[] names = new String[fresh.size()];
                for (int i = 0; i < names.length; i++) names[i] = fresh.get(i).name;
                new AlertDialog.Builder(a).setTitle(App.t(R.string.dav_profiles_on)).setItems(names, (d, i) -> {
                    DavSync.Remote r = fresh.get(i);
                    App.io.execute(() -> {
                        String err = null;
                        try { Profiles.addExisting(r.id, r.name, r.color, s.id, DavSync.download(s, r.id)); }
                        catch (java.io.IOException e) { err = e.getMessage(); }
                        String msg = err == null ? App.t(R.string.dav_added) : err;
                        App.main.post(() -> { toast(a, msg); done.run(); });
                    });
                }).setNegativeButton(android.R.string.cancel, (d, i) -> done.run()).setOnCancelListener(d -> done.run()).show();
            });
        });
    }

    // ---- WebDAV ----

    private static void webdav(Activity a, Runnable done) {
        EditText name = WebActivity.field(a, App.t(R.string.dav_name_hint), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        EditText url = WebActivity.field(a, App.t(R.string.dav_server_hint), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        EditText user = WebActivity.field(a, App.t(R.string.dav_user_hint), InputType.TYPE_CLASS_TEXT);
        EditText pass = WebActivity.field(a, App.t(R.string.dav_pass_hint), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        for (EditText e : new EditText[]{name, url, user, pass}) e.setSingleLine(true);
        pass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);   // after setSingleLine, which would show it as text
        AlertDialog d = new AlertDialog.Builder(a).setTitle(App.t(R.string.dav_add_webdav)).setMessage(App.t(R.string.dav_connect_msg))
            .setView(WebActivity.box(a, name, url, user, pass)).setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(android.R.string.cancel, (x, i) -> done.run()).show();
        Button ok = d.getButton(AlertDialog.BUTTON_POSITIVE);
        ok.setOnClickListener(v -> {
            String address = url.getText().toString().trim();
            if (!address.startsWith("http://") && !address.startsWith("https://")) { url.setError(App.t(R.string.dav_bad_url)); return; }
            ok.setEnabled(false);
            ok.setText(R.string.dav_checking);
            Servers.Server probe = new Servers.Server();
            probe.url = address.replaceAll("/+$", "");
            probe.user = user.getText().toString().trim();
            probe.pass = pass.getText().toString();
            App.io.execute(() -> {
                String err = DavSync.test(probe);
                App.main.post(() -> {
                    if (!d.isShowing()) return;
                    ok.setEnabled(true);
                    ok.setText(android.R.string.ok);
                    if (err != null) { url.setError(err); return; }
                    Servers.add("webdav", name.getText().toString(), probe.url, probe.user, probe.pass);
                    d.dismiss();
                    done.run();
                });
            });
        });
    }
}
