package me.champdev.weblock;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.InputType;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** The server screens: the list of servers, adding a Nextcloud (its own sign-in, with a code to scan) or a WebDAV server, and what is on each. */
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
        for (Servers.Server s : all) items.add(s.name + "  \u00B7  " + App.t(s.nextcloud() ? R.string.dav_type_nextcloud : R.string.dav_type_webdav));
        items.add(App.t(R.string.dav_add_nextcloud));
        items.add(App.t(R.string.dav_add_webdav));
        new AlertDialog.Builder(a).setTitle(App.t(R.string.dav_title)).setItems(items.toArray(new String[0]), (d, i) -> {
            if (i < all.size()) menu(a, all.get(i), done);
            else if (i == all.size()) nextcloud(a, done);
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
                    Dav.revoke(s);   // a Nextcloud app password is taken back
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
                    Servers.add("webdav", name.getText().toString(), probe.url, probe.user, probe.pass, "");
                    d.dismiss();
                    done.run();
                });
            });
        });
    }

    // ---- Nextcloud: Login flow v2 ----

    private static void nextcloud(Activity a, Runnable done) {
        EditText address = WebActivity.field(a, App.t(R.string.nc_address_hint), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setSingleLine(true);
        AlertDialog d = new AlertDialog.Builder(a).setTitle(App.t(R.string.dav_add_nextcloud)).setMessage(App.t(R.string.nc_address_msg))
            .setView(WebActivity.box(a, address)).setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(android.R.string.cancel, (x, i) -> done.run()).show();
        Button ok = d.getButton(AlertDialog.BUTTON_POSITIVE);
        address.requestFocus();
        ok.setOnClickListener(v -> {
            String server = NextcloudLogin.clean(address.getText().toString());
            if (server.isEmpty()) { address.setError(App.t(R.string.dav_bad_url)); return; }
            ok.setEnabled(false);
            ok.setText(R.string.dav_checking);
            App.io.execute(() -> {
                NextcloudLogin.Flow flow = null;
                String err = null;
                try { flow = NextcloudLogin.start(server); } catch (java.io.IOException e) { err = e.getMessage() == null ? App.t(R.string.dav_cant_reach) : e.getMessage(); }
                NextcloudLogin.Flow f = flow;
                String problem = err;
                App.main.post(() -> {
                    if (!d.isShowing()) return;
                    ok.setEnabled(true);
                    ok.setText(android.R.string.ok);
                    if (f == null) { address.setError(problem); return; }
                    d.dismiss();
                    approve(a, f, done);
                });
            });
        });
    }

    /** The sign-in page as a code to scan (and a button to open it here), while the app asks every two seconds whether it was approved. */
    private static void approve(Activity a, NextcloudLogin.Flow f, Runnable done) {
        int pad = Home.dp(a, 14);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        int size = Home.dp(a, App.tv ? 230 : 200);
        Bitmap qr = Qr.bitmap(f.login, size * 2);
        if (qr != null) {
            ImageView img = new ImageView(a);
            img.setImageBitmap(qr);
            img.setScaleType(ImageView.ScaleType.FIT_CENTER);
            GradientDrawable card = new GradientDrawable();
            card.setColor(Color.WHITE);
            card.setCornerRadius(Home.dp(a, 12));
            img.setBackground(card);
            img.setPadding(pad / 2, pad / 2, pad / 2, pad / 2);
            box.addView(img, new LinearLayout.LayoutParams(size + pad, size + pad));
        }
        TextView link = new TextView(a);
        link.setText(f.login);
        link.setTextSize(11);
        link.setTextColor(Home.MUTED);
        link.setSingleLine(true);
        link.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        link.setPadding(0, pad / 2, 0, 0);
        box.addView(link, new LinearLayout.LayoutParams(size + pad, -2));
        TextView status = new TextView(a);
        status.setText(R.string.nc_waiting);
        status.setTextColor(Home.ACCENT);
        status.setTextSize(15);
        status.setPadding(0, pad / 2, 0, 0);
        box.addView(status);
        boolean[] open = {true};
        AlertDialog d = new AlertDialog.Builder(a).setTitle(App.t(R.string.dav_add_nextcloud)).setMessage(App.t(R.string.nc_scan))
            .setView(box).setPositiveButton(App.t(R.string.nc_open_here), null).setNegativeButton(android.R.string.cancel, (x, i) -> done.run()).show();
        d.setOnDismissListener(x -> open[0] = false);
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try { a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(f.login))); }
            catch (RuntimeException e) { status.setText(f.login); }   // a TV has no browser: the code is the way
        });
        App.io.execute(() -> {
            while (open[0]) {
                if (System.currentTimeMillis() > f.until) { App.main.post(() -> { if (open[0]) { status.setText(R.string.nc_expired); } }); return; }
                try {
                    NextcloudLogin.Result r = NextcloudLogin.poll(f);
                    if (r != null) {
                        Servers.Server s = Servers.add("nextcloud", android.net.Uri.parse(r.cloud).getHost(), r.folder(), r.user, r.password, r.cloud);
                        String err = DavSync.test(s);   // makes the AnantPlay folder
                        App.main.post(() -> {
                            if (!open[0]) return;
                            d.dismiss();
                            toast(a, err == null ? App.t(R.string.nc_connected, s.name) : err);
                            done.run();
                        });
                        return;
                    }
                } catch (java.io.IOException e) {
                    // a hiccup: asked again in two seconds
                }
                try { Thread.sleep(2000); } catch (InterruptedException e) { return; }
            }
        });
    }
}
