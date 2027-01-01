# APKRON privacy notice (project draft)

This is a technical draft and must be reviewed and completed before a public launch.

## Data handled by the current MVP

- License key: entered by the user, stored in app-private Android preferences, and sent to the APKRON API for activation, catalog access, and downloads.
- License record: the backend stores a SHA-256 hash of the key, duration, creation time, activation time, expiry, and revocation time.
- App catalog: app name, description, category, version, file size, icon URL, R2 object key, publication state, and update timestamp.
- Infrastructure logs: Cloudflare may process standard request metadata under its own service terms and retention policies.

The current MVP does not create customer accounts and does not intentionally collect names, email addresses, precise location, contacts, or advertising identifiers.

## Data retention and control

License records remain in D1 until the operator deletes them. Revoked licenses are marked as revoked. APK files remain in R2 until the operator removes them. The operator must establish a support contact and a deletion-request process before launch.

## Security

The app uses HTTPS for API requests. License keys are stored in app-private preferences in the current MVP; this is not hardware-backed encrypted storage. Anyone with privileged access to a compromised device may be able to extract local app data. Do not reuse APKRON license keys as passwords for other services.

## Before public release

Add the operator's legal identity/contact, jurisdiction, retention periods, data-subject request process, and any required disclosures. Have this notice reviewed for the countries where APKRON will operate.
