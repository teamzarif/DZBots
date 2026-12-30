# UCBOT SMS Reader — Android App Project

Personal payment gateway-র জন্য SMS reader app (v1.2) — bKash / Nagad / Rocket থেকে
money-received SMS পড়ে server-এ পাঠায়।

## ফাইল

| ফাইল | কাজ |
|---|---|
| `AndroidManifest.xml` | App manifest (v1.2, minSdk 21, targetSdk 30) |
| `src/com/ucbot/smsreader/MainActivity.java` | Login UI (Server URL + username + password), wallet toggles, live status panel, test/battery/sync buttons |
| `src/com/ucbot/smsreader/MonitorService.java` | Foreground service — **permanent status notification** (১৫ সেকেন্ডে আপডেট: wallets ✓/✗, শেষ SMS, upload result), kill হলে auto-restart (START_STICKY + AlarmManager) |
| `src/com/ucbot/smsreader/SmsReceiver.java` | Incoming SMS receiver — শুধু ON করা provider-এর money-received SMS parse করে server-এ পাঠায় |
| `src/com/ucbot/smsreader/BootReceiver.java` | ফোন restart / app update-এর পরে service auto-start |
| `src/com/ucbot/smsreader/Parser.java` | SMS parser (English + Bangla, বাংলা সংখ্যা সহ) — server-এর `bot/smsparse.js` এর মতোই |
| `src/com/ucbot/smsreader/Http.java` | Minimal JSON POST helper |
| `res/` | Launcher icon, status-bar icon, app name |
| `debug.keystore` | Signing key (pass: `android`, alias: `androiddebugkey`) |
| `ucbot-sms-reader.apk` | Pre-built signed APK (v1.2) — সরাসরি install করা যায় |

## APK আবার build করতে

দরকার: **Android SDK** (build-tools 34 + platform android-34) + **JDK 21** (javac সহ)।

```bash
# env সেট করুন (নিজের path অনুযায়ী):
export ANDROID_BUILD_TOOLS=$ANDROID_HOME/build-tools/34.0.0
export ANDROID_PLATFORM_JAR=$ANDROID_HOME/platforms/android-34/android.jar
export JAVA_HOME=/path/to/jdk-21          # javac থাকতে হবে

bash scripts/build-apk.sh                 # মূল প্রজেক্টের scripts/ ফোল্ডারে আছে
# অথবা এই ফোল্ডারের ভেতর থেকে:
cd android-app && bash ../scripts/build-apk.sh
```

Output: `android-app/ucbot-sms-reader.apk`

## Server connection

- **Server URL**: আপনার admin panel-এর https URL (যেমন `https://ucbot-admin-nibz.zai-ai.site`)
- **Username / Password**: admin panel login credentials
- App → Connect করলে server-এর Payment Methods অনুযায়ী wallet switch সেট হয় এবং
  background service চালু হয় → notification shade-এ **"🟢 UCBOT SMS Reader — background এ চলছে"**
  permanent status notification থাকবে (১৫ সেকেন্ড পরপর আপডেট)।

## Server endpoints (এই app যেগুলো ব্যবহার করে)

- `POST /api/sms/auth` — login + enabled methods map
- `POST /api/sms/ingest` — SMS array upload (username/password প্রতি request-এ)

## গুরুত্বপূর্ণ নোট

- শুধু **Personal** number ব্যবহার করুন (bKash/Nagad/Rocket personal)
- Battery optimization **বন্দ** করুন; Xiaomi/MIUI হলে **Autostart ON** করুন
- targetSdk 30 ইচ্ছাকৃত — আধুনিক ফোনেও background reliability বাড়াতে
  (Play Store-এ publish করলে targetSdk বাড়াতে হবে)
- Build note: build-tools 34.0.0-এর d8, JDK 21 javac দিয়ে compile করা **anonymous
  class** dex করতে পারে না (internal NPE) — তাই source-এ anonymous class ব্যবহার
  করবেন না, lambda বা static nested class ব্যবহার করুন
