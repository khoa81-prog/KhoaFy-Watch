# Privacy Policy — KhoaFy Watch

**Last updated:** December 1, 2026

KhoaFy Watch is a self-hosted Subsonic / OpenSubsonic / Navidrome music streaming client for smartwatches.

## 1. Data Collection & Storage
- **No developer data collection:** KhoaFy Watch does **not** collect, track, sell, or share any personal data with the developer or third-party analytics/advertising networks.
- **User-configured server credentials:** Your self-hosted server URL, username, and password are stored locally on your watch (`SharedPreferences`) solely to authenticate with your own music server.
- **Local audio cache:** Downloaded and cached tracks are stored locally inside the app's private storage on your watch and can be cleared anytime in **Settings**.

## 2. Permissions Used
- **Internet & Network State (`INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`):** Used exclusively to connect to your user-configured music server and to run the optional local Wi-Fi QR pairing page during initial login.
- **Microphone (`RECORD_AUDIO`):** Used only when you explicitly tap the Voice Search button to pass spoken track/artist names to the system speech recognizer. Audio is not recorded or stored by KhoaFy Watch.
- **Foreground Media Playback & Notifications (`FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `POST_NOTIFICATIONS`, `WAKE_LOCK`):** Required to keep music playing smoothly in the background with Bluetooth headphones and lock-screen media controls.

## 3. Contact
For privacy questions or support, please open an issue at: https://github.com/khoa81-prog/KhoaFy-Watch
