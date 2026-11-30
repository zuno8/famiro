# Privacy Policy

Last updated: November 30, 2026

This policy explains what the famiro app, the Famiro Hub app and the famiro relay service (together, "famiro"), provided by Sugu Labs ("we"), handle and why.

## 1. Short version

famiro is designed so that we cannot unlock your door. Commands are end-to-end encrypted between your phones and your hub, and we cannot read them. Famiro on your phone does not ask for your name, email address, location or LIXIL login credentials. Only the hub owner creates an account, with an email address.

## 2. What stays on your devices

The following information is stored locally on your phones or hub and is not sent to us:

- The encryption keys of your hub and each paired phone.
- The list of paired phones and the names you give them.
- Your LIXIL login credentials, which remain within MyEntrance.

Uninstalling an app removes its locally stored app data, subject to Android's backup and restore behavior.

## 3. What passes through our relay

- **Encrypted messages.** Commands and replies are stored on our relay as ciphertext. Each paired phone has one slot for its commands and one for its replies; the latest encrypted message stays in a slot until the next one replaces it. With each message we store the date and how many messages were written to that slot that day, to enforce a daily limit. When a phone is removed from the hub, its slots are deleted. A pairing request is stored as ciphertext for no more than 10 minutes.
- **Relay sign-in.** Our server gives the hub owner's account and each paired phone a sign-in for the relay. A phone's sign-in carries a random identifier derived from its encryption key and a random household identifier; it is not associated with a name, email address or phone number. It is used to let each device reach only its own messages and to prevent unauthorized use.
- **Bot check.** When the hub is set up and when a phone looks up a typed pairing code, Cloudflare Turnstile checks that a person, not a script, is using it. Cloudflare processes information about the browser or device for this check under its own privacy policy.

- **Pairing record.** When a phone pairs with a hub, our server records the phone type (iPhone, Android or other) and the date, with a random household identifier. We use this only to decide which platforms to support.

## 4. Account and payment

- **Account.** The hub owner creates an account in Famiro Hub with an email address and a password, through Firebase Authentication.
- **Payment.** Payments are processed by Stripe. We receive the purchase record (email address, amount, date and the household identifier of the hub that uses it). We never receive your card details.
- **License check.** Famiro Hub asks our server for its license when the owner signs in, after a purchase, and once a day while lock and unlock are free or not yet activated. The server checks the purchase with Stripe and keeps no copy.
- **Updates.** Famiro Hub asks GitHub once a day for the latest version. GitHub receives the hub's IP address.

## 5. Security logs

Security logs include sign-in identifiers, timestamps and IP addresses associated with sign-ins and relay writes. We retain these logs for up to 365 days for security and abuse investigation, after which they are deleted.

## 6. What the hub reads

Famiro Hub uses Android's Accessibility service to interact with MyEntrance, including opening it, reading the lock status displayed in the app and pressing its lock button. The hub processes this information for famiro's operation and does not intentionally access or collect content from other apps.

Information read by the hub stays on the hub, except the lock status and command result, which are sent encrypted to your paired phones.

## 7. What we do not collect

Apart from the pairing record above, we do not use analytics, advertising IDs, tracking, contacts, location services or crash-reporting services.

We do not sell your personal data or use it for advertising. We do not share data with third parties except service providers needed to operate famiro.

## 8. Where data is processed

famiro uses Google Firebase, including Cloud Firestore and Firebase Authentication, hosted on Google Cloud infrastructure. Relay data is stored in the Tokyo region. Google processes data on our behalf to provide these services. Our server runs on Google Cloud Run in the Tokyo region. Payments are processed by Stripe, and the bot check by Cloudflare.

## 9. Children

famiro is not directed at children under 13.

## 10. Your choices

You can revoke a phone's access by removing it from the hub's paired-device list. You can delete your account in Famiro Hub. We keep purchase records for as long as tax law requires. You can stop using famiro by uninstalling the apps. Uninstalling alone may not revoke a phone that is still paired with the hub.

Because we do not hold names or contact details, we usually cannot identify which phone's identifier belongs to you. If you have a privacy-related request, contact us and we will help as far as we can.

## 11. Changes

We will post any changes to this policy here with an updated date and announce significant changes in the app.

## 12. Contact

Sugu Labs  
support@zuno8.com
