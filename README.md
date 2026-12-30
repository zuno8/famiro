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
| `client/` | Android client app for Google Play (iPhone uses `web/`) |
| `web/` | Famiro, the client as an installable web app for iPhone (Preact, bun), plus the site pages (hub, guide, costs, Terms, Privacy) built from `web/content/` |
| `api/` | famiro-api (Go, Cloud Run): Stripe Checkout, signed licenses (paid, or free until a date), and every relay sign-in (hub registration, pairing passes, phone tokens, typed-code offers, revoke) |
| `cli/` | Command-line client: pair from the hub's QR, then status / lock / unlock |
| `firestore/` | Security rules for the `famiro` database, with emulator tests |

## Build

Needs JDK 17+ (the one bundled with Android Studio works) and the Android SDK.

```sh
make test                      # core and api unit tests
make test-emulator             # Firestore rules and the api repository on the emulator
./gradlew :hub:assembleStagingDebug :client:assembleStagingDebug
adb install -r hub/build/outputs/apk/staging/debug/hub-staging-debug.apk
make deploy-rules ENV=staging
make image                     # famiro-api image <git sha> into sugu-shared/apps (docker logged in to Artifact Registry)
make deploy-api ENV=staging    # Cloud Run famiro-api, then moves the staging tag
make deploy-web ENV=staging    # web build to Firebase Hosting; /api/** goes to famiro-api
```

The `staging` and `prod` flavors differ only in their relay (Firebase) values and license key. The
Firebase values are not in the repo; put your own project's in `~/.gradle/gradle.properties`:

```properties
famiro.staging.firebaseProjectId=<project>
famiro.staging.firebaseApiKey=<android api key>
famiro.staging.firestoreDatabase=<database id>
famiro.hub.staging.firebaseAppId=<hub android app id>
famiro.client.staging.firebaseAppId=<client android app id>
famiro.staging.apiUrl=<famiro-api url, ending in /api>
# the same six with prod. for the prod flavor
```

Web app (`web/`, values in `web/.env.staging` / `.env.prod`, see `.env.example`):

```sh
bun install
bun run test && bun run lint && bun run type-check
bun run dev                     # http://localhost:5180, pages regenerated from web/content
MODE=prod bun run build         # dist/ for Firebase Hosting
```

famiro-api (`api/`), settings from the environment: `GCP_PROJECT_ID`, `FIRESTORE_DATABASE_ID`,
`PUBLIC_URL` (the origin plus `/api`), `STRIPE_SECRET_KEY`, `STRIPE_PRICE_ID`, `LICENSE_SIGNING_KEY`
(base64url Ed25519 seed), `TURNSTILE_SECRET_KEY`, and `FREE_UNTIL` (`YYYY-MM-DD`, empty for no free
period):

```sh
cd api && go vet ./... && go test ./...
docker buildx build --platform linux/amd64 -t famiro-api api
```

`docs/vectors.json` is written by the Kotlin core tests (`VectorsTest`) and read by the web tests,
so both implementations are checked against the same bytes. Delete it to regenerate after a
deliberate protocol change.

CLI:

```sh
./gradlew :cli:installDist
export FAMIRO_PROJECT=<project> FAMIRO_DATABASE=<database id> FAMIRO_API_KEY=<firebase api key> FAMIRO_API=<famiro-api base>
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
5. Open Remote devices and pair each phone with the QR or the code. Phones are added only at the hub.
6. Lock and unlock: open Account & payment and buy once. Status is free.
7. Keep the hub device on power within Bluetooth range of the door.

famiro never redistributes MyEntrance and never talks to the lock directly.
