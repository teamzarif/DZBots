package com.ucbot.smsreader;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;

/**
 * Foreground service — keeps the app process alive so the SMS receiver keeps
 * working after the user leaves the app (and on aggressive OEM ROMs), and
 * shows a PERMANENT STATUS NOTIFICATION in the notification shade with live
 * info: connection, ON wallets, last received SMS, upload result and time —
 * updated every 15 seconds, so the user can always see from the notification
 * section that the background SMS reader is really running.
 */
public class MonitorService extends Service {

    public static final String CHANNEL_ID = "ucbot_monitor";
    private static final int NOTIF_ID = 1;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean heartbeatOn = false;

    /** Static nested class — non-static inner classes trip a d8 8.2 classfile bug. */
    private static class Heartbeat implements Runnable {
        private final MonitorService svc;
        Heartbeat(MonitorService svc) { this.svc = svc; }
        @Override public void run() {
            try {
                svc.getSharedPreferences("ucbot_sms", MODE_PRIVATE)
                        .edit().putLong("service_ping", System.currentTimeMillis()).apply();
                svc.refreshNotification();
            } catch (Exception ignored) {}
            if (svc.heartbeatOn) svc.handler.postDelayed(this, 15000);
        }
    }

    public static void start(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences("ucbot_sms", Context.MODE_PRIVATE);
        if (!p.getBoolean("connected", false)) return;
        try {
            Intent i = new Intent(ctx, MonitorService.class);
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                ctx.startForegroundService(i);
            } else {
                ctx.startService(i);
            }
        } catch (Exception e) {
            android.util.Log.e("UCBOT", "service start failed: " + e);
        }
    }

    public static void scheduleRestart(Context ctx) {
        try {
            SharedPreferences p = ctx.getSharedPreferences("ucbot_sms", Context.MODE_PRIVATE);
            if (!p.getBoolean("connected", false)) return;
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            Intent i = new Intent(ctx, MonitorService.class);
            int flags = PendingIntent.FLAG_ONE_SHOT;
            if (android.os.Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_UPDATE_CURRENT;
            PendingIntent pi = PendingIntent.getService(ctx, 7, i, flags);
            if (am != null) am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime() + 3000, pi);
        } catch (Exception e) {
            android.util.Log.e("UCBOT", "restart schedule failed: " + e);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "SMS forwarding status",
                    NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Permanent status — shows the background SMS reader is running");
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        startForeground(NOTIF_ID, buildStatusNotification());
        getSharedPreferences("ucbot_sms", MODE_PRIVATE).edit()
                .putBoolean("service_running", true)
                .putLong("service_started_at", System.currentTimeMillis())
                .apply();
        heartbeatOn = true;
        handler.post(new Heartbeat(this));
        android.util.Log.d("UCBOT", "MonitorService started (foreground, live status notification)");
    }

    /** Live status notification — rebuilt from prefs on every heartbeat. */
    private Notification buildStatusNotification() {
        SharedPreferences p = getSharedPreferences("ucbot_sms", MODE_PRIVATE);
        long now = System.currentTimeMillis();
        boolean bkash = p.getBoolean("on_bkash", false);
        boolean nagad = p.getBoolean("on_nagad", false);
        boolean rocket = p.getBoolean("on_rocket", false);
        StringBuilder wallets = new StringBuilder();
        wallets.append(bkash ? "bKash ✓ " : "bKash ✗ ");
        wallets.append(nagad ? "Nagad ✓ " : "Nagad ✗ ");
        wallets.append(rocket ? "Rocket ✓" : "Rocket ✗");
        int sent = p.getInt("sent_count", 0);
        int fail = p.getInt("fail_count", 0);
        long smsAt = p.getLong("last_sms_at", 0);
        String lastSms = smsAt > 0
                ? agoShort(now - smsAt) + " — " + p.getString("last_sms_text", "")
                : "এখনো কোনো money-received SMS আসেনি";
        String time = new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(new java.util.Date());

        PendingIntent pi = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = android.os.Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        b.setContentTitle("🟢 UCBOT SMS Reader — background এ চলছে")
                .setContentText("Wallets: " + wallets.toString().trim()
                        + " · পাঠানো " + sent + " ✓ / " + fail + " ✗")
                .setStyle(new Notification.BigTextStyle().bigText(
                        "👤 Connected: " + p.getString("user", "") + "\n"
                        + "🔀 Wallets ON: " + wallets.toString().trim() + "\n"
                        + "📥 শেষ SMS: " + lastSms + "\n"
                        + "📤 Upload: " + p.getString("last_result", "—")
                        + " (" + sent + " ✓ / " + fail + " ✗)\n"
                        + "🕒 Status আপডেট: " + time + " — এই notification সবসময় থাকবে, service চলছে মানে"))
                .setSmallIcon(R.drawable.ic_stat)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(pi);
        return b.build();
    }

    private void refreshNotification() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            nm.notify(NOTIF_ID, buildStatusNotification());
        } catch (Exception e) {
            android.util.Log.e("UCBOT", "notification refresh failed: " + e);
        }
    }

    private static String agoShort(long ms) {
        long s = Math.max(0, ms / 1000);
        if (s < 60) return s + "s ago";
        if (s < 3600) return (s / 60) + "m ago";
        return (s / 3600) + "h ago";
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        refreshNotification();
        return START_STICKY;
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        scheduleRestart(this);
        super.onTaskRemoved(rootIntent);
    }

    @Override
    public void onDestroy() {
        heartbeatOn = false;
        handler.removeCallbacksAndMessages(null);
        getSharedPreferences("ucbot_sms", MODE_PRIVATE).edit().putBoolean("service_running", false).apply();
        scheduleRestart(this);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
