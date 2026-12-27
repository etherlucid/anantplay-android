package me.champdev.weblock;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/** "Who's watching?": a tile for each profile, one more to add a profile, and Manage profiles to rename, recolor or remove them. */
public class ProfilesActivity extends Activity {
    private boolean manage;
    private boolean busy;
    private LinearLayout col;
    private View focusTile;

    @Override protected void attachBaseContext(android.content.Context base) { super.attachBaseContext(App.language(base)); }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Home.BG);
        getWindow().setNavigationBarColor(Home.BG);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Home.BG);
        sv.setFillViewport(true);
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        sv.setClipChildren(false);
        sv.setClipToPadding(false);
        int pad = dp(App.tv ? 48 : 20);
        col.setPadding(pad, pad, pad, pad);
        sv.addView(col, new ViewGroup.LayoutParams(-1, -2));
        setContentView(sv);
        build();
    }

    @Override public void onBackPressed() {
        if (manage) { manage = false; build(); } else { Profiles.chosen = true; super.onBackPressed(); }
    }

    private int dp(float v) { return Home.dp(this, v); }

    private LinearLayout.LayoutParams pillGap() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(dp(8), dp(5), dp(8), dp(5));
        return lp;
    }

    private void build() {
        col.removeAllViews();
        Profiles.chosen = true;
        TextView title = label(App.t(manage ? R.string.profile_manage_title : R.string.profile_who), App.tv ? 36 : 26, Home.TEXT, true);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, 0, 0, dp(App.tv ? 36 : 22));
        col.addView(title);

        int tile = dp(App.tv ? 150 : 104), gap = dp(App.tv ? 28 : 14);
        int width = getResources().getDisplayMetrics().widthPixels - 2 * dp(App.tv ? 48 : 20);
        int perRow = Math.max(2, Math.min(6, (width + gap) / (tile + gap + dp(12))));
        List<Profiles.Profile> list = Profiles.all();
        String active = Profiles.active() == null ? "" : Profiles.active().id;
        int count = list.size() + (list.size() < 8 ? 1 : 0);
        LinearLayout row = null;
        focusTile = null;
        for (int i = 0; i < count; i++) {
            if (i % perRow == 0) {
                row = new LinearLayout(this);
                row.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.TOP);
                row.setClipChildren(false);
                col.addView(row, new LinearLayout.LayoutParams(-2, -2));
            }
            Profiles.Profile p = i < list.size() ? list.get(i) : null;
            View t = tile(p, tile, active);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMargins(gap / 2, gap / 2, gap / 2, gap / 2);
            row.addView(t, lp);
            if (p != null && p.id.equals(active) || focusTile == null && i == 0) focusTile = t;
        }

        LinearLayout pills = new LinearLayout(this);
        pills.setOrientation(App.tv ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        pills.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams pillsLp = new LinearLayout.LayoutParams(-2, -2);
        pillsLp.topMargin = dp(App.tv ? 40 : 24);
        col.addView(pills, pillsLp);
        TextView pill = label(App.t(manage ? R.string.profile_done : R.string.profile_manage), App.tv ? 18 : 15, Home.MUTED, false);
        pill.setPadding(dp(26), dp(12), dp(26), dp(12));
        pill.setGravity(Gravity.CENTER);
        style(pill, null, dp(28));
        pill.setOnClickListener(v -> { manage = !manage; build(); });
        pills.addView(pill, pillGap());
        if (manage) {
            TextView servers = label(App.t(R.string.dav_title), App.tv ? 16 : 14, Home.MUTED, false);
            servers.setPadding(dp(20), dp(10), dp(20), dp(10));
            style(servers, null, dp(22));
            servers.setOnClickListener(v -> DavUi.servers(this, this::build));
            pills.addView(servers, pillGap());
            TextView ask = label(App.t(Profiles.ask() ? R.string.profile_ask_on : R.string.profile_ask_off), App.tv ? 16 : 14, Home.MUTED, false);
            ask.setPadding(dp(20), dp(10), dp(20), dp(10));
            style(ask, null, dp(22));
            ask.setOnClickListener(v -> { Profiles.setAsk(!Profiles.ask()); build(); });
            pills.addView(ask, pillGap());
        }
        if (App.tv && focusTile != null) col.post(() -> focusTile.requestFocus());
    }

    /** A profile (null: the add tile): its colored square with the first letter, and its name. */
    private View tile(Profiles.Profile p, int size, String active) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setPadding(dp(8), dp(8), dp(8), dp(8));
        t.setClipChildren(false);
        t.setFocusable(true);
        t.setClickable(true);

        FrameLayout av = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        float radius = size * 0.16f;
        bg.setCornerRadius(radius);
        if (p == null) bg.setColor(Home.CARD);
        else {
            int c = Profiles.COLORS[Math.abs(p.color) % Profiles.COLORS.length];
            bg.setOrientation(GradientDrawable.Orientation.TL_BR);
            bg.setColors(new int[]{lighten(c, 0.12f), darken(c, 0.78f)});
        }
        av.setBackground(bg);
        av.setElevation(dp(4));
        TextView glyph = label(p == null ? "+" : p.name.substring(0, p.name.offsetByCodePoints(0, 1)).toUpperCase(),
            size / (App.tv ? 2.6f : 2.2f) / getResources().getDisplayMetrics().scaledDensity, p == null ? Home.MUTED : Color.WHITE, true);
        glyph.setGravity(Gravity.CENTER);
        glyph.setIncludeFontPadding(false);
        av.addView(glyph, new FrameLayout.LayoutParams(-1, -1));
        if (p != null && manage) {
            glyph.setAlpha(0.3f);
            View shade = new View(this);
            GradientDrawable sh = new GradientDrawable();
            sh.setCornerRadius(radius);
            sh.setColor(0x99000000);
            shade.setBackground(sh);
            av.addView(shade, new FrameLayout.LayoutParams(-1, -1));
            ImageView pen = new ImageView(this);
            pen.setImageResource(R.drawable.ic_edit);
            pen.setColorFilter(Color.WHITE);
            FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(size / 3, size / 3, Gravity.CENTER);
            av.addView(pen, pp);
        }
        t.addView(av, new LinearLayout.LayoutParams(size, size));

        boolean now = p != null && p.id.equals(active);
        TextView name = label(p == null ? App.t(R.string.profile_add) : p.name, App.tv ? 20 : 15, now ? Home.TEXT : Home.MUTED, now);
        name.setGravity(Gravity.CENTER);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setMaxWidth(size + dp(16));
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(-2, -2);
        nl.topMargin = dp(10);
        t.addView(name, nl);
        if (p != null && !p.source.isEmpty()) {
            TextView where = label(Profiles.sourceName(p.source), App.tv ? 13 : 11, Home.MUTED, false);
            where.setAlpha(0.7f);
            where.setGravity(Gravity.CENTER);
            where.setSingleLine(true);
            where.setEllipsize(android.text.TextUtils.TruncateAt.END);
            where.setMaxWidth(size + dp(16));
            t.addView(where);
        }

        t.setOnFocusChangeListener((v, has) -> {
            bg.setStroke(has ? dp(App.tv ? 4 : 3) : 0, Color.WHITE);
            float s = has ? 1.1f : 1f;
            v.animate().scaleX(s).scaleY(s).setDuration(130).start();
            name.setTextColor(has ? Home.TEXT : now ? Home.TEXT : Home.MUTED);
        });
        t.setOnClickListener(v -> {
            if (busy) return;
            if (p == null) edit(null);
            else if (manage) edit(p);
            else choose(p);
        });
        if (!App.tv) t.setOnTouchListener((v, e) -> {   // a touch gives the same lift the remote's focus does
            int a = e.getActionMasked();
            float s = a == android.view.MotionEvent.ACTION_DOWN ? 0.95f : 1f;
            v.animate().scaleX(s).scaleY(s).setDuration(90).start();
            return false;
        });
        return t;
    }

    private void choose(Profiles.Profile p) {
        busy = true;
        App.io.execute(() -> {
            boolean ok = Profiles.switchTo(p.id);
            App.main.post(() -> {
                busy = false;
                if (!ok) { Toast.makeText(this, R.string.profile_switch_failed, Toast.LENGTH_LONG).show(); return; }
                if (Profiles.syncNote != null) Toast.makeText(getApplicationContext(), R.string.dav_offline, Toast.LENGTH_LONG).show();
                finish();
            });
        });
    }

    /** Add a profile (null) or edit one: its name, its color, and removing it. */
    private void edit(Profiles.Profile p) {
        EditText name = WebActivity.field(this, App.t(R.string.profile_name_hint), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        name.setSingleLine(true);
        name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(20)});
        if (p != null) name.setText(p.name);
        int[] color = {p != null ? p.color : Profiles.all().size() % Profiles.COLORS.length};
        String[] source = {p != null ? p.source : ""};
        TextView where = label("", App.tv ? 17 : 15, Home.TEXT, false);
        where.setPadding(dp(14), dp(12), dp(14), dp(12));
        style(where, null, dp(10));
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(-1, -2);
        wl.topMargin = dp(16);
        Runnable showWhere = () -> where.setText(App.t(R.string.dav_stored_on) + ":  " + (source[0].isEmpty() ? App.t(R.string.dav_this_device) : Profiles.sourceName(source[0])));
        showWhere.run();
        where.setOnClickListener(v -> chooseSource(source, showWhere));
        LinearLayout dots = new LinearLayout(this);
        dots.setGravity(Gravity.CENTER);
        dots.setPadding(0, dp(18), 0, dp(6));
        View[] swatch = new View[Profiles.COLORS.length];
        for (int i = 0; i < swatch.length; i++) {
            int index = i;
            View d = new View(this);
            d.setFocusable(true);
            d.setClickable(true);
            swatch[i] = d;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(30), dp(30));
            lp.setMargins(dp(4), 0, dp(4), 0);
            dots.addView(d, lp);
            d.setOnClickListener(v -> { color[0] = index; paint(swatch, color[0]); });
            d.setOnFocusChangeListener((v, has) -> paint(swatch, color[0]));
        }
        paint(swatch, color[0]);
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(App.t(p == null ? R.string.profile_new : R.string.profile_edit))
            .setView(WebActivity.box(this, name, where, dots)).setPositiveButton(android.R.string.ok, null).setNegativeButton(android.R.string.cancel, null);
        if (p != null && Profiles.all().size() > 1 && !p.id.equals(Profiles.active().id)) b.setNeutralButton(App.t(R.string.profile_delete), (d, i) -> confirmDelete(p));
        AlertDialog d = b.show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String n = name.getText().toString().trim();
            if (n.isEmpty()) { name.setError(App.t(R.string.profile_name_empty)); return; }
            d.dismiss();
            save(p, n, color[0], source[0]);
        });
        name.requestFocus();
    }

    private void paint(View[] swatch, int chosen) {
        for (int i = 0; i < swatch.length; i++) {
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(Profiles.COLORS[i]);
            g.setStroke(dp(3), i == chosen ? Color.WHITE : swatch[i].isFocused() ? 0x99FFFFFF : Color.TRANSPARENT);
            swatch[i].setBackground(g);
        }
    }

    /** Where a profile is kept: this device, or one of the servers (or add one first). */
    private void chooseSource(String[] source, Runnable shown) {
        List<Servers.Server> servers = Servers.all();
        String[] items = new String[servers.size() + 2];
        items[0] = App.t(R.string.dav_this_device);
        for (int i = 0; i < servers.size(); i++) items[i + 1] = servers.get(i).name;
        items[items.length - 1] = App.t(R.string.dav_add_server);
        new AlertDialog.Builder(this).setTitle(App.t(R.string.dav_stored_on)).setItems(items, (d, i) -> {
            if (i == items.length - 1) DavUi.servers(this, () -> chooseSource(source, shown));
            else { source[0] = i == 0 ? "" : servers.get(i - 1).id; shown.run(); }
        }).setNegativeButton(android.R.string.cancel, null).show();
    }

    /** Adds a profile (p null) or changes one, moving it to or from a server when "Stored on" changed. */
    private void save(Profiles.Profile p, String name, int color, String source) {
        if (p == null) {
            Profiles.Profile added = Profiles.add(name, color, source);
            build();
            if (!source.isEmpty()) App.io.execute(() -> report(DavSync.upload(added, Servers.get(source), new org.json.JSONObject())));
            return;
        }
        boolean moved = !p.source.equals(source), looks = !p.name.equals(name) || p.color != color;
        String before = p.source;
        p.name = name;
        p.color = color;
        busy = true;
        App.io.execute(() -> {
            String err = null;
            if (moved && !source.isEmpty()) {   // to a server: its data goes up first; if that fails the profile stays where it was
                try { err = DavSync.upload(p, Servers.get(source), Profiles.data(p.id)); } catch (java.io.IOException | org.json.JSONException e) { err = App.t(R.string.dav_bad_file); }
            }
            if (err == null) { p.source = source; Profiles.update(p); if (!moved && looks && !source.isEmpty()) DavSync.renamed(p); }
            else p.source = before;
            String shown = err;
            App.main.post(() -> { busy = false; if (shown != null) Toast.makeText(this, shown, Toast.LENGTH_LONG).show(); build(); });
        });
    }

    private void report(String err) {
        if (err != null) App.main.post(() -> Toast.makeText(this, err, Toast.LENGTH_LONG).show());
    }

    private void confirmDelete(Profiles.Profile p) {
        Servers.Server s = Servers.get(p.source);
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(App.t(R.string.profile_delete)).setMessage(App.t(R.string.profile_delete_msg, p.name))
            .setPositiveButton(App.t(s == null ? R.string.profile_delete : R.string.dav_delete_here), (d, i) -> { Profiles.remove(p.id); build(); })
            .setNegativeButton(android.R.string.cancel, null);
        if (s != null) b.setNeutralButton(App.t(R.string.dav_delete_everywhere), (d, i) -> App.io.execute(() -> {
            String err = DavSync.deleteRemote(s, p.id);
            if (err == null) Profiles.remove(p.id);
            App.main.post(() -> { if (err != null) Toast.makeText(this, err, Toast.LENGTH_LONG).show(); build(); });
        }));
        b.show();
    }

    // ---- looks ----

    private TextView label(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        return t;
    }

    /** A pill the remote can land on: an outline that turns white and fills lightly in focus. */
    private void style(TextView v, Object unused, int radius) {
        v.setFocusable(true);
        v.setClickable(true);
        GradientDrawable idle = new GradientDrawable(), on = new GradientDrawable();
        idle.setCornerRadius(radius);
        idle.setStroke(dp(2), 0x55FFFFFF);
        on.setCornerRadius(radius);
        on.setColor(0x22FFFFFF);
        on.setStroke(dp(2), Color.WHITE);
        v.setBackground(idle);
        v.setOnFocusChangeListener((x, has) -> { x.setBackground(has ? on : idle); ((TextView) x).setTextColor(has ? Home.TEXT : Home.MUTED); });
    }

    private static int darken(int c, float f) { return Color.rgb((int) (Color.red(c) * f), (int) (Color.green(c) * f), (int) (Color.blue(c) * f)); }
    private static int lighten(int c, float f) { return Color.rgb(Color.red(c) + (int) ((255 - Color.red(c)) * f), Color.green(c) + (int) ((255 - Color.green(c)) * f), Color.blue(c) + (int) ((255 - Color.blue(c)) * f)); }
}
