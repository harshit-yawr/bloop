package com.bloop.guard;

import android.content.*;

public final class RestoreReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        BannerService.recover(context);
    }
}
