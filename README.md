# famiro

Check and operate a LIXIL FamiLock from anywhere, without rooting anything.

A dedicated Android phone near the door runs the official MyEntrance app. The famiro hub
app drives MyEntrance through an Accessibility service. Paired phones send end-to-end
encrypted commands through a relay that only sees ciphertext. See [docs/protocol.md](docs/protocol.md).

| Module | What |
|---|---|
| `core/` | Kotlin/JVM: crypto, envelopes, pairing, replay guard, the door controller |
| `hub/` | Android hub app: Accessibility driver for MyEntrance |

## Build

Needs JDK 17+ (the one bundled with Android Studio works) and the Android SDK.

```sh
./gradlew :core:test
./gradlew :hub:assembleDebug
adb install -r hub/build/outputs/apk/debug/hub-debug.apk
```

## Hub setup

1. Install and register MyEntrance on the hub phone.
2. Install the hub app, open it, turn on its Accessibility service.
3. Developer options → Stay awake; Screen lock → None; MyEntrance battery → Unrestricted.
4. Keep the phone on power within Bluetooth range of the door.

famiro never redistributes MyEntrance and never talks to the lock directly.
