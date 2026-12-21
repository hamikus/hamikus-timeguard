package ru.hamikus.timeguard;

import android.content.ContentResolver;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import java.util.Calendar;

public final class TimeFixer {
    static final String TAG = "TimeGuard";
    static final String PREFS = "timeguard_prefs";
    static final String KEY_ENABLED = "enabled";
    static final String DEFAULT_NTP = "ntp1.vniiftri.ru";

    // 2026-12-20 00:00:00 UTC: catches 1970, 2016, and Oct 2025 kernel build-date fallbacks.
    private static final long MIN_VALID_EPOCH_MS = 1797724800000L;
    private static final int MAX_VALID_YEAR = 2050;

    private static final Object LOCK = new Object();
    private static boolean inFlight = false;
    private static long lastAttemptElapsed = -300000L;
    private static int consecutiveFails = 0;

    // Kept strictly in RAM to prevent eMMC flash wear (0 disk writes during driving).
    private static int sessionFixCount = 0;
    private static String lastMsg = "Ожидание проверки…";

    private TimeFixer() {}

    public static boolean isEnabled(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true);
    }

    public static void setEnabled(Context ctx, boolean enabled) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, enabled).apply();
    }

    public static int getFixCount() {
        synchronized (LOCK) {
            return sessionFixCount;
        }
    }

    public static String getLastMsg() {
        synchronized (LOCK) {
            return lastMsg;
        }
    }

    static void setLastMsg(String msg) {
        synchronized (LOCK) {
            lastMsg = msg;
        }
    }

    public static void resetBackoff() {
        synchronized (LOCK) {
            consecutiveFails = 0;
            lastAttemptElapsed = -300000L;
        }
    }

    public static boolean isClockBad() {
        long now = System.currentTimeMillis();
        if (now < MIN_VALID_EPOCH_MS) return true;
        int year = Calendar.getInstance().get(Calendar.YEAR);
        return year > MAX_VALID_YEAR;
    }

    public static boolean hasWriteSecureSettings(Context ctx) {
        return ctx.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS")
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    public static boolean hasActiveNetwork(Context ctx) {
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            Network active = cm.getActiveNetwork();
            if (active == null) return false;
            NetworkCapabilities caps = cm.getNetworkCapabilities(active);
            return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Throwable t) {
            return false;
        }
    }

    public static void ensureNtpServer(Context ctx) {
        if (!hasWriteSecureSettings(ctx)) return;
        try {
            ContentResolver cr = ctx.getContentResolver();
            String ntp = Settings.Global.getString(cr, "ntp_server");
            String trimmed = ntp == null ? "" : ntp.trim();
            if (trimmed.isEmpty() || "time.android.com".equalsIgnoreCase(trimmed)) {
                Settings.Global.putString(cr, "ntp_server", DEFAULT_NTP);
                Log.i(TAG, "Configured ntp_server=" + DEFAULT_NTP);
            }
        } catch (Throwable t) {
            Log.w(TAG, "ensureNtpServer failed: " + t.getMessage());
        }
    }

    private static long computeCooldownMs(int fails) {
        if (fails <= 0) return 2500L;
        if (fails == 1) return 5000L;
        if (fails == 2) return 15000L;
        if (fails == 3) return 60000L;
        return 300000L; // 5 min cap
    }

    public static void checkAndFixAsync(Context appCtx, String reason, boolean force) {
        if (appCtx == null) return;
        if (!force && !isEnabled(appCtx)) return;
        if (!force && !isClockBad()) {
            synchronized (LOCK) {
                consecutiveFails = 0;
            }
            return;
        }
        if (!hasWriteSecureSettings(appCtx)) {
            setLastMsg("Нет права WRITE_SECURE_SETTINGS");
            return;
        }

        boolean online = hasActiveNetwork(appCtx);
        long nowElapsed = SystemClock.elapsedRealtime();
        synchronized (LOCK) {
            if (inFlight) {
                if (force) lastMsg = "Уже выполняется проверка…";
                return;
            }
            // After 2 failed attempts local NTP cache is proven empty: do not touch SettingsProvider offline!
            if (!force && consecutiveFails >= 2 && !online) {
                lastMsg = "Кэш NTP пуст, сети нет — жду интернет";
                return;
            }
            long cooldown = computeCooldownMs(consecutiveFails);
            if (!force && (nowElapsed - lastAttemptElapsed) < cooldown) {
                return;
            }
            inFlight = true;
            lastAttemptElapsed = nowElapsed;
        }

        new Thread(new FixTask(appCtx.getApplicationContext(), reason), "timeguard-fix").start();
    }

    static final class RefreshTask implements Runnable {
        private final Context appCtx;
        RefreshTask(Context appCtx) { this.appCtx = appCtx; }
        @Override
        public void run() { GuardService.refreshNotification(appCtx); }
    }

    static final class FixTask implements Runnable {
        private final Context appCtx;
        private final String reason;
        FixTask(Context appCtx, String reason) {
            this.appCtx = appCtx;
            this.reason = reason;
        }
        @Override
        public void run() {
            ContentResolver cr = appCtx.getContentResolver();
            boolean toggledOff = false;
            try {
                if ("NET".equals(reason)) {
                    // Let DHCP/DNS settle when hotspot just appeared
                    Thread.sleep(600L);
                }
                ensureNtpServer(appCtx);
                Settings.Global.putInt(cr, Settings.Global.AUTO_TIME, 0);
                toggledOff = true;
                Thread.sleep(180L);
                Settings.Global.putInt(cr, Settings.Global.AUTO_TIME, 1);
                toggledOff = false;

                boolean fixed = false;
                for (int i = 0; i < 10; i++) {
                    Thread.sleep(150L);
                    if (!isClockBad()) {
                        fixed = true;
                        break;
                    }
                }
                if (fixed) {
                    String msg = "OK (" + reason + ") -> "
                            + android.text.format.DateFormat.format("dd.MM.yyyy HH:mm:ss", Calendar.getInstance());
                    int count;
                    synchronized (LOCK) {
                        consecutiveFails = 0;
                        sessionFixCount++;
                        count = sessionFixCount;
                        lastMsg = msg;
                    }
                    Log.i(TAG, "Fixed #" + count + ": " + msg);
                } else {
                    int fails;
                    synchronized (LOCK) {
                        consecutiveFails++;
                        fails = consecutiveFails;
                        lastMsg = "Откат не снят (" + reason + "), жду сеть/NTP";
                    }
                    Log.w(TAG, "Still bad clock after toggle (" + reason + "), fails=" + fails);
                }
            } catch (Throwable t) {
                synchronized (LOCK) {
                    consecutiveFails++;
                    lastMsg = "Ошибка: " + t.getMessage();
                }
                Log.e(TAG, "fix error", t);
            } finally {
                if (toggledOff) {
                    try {
                        Settings.Global.putInt(cr, Settings.Global.AUTO_TIME, 1);
                    } catch (Throwable ignored) {}
                }
                synchronized (LOCK) {
                    inFlight = false;
                }
                new Handler(Looper.getMainLooper()).post(new RefreshTask(appCtx));
            }
        }
    }
}
