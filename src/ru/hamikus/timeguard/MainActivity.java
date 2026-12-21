package ru.hamikus.timeguard;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.Calendar;

public class MainActivity extends Activity implements View.OnClickListener {
    private TextView statusView;
    private TextView dateView;
    private TextView statsView;
    private TextView permView;
    private Switch sw;
    private Button btnFix;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TickerTask ticker;

    static final class TickerTask implements Runnable {
        private final MainActivity act;
        TickerTask(MainActivity act) { this.act = act; }
        @Override
        public void run() {
            act.updateUi();
            act.handler.postDelayed(this, 1000L);
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Color.parseColor("#11161E"));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(48, 36, 48, 36);
        root.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText("Hamikus TimeGuard · Belgee X70 (v1.0.3)");
        title.setTextColor(Color.WHITE);
        title.setTextSize(26);
        title.setTypeface(null, Typeface.BOLD);
        root.addView(title);

        statusView = new TextView(this);
        statusView.setTextSize(22);
        statusView.setPadding(0, 20, 0, 6);
        root.addView(statusView);

        dateView = new TextView(this);
        dateView.setTextColor(Color.parseColor("#CFE3FF"));
        dateView.setTextSize(20);
        root.addView(dateView);

        statsView = new TextView(this);
        statsView.setTextColor(Color.parseColor("#9BB0C9"));
        statsView.setTextSize(16);
        statsView.setPadding(0, 12, 0, 16);
        root.addView(statsView);

        permView = new TextView(this);
        permView.setTextSize(15);
        permView.setPadding(0, 0, 0, 20);
        root.addView(permView);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        sw = new Switch(this);
        sw.setText("Автозащита 2016 -> 2026   ");
        sw.setTextColor(Color.WHITE);
        sw.setTextSize(18);
        sw.setChecked(TimeFixer.isEnabled(this));
        sw.setOnClickListener(this);
        row.addView(sw);

        btnFix = new Button(this);
        btnFix.setText("Исправить сейчас");
        btnFix.setTextSize(18);
        btnFix.setOnClickListener(this);
        row.addView(btnFix);
        root.addView(row);

        TextView note = new TextView(this);
        note.setText("Безопасно: без root, без доступа в интернет, 0 записей на eMMC во время езды, не меняет /system и MCU приборки.");
        note.setTextColor(Color.parseColor("#7C8FA6"));
        note.setTextSize(14);
        note.setPadding(0, 28, 0, 0);
        root.addView(note);

        scroll.addView(root);
        setContentView(scroll);
        ticker = new TickerTask(this);

        maybeStartService();
    }

    private void maybeStartService() {
        if (TimeFixer.isEnabled(this) && TimeFixer.hasWriteSecureSettings(this) && !GuardService.isRunning()) {
            startForegroundService(new Intent(this, GuardService.class));
        }
    }

    @Override
    public void onClick(View v) {
        if (v == sw) {
            boolean en = sw.isChecked();
            TimeFixer.setEnabled(this, en);
            if (en) {
                if (TimeFixer.hasWriteSecureSettings(this)) {
                    startForegroundService(new Intent(this, GuardService.class));
                    TimeFixer.resetBackoff();
                    TimeFixer.checkAndFixAsync(getApplicationContext(), "TOGGLE_ON", false);
                } else {
                    TimeFixer.setLastMsg("Сначала выдайте WRITE_SECURE_SETTINGS по ADB");
                }
            } else {
                stopService(new Intent(this, GuardService.class));
            }
            updateUi();
        } else if (v == btnFix) {
            TimeFixer.resetBackoff();
            TimeFixer.checkAndFixAsync(getApplicationContext(), "MANUAL", true);
            updateUi();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateUi();
        handler.removeCallbacks(ticker);
        handler.postDelayed(ticker, 1000L);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(ticker);
        super.onPause();
    }

    void updateUi() {
        maybeStartService();
        boolean bad = TimeFixer.isClockBad();
        statusView.setText(bad ? "⚠ ОБНАРУЖЕН ОТКАТ ДАТЫ" : "✅ ДАТА В НОРМЕ");
        statusView.setTextColor(Color.parseColor(bad ? "#FF8A65" : "#66BB6A"));
        dateView.setText("Сейчас на ГУ: " + DateFormat.format("dd.MM.yyyy HH:mm:ss", Calendar.getInstance()));
        statsView.setText("Автоисправлений за сессию: " + TimeFixer.getFixCount() + "\nПоследнее: " + TimeFixer.getLastMsg());
        boolean okPerm = TimeFixer.hasWriteSecureSettings(this);
        permView.setText(okPerm ? "Право WRITE_SECURE_SETTINGS: выдано ✅" : "Право WRITE_SECURE_SETTINGS: НЕТ ❌ (выдайте через ADB)");
        permView.setTextColor(Color.parseColor(okPerm ? "#81C784" : "#EF5350"));
    }
}
