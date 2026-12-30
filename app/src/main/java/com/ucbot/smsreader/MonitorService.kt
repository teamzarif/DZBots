package com.ucbot.smsreader

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MonitorService : Service() {

    companion object {
        const val CHANNEL_ID = "ucbot_monitor"
        private const val NOTIF_ID = 1

        fun start(ctx: Context) {
            val p = ctx.getSharedPreferences("ucbot_sms", Context.MODE_PRIVATE)
            if (!p.getBoolean("connected", false)) return
            try {
                val i = Intent(ctx, MonitorService::class.java)
                if (android.os.Build.VERSION.SDK_INT >= 26) {
                    ctx.startForegroundService(i)
                } else {
                    ctx.startService(i)
                }
            } catch (e: Exception) {
                Log.e("UCBOT", "service start failed: $e")
            }
        }

        fun scheduleRestart(ctx: Context) {
            try {
                val p = ctx.getSharedPreferences("ucbot_sms", Context.MODE_PRIVATE)
                if (!p.getBoolean("connected", false)) return
                val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
                val i = Intent(ctx, MonitorService::class.java)
                var flags = PendingIntent.FLAG_ONE_SHOT
                if (android.os.Build.VERSION.SDK_INT >= 23) flags = flags or PendingIntent.FLAG_UPDATE_CURRENT
                val pi = PendingIntent.getService(ctx, 7, i, flags)
                am?.setExactAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime() + 3000,
                    pi
                )
            } catch (e: Exception) {
                Log.e("UCBOT", "restart schedule failed: $e")
            }
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var heartbeatOn = false

    private class Heartbeat(private val svc: MonitorService) : Runnable {
        override fun run() {
            try {
                svc.getSharedPreferences("ucbot_sms", MODE_PRIVATE)
                    .edit().putLong("service_ping", System.currentTimeMillis()).apply()
                svc.refreshNotification()
            } catch (ignored: Exception) {}
            if (svc.heartbeatOn) svc.handler.postDelayed(this, 15000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "SMS forwarding status",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Permanent status — shows the background SMS reader is running"
                setShowBadge(false)
            }
            nm.createNotificationChannel(ch)
        }
        startForeground(NOTIF_ID, buildStatusNotification())
        getSharedPreferences("ucbot_sms", MODE_PRIVATE).edit()
            .putBoolean("service_running", true)
            .putLong("service_started_at", System.currentTimeMillis())
            .apply()
        heartbeatOn = true
        handler.post(Heartbeat(this))
        Log.d("UCBOT", "MonitorService started (foreground, live status notification)")
    }

    private fun buildStatusNotification(): Notification {
        val p = getSharedPreferences("ucbot_sms", MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val bkash = p.getBoolean("on_bkash", false)
        val nagad = p.getBoolean("on_nagad", false)
        val rocket = p.getBoolean("on_rocket", false)
        val wallets = StringBuilder().apply {
            append(if (bkash) "bKash ✓ " else "bKash ✗ ")
            append(if (nagad) "Nagad ✓ " else "Nagad ✗ ")
            append(if (rocket) "Rocket ✓" else "Rocket ✗")
        }
        val sent = p.getInt("sent_count", 0)
        val fail = p.getInt("fail_count", 0)
        val smsAt = p.getLong("last_sms_at", 0)
        val lastSms = if (smsAt > 0) {
            agoShort(now - smsAt) + " — " + p.getString("last_sms_text", "")
        } else {
            "এখনো কোনো money-received SMS আসেনি"
        }
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())

        val pi = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or (if (android.os.Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)
        )
        val b = if (android.os.Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            Notification.Builder(this)
        }
        b.setContentTitle("🟢 UCBOT SMS Reader — background এ চলছে")
            .setContentText("Wallets: ${wallets.toString().trim()} · পাঠানো $sent ✓ / $fail ✗")
            .setStyle(
                Notification.BigTextStyle().bigText(
                    "👤 Connected: " + p.getString("user", "") + "\n" +
                            "🔀 Wallets ON: " + wallets.toString().trim() + "\n" +
                            "📥 শেষ SMS: " + lastSms + "\n" +
                            "📤 Upload: " + p.getString("last_result", "—") +
                            " ($sent ✓ / $fail ✗)\n" +
                            "🕒 Status আপডেট: $time — এই notification সবসময় থাকবে, service চলছে মানে"
                )
            )
            .setSmallIcon(R.drawable.ic_stat)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pi)
        return b.build()
    }

    private fun refreshNotification() {
        try {
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIF_ID, buildStatusNotification())
        } catch (e: Exception) {
            Log.e("UCBOT", "notification refresh failed: $e")
        }
    }

    private fun agoShort(ms: Long): String {
        val s = maxOf(0L, ms / 1000)
        if (s < 60) return "${s}s ago"
        if (s < 3600) return "${s / 60}m ago"
        return "${s / 3600}h ago"
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        refreshNotification()
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        scheduleRestart(this)
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        heartbeatOn = false
        handler.removeCallbacksAndMessages(null)
        getSharedPreferences("ucbot_sms", MODE_PRIVATE).edit().putBoolean("service_running", false).apply()
        scheduleRestart(this)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
