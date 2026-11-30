# famiro protocol v2

Clients and the hub never talk directly. They exchange encrypted messages through a Firestore
mailbox: one slot per phone and direction, holding only the latest ciphertext. Keys and the
allowlist live only on the hub and the phones. The envelope and its crypto are unchanged from v1
(`"v": 1`); v2 changes the mailbox, freshness and the license.

## Primitives

| Use | Primitive |
|---|---|
| Key agreement | X25519 |
| Key derivation | HKDF-SHA256 |
| Encryption | ChaCha20-Poly1305 (IETF, 12-byte nonce) |
| Pairing proof | HMAC-SHA256 |

All three run natively on Android (BouncyCastle), iOS (CryptoKit) and Dart (`cryptography`).
Binary fields are base64url without padding.

## Identities

- **Hub**: one X25519 keypair, generated on first start, private key never leaves the device.
  `homeId` = 16 random bytes, base64url.
- **Client**: one X25519 keypair per install. `clientId` = first 16 bytes of
  SHA-256(client public key), base64url.

## Session keys

Static-static X25519 between one client and the hub gives a shared secret `z`.

```
c2h = HKDF(ikm = z, salt = homeId bytes, info = "famiro/1 c2h", 32 bytes)
h2c = HKDF(ikm = z, salt = homeId bytes, info = "famiro/1 h2c", 32 bytes)
```

Only the holder of either private key can derive them, so a message that decrypts under
`c2h` came from that client and one under `h2c` came from the hub.

## Envelope

```json
{ "v": 1, "home": "<homeId>", "client": "<clientId>", "dir": "c2h", "n": "<12-byte nonce>", "ct": "<ciphertext+tag>" }
```

AAD = UTF-8 of `"famiro/1|" + home + "|" + client + "|" + dir`. Nonces are random per message.

## Messages (plaintext JSON inside `ct`)

Command, client to hub:

```json
{ "op": "status" | "lock" | "unlock", "seq": 42, "ts": 1763870000000 }
```

Reply, hub to client:

```json
{ "seq": 42, "result": "ok" | "error", "state": "locked" | "unlocked" | "unknown", "error": "<code>", "ts": 1763870003000, "paid": true, "until": "2027-06-30", "hub": "0.1.0", "update": "0.2.0", "retry": 30 }
```

`ts` is the hub clock when it sealed the reply. `paid` (omitted when false) says the hub may lock
and unlock today; an unpaid hub answers `status` but refuses `lock` and `unlock` with `not_paid`
without touching the door. `until` is the last day of a free license (omitted for a paid one), so
the phone shows "Free until" from the reply. `retry` is the seconds the hub will keep answering
with the same error without opening MyEntrance (see Backoff). `hub` is the hub app version,
`update` a newer released version when the hub knows one. Both sides ignore fields they do not
know.

## Mailbox

One collection, `mailbox`.

| Document id | Writer | Reader | Fields |
|---|---|---|---|
| `<homeId>_c_<clientId>` | client | hub | `env`, `day`, `n` |
| `<homeId>_r_<clientId>` | hub | client | `env`, `day`, `n` |
| `<homeId>_p` | famiro-api, for a phone with a pairing pass | hub | `env`, `expireAt` |

**Slots.** `_c_` and `_r_` are one slot per phone and direction. Each message overwrites the slot;
the apps never delete it, and a phone's slots go when it is removed. `env` is the envelope as
JSON (at most 2 KB), `day` the UTC date of the write and `n` the writes to that slot that day:
`n` is the stored `n` + 1 on the same day, or 1 on a new day, and at most 200. A writer keeps its
last count in memory and reads its own slot once when it does not know it (after a start) or
when a write is refused, then writes again; if the stored day is ahead of its clock it uses the
stored day.

