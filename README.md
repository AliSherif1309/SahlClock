<div align="center">
  <img src="docs/banner.svg" alt="Sahl Clock · ساعة سهل" width="100%"/><br/><br/>
  <a href="https://github.com/AliSherif1309/SahlClock/releases/latest"><img src="https://img.shields.io/github/v/release/AliSherif1309/SahlClock?label=Download%20APK&color=0B5D4B&style=for-the-badge" alt="Download APK"/></a>
  <img src="https://img.shields.io/badge/Language-Arabic%20%26%20English-D4AF37?style=for-the-badge" alt="Arabic & English"/>
  <img src="https://img.shields.io/badge/Privacy-Ad--Free%20%26%20Offline-073D32?style=for-the-badge" alt="Ad-Free & Offline"/>
</div>

## Highlights

| Feature | What it gives you |
|---|---|
| **Alarms & Gentle Wake** | Exact `AlarmManager.setAlarmClock` alarms with weekday repeats, custom labels, gentle fade-in volume, vibration, snooze (5/10/15m), boot/time-change rescheduling, full-screen lockscreen ringing UI, and emerald/gold `SahlNotif` alerts. |
| **Smart Fajr Alarms (Optional SahlAdhan Link)** | Reads `content://com.sahl.adhan.union/prayer_state` and `/prayers` (`com.sahl.permission.UNION_READ`) with graceful standalone fallback for 1-tap Before Fajr (-30m / -15m) and At Fajr alarms. |
| **World Clock** | Live analog & digital local clock plus addable offline world cities with day/night indicators and timezone offsets. |
| **Multi-Timer** | Quick presets (1m, 5m, 10m, 15m, 30m), custom H:M:S picker, multiple concurrent timers, and ongoing `SahlNotif` countdown with Pause, Reset, and +1m actions. |
| **Stopwatch & Laps** | Crisp millisecond display with lap splits highlighting Fastest and Slowest laps plus an ongoing background `SahlNotif` indicator. |
| **Home Screen Widget** | Dark emerald and Sahl gold analog + digital clock widget with next-alarm status. |
| **Emerald & Gold Craft** | 100% pure platform Kotlin + Java 17 + Android Views with zero third-party runtime dependencies, offline **Thmanyah Sans**, full Arabic RTL parity, and Numeral Style (`١٢٣` / `123`). |

## Install

1. Tap **[Download APK](https://github.com/AliSherif1309/SahlClock/releases/latest)** above.
2. Open the downloaded `SahlClock-v*.apk` on your Android phone to install.
3. Verify integrity against `SHA256SUMS.txt` attached to each release.

## Build & Test

Requires JDK 17 and Android SDK 35:

```bash
./gradlew testDebugUnitTest assembleDebug assembleRelease
```

## The Sahl Apps Family · عائلة تطبيقات سهل

A calm, ad-free, bilingual (**Arabic & English**) suite of everyday Android apps crafted in **Emerald & Gold**:

[Sahl Theme](https://github.com/AliSherif1309/SahlHome) · [Sahl Adhan](https://github.com/AliSherif1309/SahlAdhan) · [Sahl Qibla](https://github.com/AliSherif1309/SahlQibla) · [Sahl Tasks](https://github.com/AliSherif1309/SahlTasks) · [Sahl Phone](https://github.com/AliSherif1309/SahlPhone) · [Sahl Contacts](https://github.com/AliSherif1309/SahlContacts) · [Sahl Messages](https://github.com/AliSherif1309/SahlMessages) · [Sahl Camera](https://github.com/AliSherif1309/SahlCamera) · [Sahl Gallery](https://github.com/AliSherif1309/SahlGallery) · [Sahl Files](https://github.com/AliSherif1309/SahlFiles) · [Sahl PDF](https://github.com/AliSherif1309/SahlPDF) · [Sahl Tools](https://github.com/AliSherif1309/SahlTools) · [Sahl Sync](https://github.com/AliSherif1309/SahlSync) · [Sahl TV](https://github.com/AliSherif1309/SahlTV-Launcher)
