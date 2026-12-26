# DebugGuard

DebugGuard is an Android app for developers whose bank or government app refuses to open while USB or Wi-Fi debugging is on. It turns debugging off when the sensitive app opens and turns it back on when you leave.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/img/app-dark.png">
  <img src="docs/img/app-light.png" width="270" alt="DebugGuard main screen with the state of developer mode, USB and Wi-Fi debugging and animation scales, and the buttons to apply the safe profile, pause and restore">
</picture>

<sub>Screen from version 1.1.0. The app is in Portuguese.</sub>

- **Runs by itself on Samsung.** A One UI routine fires when the app opens, and ADB comes back after you leave.
- **You choose the apps.** Gov.br, CAIXA, FGTS and Nubank are selected by default.
- **Developer options stay hidden.** The rest of the time, debugging works with the developer options flag off.
- **Animations stay at 0.5×.** Android resets them when you turn developer options off, and DebugGuard writes them back.
- **Manual on other phones.** The app and its notification have a button to restore debugging.

> [!WARNING]
> The app needs `WRITE_SECURE_SETTINGS`, a broad permission that only ADB can grant. The automatic flow was tested only on a Galaxy S25 with One UI. Pausing also drops your own Wi-Fi `adb` connection, so restore from the phone.

## Install

You need Android 10 or newer and a computer with `adb` for the first setup. Download the APK from the [latest release](https://github.com/pedrosatin/android-debug-guard/releases/latest), then run:

```bash
adb install -r debugguard-*.apk
adb shell pm grant --user 0 dev.satin.debugguard android.permission.WRITE_SECURE_SETTINGS
adb shell pm grant --user 0 dev.satin.debugguard android.permission.POST_NOTIFICATIONS
adb shell appops set --user 0 dev.satin.debugguard GET_USAGE_STATS allow
```

Skip the `POST_NOTIFICATIONS` line on Android 12 or older, where that permission does not exist. The last command gives usage access, which is how DebugGuard knows you left the sensitive app. Open DebugGuard once so its service starts.

## Use

**Samsung One UI**

1. Open **Modes and Routines** → **Routines** → **+**.
2. In **If**, choose **App opened** and pick the sensitive apps.
3. In **Then**, choose **Apps** → **Open an app or do an app action** → **DebugGuard** → **Perfil seguro**.
4. In DebugGuard, open **Apps protegidos** → **Selecionar apps** and select the same apps.

**Other Android phones**

Tap **Pausar ADB** before you open the sensitive app and **Restaurar pausa** when you finish. With usage access granted, debugging also comes back on its own.

## Details

<details>
<summary>What each button changes</summary>

| Button | Effect |
| --- | --- |
| **Aplicar perfil seguro** (apply safe profile) | `development_settings_enabled=0`, `adb_enabled=1`, `adb_wifi_enabled=1`, animations at `0.5×` |
| **Pausar ADB** (pause debugging) | Turns off the developer options flag, USB ADB and Wi-Fi ADB, and saves the previous values |
| **Restaurar pausa** (restore) | Writes back the three values the pause saved |

The **Perfil seguro** shortcut, used by the routine, pauses ADB. Some apps check more than the developer options flag and work only with ADB off. The shortcut takes the focus and cancels the app's biometric prompt, so DebugGuard opens that app again right after.

If the routine fires for an app that is not selected in DebugGuard, it returns to the app without pausing debugging.

</details>

<details>
<summary>Known limits</summary>

- The routine fires only after the sensitive app has opened. CAIXA checks ADB at startup, so if ADB was still on, it shows its warning and closes itself. DebugGuard reopens it about 5 s later with ADB already off.
- ADB comes back once another app is in front and the sensitive app's screen has stopped, or after 60 s for an overlay that never stops it. If it misses the exit, use **Restaurar** in the notification.
- Other devices may behave differently when the app is reopened and when DebugGuard detects which app is in front.

</details>

<details>
<summary>Control it with adb, Tasker or MacroDroid</summary>

```bash
# Pause debugging
adb shell am start -a dev.satin.debugguard.action.APPLY_SAFE_PROFILE \
  -n dev.satin.debugguard/.ApplySafeProfileActivity

# Restore the saved ADB values
adb shell am start -a dev.satin.debugguard.action.RESTORE \
  -n dev.satin.debugguard/.ApplySafeProfileActivity

# The same actions through deep links
adb shell am start -a android.intent.action.VIEW -d debugguard://safe-profile
adb shell am start -a android.intent.action.VIEW -d debugguard://restore
```

`ApplySafeProfileActivity` is exported but accepts only Samsung Routines, `com.android.shell`, `com.android.systemui` and DebugGuard itself. To use Tasker or MacroDroid, add the package to `ALLOWED` in [`ApplySafeProfileActivity.java`](app/src/main/java/dev/satin/debugguard/ApplySafeProfileActivity.java) and rebuild.

</details>

<details>
<summary>Check the current values and read the logs</summary>

```bash
adb shell settings get global development_settings_enabled
adb shell settings get global adb_enabled
adb shell settings get global adb_wifi_enabled
adb shell settings get global animator_duration_scale
```

After **Aplicar perfil seguro**, expect `0`, `1`, `1` and `0.5`. To follow a routine while you test it:

```bash
adb logcat -s DebugGuard.ApplySafe DebugGuard.Guard DebugGuard.BankResume
```

</details>

<details>
<summary>Build and test</summary>

The build script uses the Android SDK command-line tools directly, without Gradle. It needs JDK 17 or newer and an SDK in `~/.cache/debugguard-sdk` (override with `DEBUGGUARD_SDK`), with API 36 in `platforms/android-36` and build-tools 36 in `build-tools/android-16`.

```bash
bash scripts/test.sh
bash scripts/build.sh          # outputs build/debugguard.apk
# optional:
VERSION_NAME=1.0.1 VERSION_CODE=4 bash scripts/build.sh
```

The script signs the APK with a local debug keystore, generated on the first build.

</details>

<details>
<summary>Go back to an older version</summary>

The stable rollback is [v1.4.4](https://github.com/pedrosatin/android-debug-guard/releases/tag/v1.4.4). The pause and restore flow was also validated on [v1.4.7](https://github.com/pedrosatin/android-debug-guard/releases/tag/v1.4.7).

</details>

<details>
<summary>How it compares with Geto</summary>

[Geto](https://github.com/JackEblan/Geto) (GPLv3) manages `Settings.*` values per app and can open the target app with a template applied. In version 1.17.3, its templates reset the developer options flag to a fixed `1`, partial applies have no full rollback, and nothing restores the settings when you leave the app.

DebugGuard took three ideas from it, with its own code: a panel with live values, a main safe-profile button and a permission status line. No Geto code was copied.

</details>

More detail, in Portuguese: [docs/USO.md](docs/USO.md). License: [MIT](LICENSE).
