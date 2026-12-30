package com.ucbot.smsreader

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {

    private lateinit var webView: WebView
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val allGranted = permissions.entries.all { it.value }
        if (!allGranted) {
            Toast.makeText(this, "SMS permissions are required for forwarding", Toast.LENGTH_LONG).show()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val perms = mutableListOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS)
        if (Build.VERSION.SDK_INT >= 33) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        requestPermissionLauncher.launch(perms.toTypedArray())

        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = WebViewClient()
            addJavascriptInterface(WebAppInterface(this@MainActivity), "Android")
            loadUrl("file:///android_asset/index.html")
        }
        setContentView(webView)

        val prefs = getSharedPreferences("ucbot_sms", Context.MODE_PRIVATE)
        if (prefs.getBoolean("connected", false)) {
            MonitorService.start(this)
        }

        // Start periodic telemetry updates to WebView
        scope.launch {
            while (true) {
                updateWebViewTelemetry()
                delay(3000)
            }
        }
    }

    private fun updateWebViewTelemetry() {
        val prefs = getSharedPreferences("ucbot_sms", Context.MODE_PRIVATE)
        val connected = prefs.getBoolean("connected", false)
        val now = System.currentTimeMillis()
        val ping = prefs.getLong("service_ping", 0)
        val smsAt = prefs.getLong("last_sms_at", 0)
        val upAt = prefs.getLong("last_upload_at", 0)
        val alive = ping > 0 && (now - ping) < 60000
        val sent = prefs.getInt("sent_count", 0)
        val fail = prefs.getInt("fail_count", 0)

        val status = if (connected) "Connected — ${prefs.getString("user", "")}" else "Not connected"
        val sb = StringBuilder()
        sb.append(if (alive) "🟢 Service Active (Heartbeat ${ (now - ping) / 1000 }s ago)" else "🔴 Service Inactive / Stopped")
        if (smsAt > 0) {
            sb.append("\n📥 Last SMS: ${ ago((now - smsAt)) } — ${ prefs.getString("last_sms_text", "") }")
        } else {
            sb.append("\n📥 No money-received SMS detected yet")
        }
        if (upAt > 0) {
            sb.append("\n📤 Last Upload: ${ ago((now - upAt)) } (${ prefs.getString("last_result", "") })")
        }
        sb.append("\n✅ Forwarded: $sent  |  ❌ Failed: $fail")

        val escapedStatus = status.replace("\"", "\\\"").replace("\n", "\\n")
        val escapedTelemetry = sb.toString().replace("\"", "\\\"").replace("\n", "\\n")
        webView.evaluateJavascript("updateTelemetry(\"$escapedStatus\", \"$escapedTelemetry\");", null)
    }

    fun performConnect(server: String, user: String, pass: String) {
        val s = server.trim().replace(Regex("/+$"), "")
        val u = user.trim()
        val pwd = pass
        if (s.isEmpty() || u.isEmpty() || pwd.isEmpty()) {
            Toast.makeText(this, "Please enter Server URL, username & password", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val body = JSONObject().apply {
                put("username", u)
                put("password", pwd)
            }
            Http.postJson("$s/api/sms/auth", body.toString(), object : Http.Callback {
                override fun onResult(ok: Boolean, status: Int, body: String) {
                    runOnUiThread {
                        try {
                            val j = JSONObject(if (body.isEmpty()) "{}" else body)
                            val prefs = getSharedPreferences("ucbot_sms", Context.MODE_PRIVATE)
                            if (ok && j.optBoolean("ok")) {
                                prefs.edit().apply {
                                    putString("server", s)
                                    putString("user", u)
                                    putString("pass", pwd)
                                    putBoolean("connected", true)
                                    val methods = j.optJSONObject("methods")
                                    if (methods != null) {
                                        putBoolean("on_bkash", methods.optBoolean("bkash", false))
                                        putBoolean("on_nagad", methods.optBoolean("nagad", false))
                                        putBoolean("on_rocket", methods.optBoolean("rocket", false))
                                    }
                                    apply()
                                }
                                MonitorService.start(this@MainActivity)
                                Toast.makeText(this@MainActivity, "Connected Successfully ✓", Toast.LENGTH_SHORT).show()
                            } else {
                                prefs.edit().putBoolean("connected", false).apply()
                                Toast.makeText(this@MainActivity, "Connection failed: HTTP $status", Toast.LENGTH_SHORT).show()
                            }
                            updateWebViewTelemetry()
                        } catch (ex: Exception) {
                            Toast.makeText(this@MainActivity, "Error: ${ex.message}", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            })
        } catch (e: Exception) {
            Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    fun sendTestSmsInternal() {
        val prefs = getSharedPreferences("ucbot_sms", Context.MODE_PRIVATE)
        val server = prefs.getString("server", "") ?: ""
        if (server.isEmpty() || !prefs.getBoolean("connected", false)) {
            Toast.makeText(this, "Please connect first", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val trx = "TRXSELFTEST" + (System.currentTimeMillis() % 100000)
            val arr = JSONArray()
            val s = JSONObject().apply {
                put("address", "bKash")
                put("gateway", "bkash")
                put("type", "Personal")
                put("amount", 0.01)
                put("trxid", trx)
                put("sender", "01700000000")
                put("sim", "")
                put("received_at", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).format(Date()))
                put("body", "You have received Tk 0.01 from 01700000000. Fee Tk 0.00. Balance Tk 999.00. TxnID: $trx [APP SELF-TEST]")
                put("note", "app-self-test")
            }
            arr.put(s)
            val payload = JSONObject().apply {
                put("username", prefs.getString("user", ""))
                put("password", prefs.getString("pass", ""))
                put("device", (android.os.Build.MODEL ?: "android") + " (test)")
                put("sms", arr)
            }
            Http.postJson(server.replace(Regex("/+$"), "") + "/api/sms/ingest", payload.toString(), object : Http.Callback {
                override fun onResult(ok: Boolean, status: Int, body: String) {
                    runOnUiThread {
                        if (ok) Toast.makeText(this@MainActivity, "✓ Test SMS successfully sent to server", Toast.LENGTH_SHORT).show()
                        else Toast.makeText(this@MainActivity, "✗ Test upload failed ($status)", Toast.LENGTH_SHORT).show()
                    }
                }
            })
        } catch (e: Exception) {
            Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    fun requestBatteryExemptionInternal() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (pm != null && pm.isIgnoringBatteryOptimizations(packageName)) {
                Toast.makeText(this, "Battery optimization already disabled ✓", Toast.LENGTH_SHORT).show()
                return
            }
            startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                    .setData(Uri.parse("package:$packageName"))
            )
        } catch (e: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (e2: Exception) {
                Toast.makeText(this, "Failed to open settings: ${e2.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun ago(ms: Long): String {
        val s = maxOf(0L, ms / 1000)
        if (s < 60) return "${s}s ago"
        if (s < 3600) return "${s / 60}m ago"
        return "${s / 3600}h ago"
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}

class WebAppInterface(private val activity: MainActivity) {
    @JavascriptInterface
    fun getConfig(): String {
        val prefs = activity.getSharedPreferences("ucbot_sms", Context.MODE_PRIVATE)
        val json = JSONObject().apply {
            put("server", prefs.getString("server", "https://ucbot-admin-nibz.zai-ai.site"))
            put("user", prefs.getString("user", ""))
            put("pass", prefs.getString("pass", ""))
            put("connected", prefs.getBoolean("connected", false))
            put("on_bkash", prefs.getBoolean("on_bkash", false))
            put("on_nagad", prefs.getBoolean("on_nagad", false))
            put("on_rocket", prefs.getBoolean("on_rocket", false))
        }
        return json.toString()
    }

    @JavascriptInterface
    fun saveToggles(bkash: Boolean, nagad: Boolean, rocket: Boolean) {
        val prefs = activity.getSharedPreferences("ucbot_sms", Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean("on_bkash", bkash)
            .putBoolean("on_nagad", nagad)
            .putBoolean("on_rocket", rocket)
            .apply()
    }

    @JavascriptInterface
    fun connect(server: String, user: String, pass: String) {
        activity.runOnUiThread {
            activity.performConnect(server, user, pass)
        }
    }

    @JavascriptInterface
    fun startService() {
        activity.runOnUiThread {
            val prefs = activity.getSharedPreferences("ucbot_sms", Context.MODE_PRIVATE)
            if (!prefs.getBoolean("connected", false)) {
                Toast.makeText(activity, "Please connect first", Toast.LENGTH_SHORT).show()
                return@runOnUiThread
            }
            MonitorService.start(activity)
            Toast.makeText(activity, "Background service started", Toast.LENGTH_SHORT).show()
        }
    }

    @JavascriptInterface
    fun stopService() {
        activity.runOnUiThread {
            val intent = Intent(activity, MonitorService::class.java)
            activity.stopService(intent)
            val prefs = activity.getSharedPreferences("ucbot_sms", Context.MODE_PRIVATE)
            prefs.edit().putBoolean("service_running", false).apply()
            Toast.makeText(activity, "Background service stopped", Toast.LENGTH_SHORT).show()
        }
    }

    @JavascriptInterface
    fun sendTestSms() {
        activity.runOnUiThread {
            activity.sendTestSmsInternal()
        }
    }

    @JavascriptInterface
    fun requestBattery() {
        activity.runOnUiThread {
            activity.requestBatteryExemptionInternal()
        }
    }
}
