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
{ "seq": 42, "result": "ok" | "error", "state": "locked" | "unlocked" | "unknown", "error": "<code>", "ts": 1763870003000 }
```

## Mailbox

One collection, `mailbox`. A document holds only `env` (an envelope as JSON, or a pairing
request as JSON) and `expireAt` (at most 10 minutes ahead; a Firestore TTL deletes leftovers).

| Document id | Writer | Reader |
|---|---|---|
| `<homeId>_p` | client asking to pair | hub |
| `<homeId>_c_<clientId>` | client | hub |
| `<homeId>_r_<clientId>` | hub | client |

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

## Error codes

| Code | Meaning |
|---|---|
| `not_synced` | MyEntrance could not reach the lock over BLE |
| `app_unavailable` | MyEntrance lock view did not appear |
| `not_confirmed` | the door did not reach the target state after retries |
| `cooldown` | an actuation came too soon after the previous one |
| `busy` | another command is running |
