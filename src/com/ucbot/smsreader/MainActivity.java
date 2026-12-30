package com.ucbot.smsreader;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

/**
 * UCBOT SMS Reader — connect with Server URL + admin username + password,
 * switch the wallets to listen to, and every money-received SMS from those
 * providers is forwarded to the server. A foreground service keeps the app
 * alive in the background; the status panel proves it is really running.
 */
public class MainActivity extends Activity {

    private static final int REQ_PERMS = 41;
    private static final String[] PERMS = { Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS };
    private static final int REQ_NOTIF = 42;

    private LinearLayout root;
    private EditText etServer, etUser, etPass;
    private CheckBox cbBkash, cbNagad, cbRocket;
    private TextView tvStatus, tvService;
    private Button btnConnect, btnSync, btnTest, btnBattery, btnService;
    private final android.os.Handler ui = new android.os.Handler();

    // Lambda (not an anonymous class) — build-tools 34 d8 cannot dex
    // anonymous classes emitted by JDK 21 javac.
    private final Runnable refresher = this::tickRefresher;

    private void tickRefresher() {
        refreshServiceStatus();
        ui.postDelayed(refresher, 5000);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#050510"));
        scroll.setFillViewport(true);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(24), dp(28), dp(24), dp(28));
        scroll.addView(root);
        setContentView(scroll);

        TextView title = new TextView(this);
        title.setText("UCBOT SMS Reader");
        title.setTextColor(Color.WHITE);
        title.setTextSize(24);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("Personal payment gateway — bKash / Nagad / Rocket থেকে money-received SMS এনে server-এ পাঠায়। শুধু Personal number ব্যবহার করুন।");
        sub.setTextColor(Color.parseColor("#8F96C0"));
        sub.setTextSize(13);
        sub.setPadding(0, dp(6), 0, dp(16));
        root.addView(sub);

