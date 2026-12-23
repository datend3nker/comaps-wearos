# CoMaps for Wear OS (proof of concept)

Turn arrows, distance and vibration on the wrist. Two modes, chosen on the watch.

## Phone (companion)

1. On the phone: Settings → Navigation → **Show navigation on watch**.
2. Pair the watch with the phone over Bluetooth.
3. Start navigation on the phone, open CoMaps on the watch and choose **Phone**.

The phone only listens while navigation runs. It sends turn, distance, street, remaining
distance, time and the destination over Bluetooth RFCOMM, and reads nothing from the watch.
Any paired Bluetooth device can connect while the setting is on.

## Map view

On watch mode only: within 200 m of a turn the arrow gives way to the CoMaps map, drawn by the same renderer as on the
phone. Tap the turn badge at the top to go back to the arrow, or tap the arrow to see the map earlier.

## Hand over

While the phone navigates, open **Phone** on the watch, then switch to **On watch**: the watch routes to the same
destination by itself, with the same travel mode (car, foot or bike). Intermediate stops are not handed over.
The offer lasts 10 minutes after the phone was last heard.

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
