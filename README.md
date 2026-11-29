# AutoAttend

Your daily attendance. Automatically.

AutoAttend is an Android utility that places one scheduled call, asks the phone to hang up after the ring time you chose, and keeps the result on the device.

## What it does

- Home shows whether automation is on, the next call, a masked number, and today's schedule.
- Schedule stores a phone number, a daily time, and a ring duration of 10, 15, 20, 30, or 45 seconds.
- History stores the date, masked number, result, actual duration, and a plain-language note when something failed.
- Settings shows phone permission, default phone app, exact alarms, battery guidance, notifications, theme, and the limits below.

Numbers and history stay on the phone. The app does not declare internet access, and backup of its data is off.

## Install the debug APK

On every push to `main`, GitHub Actions builds `app/build/outputs/apk/debug/app-debug.apk` and uploads it as the artifact **AutoAttend-debug**.

1. Open the successful **Debug APK** workflow run on GitHub.
2. Download the **AutoAttend-debug** artifact and unzip it.
3. Install on a phone with USB debugging, or by opening the APK on the device:

```bash
adb install -r app-debug.apk
```

The debug APK is signed with the Android debug key. It is for testing on a real phone.

To build it yourself, install JDK 17 and Android SDK 35, then:

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

## Access the phone must grant

Automation stays off until all three of these are allowed:

- **Phone** (`CALL_PHONE`) so the scheduled call can be placed.
- **Default phone app** (`ROLE_DIALER`) so Android binds AutoAttend's in-call service. Without that role the app cannot see the call or request hang-up. While AutoAttend is the phone app it also shows the incoming and ongoing call screens, including a dial pad for calls you place yourself.
- **Alarms & reminders** (`SCHEDULE_EXACT_ALARM`) so the daily time is exact.

These are recommended and explained in Settings. They do not by themselves arm the schedule:

- Phone state, so a busy line is detected before a new call is placed.
- Notifications and lock-screen display, so you can see the call.
- Unrestricted battery, plus the manufacturer autostart setting on some phones (Xiaomi, Oppo, Vivo, Huawei, Samsung, and others).

## How a scheduled call works

1. Saving a valid schedule checks the three requirements above and sets one exact alarm for the next local time.
2. When the alarm fires, the app checks again. It does not place a call if another call is already on the line, if this occurrence already ran, or if the alarm does not match the saved schedule.
3. The outgoing call is tagged with a private token. The in-call service requests hang-up only for the call that has that token, matches the saved number, and is outgoing. Incoming calls and every other outgoing call are left alone.
4. Hang-up is recorded as confirmed only after the phone reports the call has ended. If that confirmation never arrives, History says the hang-up was not confirmed.
5. The next day's alarm is set after the attempt is recorded. Boot, time-zone changes, time changes, app updates, and the exact-alarm permission broadcast recompute the next wall-clock time. A scheduled time missed by more than two minutes is recorded as missed and is not placed late.

## Limits that need a real phone

This project cannot prove cellular behavior from a desktop build. Unit tests cover scheduling, duplicate suppression, and the rule that personal calls are not eligible for hang-up. On a device, the carrier, the manufacturer, and the phone app role can still block the call or the hang-up:

- Some phones drop the token that identifies the attendance call. AutoAttend then does not hang up, and History shows that the call was not identified.
- Some phones ignore a hang-up request. History stays "not confirmed" unless the call actually ends.
- Force-stopping the app cancels alarms until you open AutoAttend again.
- Emergency numbers cannot be saved as the attendance number. Emergency calls you dial yourself go through Android's phone service.
- Becoming the default phone app replaces the system's in-call screen until you switch the role back.

Place one test call on the phone you will use before relying on the schedule.
