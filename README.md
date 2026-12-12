<p align="center">
  <img src="wear/src/main/res/drawable/ic_launcher_foreground.xml" alt="SmartWake App Icon" width="96" height="96" />
</p>

# SmartWake

![Platform](https://img.shields.io/badge/Platform-Wear%20OS%20%7C%20Android-3DDC84?logo=android&logoColor=white)
![Language](https://img.shields.io/badge/Language-Kotlin-7F52FF?logo=kotlin&logoColor=white)
![UI](https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?logo=jetpackcompose&logoColor=white)
![Min SDK](https://img.shields.io/badge/Min%20SDK-30%20(Android%2011)-0A84FF)
![Compile SDK](https://img.shields.io/badge/Compile%20SDK-35%20(Android%2015)-00BFA5)
![License](https://img.shields.io/badge/License-MIT-F5A623)

A dual-module **Wear OS** and **Android Companion** smart wake alarm for Galaxy Watch and Android phones. SmartWake monitors live wrist motion and heart rate during a configurable pre-wake window to detect light-sleep transitions and trigger gentle, customizable haptics—while keeping a dead-watch backup alarm on your phone and leaving Samsung Health sleep tracking untouched.

## Screenshots

| Watch: Home & Time Picker | Watch: Alarm Ringing | Phone: Companion & Telemetry |
| --- | --- | --- |
| ![Watch Home](docs/screenshots/watch_home.png) | ![Watch Ringing](docs/screenshots/watch_ringing.png) | ![Phone Companion](docs/screenshots/phone_companion.png) |

## Key Features

### Wear OS App (`:wear`)

* **Light-Sleep Smart Window:** Schedules sensors to wake up `windowMinutes + 15` minutes before your target wake time, calibrates a 15-minute resting baseline, and scores 30-second epochs inside your smart window (`15m`, `30m`, or `45m`).

* **Hard Deadline Failsafe:** Guarantees you wake up at your exact target time even if light-sleep thresholds are not met early.

* **Always-On Default Behavior:** Enabled by default, stays enabled when editing wake time or settings, and automatically reschedules for the next morning upon dismissal until explicitly toggled off.

* **Customizable Vibration Intensity & Patterns:** Choose **Intensity** (`Gentle`, `Balanced`, `Strong`) and **Pattern** (`Dawn Ramp`, `Heartbeat`, `Ocean Wave`, `Crisp Tap`), with instant haptic previews and a full-screen ringing preview.

* **Last Wake Sparkline:** View actual wake time vs. target time, baseline heart rate, epoch count, and a post-calibration light-sleep confidence curve right on the watch.

* **Samsung Health Coexistence:** Only reads shared watch sensors late in the sleep cycle and never writes sleep sessions to Samsung Health or Health Connect, keeping your regular sleep score intact.

### Phone Companion App (`:mobile`)

* **Liquid Glass & Ambient Glow UI:** Displays synced watch alarm configuration, wake telemetry charts, and recent mornings using a dark obsidian backdrop with soft radial ambient glows and frosted glass cards.

* **Wear Data Layer Sync:** Pulls and listens for `/smartwake/alarm_config` and `/smartwake/session_log` updates from your paired watch.

* **Dead-Watch Failsafe:** Automatically schedules a backup phone alarm (`+1` minute after the watch's target deadline) when a watch alarm is active, cancels it automatically when `/smartwake/alarm_fired` arrives from the watch, and rings with full-screen lockscreen bypass if the watch dies overnight.

## How the Light-Sleep Classifier Works

Each 30-second epoch in `LightSleepClassifier` processes accelerometer and heart rate samples:

1. **Gravity Removal & Motion Variance:** Computes acceleration magnitude $\sqrt{x^2 + y^2 + z^2}$, tracks gravity via a low-pass filter (`0.9 * gravity + 0.1 * mag`), and measures movement variance above your calibrated resting median (`baselineMotion`).

2. **Heart Rate Delta:** Compares average heart rate in the epoch (filtered to `35`–`180` BPM) against your calibrated resting median (`baselineHrBpm`).

3. **Combined Light-Sleep Score:**

$$
\text{motionScore} = \text{clamp}\left(\frac{\text{motionDelta}}{\text{motionThreshold}},\ 0,\ 1.5\right)
$$

$$
\text{hrScore} = \text{clamp}\left(\frac{\text{hrDelta}}{\text{hrRiseThresholdBpm}},\ 0,\ 1.5\right)
$$

$$
\text{lightSleepScore} = 0.65 \cdot \text{motionScore} + 0.35 \cdot \text{hrScore}
$$

When `lightSleepScore >= 1.0` for `requiredEpochs` consecutive epochs inside the smart window, the alarm triggers with `WakeTriggerReason.LIGHT_SLEEP_DETECTED`.

## Project Structure

```text
SmartWake/
├── settings.gradle.kts
├── build.gradle.kts
├── gradle/
│   └── libs.versions.toml
├── shared/                  # Shared models & Wear Data Layer paths
│   └── src/main/java/com/smartwake/shared/
│       ├── DataLayerPaths.kt
│       └── Models.kt
├── wear/                    # Wear OS application (applicationId: com.smartwake.app)
│   └── src/main/java/com/smartwake/app/
│       ├── MainActivity.kt
│       ├── AlarmRingingActivity.kt
│       ├── SmartWakeService.kt
│       ├── AlarmScheduler.kt
│       ├── AlarmReceiver.kt
│       ├── AlarmStorage.kt
│       ├── LightSleepClassifier.kt
│       ├── HapticPatterns.kt
│       ├── DataLayerSync.kt
│       └── ui/
│           ├── ThemeAndMotion.kt
│           └── Icons.kt
└── mobile/                  # Android companion app (applicationId: com.smartwake.app)
    └── src/main/java/com/smartwake/app/
        ├── MainActivity.kt
        ├── PhoneAlarmActivity.kt
        ├── PhoneFailsafeScheduler.kt
        ├── PhoneFailsafeReceiver.kt
        ├── PhoneStorage.kt
        └── SmartWakePhoneListenerService.kt
```

## Building & Installing

1. Open the `SmartWake` project in **Android Studio** and allow Gradle sync to complete.

2. Ensure both `:wear` and `:mobile` use `applicationId = "com.smartwake.app"` and are signed with the **same signing key** so Wear Data Layer messages and data items communicate properly.

3. Install **`:wear`** onto your Galaxy Watch and **`:mobile`** onto your paired phone.

4. Grant requested permissions on each device (`BODY_SENSORS` / heart rate, notifications, exact alarms, and full-screen intents where applicable).

## Pushing to GitHub

From the `SmartWake` project root in your terminal:

```bash
git init
git add .
git commit -m "Initial commit: SmartWake Wear OS & Android companion app"
git branch -M main
git remote add origin https://github.com/<your-username>/SmartWake.git
git push -u origin main
```

## Notes & Limitations

* Wrist-based motion and heart rate estimate light-sleep transitions rather than clinical EEG sleep stages; watch strap fit and overnight movement affect sensitivity.

* The phone dead-watch failsafe requires the phone to remain powered on and able to trigger alarms/notifications.

## License & Third-Party Notices

* **Project License:** Licensed under the **MIT License** (add a `LICENSE` file in the repository root if distributing publicly).
* **Third-Party Libraries & Platform SDKs:** Built with Kotlin, Jetpack Compose, Wear Compose, AndroidX, Google Play Services Wearable (`play-services-wearable`), and `kotlinx-serialization-json`, each governed by its respective open-source or SDK license terms.