# CoMaps for Wear OS (proof of concept)

Turn arrows, distance and vibration on the wrist. Two modes, chosen on the watch.

## Phone (companion)

1. On the phone: Settings → Navigation → **Show navigation on watch**.
2. Pair the watch with the phone over Bluetooth.
3. Start navigation on the phone, open CoMaps on the watch and choose **Phone**.

The phone listens while the setting is on and the app is alive (open, or navigating). It sends turn,
distance, street, remaining distance, time, the destination and your bookmarks (at most 100) over Bluetooth
RFCOMM, and accepts route requests from the watch. Any paired Bluetooth device can do both while the setting is on.

## Map view

On watch mode only: within 200 m of a turn the arrow gives way to the CoMaps map, drawn by the same renderer as on the
phone. Tap the turn badge at the top to go back to the arrow, or tap the arrow to see the map earlier.

## Hand over

While the phone navigates, open **Phone** on the watch, then switch to **On watch**: the watch routes to the same
destination by itself, with the same travel mode (car, foot or bike). Intermediate stops are not handed over.
The offer lasts 10 minutes after the phone was last heard.

Back to the phone: **To phone** below the arrow on the watch. The phone plans the route and you press Start there.
If CoMaps is not on screen, a notification asks you to tap it. The watch keeps navigating until you press **Stop**.

## Saved places

The watch lists the phone's bookmarks under the search button, nearest first, and keeps them for use without the
phone. One way only: the watch cannot add or delete bookmarks.

## On watch (standalone)

The watch runs the CoMaps engine: it downloads the World maps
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

- Two equal manoeuvres in a row on the same street buzz only once.
- No map in Phone mode, voice guidance, stops, or route options on the watch.
- Watch strings are English only.
