package io.github.crazy240sx.vseeboxhome;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

/**
 * Android closes the app while replacing it. This opens it again, but only after an update the user
 * started here. Android allows it when the app is the home screen or may display over other apps;
 * otherwise nothing happens and the user opens the app as usual.
 */
public final class UpdatedReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        if (!Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) return;
        SharedPreferences prefs = ctx.getSharedPreferences("home", Context.MODE_PRIVATE);
        long started = prefs.getLong("updateStarted", 0);
        prefs.edit().remove("updateStarted").apply();
        if (Math.abs(System.currentTimeMillis() - started) > 10 * 60 * 1000) return;
        try {
            ctx.startActivity(new Intent(ctx, HomeActivity.class)
                    .putExtra("updated", true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException ignored) {
            // Not allowed on this box.
        }
    }
}
