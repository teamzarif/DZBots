package com.ucbot.smsreader;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.telephony.SmsMessage;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Reads incoming money-received SMS for the wallets the user switched ON,
 * parses them (same rules as the server) and forwards them to the server.
 * Updates prefs so the app UI can show live "is it working?" stats.
 */
public class SmsReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!"android.provider.Telephony.SMS_RECEIVED".equals(intent.getAction())) return;

        final SharedPreferences p = context.getSharedPreferences("ucbot_sms", Context.MODE_PRIVATE);
        String server = p.getString("server", "");
        String user = p.getString("user", "");
        String pass = p.getString("pass", "");
        boolean connected = p.getBoolean("connected", false);
        if (!connected || server.isEmpty() || user.isEmpty() || pass.isEmpty()) return;

        Bundle bundle = intent.getExtras();
        if (bundle == null) return;
        Object[] pdus = (Object[]) bundle.get("pdus");
        if (pdus == null) return;

        JSONArray arr = new JSONArray();
        String firstSummary = null;
        for (Object pdu : pdus) {
            SmsMessage msg;
            try {
                String format = bundle.getString("format");
                msg = SmsMessage.createFromPdu((byte[]) pdu, format);
            } catch (Exception e) {
                try { msg = SmsMessage.createFromPdu((byte[]) pdu); }
                catch (Exception e2) { continue; }
            }
            String address = msg.getOriginatingAddress() == null ? "" : msg.getOriginatingAddress();
            String body = msg.getMessageBody() == null ? "" : msg.getMessageBody();
            long ts = msg.getTimestampMillis();

            String gateway = Parser.detectGateway(address, body);
            if (gateway == null) continue; // only supported providers
            boolean on = p.getBoolean("on_" + gateway, false);
            if (!on) continue; // user switched this wallet off in the app
            if (!Parser.isCreditSms(body)) continue; // only received-money SMS

            Parser.Result r = Parser.parse(address, body);
            if (r == null) continue; // unusable (no amount/trxid) — server keeps its own rules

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
                s.put("received_at", new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US).format(new java.util.Date(ts)));
                s.put("body", r.body);
                s.put("note", "auto");
                arr.put(s);
                if (firstSummary == null) {
                    firstSummary = r.gateway + " Tk" + r.amount + " " + r.trxid;
                }
            } catch (Exception ignored) {}
        }

        if (arr.length() == 0) return;
        final SharedPreferences.Editor e = p.edit();
        e.putLong("last_sms_at", System.currentTimeMillis());
        e.putString("last_sms_text", firstSummary == null ? "" : firstSummary);
        e.apply();

        try {
            JSONObject payload = new JSONObject();
            payload.put("username", user);
            payload.put("password", pass);
            payload.put("device", android.os.Build.MODEL == null ? "android" : android.os.Build.MODEL);
            payload.put("sms", arr);
            Http.postJson(server.replaceAll("/+$", "") + "/api/sms/ingest", payload.toString(), (ok, status, resp) -> {
                android.util.Log.d("UCBOT", "ingest → " + status + " " + resp);
                SharedPreferences.Editor ed = p.edit();
                ed.putLong("last_upload_at", System.currentTimeMillis());
                ed.putString("last_result", ok ? "OK" : ("FAILED (" + status + ")"));
                if (ok) ed.putInt("sent_count", p.getInt("sent_count", 0) + 1);
                else ed.putInt("fail_count", p.getInt("fail_count", 0) + 1);
                ed.apply();
                if (!ok) Toast.makeText(context, "UCBOT: SMS upload failed (" + status + ")", Toast.LENGTH_SHORT).show();
            });
        } catch (Exception ex) {
            android.util.Log.e("UCBOT", "payload build failed: " + ex);
        }
    }
}
