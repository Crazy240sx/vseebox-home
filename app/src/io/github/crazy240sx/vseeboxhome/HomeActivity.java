package io.github.crazy240sx.vseeboxhome;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.role.RoleManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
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
    private static final int TOOLS = 4;
    private static final int GAP = 6;
    /** Percent and seconds. Android blocks clicks through a sheet darker than 80 percent. */
    private static final int[][] DIM_LEVELS = {
            {0, 0}, {75, 6}, {50, 10}, {50, 20}, {80, 10}, {80, 20}, {80, 30}};
    private static final long CHECK_EVERY_MS = 60 * 60 * 1000;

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
    private boolean showInfo;
    private boolean showSettings;
    /** Set while this screen exists; InstallReceiver runs it when an install stops or is refused. */
    static Runnable onInstallEnded;
    private String updating; // What the update screen says, or null when it is not showing.
    private String page = "";
    private int card, text, dim, accent;
    private int tileWidth, tileHeight;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("home", MODE_PRIVATE);
        config = loadConfig();
        onInstallEnded = () -> {
            updating = null;
            render();
        };
        if (state == null && getIntent().getBooleanExtra("updated", false)) {
            toast("Updated to version " + versionName());
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
        long now = System.currentTimeMillis();
        if (Math.abs(now - lastCheck) > CHECK_EVERY_MS) {
            lastCheck = now;
            background.execute(() -> checkWeb(false));
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        showInfo = false;
        showSettings = false;
        showAll = false; // Home button always returns to the first page.
    }

    @Override
    protected void onDestroy() {
        onInstallEnded = null;
        background.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (updating != null) {
            updating = null;
        } else if (showInfo) {
            showInfo = false; // Box info was opened from the settings page.
        } else if (showSettings) {
            showSettings = false;
        } else if (showAll) {
            showAll = false;
        } else {
            return;
        }
        render();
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

    private void checkWeb(boolean manual) {
        boolean layoutOk = false;
        boolean versionOk = false;
        try {
            String json = Web.file("config.json");
            JSONObject fresh = parseConfig(json);
            prefs.edit().putString("config", json).apply();
            layoutOk = true;
            runOnUiThread(() -> {
                boolean changed = !fresh.toString().equals(config.toString());
                config = fresh;
                if (changed) render();
            });
        } catch (Exception ignored) {
            // Offline or a bad file: keep using the last good layout.
        }
        try {
            JSONObject v = new JSONObject(Web.file("version.json"));
            long mine = getPackageManager().getPackageInfo(getPackageName(), 0).versionCode;
            if (v.getInt("versionCode") > mine) {
                runOnUiThread(() -> {
                    update = v;
                    if (manual) installUpdate();
                    else render();
                });
                return;
            }
            versionOk = true;
        } catch (Exception ignored) {
            // Try again at the next check.
        }
        if (manual) {
            String result = !versionOk ? "Could not check for a new version. Try again in a minute"
                    : "Version " + versionName() + " is the latest"
                            + (layoutOk ? "" : ", but the layout could not be read");
            runOnUiThread(() -> toast(result));
        }
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "?";
        }
    }

    private void installUpdate() {
        if (!getPackageManager().canRequestPackageInstalls()) {
            toast("Allow vSeeBox Home to install apps, then press the update tile again");
            open(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName())));
            return;
        }
        if (updating != null) return;
        JSONObject v = update;
        updating = "Updating to version " + v.optString("versionName");
        prefs.edit().putLong("updateStarted", System.currentTimeMillis()).commit();
        render();
        background.execute(() -> {
            try {
                Web.install(this, v);
            } catch (Exception e) {
                runOnUiThread(() -> {
                    updating = null;
                    render();
                    toast("Update failed: " + e.getMessage());
                });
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

    /**
     * An entry is a package name or the full label, ignoring case, spaces and punctuation.
     * Partial labels must not match: "HeatLive Backup" is a different app from "HeatLive".
     */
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

    private boolean isHome() {
        ResolveInfo now = getPackageManager().resolveActivity(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                PackageManager.MATCH_DEFAULT_ONLY);
        return now != null && getPackageName().equals(now.activityInfo.packageName);
    }

    /** Asks Android to make this the home screen; falls back to the system page for it. */
    private void setAsHome() {
        if (Build.VERSION.SDK_INT >= 29) {
            RoleManager roles = getSystemService(RoleManager.class);
            if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_HOME)) {
                if (roles.isRoleHeld(RoleManager.ROLE_HOME)) {
                    toast(isHome() ? "This is already the home screen"
                            : "Already chosen in Android, but this box still opens its own home screen");
                    return;
                }
                try {
                    startActivityForResult(
                            roles.createRequestRoleIntent(RoleManager.ROLE_HOME), 1);
                    return;
                } catch (RuntimeException ignored) {
                    // Some boxes leave this screen out.
                }
            }
        }
        open(new Intent(Settings.ACTION_HOME_SETTINGS));
    }

    /** Everything needed to set up a box, and nothing that identifies it or its network. */
    private String boxInfo(List<App> all, List<App> home) {
        PackageManager pm = getPackageManager();
        StringBuilder b = new StringBuilder();
        b.append("Model ").append(Build.MODEL).append("   Android ").append(Build.VERSION.RELEASE)
                .append(" (API ").append(Build.VERSION.SDK_INT).append(")   This app ");
        try {
            b.append(pm.getPackageInfo(getPackageName(), 0).versionName);
        } catch (PackageManager.NameNotFoundException ignored) {
            b.append("?");
        }
        b.append("   Free memory ").append(freeMb()).append(" MB\n");
        Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        ResolveInfo now = pm.resolveActivity(q, PackageManager.MATCH_DEFAULT_ONLY);
        b.append("Home button opens: ")
                .append(now == null ? "?" : now.activityInfo.packageName).append("\nHome screens: ");
        for (ResolveInfo x : pm.queryIntentActivities(q, 0)) {
            b.append(x.activityInfo.packageName).append("  ");
        }
        b.append("\n\n").append(openScreens()).append("\nOn the home screen:\n");
        for (App a : home) line(b, a);
        b.append("\nOther apps:\n");
        for (App a : all) if (!home.contains(a)) line(b, a);
        return b.toString();
    }

    private static void line(StringBuilder b, App a) {
        b.append(a.label).append("  =  ").append(a.component.getPackageName()).append("\n");
    }

    private void open(Intent i) {
        try {
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            toast("Could not open this");
        }
    }

    // ---- memory ----

    private long freeMb() {
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        getSystemService(ActivityManager.class).getMemoryInfo(m);
        return m.availMem / (1024 * 1024);
    }

    private float memoryUsed() {
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        getSystemService(ActivityManager.class).getMemoryInfo(m);
        return m.totalMem <= 0 ? 0 : 1f - (float) m.availMem / m.totalMem;
    }

    /** Android 14 stopped letting one app close another, so there we go to the original home screen. */
    private void cleanMemory() {
        ComponentName cleaner = cleanupShortcut();
        if (cleaner != null) {
            open(new Intent().setComponent(cleaner));
            return;
        }
        long before = freeMb();
        if (Build.VERSION.SDK_INT >= 34) {
            toast("Opening the original home screen. Use its Memory Cleanup there");
            openOriginalHome();
            return;
        }
        ActivityManager am = getSystemService(ActivityManager.class);
        for (App a : installedApps()) am.killBackgroundProcesses(a.component.getPackageName());
        new Handler(Looper.getMainLooper()).postDelayed(() -> toast(
                "Free memory: " + before + " MB before, " + freeMb() + " MB now"), 1500);
    }

    /** A screen another app openly offers: exported, enabled, and guarded by no permission. */
    private static boolean isOpen(ActivityInfo a) {
        return a.exported && a.enabled && a.applicationInfo.enabled && a.permission == null;
    }

    /** The box's own cleanup screen, if config.json names one ("package/class") and it is open. */
    private ComponentName cleanupShortcut() {
        JSONArray names = config.optJSONArray("memoryShortcuts");
        for (int i = 0; names != null && i < names.length(); i++) {
            ComponentName c = ComponentName.unflattenFromString(names.optString(i));
            if (c == null) continue;
            try {
                if (isOpen(getPackageManager().getActivityInfo(c, 0))) return c;
            } catch (PackageManager.NameNotFoundException ignored) {
                // Not on this model; try the next one.
            }
        }
        return null;
    }

    /** Lists open screens of the original home app, and cleanup-like ones from any app. */
    private String openScreens() {
        PackageManager pm = getPackageManager();
        Set<String> homes = new HashSet<>();
        Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        for (ResolveInfo x : pm.queryIntentActivities(q, 0)) homes.add(x.activityInfo.packageName);
        homes.remove(getPackageName());
        homes.remove("com.android.settings");
        homes.remove("com.android.tv.settings");
        StringBuilder cleanup = new StringBuilder();
        StringBuilder original = new StringBuilder();
        for (PackageInfo p : pm.getInstalledPackages(0)) {
            if (p.packageName.equals(getPackageName())) continue;
            ActivityInfo[] screens;
            try {
                screens = pm.getPackageInfo(p.packageName, PackageManager.GET_ACTIVITIES).activities;
            } catch (Exception e) {
                continue;
            }
            if (screens == null) continue;
            for (ActivityInfo a : screens) {
                if (!isOpen(a)) continue;
                String line = new ComponentName(a.packageName, a.name).flattenToShortString() + "\n";
                if (line.toLowerCase(Locale.ROOT)
                        .matches("(?s).*(clean|memory|boost|speedup|accelerat|optimi).*")) {
                    cleanup.append(line);
                }
                if (homes.contains(a.packageName)) original.append(line);
            }
        }
        return "Cleanup screens other apps can open:\n"
                + (cleanup.length() == 0 ? "none found\n" : cleanup)
                + "\nOpen screens in the original home app:\n"
                + (original.length() == 0 ? "none found\n" : original);
    }

    // ---- dimming bright loading screens ----

    private boolean dimLoading() {
        return prefs.getBoolean("dim", false) && Settings.canDrawOverlays(this);
    }

    private int dimSeconds() {
        return prefs.getInt("dimSeconds",
                Math.max(1, Math.min(30, config.optInt("dimSeconds", 6))));
    }

    private void chooseDim() {
        String[] names = {"Off", "Standard, 6 seconds", "Medium, 10 seconds", "Medium, 20 seconds",
                "Strong, 10 seconds", "Strong, 20 seconds", "Strong, 30 seconds"};
        new AlertDialog.Builder(this)
                .setTitle("Dim the screen while an app loads")
                .setItems(names, (d, i) -> setDim(DIM_LEVELS[i][0], DIM_LEVELS[i][1]))
                .show();
    }

    private void setDim(int percent, int seconds) {
        boolean on = percent > 0;
        SharedPreferences.Editor e = prefs.edit().putBoolean("dim", on);
        if (on) e.putInt("dimPercent", percent).putInt("dimSeconds", seconds);
        e.apply();
        if (on && !Settings.canDrawOverlays(this)) {
            toast("Allow vSeeBox Home to display over other apps");
            open(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
            return;
        }
        render();
    }

    /** Lays a see-through dark sheet over the screen while an app starts. The app is untouched. */
    private void showDim() {
        WindowManager wm = getApplicationContext().getSystemService(WindowManager.class);
        View sheet = new View(getApplicationContext());
        sheet.setBackgroundColor(Color.BLACK);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(-1, -1,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.alpha = prefs.getInt("dimPercent", 75) / 100f;
        try {
            wm.addView(sheet, lp);
        } catch (RuntimeException e) {
            return;
        }
        int seconds = dimSeconds();
        new Handler(Looper.getMainLooper()).postDelayed(() ->
                sheet.animate().alpha(0f).setDuration(600)
                        .withEndAction(() -> wm.removeViewImmediate(sheet)).start(),
                seconds * 1000L);
    }

    // ---- screen ----

    private GradientDrawable gradient(boolean dark) {
        int[] colors = dark
                ? new int[] {0xFF1B2A4A, 0xFF10131F, 0xFF05060A}
                : new int[] {0xFFDDE7FA, 0xFFEEF1F6, 0xFFFFFFFF};
        JSONArray custom = config.optJSONArray(dark ? "gradientDark" : "gradientLight");
        if (custom != null && custom.length() >= 2) {
            try {
                int[] c = new int[custom.length()];
                for (int i = 0; i < c.length; i++) c[i] = Color.parseColor(custom.optString(i));
                colors = c;
            } catch (RuntimeException ignored) {
                // A mistyped color must not break the home screen.
            }
        }
        return new GradientDrawable(GradientDrawable.Orientation.TL_BR, colors);
    }

    private boolean dark() {
        return !"light".equals(prefs.getString("theme", config.optString("theme", "dark")));
    }

    private void render() {
        boolean dark = dark();
        card = Color.parseColor(dark ? "#B31A2130" : "#D9FFFFFF");
        text = Color.parseColor(dark ? "#F2F5FA" : "#141821");
        dim = Color.parseColor(dark ? "#9AA5B8" : "#56607A");
        accent = Color.parseColor(dark ? "#5B9DFF" : "#1F5FD0");
        if (updating != null) {
            renderUpdating(dark);
            return;
        }
        // Keep the highlight where it was when the same page is drawn again.
        String nowPage = showInfo ? "info" : showSettings ? "settings" : showAll ? "all" : "home";
        View focused = getCurrentFocus();
        Object keep = nowPage.equals(page) && focused != null ? focused.getTag() : null;
        // Coming back from a page puts the highlight on the tile that opened it.
        if (page.equals("info") && nowPage.equals("settings")) keep = R.drawable.ic_info;
        if (page.equals("settings") && !showInfo && !showSettings) keep = R.drawable.ic_settings;
        page = nowPage;

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(48), dp(24), dp(48), dp(32));
        body.setClipToPadding(false);
        body.setClipChildren(false);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = label(showInfo ? "Box info" : showSettings ? "Settings"
                : showAll ? "All apps" : config.optString("title", "Home"), 28, text);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextClock clock = new TextClock(this);
        clock.setTextSize(28);
        clock.setTextColor(text);
        top.addView(clock);
        body.addView(top);

        List<App> all = installedApps();
        List<App> home = homeApps(all);
        if (showInfo) {
            renderInfo(body, boxInfo(all, home), dark);
            return;
        }
        List<App> shown = showSettings ? new ArrayList<>() : showAll ? all : home;
        String hint = showSettings ? "" : showAll
                ? "Hold OK on an app to add it to the home screen or take it off"
                : home.isEmpty() ? "No apps chosen yet. Open All apps and hold OK on one to add it"
                : "";
        if (!hint.isEmpty()) body.addView(label(hint, 16, dim));

        // One grid, one tile size. Two or three rows fill the screen; more add columns, then scroll.
        int count = showSettings ? 6 : shown.size() + TOOLS + (showAll ? 0 : 1);
        int columns = Math.max(4, Math.min(6, (count + 2) / 3));
        int rows = count <= 2 * columns ? 2 : 3;
        DisplayMetrics screenSize = getResources().getDisplayMetrics();
        tileWidth = (screenSize.widthPixels - dp(96)) / columns - 2 * dp(GAP);
        tileHeight = Math.max(dp(96),
                (screenSize.heightPixels - dp(24 + 40 + 8 + 32)) / rows - 2 * dp(GAP));
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(columns);
        grid.setClipChildren(false);
        View first = null;
        for (App a : shown) {
            View tile = tile(a, home.contains(a));
            place(grid, tile);
            if (first == null) first = tile;
        }
        View next = showSettings ? settingsTiles(grid, dark) : homeTiles(grid);
        if (first == null) first = next;
        LinearLayout.LayoutParams gridLp = new LinearLayout.LayoutParams(-1, -2);
        gridLp.topMargin = dp(8);
        body.addView(grid, gridLp);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(body);
        FrameLayout screen = new FrameLayout(this);
        screen.setBackground(gradient(dark));
        screen.addView(scroll);
        FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(
                -2, -2, Gravity.BOTTOM | Gravity.END);
        corner.setMargins(0, 0, dp(24), dp(12));
        screen.addView(label("v" + versionName(), 13, dim), corner);
        setContentView(screen);
        View same = keep == null ? null : screen.findViewWithTag(keep);
        (same != null ? same : first).requestFocus();
    }

    /** The tiles after the apps, on the home page and under All apps. */
    private View homeTiles(GridLayout grid) {
        if (!showAll) {
            View memory = card(new MemoryRing(this, memoryUsed(), text), "Memory cleanup",
                    this::cleanMemory);
            memory.setTag("memory");
            place(grid, memory);
        }
        View toggle = tool(grid, showAll ? R.drawable.ic_home : R.drawable.ic_apps,
                showAll ? "Back to home" : "All apps", () -> {
                    showAll = !showAll;
                    render();
                });
        tool(grid, R.drawable.ic_settings, "Settings", () -> {
            showSettings = true;
            render();
        });
        tool(grid, R.drawable.ic_original, "Original home", this::openOriginalHome);
        if (update != null) {
            tool(grid, R.drawable.ic_update, "Install update", this::installUpdate);
        } else {
            tool(grid, R.drawable.ic_update, "Update", () -> {
                toast("Checking for updates");
                background.execute(() -> checkWeb(true));
            });
        }
        return toggle;
    }

    private View settingsTiles(GridLayout grid, boolean dark) {
        View box = tool(grid, R.drawable.ic_settings, "Box settings",
                () -> open(new Intent(Settings.ACTION_SETTINGS)));
        tool(grid, R.drawable.ic_theme, dark ? "Light mode" : "Dark mode", () -> {
            prefs.edit().putString("theme", dark ? "light" : "dark").apply();
            render();
        });
        tool(grid, R.drawable.ic_dim,
                dimLoading() ? "Dim: " + dimSeconds() + " sec" : "Dim: off", this::chooseDim);
        tool(grid, R.drawable.ic_home, isHome() ? "Home: on" : "Set as home", this::setAsHome);
        tool(grid, R.drawable.ic_info, "Box info", () -> {
            showInfo = true;
            render();
        });
        tool(grid, R.drawable.ic_original, "Back to home", () -> {
            showSettings = false;
            showAll = false;
            render();
        });
        return box;
    }

    private void renderUpdating(boolean dark) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackground(gradient(dark));
        ProgressBar spinner = new ProgressBar(this);
        spinner.setIndeterminateTintList(ColorStateList.valueOf(accent));
        box.addView(spinner, new LinearLayout.LayoutParams(dp(64), dp(64)));
        TextView title = label(updating, 24, text);
        title.setPadding(0, dp(20), 0, dp(8));
        title.setGravity(Gravity.CENTER);
        box.addView(title);
        boolean returns = Settings.canDrawOverlays(this);
        TextView note = label(returns ? "This screen closes for a moment, then comes back"
                : "This screen will close. Open vSeeBox Home again afterwards", 16, dim);
        note.setGravity(Gravity.CENTER);
        box.addView(note);
        setContentView(box);
    }

    private void renderInfo(LinearLayout page, String info, boolean dark) {
        TextView body = label(info, 13, text);
        body.setTypeface(Typeface.MONOSPACE);
        body.setPadding(0, dp(12), 0, 0);
        page.addView(body);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackground(gradient(dark));
        scroll.setFillViewport(true);
        scroll.setFocusable(true); // Lets up and down on the remote scroll the list.
        scroll.addView(page);
        setContentView(scroll);
        scroll.requestFocus();
    }

    private View tile(App a, boolean onHome) {
        ImageView icon = new ImageView(this);
        icon.setImageDrawable(a.icon);
        String name = showAll && onHome ? a.label + " \u2713" : a.label;
        View v = card(icon, name, () -> {
            if (dimLoading()) showDim();
            open(new Intent(Intent.ACTION_MAIN)
                    .setComponent(a.component)
                    .addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
        });
        v.setTag(a.component.getPackageName());
        v.setOnLongClickListener(x -> {
            toggleOnHome(a, onHome);
            return true;
        });
        return v;
    }

    private void place(GridLayout grid, View tile) {
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
        lp.width = tileWidth;
        lp.height = tileHeight;
        lp.setMargins(dp(GAP), dp(GAP), dp(GAP), dp(GAP));
        grid.addView(tile, lp);
    }

    private View card(View picture, String caption, Runnable action) {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setGravity(Gravity.CENTER);
        v.setPadding(dp(8), dp(8), dp(8), dp(8));
        v.addView(picture, new LinearLayout.LayoutParams(-1, 0, 1));
        TextView name = label(caption, 16, text);
        name.setGravity(Gravity.CENTER);
        name.setMaxLines(1);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(8);
        v.addView(name, lp);
        focusable(v, action);
        return v;
    }

    private View tool(GridLayout grid, int icon, String caption, Runnable action) {
        ImageView picture = new ImageView(this);
        picture.setImageResource(icon);
        picture.setColorFilter(accent);
        picture.setPadding(0, dp(8), 0, dp(8));
        View v = card(picture, caption, action);
        v.setTag(icon);
        place(grid, v);
        return v;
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
