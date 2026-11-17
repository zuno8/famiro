# famiro

Check and operate a LIXIL FamiLock from anywhere, without rooting anything.

A dedicated Android device (phone or tablet) near the door runs the official MyEntrance app. The famiro hub
app drives MyEntrance through an Accessibility service. Paired phones send end-to-end
encrypted commands through a relay that only sees ciphertext. See [docs/protocol.md](docs/protocol.md).

| Module | What |
|---|---|
| `core/` | Kotlin/JVM: crypto, envelopes, pairing, replay guard, the door controller |
| `hub/` | Android hub app: Accessibility driver for MyEntrance, Firestore mailbox, status and pairing screens |
| `ui/` | Shared Compose theme, components and icons for both apps |
| `client/` | Android client app (replaced by `web/`, kept until the web app has run on a real door) |
| `web/` | Famiro, the client as an installable web app (Preact, bun), plus the site pages (hub, Terms, Privacy) built from `web/content/` |
| `worker/` | License server (Cloudflare Worker): Stripe Checkout and signed licenses for signed-in hub accounts |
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
famiro.staging.licenseServer=<license server url>
# the same six with prod. for the prod flavor
```

Web app (`web/`, values in `web/.env.staging` / `.env.prod`, see `.env.example`):

```sh
bun install
bun run test && bun run lint && bun run type-check
bun run dev                     # http://localhost:5180, pages regenerated from web/content
MODE=prod bun run build         # dist/ for Cloudflare Pages
```

License server (`worker/`, secrets in `worker/.dev.vars`, see `.dev.vars.example`):

```sh
bun install
bun run test && bun run lint && bun run type-check
bun run dev                     # http://localhost:8787 (phones reach it after adb reverse tcp:8787 tcp:8787)
```

`docs/vectors.json` is written by the Kotlin core tests (`VectorsTest`) and read by the web tests,
so both implementations are checked against the same bytes. Delete it to regenerate after a
deliberate protocol change.

CLI:

```sh
./gradlew :cli:installDist
export FAMIRO_PROJECT=<project> FAMIRO_DATABASE=<database id> FAMIRO_API_KEY=<firebase api key>
cli/build/install/famiro/bin/famiro pair <qr.png | famiro://pair?...> "<device name>"
cli/build/install/famiro/bin/famiro status
```

## Hub setup

1. Install and register MyEntrance on the hub device.
2. Install the hub app, open it, turn on its Accessibility service.
3. In the hub app, tap Allow background. Developer options → Stay awake; Screen lock → None;
   MyEntrance battery → Unrestricted.
4. Create an account (email and password) on the hub's first screen and open the link in the email.
   Every item under Status must be green before pairing or buying.
5. Open Remote devices and pair each phone with the QR or the code. A paired phone can invite
   another phone from anywhere (Add a phone).
6. Lock and unlock: open Lock and unlock and buy once. Status is free.
7. Keep the hub device on power within Bluetooth range of the door.

famiro never redistributes MyEntrance and never talks to the lock directly.
