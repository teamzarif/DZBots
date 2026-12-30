package com.ucbot.smsreader;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Restarts the foreground service after device reboot or app update. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String a = intent == null || intent.getAction() == null ? "" : intent.getAction();
        if (a.equals(Intent.ACTION_BOOT_COMPLETED)
                || a.equals("android.intent.action.QUICKBOOT_POWERON")
                || a.equals(Intent.ACTION_MY_PACKAGE_REPLACED)) {
            MonitorService.start(context);
        }
    }
}
