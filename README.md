# APKRON

**ONE LICENSE. EVERY APP.**

APKRON is an Android application library with server-validated license access.

## Repository layout
- `app/`: Android client (Kotlin + Jetpack Compose)
- `backend/`: Cloudflare Worker API and D1 migrations
- `admin/`: browser-based administration panel

## Implemented
- License activation and expiry from first activation
- Catalog loading and authenticated downloads through the Worker
- Admin license generation/revocation and app publishing
- APK binaries are stored in a separate private GitHub repository's Releases, not in this public source repository

## Deployment
Create Cloudflare D1, configure GitHub Actions secrets, deploy the Worker, and deploy the admin panel to Cloudflare Pages. See `backend/README.md`.

## Important
Only distribute APKs you own or have explicit permission to redistribute. Verify publisher, signature, permissions and integrity. The current MVP has no customer accounts/device binding, so a key can be shared.

Backend deployments to Cloudflare run automatically when changes are pushed to `main`.
