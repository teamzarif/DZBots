package com.ucbot.smsreader

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.telephony.SmsMessage
import android.util.Log
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if ("android.provider.Telephony.SMS_RECEIVED" != intent.action) return

        val p = context.getSharedPreferences("ucbot_sms", Context.MODE_PRIVATE)
        val server = p.getString("server", "") ?: ""
        val user = p.getString("user", "") ?: ""
        val pass = p.getString("pass", "") ?: ""
        val connected = p.getBoolean("connected", false)
        if (!connected || server.isEmpty() || user.isEmpty() || pass.isEmpty()) return

        val bundle = intent.extras ?: return
        val pdus = bundle.get("pdus") as? Array<*> ?: return

        val arr = JSONArray()
        var firstSummary: String? = null

        for (pduObj in pdus) {
            val msg: SmsMessage? = try {
                val format = bundle.getString("format")
                SmsMessage.createFromPdu(pduObj as ByteArray, format)
            } catch (e: Exception) {
                try {
                    SmsMessage.createFromPdu(pduObj as ByteArray)
                } catch (e2: Exception) {
                    continue
                }
            }
            if (msg == null) continue
            val address = msg.originatingAddress ?: ""
            val body = msg.messageBody ?: ""
            val ts = msg.timestampMillis

            val gateway = Parser.detectGateway(address, body) ?: continue
            val on = p.getBoolean("on_$gateway", false)
            if (!on) continue
            if (!Parser.isCreditSms(body)) continue

            val r = Parser.parse(address, body) ?: continue

            try {
                val s = JSONObject().apply {
                    put("address", address)
                    put("gateway", r.gateway)
                    put("type", r.type)
                    put("amount", r.amount)
                    if (r.balance >= 0) put("balance", r.balance)
                    put("trxid", r.trxid)
                    put("sender", r.sender)
                    put("sim", "")
                    put("received_at", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).format(Date(ts)))
                    put("body", r.body)
                    put("note", "auto")
                }
                arr.put(s)
                if (firstSummary == null) {
                    firstSummary = "${r.gateway} Tk${r.amount} ${r.trxid}"
                }
            } catch (ignored: Exception) {}
        }

        if (arr.length() == 0) return
        p.edit().apply {
            putLong("last_sms_at", System.currentTimeMillis())
            putString("last_sms_text", firstSummary ?: "")
            apply()
        }

        try {
            val payload = JSONObject().apply {
                put("username", user)
                put("password", pass)
                put("device", android.os.Build.MODEL?.let { "$it (android)" } ?: "android")
                put("sms", arr)
            }
            Http.postJson(server.replace(Regex("/+$"), "") + "/api/sms/ingest", payload.toString(), object : Http.Callback {
                override fun onResult(ok: Boolean, status: Int, body: String) {
                    Log.d("UCBOT", "ingest → $status $body")
                    val ed = p.edit()
                    ed.putLong("last_upload_at", System.currentTimeMillis())
                    ed.putString("last_result", if (ok) "OK" else "FAILED ($status)")
                    if (ok) ed.putInt("sent_count", p.getInt("sent_count", 0) + 1)
                    else ed.putInt("fail_count", p.getInt("fail_count", 0) + 1)
                    ed.apply()
                    if (!ok) {
                        Handler(Looper.getMainLooper()).post {
                            Toast.makeText(context, "UCBOT: SMS upload failed ($status)", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            })
        } catch (ex: Exception) {
            Log.e("UCBOT", "payload build failed: $ex")
        }
    }
}
