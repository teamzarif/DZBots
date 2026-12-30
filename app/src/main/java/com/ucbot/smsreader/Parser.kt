package com.ucbot.smsreader

import java.util.HashMap
import java.util.regex.Pattern

object Parser {
    private val BANGLA_DIGITS = HashMap<String, String>().apply {
        val bn = "০১২৩৪৫৬৭৮৯"
        for (i in 0..9) {
            put(bn[i].toString(), i.toString())
        }
    }

    fun toAsciiDigits(text: String?): String {
        if (text == null) return ""
        val sb = StringBuilder(text.length)
        for (c in text.toCharArray()) {
            val rep = BANGLA_DIGITS[c.toString()]
            sb.append(rep ?: c)
        }
        return sb.toString()
    }

    private fun num(s: String): Double {
        return try {
            s.replace(",", "").toDouble()
        } catch (e: Exception) {
            -1.0
        }
    }

    fun detectGateway(address: String?, body: String?): String? {
        val a = toAsciiDigits(address).lowercase()
        val b = toAsciiDigits(body).lowercase()
        if (a.contains("bkash") || a.contains("b-kash") || a.contains("বিকাশ") || b.contains("bkash") || b.contains("বিকাশ")) return "bkash"
        if (a.contains("nagad") || a.contains("নগদ") || b.contains("nagad") || b.contains("নগদ")) return "nagad"
        if (a.contains("rocket") || a.contains("rkt") || a.contains("রকেট") || b.contains("rocket") || b.contains("রকেট")) return "rocket"
        return null
    }

    fun isCreditSms(body: String?): Boolean {
        val b = toAsciiDigits(body)
        val lower = b.lowercase()
        val credit = lower.contains("you have received") ||
                lower.matches(Regex("(?i).*money\\s*receiv.*")) ||
                lower.contains("payment receiv") ||
                b.contains("money received successfully") ||
                b.contains("পেয়েছেন") ||
                b.contains("গ্রহণ করেছেন") ||
                b.contains("গ্রহণ করেছে")
        if (!credit) return false
        val debit = lower.matches(Regex("(?i).*cash\\s*out.*")) ||
                lower.contains("you have sent") ||
                lower.contains("you have transferred") ||
                lower.matches(Regex("(?i).*send money.*")) ||
                lower.matches(Regex("(?i).*withdraw.*")) ||
                b.contains("ক্যাশ আউট") ||
                b.contains("প্রেরণ করেছেন")
        return !debit
    }

    fun extractTrxId(body: String?): String {
        val b = toAsciiDigits(body)
        val p = Pattern.compile("(?:Txn\\s*ID|Txn\\s*Id|Trx\\s*ID|Trx\\s*Id|Transaction\\s*ID|লেনদেন\\s*আইডি)\\s*[:：\\-]?\\s*([A-Za-z0-9]{6,20})", Pattern.CASE_INSENSITIVE)
        val m = p.matcher(b)
        return if (m.find()) m.group(1)?.uppercase() ?: "" else ""
    }

    fun extractAmount(body: String?): Double {
        val b = toAsciiDigits(body)
        val m = Pattern.compile("(?:Tk|Taka|৳)\\.?\\s*([\\d,]+(?:\\.\\d{1,2})?)|([\\d,]+(?:\\.\\d{1,2})?)\\s*(?:টাকা|Taka)").matcher(b)
        var amount = -1.0
        val balWord = maxOf(b.lowercase().indexOf("balance"), b.indexOf("ব্যালেন্স"))
        while (m.find()) {
            val v = num(m.group(1) ?: m.group(2) ?: "")
            if (v < 0) continue
            if (balWord >= 0 && m.start() > balWord) {
                // balance
            } else if (amount < 0) {
                amount = v
            }
        }
        return amount
    }

    fun extractBalance(body: String?): Double {
        val b = toAsciiDigits(body)
        val balWord = maxOf(b.lowercase().indexOf("balance"), b.indexOf("ব্যালেন্স"))
        if (balWord < 0) return -1.0
        val m = Pattern.compile("(?:Tk|Taka|৳)\\.?\\s*([\\d,]+(?:\\.\\d{1,2})?)").matcher(b.substring(balWord))
        return if (m.find()) num(m.group(1) ?: "") else -1.0
    }

    fun extractSender(body: String?): String {
        val b = toAsciiDigits(body)
        var m = Pattern.compile("from\\s*\\+?(\\d{10,14})", Pattern.CASE_INSENSITIVE).matcher(b)
        if (!m.find()) {
            m = Pattern.compile("(\\d{10,14})\\s*নম্বর\\s*থেকে").matcher(b)
            if (!m.find()) {
                m = Pattern.compile("(\\d{10,14})\\s*থেকে").matcher(b)
                if (!m.find()) return ""
            }
        }
        var digits = m.group(1) ?: return ""
        if (digits.startsWith("880")) digits = digits.substring(3)
        else if (digits.startsWith("88") && digits.length >= 13) digits = digits.substring(2)
        if (digits.matches(Regex("1\\d{9}"))) digits = "0$digits"
        return digits
    }

    class Result {
        var gateway: String? = null
        var type: String? = null
        var trxid: String? = null
        var sender: String? = null
        var body: String? = null
        var amount: Double = 0.0
        var balance: Double = -1.0
    }

    fun parse(address: String?, body: String?): Result? {
        if (body.isNullOrBlank()) return null
        val gateway = detectGateway(address, body) ?: return null
        if (!isCreditSms(body)) return null
        val amount = extractAmount(body)
        val trxid = extractTrxId(body)
        if (amount <= 0 || trxid.isEmpty()) return null
        val r = Result()
        r.gateway = gateway
        val lower = toAsciiDigits(body).lowercase()
        r.type = if (lower.contains("payment receiv")) "Payment" else "Personal"
        r.amount = amount
        r.balance = extractBalance(body)
        r.trxid = trxid
        r.sender = extractSender(body)
        r.body = body.trim()
        return r
    }
}