A command costs 2 writes and 2 reads: the phone writes its `_c_` slot, the hub's listener reads it,
the hub writes the `_r_` slot, and the phone's listener reads it. The phone keeps one listener on
its reply slot while the app is open and the hub one per paired phone, so a listener's first
snapshot (the slot's last message) is paid once per app open, not per command. A phone waits at
most 15 seconds for a reply, and the hub ends every command within 12 seconds, reporting the step
it stopped at.

`_p` keeps `expireAt` (10 minutes ahead).

**Access.** famiro-api issues every sign-in that reaches the relay; anonymous sign-in is off. The
hub owner's verified account registers the hub (`POST /api/hub`, behind a Cloudflare Turnstile
check) and gets custom claims `{ home: <home hash>, clients: [<clientId>, …] }` (at most 30
phones). A phone gets a custom token with `{ home: <home hash>, client: <clientId> }` for a
pairing pass. The rules hash the slot id's `homeId` and require it to equal the `home` claim; a
phone may write its `_c_` slot and read its `_r_` slot, the hub may read its phones' `_c_` slots
and its `_p` slot and write `_r_` for phones in `clients`, and each writer may read its own slot to
recover the day count. Nobody deletes or lists. A sign-in can still only overwrite or delay its
own messages: forging or reading one needs the keys.

## Freshness and replay

The hub keeps the highest `seq` per client and drops a command whose `seq` is not greater. A
command with a new `seq` whose `ts` is more than 5 seconds from the hub clock is answered once
with `stale` and never touches the door, so a hub that comes back online never runs an old
command, and a command a phone gave up on never runs later.

The phone stamps `ts` in hub time: it keeps the offset between the `ts` of the reply it was
waiting for and its own clock when that reply arrived, starting from the pairing reply, and
persists it. After `stale` it takes the new offset from that reply and sends again once with a
new `seq`. A client persists its counter and starts it at the current time in milliseconds after
a reinstall, so it never goes backwards.

## Backoff

After `app_unavailable` or `not_synced` the hub answers every command with that error for 30
seconds without opening MyEntrance, and every reply carries `retry`. The wait doubles each time
the error repeats, up to 5 minutes; the first success resets it. This spares the lock's battery
from repeated BLE connects when the hub was moved out of range or MyEntrance is blocked.
`not_confirmed` keeps its own rule (never tap again, 15 second cooldown) and does not start a
wait.

The phone honours `retry`: no automatic status until then, Lock and Unlock disabled, the last
result shown. With no reply at all it stops automatic status for 30 seconds, doubling to 5
minutes. A manual try is always allowed.

## Pairing

1. On the hub, after the account password, the hub asks famiro-api for a one-time `pass`
   (`POST /api/grant`: 16 random bytes, valid 5 minutes, at most 10 per hub a day), creates a
   one-time `secret` (16 random bytes, valid 5 minutes) and shows a QR:
   `famiro://pair?h=<homeId>&k=<hub public key>&s=<secret>&p=<pass>`
2. The client scans it, makes its keypair and sends a pairing request with the pass to
   `POST /api/token { pass, home: <homeId>, request, platform }`. famiro-api burns the pass, checks
   that it belongs to SHA-256(`homeId`), writes the request to `<homeId>_p`, adds the phone to the
   hub's `clients` claim, records the pairing in `stats` (`home` hash, `platform`, day), and returns
   the phone's custom token; the phone signs in with it and listens on its reply slot. The request
   is `{ "pub": <client public key>, "env": <c2h envelope> }`, the envelope sealed with the session
   keys from the client key and the hub key in the QR. Its plaintext is
   `{ "name": <device name>, "platform": "ios" | "android" | "other", "mac": HMAC(secret, "famiro/1 pair|" + home + "|" + pub + "|" + name + "|" + platform) }`,
   so the relay never sees the name. The platform also goes to famiro-api in the clear, for `stats`.
