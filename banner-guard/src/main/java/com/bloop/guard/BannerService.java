package com.bloop.guard;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.*;
import android.provider.Settings;

/** Android releases a bound service when the last client dies, even on force-stop. */
public final class BannerService extends Service {
    private static final String KEY = "heads_up_notifications_enabled";
    private static boolean active;
    private boolean bound;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable timeout = () -> restore(this);
    private final Messenger endpoint = new Messenger(new Handler(Looper.getMainLooper(), msg -> {
        if (bound && msg.what == 1) {
            handler.removeCallbacks(timeout);
            handler.postDelayed(timeout, 9000);
            if (!active) {
                var prefs = createDeviceProtectedStorageContext().getSharedPreferences("guard", 0);
                int prev = prefs.getBoolean("owned", false)
                    ? prefs.getInt("prev", 1)
                    : Settings.Global.getInt(getContentResolver(), KEY, 1);
                if (prefs.edit().putBoolean("owned", true).putInt("prev", prev).commit()) {
                    if (write(this, 0)) {
                        active = true;
                    } else {
                        prefs.edit().remove("owned").remove("prev").commit();
                    }
                }
            }
        }
        return true;
    }));

    private static boolean write(Context context, int value) {
        try {
            return Settings.Global.putInt(context.getContentResolver(), KEY, value);
        } catch (RuntimeException denied) {
            return false;
        }
    }

    static void recover(Context ctx) {
        if (!active) restore(ctx);
    }

    private static void restore(Context ctx) {
        active = false;
        var prefs = ctx.createDeviceProtectedStorageContext().getSharedPreferences("guard", 0);
        if (prefs.getBoolean("owned", false)) {
            int prev = prefs.getInt("prev", 1);
            if (write(ctx, prev)) prefs.edit().remove("owned").remove("prev").commit();
        }
    }

    @Override public IBinder onBind(Intent intent) {
        recover(this);
        bound = true;
        return endpoint.getBinder();
    }

    @Override public boolean onUnbind(Intent intent) {
        bound = false;
        handler.removeCallbacks(timeout);
        restore(this);
        return false;
    }

    @Override public void onDestroy() {
        bound = false;
        handler.removeCallbacks(timeout);
        restore(this);
        super.onDestroy();
    }
}
