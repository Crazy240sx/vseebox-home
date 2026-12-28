package io.github.crazy240sx.vseeboxhome;

import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.util.DisplayMetrics;

import java.util.HashMap;
import java.util.Map;

/** Loads app icons at their sharpest and trims empty borders, so all icons look the same size. */
final class Icons {
    private static final int SIZE = 432;
    private static final int VISIBLE = 128; // Alpha. Leaves faint shadows out of the measuring.
    private static final Map<String, Drawable> CACHE = new HashMap<>();

    private Icons() {}

    static Drawable load(PackageManager pm, Resources ours, ResolveInfo r) {
        // The install path changes with every update of that app, so a new icon is picked up.
        String key = r.activityInfo.applicationInfo.sourceDir + "/" + r.activityInfo.name;
        Drawable icon = CACHE.get(key);
        if (icon == null) {
            icon = trimmed(ours, sharpest(pm, r));
            CACHE.put(key, icon);
        }
        return icon;
    }

    private static Drawable sharpest(PackageManager pm, ResolveInfo r) {
        try {
            Drawable d = pm.getResourcesForApplication(r.activityInfo.applicationInfo)
                    .getDrawableForDensity(r.getIconResource(), DisplayMetrics.DENSITY_XXXHIGH, null);
            if (d != null) return d;
        } catch (PackageManager.NameNotFoundException | RuntimeException ignored) {
            // Use what Android offers.
        }
        return r.loadIcon(pm);
    }

    private static Drawable trimmed(Resources ours, Drawable d) {
        int w = d.getIntrinsicWidth();
        int h = d.getIntrinsicHeight();
        int longest = Math.max(w, h);
        int width = w > 0 && h > 0 ? Math.max(1, SIZE * w / longest) : SIZE;
        int height = w > 0 && h > 0 ? Math.max(1, SIZE * h / longest) : SIZE;
        Bitmap full = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        d.setBounds(0, 0, width, height);
        d.draw(new Canvas(full));
        int[] pixels = new int[width * height];
        full.getPixels(pixels, 0, width, 0, 0, width, height);
        int left = width, top = height, right = -1, bottom = -1;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                if (pixels[y * width + x] >>> 24 < VISIBLE) continue;
                left = Math.min(left, x);
                right = Math.max(right, x);
                top = Math.min(top, y);
                bottom = y;
            }
        }
        if (right < 0) return new BitmapDrawable(ours, full);
        BitmapDrawable out = new BitmapDrawable(ours, Bitmap.createBitmap(
                full, left, top, right - left + 1, bottom - top + 1));
        out.setFilterBitmap(true);
        return out;
    }
}
