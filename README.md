# APKRON

**ONE LICENSE. EVERY APP.**

APKRON is an Android application library with server-validated license access.

## Repository layout

- `app/`: Android client (Kotlin + Jetpack Compose)
- `backend/`: Cloudflare Worker API, D1 migration, and R2 integration
- `admin/`: browser-based administration panel

## Implemented in source

- Android client validates licenses against the Worker API.
- The first successful activation starts the license duration.
- The app loads published catalog entries from D1 and downloads APKs through the authenticated API.
- Admin API can generate and revoke license keys.
- Admin panel can upload APK files to R2 and register catalog entries.

## Deployment still required

No live Cloudflare resources or credentials are connected from this repository. Before the first real release, create the D1 database and R2 bucket, set the Worker secret, deploy the Worker and admin panel, then set the Worker URL in `app/build.gradle.kts`.

See `backend/README.md` for the deployment checklist.

## Important

Only distribute APKs that you own or have explicit permission to redistribute. Verify the publisher, signature, permissions, and integrity of each APK before publishing. The current MVP uses license keys without customer accounts or device binding, so a key can be shared; revoke compromised keys from the admin panel.
