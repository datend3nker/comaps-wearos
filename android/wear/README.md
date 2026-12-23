# CoMaps for Wear OS (proof of concept)

Turn arrows, distance and vibration on the wrist. Two modes, chosen on the watch.

## Phone (companion)

1. On the phone: Settings → Navigation → **Show navigation on watch**.
2. Pair the watch with the phone over Bluetooth.
3. Start navigation on the phone, open CoMaps on the watch and choose **Phone**.

The phone only listens while navigation runs. It sends turn, distance, street, remaining
distance and time over Bluetooth RFCOMM, and reads nothing from the watch.
Any paired Bluetooth device can connect while the setting is on.

## On watch (standalone)

The watch runs the CoMaps engine without drawing a map: it downloads the World maps
(about 60 MB) and the region you are in, searches offline and routes from its own GPS.

## Build and test

Run `./configure.sh` in the repository root first: without the generated symbols the engine aborts.

    cd android
    ./gradlew :app:assembleFdroidDebug :wear:assembleDebug -Px86_64   # drop -Px86_64 for real devices
    ./gradlew :sdk:testDebugUnitTest --tests '*NavStateTest'

Emulators have no usable Bluetooth, so debug builds use a loopback port there:

    adb -s <phone> forward tcp:47800 tcp:47800
    adb -s <watch> reverse tcp:47800 tcp:47800

A debug build on an emulator also drives along a standalone route by itself.

## Known limits

- Never run on real hardware yet, so Bluetooth is untested.
- Standalone has no foreground service: keep the app open (the screen stays on while navigating).
- No map drawing, voice guidance, stops, or route options on the watch.
- Watch strings are English only.
