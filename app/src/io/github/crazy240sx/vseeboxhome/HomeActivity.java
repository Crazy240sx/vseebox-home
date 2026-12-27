package io.github.crazy240sx.vseeboxhome;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Scanner;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class HomeActivity extends Activity {
    private static final int COLUMNS = 5;
    private static final long CHECK_EVERY_MS = 6L * 60 * 60 * 1000;

    private static final class App {
        String label;
        ComponentName component;
        Drawable icon;
    }

    private final ExecutorService background = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;
    private JSONObject config = new JSONObject();
    private JSONObject update;
    private long lastCheck;
    private boolean showAll;
    private boolean busy;
    private int bg, card, text, dim, accent;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("home", MODE_PRIVATE);
        config = loadConfig();
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
        long now = System.currentTimeMillis();
        if (Math.abs(now - lastCheck) > CHECK_EVERY_MS) {
            lastCheck = now;
            background.execute(this::checkWeb);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        showAll = false; // Home button always returns to the first page.
    }

    @Override
    protected void onDestroy() {
        background.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (showAll) {
            showAll = false;
            render();
        }
    }

    // ---- web ----

    private JSONObject loadConfig() {
        String saved = prefs.getString("config", null);
        if (saved != null) {
            try {
                return parseConfig(saved);
            } catch (JSONException ignored) {
                // Fall through to the copy built into the app.
            }
        }
        try (InputStream in = getAssets().open("config.json");
             Scanner s = new Scanner(in, "UTF-8").useDelimiter("\\A")) {
            return parseConfig(s.next());
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    /** Rejects a file without a usable app list, so a bad upload cannot empty the screen. */
    private static JSONObject parseConfig(String json) throws JSONException {
        JSONObject o = new JSONObject(json);
        if (o.getJSONArray("home").length() == 0) throw new JSONException("empty home list");
        return o;
    }

    private void checkWeb() {
        try {
            String json = Web.text(Web.CONFIG_URL);
            JSONObject fresh = parseConfig(json);
            prefs.edit().putString("config", json).apply();
            runOnUiThread(() -> {
                boolean changed = !fresh.toString().equals(config.toString());
                config = fresh;
                if (changed) render();
            });
        } catch (Exception ignored) {
            // Offline or a bad file: keep using the last good layout.
        }
        try {
            JSONObject v = new JSONObject(Web.text(Web.VERSION_URL));
            long mine = getPackageManager().getPackageInfo(getPackageName(), 0).versionCode;
            if (v.getInt("versionCode") > mine) {
                runOnUiThread(() -> {
                    update = v;
                    render();
                });
            }
        } catch (Exception ignored) {
            // Try again at the next check.
        }
    }

    private void installUpdate() {
        if (!getPackageManager().canRequestPackageInstalls()) {
            toast("Allow vSeeBox Home to install apps, then press Install update again");
            open(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName())));
            return;
        }
        if (busy) return;
        busy = true;
        toast("Downloading update");
        JSONObject v = update;
        background.execute(() -> {
            try {
                Web.install(this, v);
            } catch (Exception e) {
                runOnUiThread(() -> toast("Update failed: " + e.getMessage()));
            } finally {
                runOnUiThread(() -> busy = false);
            }
        });
    }

    // ---- apps ----

    private List<App> installedApps() {
        PackageManager pm = getPackageManager();
        Map<String, App> found = new LinkedHashMap<>();
        for (String category : new String[] {
                Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            Intent q = new Intent(Intent.ACTION_MAIN).addCategory(category);
            for (ResolveInfo r : pm.queryIntentActivities(q, 0)) {
                String pkg = r.activityInfo.packageName;
                if (pkg.equals(getPackageName()) || found.containsKey(pkg)) continue;
                App a = new App();
                a.label = String.valueOf(r.loadLabel(pm)).trim();
                a.component = new ComponentName(pkg, r.activityInfo.name);
                a.icon = r.loadIcon(pm);
                found.put(pkg, a);
            }
        }
        List<App> list = new ArrayList<>(found.values());
        Collections.sort(list, (x, y) -> x.label.compareToIgnoreCase(y.label));
        return list;
    }

    /** Matches a config entry by package name, or by label ignoring case, spaces and punctuation. */
    private static boolean matches(String entry, App a) {
        return entry.equals(a.component.getPackageName()) || plain(entry).equals(plain(a.label));
    }

    private static String plain(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private List<App> homeApps(List<App> all) {
        Set<String> added = prefs.getStringSet("added", Collections.emptySet());
        Set<String> removed = prefs.getStringSet("removed", Collections.emptySet());
        List<App> out = new ArrayList<>();
        JSONArray wanted = config.optJSONArray("home");
        for (int i = 0; wanted != null && i < wanted.length(); i++) {
            for (App a : all) {
                if (!out.contains(a) && matches(wanted.optString(i), a)
                        && !removed.contains(a.component.getPackageName())) out.add(a);
            }
        }
        for (App a : all) {
            if (added.contains(a.component.getPackageName()) && !out.contains(a)) out.add(a);
        }
        return out;
    }

    private void toggleOnHome(App a, boolean onHome) {
        String pkg = a.component.getPackageName();
        Set<String> added = new HashSet<>(prefs.getStringSet("added", Collections.emptySet()));
        Set<String> removed = new HashSet<>(prefs.getStringSet("removed", Collections.emptySet()));
        if (onHome) {
            added.remove(pkg);
            removed.add(pkg);
        } else {
            removed.remove(pkg);
            added.add(pkg);
        }
        prefs.edit().putStringSet("added", added).putStringSet("removed", removed).apply();
        toast(a.label + (onHome ? " taken off the home screen" : " added to the home screen"));
        render();
    }

    /** The box's original home screen stays installed and is always one press away. */
    private void openOriginalHome() {
        Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        ResolveInfo best = null;
        for (ResolveInfo r : getPackageManager().queryIntentActivities(q, 0)) {
            String pkg = r.activityInfo.packageName;
            // Android's own Settings app registers an empty fallback home screen.
            if (pkg.equals(getPackageName()) || pkg.equals("com.android.settings")
                    || pkg.equals("com.android.tv.settings")) continue;
            if (best == null || r.priority > best.priority) best = r;
        }
        if (best == null) {
            toast("No other home screen found");
            return;
        }
        open(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setComponent(
                new ComponentName(best.activityInfo.packageName, best.activityInfo.name)));
    }

    private void open(Intent i) {
        try {
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            toast("Could not open this");
        }
    }

    // ---- screen ----

    private boolean dark() {
        return !"light".equals(prefs.getString("theme", config.optString("theme", "dark")));
    }

    private void render() {
        boolean dark = dark();
        bg = Color.parseColor(dark ? "#0B0E13" : "#EEF1F6");
        card = Color.parseColor(dark ? "#1A1F29" : "#FFFFFF");
        text = Color.parseColor(dark ? "#F2F5FA" : "#141821");
        dim = Color.parseColor(dark ? "#9AA5B8" : "#56607A");
        accent = Color.parseColor(dark ? "#5B9DFF" : "#1F5FD0");

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(48), dp(32), dp(48), dp(32));
        page.setClipToPadding(false);
        page.setClipChildren(false);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = label(showAll ? "All apps" : config.optString("title", "Home"), 28, text);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextClock clock = new TextClock(this);
        clock.setTextSize(28);
        clock.setTextColor(text);
        top.addView(clock);
        page.addView(top);

        List<App> all = installedApps();
        List<App> home = homeApps(all);
        List<App> shown = showAll ? all : home;
        String hint = showAll
                ? "Hold OK on an app to add it to the home screen or take it off"
                : home.isEmpty() ? "No apps chosen yet. Open All apps and hold OK on one to add it"
                : "";
        if (!hint.isEmpty()) page.addView(label(hint, 16, dim));

        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(COLUMNS);
        grid.setClipChildren(false);
        int gap = dp(8);
        int width = (getResources().getDisplayMetrics().widthPixels - dp(96)) / COLUMNS - 2 * gap;
        View first = null;
        for (App a : shown) {
            View tile = tile(a, home.contains(a));
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = width;
            lp.height = dp(140);
            lp.setMargins(gap, gap, gap, gap);
            grid.addView(tile, lp);
            if (first == null) first = tile;
        }
        LinearLayout.LayoutParams gridLp = new LinearLayout.LayoutParams(-1, -2);
        gridLp.setMargins(0, dp(20), 0, dp(20));
        page.addView(grid, gridLp);

        LinearLayout actions = new LinearLayout(this);
        actions.setClipChildren(false);
        if (update != null) actions.addView(button("Install update", this::installUpdate));
        View toggle = button(showAll ? "Back to home" : "All apps", () -> {
            showAll = !showAll;
            render();
        });
        actions.addView(toggle);
        actions.addView(button(dark ? "Light mode" : "Dark mode", () -> {
            prefs.edit().putString("theme", dark ? "light" : "dark").apply();
            render();
        }));
        actions.addView(button("Settings", () -> open(new Intent(Settings.ACTION_SETTINGS))));
        actions.addView(button("Original home screen", this::openOriginalHome));
        page.addView(actions);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(bg);
        scroll.setFillViewport(true);
        scroll.addView(page);
        setContentView(scroll);
        (first != null ? first : toggle).requestFocus();
    }

    private View tile(App a, boolean onHome) {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setGravity(Gravity.CENTER);
        v.setPadding(dp(8), dp(8), dp(8), dp(8));
        ImageView icon = new ImageView(this);
        icon.setImageDrawable(a.icon);
        v.addView(icon, new LinearLayout.LayoutParams(dp(64), dp(64)));
        TextView name = label(showAll && onHome ? a.label + " ✓" : a.label, 16, text);
        name.setGravity(Gravity.CENTER);
        name.setMaxLines(1);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(10);
        v.addView(name, lp);
        focusable(v, () -> open(new Intent(Intent.ACTION_MAIN)
                .setComponent(a.component)
                .addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)));
        v.setOnLongClickListener(x -> {
            toggleOnHome(a, onHome);
            return true;
        });
        return v;
    }

    private View button(String caption, Runnable action) {
        TextView b = label(caption, 16, text);
        b.setPadding(dp(20), dp(12), dp(20), dp(12));
        focusable(b, action);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(dp(8), 0, dp(8), 0);
        b.setLayoutParams(lp);
        return b;
    }

    private void focusable(View v, Runnable action) {
        v.setFocusable(true);
        v.setClickable(true);
        v.setBackground(shape(false));
        v.setOnClickListener(x -> action.run());
        v.setOnFocusChangeListener((x, focused) -> {
            x.setBackground(shape(focused));
            float s = focused ? 1.06f : 1f;
            x.animate().scaleX(s).scaleY(s).setDuration(120).start();
        });
    }

    private GradientDrawable shape(boolean focused) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(card);
        d.setCornerRadius(dp(14));
        if (focused) d.setStroke(dp(3), accent);
        return d;
    }

    private TextView label(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
