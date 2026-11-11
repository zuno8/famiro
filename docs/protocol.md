# famiro protocol v1

Clients and the hub never talk directly. They exchange encrypted messages through a Firestore
mailbox that stores nothing durable: every message is ciphertext, deleted by its reader and
expired by TTL within minutes. Keys and the allowlist live only on the hub and the phones.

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
{ "seq": 42, "result": "ok" | "error", "state": "locked" | "unlocked" | "unknown", "error": "<code>", "ts": 1763870003000, "paid": true, "hub": "0.1.0" }
```

`paid` (omitted when false) says the hub holds a valid license; `hub` is the hub app version.
Both sides ignore fields they do not know.

## Mailbox

One collection, `mailbox`. A document holds only `env` (an envelope as JSON, or a pairing
request as JSON) and `expireAt` (at most 10 minutes ahead; a Firestore TTL deletes leftovers).

| Document id | Writer | Reader |
|---|---|---|
| `<homeId>_p` | client asking to pair | hub |
| `<homeId>_c_<clientId>` | client | hub |
| `<homeId>_r_<clientId>` | hub | client |
| `<codeId>_o` | hub (pairing offer for a typed code) | client |
| `<homeId>_q_<clientId>` | hub (admin reset request) | that client |

The reader deletes a message as soon as it has read it. Rules allow get, set and delete by id
to any signed-in (anonymous) user and deny listing, so a mailbox is reachable only by someone
who knows the 128-bit `homeId` from the QR. Anyone who has it can still only drop or delay
messages: forging or reading one needs the keys.

## Replay protection

The hub keeps the highest accepted `seq` per client and rejects a command whose `seq` is not
greater, or whose `ts` is more than 60 s from the hub clock. A client persists its counter and
starts it at the current time in milliseconds after a reinstall, so it never goes backwards.

## Pairing

1. On the hub, after the admin password, the hub creates a one-time `secret` (16 random bytes,
   valid 5 minutes) and shows a QR:
   `famiro://pair?h=<homeId>&k=<hub public key>&s=<secret>`
2. The client scans it, makes its keypair and writes a pairing request to `<homeId>_p`:
   `{ "home", "pub": <client public key>, "name": <device name>, "mac": HMAC(secret, "famiro/1 pair|" + home + "|" + pub + "|" + name) }`
3. The hub checks the MAC with the secret, shows the device name for confirmation, adds the
   client key to its allowlist, burns the secret, and answers at `<homeId>_r_<clientId>` with an
   `h2c` envelope whose reply `seq` is 0 and `result` is `ok`.

The server never sees the secret, so it cannot replace the client key in transit; the QR
carries the hub key, so it cannot replace that either.

### Typed code

When a camera cannot scan, the hub also shows a 10-character code (Crockford base32, about
50 bits, shown as `XXXXX-XXXXX`). The hub stores the pairing URI at
`<codeId>_o`, where `codeId` = first 16 bytes of SHA-256(`"famiro/1 code-id|" + code`),
sealed with ChaCha20-Poly1305 under SHA-256(`"famiro/1 code-key|" + code`). The client types the
code, reads and opens the offer, then pairs exactly as with the QR. The offer is withdrawn when
pairing closes and lives at most 5 minutes, too short to brute-force the code.

## Admin password recovery

The admin password is hashed on the hub only. If it is forgotten, the hub owner picks a paired
device; the hub writes an `h2c` envelope with `{ "ref", "code" (4 digits), "ts" }` to
`<homeId>_q_<clientId>`. The client shows the code and, if the user approves, sends a command
`{ "op": "approve_reset" | "decline_reset", "ref" }`. Only that device, with that `ref`, within
5 minutes, can answer. Approval clears the password; pairings stay. With no paired devices the
hub allows setting a new password directly.

## License

A license is `base64url(payload) + "." + base64url(Ed25519 signature over payload)`, payload
`{ "home": base64url(SHA-256(homeId)), "product": "famiro", "issued": <ms> }`. The client sends it
with `{ "op": "license", "license": "<token>" }`. The hub checks the signature against the public
key built into its app (one key per environment), the product and its own home hash, stores it,
and from then on sets `paid` in every reply. A license for another home or another key is
refused with `bad_license`.

## Error codes

| Code | Meaning |
|---|---|
| `not_synced` | MyEntrance could not reach the lock over BLE |
| `app_unavailable` | MyEntrance lock view did not appear |
| `not_confirmed` | the door did not reach the target state after one tap; the hub never taps again |
| `busy` | another command is running |
| `revoked` | the device was removed on the hub |
| `no_request` | no matching reset request (wrong device, expired or answered) |
| `bad_license` | the license is missing, malformed, for another home or not signed by our key |