        SharedPreferences p = getSharedPreferences("ucbot_sms", MODE_PRIVATE);
        etServer = field("Server URL", p.getString("server", "https://ucbot-admin-nibz.zai-ai.site"));
        etUser = field("Username (admin panel login)", p.getString("user", ""));
        etPass = field("Password", p.getString("pass", ""));
        etPass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);

        TextView t2 = new TextView(this);
        t2.setText("Wallets ON করুন — app শুধু এই কোম্পানির money-received SMS পড়বে\nSwitch the wallets the app should listen to");
        t2.setTextColor(Color.parseColor("#8F96C0"));
        t2.setTextSize(13);
        t2.setPadding(0, dp(16), 0, dp(8));
        root.addView(t2);

        cbBkash = toggle("bKash (Personal)", p.getBoolean("on_bkash", false));
        cbNagad = toggle("Nagad (Personal)", p.getBoolean("on_nagad", false));
        cbRocket = toggle("Rocket (Personal)", p.getBoolean("on_rocket", false));
        saveToggles();

        btnConnect = button("Connect", Color.parseColor("#22D3A5"), dp(48));
        btnConnect.setOnClickListener(v -> connect());

        btnService = button("Restart background service", Color.parseColor("#12142B"), dp(42));
        btnService.setOnClickListener(v -> {
            if (!p.getBoolean("connected", false)) { toast("আগে Connect করুন / connect first"); return; }
            saveToggles();
            MonitorService.start(this);
            toast("Background service চালু হচ্ছে…");
            ui.postDelayed(this::refreshServiceStatus, 1500);
        });

        btnSync = button("Sync recent inbox SMS (last 24h)", Color.parseColor("#12142B"), dp(42));
        btnSync.setOnClickListener(v -> {
            if (!hasSmsPerms()) { requestPermissions(PERMS, REQ_PERMS); return; }
            toast("সাম্প্রতিক inbox SMS sync হচ্ছে… / syncing recent inbox…");
            syncInbox();
        });

        btnTest = button("Send test SMS to server", Color.parseColor("#12142B"), dp(42));
        btnTest.setOnClickListener(v -> sendTestSms());

        btnBattery = button("Battery optimization বন্দ করুন (গুরুত্বপূর্ণ)", Color.parseColor("#3B2B12"), dp(42));
        btnBattery.setOnClickListener(v -> requestBatteryExemption());

        // ── Live status panel ──
        TextView t3 = new TextView(this);
        t3.setText("Background status (৫ সেকেন্ড পরপর আপডেট হয়)");
        t3.setTextColor(Color.parseColor("#8F96C0"));
        t3.setTextSize(13);
        t3.setPadding(0, dp(18), 0, dp(6));
        root.addView(t3);

        tvService = new TextView(this);
        tvService.setTextColor(Color.parseColor("#8F96C0"));
        tvService.setTextSize(13);
        tvService.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#12142B"));
        bg.setCornerRadius(dp(10));
        tvService.setBackground(bg);
        root.addView(tvService);

        tvStatus = new TextView(this);
        tvStatus.setTextColor(Color.parseColor("#8F96C0"));
        tvStatus.setTextSize(13);
        tvStatus.setPadding(0, dp(10), 0, 0);
        root.addView(tvStatus);

        TextView tips = new TextView(this);
        tips.setText("⚠ SMS আসছে না? এই ৩টা করুন:\n1. Battery optimization button চাপুন (উপরে)\n2. Xiaomi/MIUI: Settings → Apps → এই app → Autostart ON\n3. Recent apps-এ app-টা lock করুন (swipe-away করবেন না চাইলেও service চলবে)");
        tips.setTextColor(Color.parseColor("#F1C40F"));
        tips.setTextSize(12);
        tips.setPadding(0, dp(14), 0, 0);
        root.addView(tips);

        if (p.getBoolean("connected", false)) {
            tvStatus.setText("✓ Connected — " + p.getString("user", ""));
            btnConnect.setText("Update connection");
        }

        requestPermissions(PERMS, REQ_PERMS);
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{ Manifest.permission.POST_NOTIFICATIONS }, REQ_NOTIF);
        }

        // make sure the service is up if we were connected before
        if (p.getBoolean("connected", false)) MonitorService.start(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshServiceStatus();
        ui.postDelayed(refresher, 5000);
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(refresher);
        saveToggles();
    }

    private EditText field(String label, String value) {
        TextView l = new TextView(this);
        l.setText(label);
        l.setTextColor(Color.parseColor("#8F96C0"));
        l.setTextSize(12);
        l.setPadding(0, dp(12), 0, dp(4));
        root.addView(l);

        EditText et = new EditText(this);
        et.setText(value);
        et.setTextColor(Color.WHITE);
        et.setHintTextColor(Color.parseColor("#5A608A"));
        et.setTextSize(14);
        et.setMaxLines(1);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#12142B"));
        bg.setCornerRadius(dp(10));
        et.setBackground(bg);
        et.setPadding(dp(12), dp(12), dp(12), dp(12));
        root.addView(et);
        return et;
    }

    private CheckBox toggle(String label, boolean checked) {
        CheckBox cb = new CheckBox(this);
        cb.setText(label);
        cb.setTextColor(Color.WHITE);
        cb.setTextSize(14);
        cb.setChecked(checked);
        cb.setPadding(dp(4), dp(6), 0, dp(6));
        root.addView(cb);
        return cb;
    }

    private Button button(String label, int color, int height) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextColor(Color.WHITE);
        b.setTextSize(14);
        b.setAllCaps(false);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(12));
        b.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, height);
        lp.topMargin = dp(12);
        root.addView(b, lp);
        return b;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private void saveToggles() {
        getSharedPreferences("ucbot_sms", MODE_PRIVATE).edit()
                .putBoolean("on_bkash", cbBkash.isChecked())
                .putBoolean("on_nagad", cbNagad.isChecked())
                .putBoolean("on_rocket", cbRocket.isChecked())
                .apply();
    }

    private boolean hasSmsPerms() {
        for (String perm : PERMS) if (checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) return false;
        return true;
    }

    private void requestBatteryExemption() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null && pm.isIgnoringBatteryOptimizations(getPackageName())) {
                toast("ইতিমধ্যে battery optimization বন্দ ✓");
                return;
            }
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                    .setData(Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            try { startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); }
            catch (Exception e2) { toast("Settings খুলতে ব্যর্থ: " + e2.getMessage()); }
        }
    }

    /** Live status: service heartbeat + last SMS + upload result. */
    private void refreshServiceStatus() {
        SharedPreferences p = getSharedPreferences("ucbot_sms", MODE_PRIVATE);
        boolean connected = p.getBoolean("connected", false);
        if (!connected) {
            tvService.setText("⏳ Not connected — Connect করলে background service নিজে থেকেই চালু হবে");
            return;
        }
        long now = System.currentTimeMillis();
        long ping = p.getLong("service_ping", 0);
        long smsAt = p.getLong("last_sms_at", 0);
        long upAt = p.getLong("last_upload_at", 0);
        boolean alive = ping > 0 && (now - ping) < 60000;
        StringBuilder sb = new StringBuilder();
        sb.append(alive ? "🟢 Service চলছে (heartbeat " + ((now - ping) / 1000) + "s ago)" : "🔴 Service বন্ধ বা ঘুমিয়ে আছে");
        if (smsAt > 0) sb.append("\n📥 সর্বশেষ SMS: ").append(ago(now - smsAt)).append(" — ").append(p.getString("last_sms_text", ""));
        else sb.append("\n📥 এখনো কোনো money-received SMS আসেনি");
        if (upAt > 0) sb.append("\n📤 Upload: ").append(ago(now - upAt)).append(" — ").append(p.getString("last_result", ""));
        sb.append("\n✅ পাঠানো হয়েছে: ").append(p.getInt("sent_count", 0)).append(" · ❌ ব্যর্থ: ").append(p.getInt("fail_count", 0));
        tvService.setText(sb.toString());
        if (!alive) MonitorService.start(this);
    }

    private String ago(long ms) {
        long s = Math.max(0, ms / 1000);
        if (s < 60) return s + "s ago";
        if (s < 3600) return (s / 60) + "m ago";
        return (s / 3600) + "h ago";
    }

    /** Upload one synthetic money-received SMS to prove the full path works. */
    private void sendTestSms() {
        SharedPreferences p = getSharedPreferences("ucbot_sms", MODE_PRIVATE);
        String server = p.getString("server", "");
        if (server.isEmpty() || !p.getBoolean("connected", false)) { toast("আগে Connect করুন / connect first"); return; }
        try {
            String trx = "TRXSELFTEST" + (System.currentTimeMillis() % 100000);
            org.json.JSONArray arr = new org.json.JSONArray();
            JSONObject s = new JSONObject();
            s.put("address", "bKash");
            s.put("gateway", "bkash");
            s.put("type", "Personal");
            s.put("amount", 0.01);
            s.put("trxid", trx);
            s.put("sender", "01700000000");
            s.put("sim", "");
            s.put("received_at", new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US).format(new java.util.Date()));
            s.put("body", "You have received Tk 0.01 from 01700000000. Fee Tk 0.00. Balance Tk 999.00. TxnID: " + trx + " [APP SELF-TEST]");
            s.put("note", "app-self-test");
            arr.put(s);
            JSONObject payload = new JSONObject();
            payload.put("username", p.getString("user", ""));
            payload.put("password", p.getString("pass", ""));
            payload.put("device", (android.os.Build.MODEL == null ? "android" : android.os.Build.MODEL) + " (test)");
            payload.put("sms", arr);
            Http.postJson(server.replaceAll("/+$", "") + "/api/sms/ingest", payload.toString(), (ok, status, resp) -> runOnUiThread(() -> {
                if (ok) toast("✓ Test SMS server-এ গেছে — website-এর Money SMS page এ দেখুন (পরে delete করুন)");
                else toast("✗ ব্যর্থ (" + status + ") — server URL/credentials চেক করুন");
            }));
        } catch (Exception e) {
            toast("Error: " + e.getMessage());
        }
    }

    private void connect() {
        saveToggles();
        final String server = etServer.getText().toString().trim().replaceAll("/+$", "");
        final String user = etUser.getText().toString().trim();
        final String pass = etPass.getText().toString();
        if (server.isEmpty() || user.isEmpty() || pass.isEmpty()) {
            toast("Server URL, username ও password দিন / enter all three");
            return;
        }
        tvStatus.setTextColor(Color.parseColor("#8F96C0"));
        tvStatus.setText("⏳ Connecting…");
        btnConnect.setEnabled(false);
        try {
            JSONObject body = new JSONObject();
            body.put("username", user);
            body.put("password", pass);
            Http.postJson(server + "/api/sms/auth", body.toString(), (ok, status, resp) -> runOnUiThread(() -> {
                btnConnect.setEnabled(true);
                try {
                    JSONObject j = new JSONObject(resp == null ? "{}" : resp);
                    if (ok && j.optBoolean("ok")) {
                        SharedPreferences.Editor e = getSharedPreferences("ucbot_sms", MODE_PRIVATE).edit();
                        e.putString("server", server);
                        e.putString("user", user);
                        e.putString("pass", pass);
                        e.putBoolean("connected", true);
                        JSONObject methods = j.optJSONObject("methods");
                        if (methods != null) {
                            cbBkash.setChecked(methods.optBoolean("bkash", false));
                            cbNagad.setChecked(methods.optBoolean("nagad", false));
                            cbRocket.setChecked(methods.optBoolean("rocket", false));
                        }
                        saveToggles();
                        e.apply();
                        tvStatus.setTextColor(Color.parseColor("#22D3A5"));
                        tvStatus.setText("✓ Connected — wallet switches server-এর Payment Methods অনুযায়ী সেট হয়েছে। Background service চালু হচ্ছে…");
                        btnConnect.setText("Update connection");
                        MonitorService.start(this);
                        ui.postDelayed(this::refreshServiceStatus, 2000);
                        toast("Connected ✓");
                    } else {
                        getSharedPreferences("ucbot_sms", MODE_PRIVATE).edit().putBoolean("connected", false).apply();
                        tvStatus.setTextColor(Color.parseColor("#FF6B6B"));
                        tvStatus.setText("✗ " + (j.has("error") ? j.getString("error") : "Connection failed (" + status + ")"));
                    }
                } catch (Exception ex) {
                    tvStatus.setTextColor(Color.parseColor("#FF6B6B"));
                    tvStatus.setText("✗ Bad response: " + ex.getMessage());
                }
            }));
        } catch (Exception ex) {
            btnConnect.setEnabled(true);
            toast("Error: " + ex.getMessage());
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == REQ_PERMS) {
            boolean all = true;
            for (int r : results) if (r != PackageManager.PERMISSION_GRANTED) all = false;
            tvStatus.setTextColor(Color.parseColor(all ? "#22D3A5" : "#FF6B6B"));
            if (!all) tvStatus.setText("✗ SMS permissions ছাড়া app কাজ করবে না — Settings → Permissions থেকে SMS permission দিন");
        }
    }

    /** Read recent inbox SMS and upload everything parseable (bootstrap helper). */
    private void syncInbox() {
        SharedPreferences p = getSharedPreferences("ucbot_sms", MODE_PRIVATE);
        String server = p.getString("server", "");
        if (server.isEmpty() || !p.getBoolean("connected", false)) { toast("আগে Connect করুন / connect first"); return; }
        org.json.JSONArray arr = new org.json.JSONArray();
        long since = System.currentTimeMillis() - 24L * 3600 * 1000;
        try {
            Cursor c = getContentResolver().query(
                    Uri.parse("content://sms/inbox"), null,
                    "date >= ?", new String[]{ String.valueOf(since) }, "date DESC");
            if (c != null) {
                int iAddr = c.getColumnIndex("address");
                int iBody = c.getColumnIndex("body");
                int iDate = c.getColumnIndex("date");
                while (c.moveToNext()) {
                    String address = iAddr >= 0 ? c.getString(iAddr) : "";
                    String body = iBody >= 0 ? c.getString(iBody) : "";
                    long date = iDate >= 0 ? c.getLong(iDate) : System.currentTimeMillis();
                    String gateway = Parser.detectGateway(address, body);
                    if (gateway == null || !p.getBoolean("on_" + gateway, false)) continue;
                    Parser.Result r = Parser.parse(address, body);
                    if (r == null) continue;
                    try {
                        JSONObject s = new JSONObject();
                        s.put("address", address);
                        s.put("gateway", r.gateway);
                        s.put("type", r.type);
                        s.put("amount", r.amount);
                        if (r.balance >= 0) s.put("balance", r.balance);
                        s.put("trxid", r.trxid);
                        s.put("sender", r.sender);
                        s.put("sim", "");
                        s.put("received_at", new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US).format(new java.util.Date(date)));
                        s.put("body", r.body);
                        s.put("note", "inbox-sync");
                        arr.put(s);
                    } catch (Exception ignored) {}
                }
                c.close();
            }
        } catch (Exception e) {
            toast("Inbox read failed: " + e.getMessage());
            return;
        }
        int n = arr.length();
        if (n == 0) { toast("শেষ ২৪ ঘণ্টায় কোনো money-received SMS পাওয়া যায়নি / nothing to sync"); return; }
        try {
            JSONObject payload = new JSONObject();
            payload.put("username", p.getString("user", ""));
            payload.put("password", p.getString("pass", ""));
            payload.put("device", android.os.Build.MODEL == null ? "android" : android.os.Build.MODEL);
            payload.put("sms", arr);
            final String count = String.valueOf(n);
            Http.postJson(server.replaceAll("/+$", "") + "/api/sms/ingest", payload.toString(), (ok, status, resp) -> runOnUiThread(() ->
                    toast(ok ? "✓ " + count + " টা SMS server-এ পাঠানো হয়েছে" : "✗ Upload failed (" + status + ")")));
        } catch (Exception e) {
            toast("Error: " + e.getMessage());
        }
    }
}
