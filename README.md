# UCBOT SMS Reader — Android App (Kotlin & Jetpack Compose)

Rewritten and modernized version of the UCBOT SMS Reader payment gateway forwarder app (bKash / Nagad / Rocket money-received SMS reader).

## Features
- **Modern Jetpack Compose UI**: Clean, minimal, premium dark Material 3 design.
- **Server Connection**: Configure Server URL, Admin Username, and Password with live authentication against `/api/sms/auth`.
- **Wallet Gateway Toggles**: Enable/disable bKash, Nagad, and Rocket personal money monitoring.
- **Background Foreground Service (`MonitorService`)**: Keeps app alive and displays a persistent live telemetry status notification in the notification shade (updated every 15s).
- **Automatic SMS Forwarding (`SmsReceiver`)**: Listens for incoming money SMS from enabled gateways, parses amount, balance, transaction ID, and sender, and uploads to `/api/sms/ingest`.
- **Utilities**: Sync recent inbox SMS (last 24h), send test SMS to server, request battery optimization exemption, and boot auto-restart.
