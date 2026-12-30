package com.ucbot.smsreader;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Money-received SMS parser (bKash / Nagad / Rocket — personal accounts).
 * Mirrors the server-side parser in bot/smsparse.js so the app only uploads
 * usable credit SMS. English + Bangla bodies, Bangla numerals normalized.
 */
public final class Parser {

    private static final Map<String, String> BANGLA_DIGITS = new HashMap<>();
    static {
        String bn = "০১২৩৪৫৬৭৮৯";
        for (int i = 0; i < 10; i++) BANGLA_DIGITS.put(String.valueOf(bn.charAt(i)), String.valueOf(i));
    }

    private Parser() {}

    public static String toAsciiDigits(String text) {
        if (text == null) return "";
        StringBuilder sb = new StringBuilder(text.length());
        for (char c : text.toCharArray()) {
            String rep = BANGLA_DIGITS.get(String.valueOf(c));
            sb.append(rep != null ? rep : c);
        }
        return sb.toString();
    }

    private static double num(String s) {
        try { return Double.parseDouble(s.replace(",", "")); }
        catch (Exception e) { return -1; }
    }

    public static String detectGateway(String address, String body) {
        String a = toAsciiDigits(address == null ? "" : address).toLowerCase();
        String b = toAsciiDigits(body == null ? "" : body).toLowerCase();
        if (a.contains("bkash") || a.contains("b-kash") || a.contains("বিকাশ") || b.contains("bkash") || b.contains("বিকাশ")) return "bkash";
        if (a.contains("nagad") || a.contains("নগদ") || b.contains("nagad") || b.contains("নগদ")) return "nagad";
        if (a.contains("rocket") || a.contains("rkt") || a.contains("রকেট") || b.contains("rocket") || b.contains("রকেট")) return "rocket";
        return null;
    }

    public static boolean isCreditSms(String body) {
        String b = toAsciiDigits(body == null ? "" : body);
        boolean credit =
                b.toLowerCase().contains("you have received")
                || b.matches("(?i).*money\\s*receiv.*")
                || b.toLowerCase().contains("payment receiv")
                || b.contains("money received successfully")
                || b.contains("পেয়েছেন")
                || b.contains("গ্রহণ করেছেন")
                || b.contains("গ্রহণ করেছে");
        if (!credit) return false;
        boolean debit =
                b.toLowerCase().matches("(?i).*cash\\s*out.*")
                || b.toLowerCase().contains("you have sent")
                || b.toLowerCase().contains("you have transferred")
                || b.toLowerCase().matches("(?i).*send money.*")
                || b.toLowerCase().matches("(?i).*withdraw.*")
                || b.contains("ক্যাশ আউট")
                || b.contains("প্রেরণ করেছেন");
        return !debit;
    }

    public static String extractTrxId(String body) {
        String b = toAsciiDigits(body == null ? "" : body);
        Pattern p = Pattern.compile("(?:Txn\\s*ID|Txn\\s*Id|Trx\\s*ID|Trx\\s*Id|Transaction\\s*ID|লেনদেন\\s*আইডি)\\s*[:：\\-]?\\s*([A-Za-z0-9]{6,20})", Pattern.CASE_INSENSITIVE);
        Matcher m = p.matcher(b);
        if (m.find()) return m.group(1).toUpperCase();
        return "";
    }

    public static double extractAmount(String body) {
        String b = toAsciiDigits(body == null ? "" : body);
        Matcher m = Pattern.compile("(?:Tk|Taka|৳)\\.?\\s*([\\d,]+(?:\\.\\d{1,2})?)|([\\d,]+(?:\\.\\d{1,2})?)\\s*(?:টাকা|Taka)").matcher(b);
        double amount = -1, balance = -1;
        int balWord = Math.max(b.toLowerCase().indexOf("balance"), b.indexOf("ব্যালেন্স"));
        while (m.find()) {
            double v = num(m.group(1) != null ? m.group(1) : m.group(2));
            if (v < 0) continue;
            if (balWord >= 0 && m.start() > balWord) { if (balance < 0) balance = v; }
            else if (amount < 0) amount = v;
        }
        return amount;
    }

    public static double extractBalance(String body) {
        String b = toAsciiDigits(body == null ? "" : body);
        int balWord = Math.max(b.toLowerCase().indexOf("balance"), b.indexOf("ব্যালেন্স"));
        if (balWord < 0) return -1;
        Matcher m = Pattern.compile("(?:Tk|Taka|৳)\\.?\\s*([\\d,]+(?:\\.\\d{1,2})?)").matcher(b.substring(balWord));
        if (m.find()) return num(m.group(1));
        return -1;
    }

    public static String extractSender(String body) {
        String b = toAsciiDigits(body == null ? "" : body);
        Matcher m = Pattern.compile("from\\s*\\+?(\\d{10,14})", Pattern.CASE_INSENSITIVE).matcher(b);
        if (!m.find()) {
            m = Pattern.compile("(\\d{10,14})\\s*নম্বর\\s*থেকে").matcher(b);
            if (!m.find()) {
                m = Pattern.compile("(\\d{10,14})\\s*থেকে").matcher(b);
                if (!m.find()) return "";
            }
        }
        String digits = m.group(1);
        if (digits.startsWith("880")) digits = digits.substring(3);
        else if (digits.startsWith("88") && digits.length() >= 13) digits = digits.substring(2);
        if (digits.matches("1\\d{9}")) digits = "0" + digits;
        return digits;
    }

    public static class Result {
        public String gateway, type, trxid, sender, body;
        public double amount, balance = -1;
    }

    /** Returns a parsed credit SMS or null when the SMS is not usable. */
    public static Result parse(String address, String body) {
        if (body == null || body.trim().isEmpty()) return null;
        String gateway = detectGateway(address, body);
        if (gateway == null) return null;
        if (!isCreditSms(body)) return null;
        double amount = extractAmount(body);
        String trxid = extractTrxId(body);
        if (amount <= 0 || trxid.isEmpty()) return null;
        Result r = new Result();
        r.gateway = gateway;
        String lower = toAsciiDigits(body).toLowerCase();
        r.type = lower.contains("payment receiv") ? "Payment" : "Personal";
        r.amount = amount;
        r.balance = extractBalance(body);
        r.trxid = trxid;
        r.sender = extractSender(body);
        r.body = body.trim();
        return r;
    }
}
