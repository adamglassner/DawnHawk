# DawnHawk

<img src="desktop/icons/dawnhawk.png" width="96" alt="DawnHawk icon: a lark singing in front of the rising sun">

An alarm clock for Android, Windows, macOS (Apple Silicon) and Linux. (DawnHawk used to be called Larksong, and before that Daybreak. Coming from Larksong, DawnHawk updates in place and keeps your alarms and settings. Coming from Daybreak, back up your alarms in the old app under Settings → Backup, then restore them in DawnHawk.)

- **Clock**: analog and digital time with seconds, live weather (GPS and saved cities), and world clocks
- **Alarms**: repeat days, labels, custom sounds (any audio file on your phone), gradually increasing volume, vibration, snooze
- **Dismiss early**: up before your alarm? Dismiss its next ring from the alarm list, the "Upcoming alarm" notification (Android), or the tray or menu bar icon (Windows, macOS, Linux)
- **Wake-up extras** (each optional, per alarm, and free): **Brain Boosters** to solve before Dismiss works (Quick math, Word untangle, Light-up recall, Copy the code, Catch the dots; Shake it and Lights on on Android), a **snooze limit**, a **Still up? check** a few minutes after you dismiss, a **wake streak** with milestones, and an **alarm lock** so it can't be turned off or dismissed early in the hours before it rings
- **Wake to the radio**: any station as an alarm sound (falls back to the alarm tone if the station can't play)
- **Sleep sounds** on the Clock page in every style: rain, ocean, fan, crickets, fireplace, white/pink/brown noise, with a timer that fades out
- **Styles**: DawnHawk, Dawn and Dusk (sky backgrounds), Stock, Modern, Colors, Retro, Radio (with a world radio tuner), Terminal and Classic, each in light and dark
- **Stopwatch** with laps, and a **Timer** with its own sound
- **Bedtime reminder** with an optional matching wake-up alarm
- Four styles (Stock, Colors, Retro, Clock radio), each in dark and light

## Getting the APK

Every push to `main` builds the app on GitHub Actions. Open the **Actions** tab, pick the latest run, and download **DawnHawk-apk** under Artifacts.

## Windows

The `desktop/` folder holds DawnHawk for Windows. Every change there builds an installer; get **DawnHawk-Setup.exe** from the **Releases** page (the "DawnHawk for Windows" release). It runs in the system tray so alarms ring while the window is closed, and can start with Windows (Settings → Windows).

To build it yourself on Windows with JDK 17: `gradle -p desktop packageExe`.

## macOS (Apple Silicon)

Every change to `desktop/` also builds a Mac app for Apple Silicon (M1 and newer). Get **DawnHawk-x.y.z-arm64.dmg** from the **Releases** page ("DawnHawk for macOS"), open it and drag DawnHawk into Applications. It keeps running in the menu bar so alarms ring while the window is closed, and can start when you sign in (Settings → macOS).

The app isn't notarized by Apple yet, so the first time you open it macOS asks first: open **System Settings → Privacy & Security** and click **Open Anyway** next to DawnHawk (on older macOS, right-click it in Applications and choose **Open**). That's only needed once.

## Linux

Every change to `desktop/` also builds Linux packages. Get them from the **Releases** page ("DawnHawk for Linux"):

- Ubuntu, Debian, Mint, Pop!_OS: `sudo apt install ./dawnhawk_<version>_amd64.deb`
- Fedora, RHEL, openSUSE: `sudo dnf install ./dawnhawk-<version>.x86_64.rpm`

DawnHawk appears in your app menu under Utilities.

## Building locally

Requires JDK 17 and the Android SDK (API 35):

```
gradle assembleDebug
```

The APK lands in `app/build/outputs/apk/debug/`.

Weather data from [Open-Meteo](https://open-meteo.com). Fonts: Figtree, Fredoka, Bebas Neue, Space Mono and Archivo Narrow (SIL Open Font License).

## Credits

Created by Adam Glassner · The Glassnerds

Default alarm sound: "Alarm Clock" by freesound_community, from Pixabay (Pixabay Content License).