3. The hub opens the envelope, checks the MAC with the secret, shows the device name for
   confirmation, adds the client key to its allowlist, burns the secret, refreshes its sign-in to
   pick up the new `clients` claim, and answers at `<homeId>_r_<clientId>` with an `h2c` envelope
   whose reply `seq` is 0 and `result` is `ok`. If the owner turns the request down, the hub calls
   `POST /api/revoke` so the phone leaves the claim again.

Removing a phone on the hub calls `POST /api/revoke { home: <homeId>, client }`: famiro-api takes
it off the `clients` claim, cancels its sign-ins and deletes its two slots. A phone whose relay
access is refused forgets the pairing.

The server never sees the secret, so it cannot replace the client key in transit; the QR
carries the hub key, so it cannot replace that either.

### Typed code

When a camera cannot scan, the hub also shows a 10-character code (Crockford base32, about
50 bits, shown as `XXXXX-XXXXX`). The hub publishes the pairing URI, pass included, at
`POST /api/offer/publish { id: <codeId>, sealed }`, where `codeId` = first 16 bytes of
SHA-256(`"famiro/1 code-id|" + code`), sealed with ChaCha20-Poly1305 under
SHA-256(`"famiro/1 code-key|" + code`). The client types the code, passes a Turnstile check, reads
the offer with `POST /api/offer { id, turnstile }`, opens it, then pairs exactly as with the QR.
The offer lives at most 5 minutes, and every lookup needs a Turnstile pass, too slow to
brute-force the code.

## Hub access

The hub's settings (paired devices, purchase) are guarded by the hub owner's account
(Firebase Authentication, email and password), checked online each time and trusted for 5
minutes. A forgotten password is reset by email. There is no other admin secret on the hub.

## License

A license is `base64url(payload) + "." + base64url(Ed25519 signature over payload)`, payload
`{ "home": base64url(SHA-256(homeId)), "product": "famiro", "state": "paid" | "free", "until": "YYYY-MM-DD", "issued": <ms> }`
in that field order. `until` is present only for `free`: the last UTC day the license allows
lock and unlock. A payload without `state` is refused. The client sends it
with `{ "op": "license", "license": "<token>" }`. The hub checks the signature against the public
key built into its app (one key per environment), the product, its own home hash and, for a
free license, that today (UTC) is not after `until`; it stores it, and from then on sets `paid`
(and `until` for a free one) in every reply. The check runs locally on every lock and unlock, so
a free license ends after its last day without any call. A license for another home or another
key, or a free one already past its day, is refused with `bad_license`.

### Getting a license

The hub owner signs in on the hub (Firebase Authentication, email and password) and buys once.
The hub calls famiro-api with its Firebase ID token:

- `POST /api/checkout { home: <home hash>, platforms: { ios, android, other }, locale: ja | en }`
  returns a Stripe Checkout URL; the purchase is recorded in Stripe under the account's uid.
- `POST /api/license { home, session?, move? }` returns `{ license }`: `paid` for the account's
  purchase, else `free` until the server's free-period end date, else `not_paid`; or `moved`
  (another hub holds the purchase) or `move_limit` (moved less than 30 days ago). The hub asks at
  sign-in (with `move`), after a pending checkout, and once a day only while its license is free or
  missing; a paid license is final until the next sign-in. It drops its license only on
  `not_paid` or `moved`, never on a failed call.

Stripe holds the purchase and the home hash that holds it.

## Error codes

| Code | Meaning |
|---|---|
| `not_synced` | MyEntrance could not reach the lock over BLE |
| `app_unavailable` | MyEntrance lock view did not appear |
| `not_confirmed` | the door did not reach the target state after one tap; the hub never taps again |
| `busy` | another command is running, or the last lock action was under 15 seconds ago |
| `revoked` | the device was removed on the hub |
| `bad_license` | the license is missing, malformed, for another home or not signed by our key |
| `not_paid` | lock or unlock on a hub without a license; the door was not touched |
| `stale` | the command's `ts` is more than 5 seconds from the hub clock; the door was not touched |
