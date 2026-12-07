package com.dreamscape.deenfocus;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Restart the prayer watch after the phone boots. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            if (WatchService.hasUsageAccess(context) && WatchService.hasOverlayPermission(context)) {
                WatchService.start(context);
            }
        }
    }
}
