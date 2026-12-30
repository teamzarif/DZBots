package com.ucbot.smsreader

import android.util.Log
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors

object Http {
    private val EXEC = Executors.newSingleThreadExecutor()

    interface Callback {
        fun onResult(ok: Boolean, status: Int, body: String)
    }

    fun postJson(urlStr: String, json: String, cb: Callback?) {
        EXEC.execute {
            try {
                val url = URL(urlStr)
                val c = url.openConnection() as HttpURLConnection
                c.requestMethod = "POST"
                c.connectTimeout = 15000
                c.readTimeout = 20000
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                val out = json.toByteArray(StandardCharsets.UTF_8)
                c.setFixedLengthStreamingMode(out.size)
                c.outputStream.use { os -> os.write(out) }
                val status = c.responseCode
                val sb = StringBuilder()
                val inputStream = if (status < 400) c.inputStream else c.errorStream
                BufferedReader(InputStreamReader(inputStream, StandardCharsets.UTF_8)).use { br ->
                    var line: String?
                    while (br.readLine().also { line = it } != null) {
                        sb.append(line)
                    }
                }
                val body = sb.toString()
                val ok = status in 200..299 && body.contains("\"ok\":true")
                Log.d("UCBOT", "POST $urlStr → $status $body")
                cb?.onResult(ok, status, body)
            } catch (e: Exception) {
                Log.e("UCBOT", "POST failed: $e")
                cb?.onResult(false, -1, e.toString())
            }
        }
    }
}
