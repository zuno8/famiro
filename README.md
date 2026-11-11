# famiro

Check and operate a LIXIL FamiLock from anywhere, without rooting anything.

A dedicated Android phone near the door runs the official MyEntrance app. The famiro hub
app drives MyEntrance through an Accessibility service. Paired phones send end-to-end
encrypted commands through a relay that only sees ciphertext. See [docs/protocol.md](docs/protocol.md).

| Module | What |
|---|---|
| `core/` | Kotlin/JVM: crypto, envelopes, pairing, replay guard, the door controller |
| `hub/` | Android hub app: Accessibility driver for MyEntrance, Firestore mailbox, status and pairing screens |
| `ui/` | Shared Compose theme, components and icons for both apps |
| `client/` | Android client app: pair by scanning the hub's QR (or a `famiro://pair` link), then lock / unlock |
| `cli/` | Command-line client: pair from the hub's QR, then status / lock / unlock |
| `firestore/` | Security rules for the `famiro` database, with emulator tests |

## Build

Needs JDK 17+ (the one bundled with Android Studio works) and the Android SDK.

```sh
make test                      # core unit tests
make test-emulator             # Firestore rules on the emulator
./gradlew :hub:assembleStagingDebug :client:assembleStagingDebug
adb install -r hub/build/outputs/apk/staging/debug/hub-staging-debug.apk
make deploy-rules ENV=staging
```

The `staging` and `prod` flavors differ only in their relay (Firebase) values and license key. The
Firebase values are not in the repo; put your own project's in `~/.gradle/gradle.properties`:

```properties
famiro.staging.firebaseProjectId=<project>
famiro.staging.firebaseApiKey=<android api key>
famiro.staging.firestoreDatabase=<database id>
famiro.hub.staging.firebaseAppId=<hub android app id>
famiro.client.staging.firebaseAppId=<client android app id>
# the same five with prod. for the prod flavor
```

CLI:

```sh
./gradlew :cli:installDist
export FAMIRO_PROJECT=<project> FAMIRO_DATABASE=<database id> FAMIRO_API_KEY=<firebase api key>
cli/build/install/famiro/bin/famiro pair <qr.png | famiro://pair?...> "<device name>"
cli/build/install/famiro/bin/famiro status
```

## Hub setup

1. Install and register MyEntrance on the hub phone.
2. Install the hub app, open it, turn on its Accessibility service.
3. In the hub app, tap Allow background. Developer options → Stay awake; Screen lock → None;
   MyEntrance battery → Unrestricted.
4. Tap Phones, set the admin password, and scan the QR from each phone to pair.
5. Keep the phone on power within Bluetooth range of the door.

famiro never redistributes MyEntrance and never talks to the lock directly.
