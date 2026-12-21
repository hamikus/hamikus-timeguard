package ru.hamikus.timeguard;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import java.util.Calendar;

public class GuardService extends Service {
    private static final String CHANNEL_ID = "timeguard_ch";
    private static final int NOTIF_ID = 1001;

    private static volatile boolean running = false;
    private static String lastNotifText = "";

    private final TimeReceiver receiver = new TimeReceiver();
    private boolean receiverRegistered = false;
    private ConnectivityManager.NetworkCallback netCallback;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private WatchdogTask watchdog;

    public static boolean isRunning() {
        return running;
    }

    static final class TimeReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || intent.getAction() == null) return;
            String act = intent.getAction();
            if (Intent.ACTION_TIME_CHANGED.equals(act)) {
                TimeFixer.checkAndFixAsync(context.getApplicationContext(), "TIME_SET", false);
            } else if (Intent.ACTION_TIME_TICK.equals(act)) {
                TimeFixer.checkAndFixAsync(context.getApplicationContext(), "TICK", false);
            }
        }
    }

    static final class NetCallback extends ConnectivityManager.NetworkCallback {
        private final Context appCtx;
        NetCallback(Context appCtx) { this.appCtx = appCtx; }
        @Override
        public void onAvailable(Network network) {
            TimeFixer.resetBackoff();
            TimeFixer.checkAndFixAsync(appCtx, "NET", false);
        }
    }

    static final class WatchdogTask implements Runnable {
        private final Context appCtx;
        private final Handler handler;
        WatchdogTask(Context appCtx, Handler handler) {
            this.appCtx = appCtx;
            this.handler = handler;
        }
        @Override
        public void run() {
            if (!running) return;
            TimeFixer.checkAndFixAsync(appCtx, "WATCHDOG", false);
            handler.postDelayed(this, 10000L);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        running = true;
        ensureChannel(this);
        String text = formatStatusText(this);
        lastNotifText = text;
        startForeground(NOTIF_ID, buildNotification(this, text));

        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_TIME_CHANGED);
        f.addAction(Intent.ACTION_TIME_TICK);
        registerReceiver(receiver, f);
        receiverRegistered = true;

        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null) {
                netCallback = new NetCallback(getApplicationContext());
                cm.registerDefaultNetworkCallback(netCallback);
            }
        } catch (Throwable t) {
            Log.w(TimeFixer.TAG, "registerDefaultNetworkCallback failed: " + t.getMessage());
        }

        watchdog = new WatchdogTask(getApplicationContext(), handler);
        handler.postDelayed(watchdog, 2000L);
        Log.i(TimeFixer.TAG, "GuardService started");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!TimeFixer.isEnabled(this) || !TimeFixer.hasWriteSecureSettings(this)) {
            Log.w(TimeFixer.TAG, "GuardService stopping (enabled=" + TimeFixer.isEnabled(this)
                    + ", perm=" + TimeFixer.hasWriteSecureSettings(this) + ")");
            stopSelf();
            return START_NOT_STICKY;
        }
        TimeFixer.checkAndFixAsync(getApplicationContext(), "START", false);
        refreshNotification(this);
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        lastNotifText = "";
        if (watchdog != null) handler.removeCallbacks(watchdog);
        if (receiverRegistered) {
            try { unregisterReceiver(receiver); } catch (Throwable ignored) {}
            receiverRegistered = false;
        }
        if (netCallback != null) {
            try {
                ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
                if (cm != null) cm.unregisterNetworkCallback(netCallback);
            } catch (Throwable ignored) {}
            netCallback = null;
        }
        try {
            stopForeground(true);
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(NOTIF_ID);
        } catch (Throwable ignored) {}
        Log.i(TimeFixer.TAG, "GuardService destroyed");
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private static void ensureChannel(Context ctx) {
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "Hamikus TimeGuard", NotificationManager.IMPORTANCE_MIN);
        ch.setShowBadge(false);
        ch.enableLights(false);
        ch.enableVibration(false);
        nm.createNotificationChannel(ch);
    }

    private static String formatStatusText(Context ctx) {
        int year = Calendar.getInstance().get(Calendar.YEAR);
        return (TimeFixer.isEnabled(ctx) ? "Защита вкл" : "Пауза")
                + " · год " + year
                + " · фиксов: " + TimeFixer.getFixCount();
    }

    private static Notification buildNotification(Context ctx, String text) {
        Intent i = new Intent(ctx, MainActivity.class);
        i.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(
                ctx, 0, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_recent_history)
                .setContentTitle("Hamikus TimeGuard")
                .setContentText(text)
                .setOngoing(true)
                .setContentIntent(pi)
                .build();
    }

    public static void refreshNotification(Context ctx) {
        if (!running || ctx == null) return;
        try {
            String text = formatStatusText(ctx);
            if (text.equals(lastNotifText)) return;
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && running) {
                ensureChannel(ctx);
                nm.notify(NOTIF_ID, buildNotification(ctx, text));
                lastNotifText = text;
            }
        } catch (Throwable ignored) {}
    }
}
