package ru.hamikus.timeguard;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        String action = intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)
                && !"android.intent.action.QUICKBOOT_POWERON".equals(action)
                && !"com.htc.intent.action.QUICKBOOT_POWERON".equals(action)
                && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            Log.w(TimeFixer.TAG, "BootReceiver ignored unexpected action: " + action);
            return;
        }
        Log.i(TimeFixer.TAG, "BootReceiver: " + action);
        if (TimeFixer.isEnabled(context) && TimeFixer.hasWriteSecureSettings(context)) {
            Intent s = new Intent(context, GuardService.class);
            context.startForegroundService(s);
        }
    }
}
