# APKRON Cloudflare backend

## Architecture
- Cloudflare Workers: API routes and license validation
- D1: license hashes and app metadata
- Private GitHub repository Releases: APK binary storage
- Static Cloudflare Pages site: admin panel in ../admin

## One-time setup
1. Create a Cloudflare D1 database named `apkron-db` and copy its ID into `wrangler.toml`.
2. Create a Cloudflare API token with Workers Admin and D1 Edit for first deployment (narrow to Workers Editor + D1 Edit afterward).
3. Create a strong unique admin secret (32+ random bytes).
4. Create a separate **private** GitHub repository named `APKRON-APPS` under the same account. Keep APK files out of the public source repository.
5. Create a fine-grained GitHub token with read-only Contents/Metadata access to the private APKRON-APPS repository. Store it as GitHub Actions secret `GITHUB_RELEASES_TOKEN`.
6. Add GitHub Actions secrets: `CLOUDFLARE_API_TOKEN`, `CLOUDFLARE_ACCOUNT_ID`, `APKRON_ADMIN_TOKEN`, and `GITHUB_RELEASES_TOKEN`.
7. Run GitHub Actions → Deploy APKRON to Cloudflare.
8. Test `GET https://apkron-api.<your-subdomain>.workers.dev/api/health`.

Never paste tokens into chat or commit them to the repository.

## Store and publish an APK
1. Confirm the APK is yours or you have explicit redistribution permission.
2. In the private `APKRON-APPS` repository, create a GitHub Release and upload the APK as a release asset.
3. Find the asset ID from the GitHub API release-assets listing or the asset details available through the GitHub API.
4. In the APKRON admin panel, enter that numeric asset ID and the app metadata. The Worker verifies that the asset exists and is an APK.
5. The Android app downloads through the Worker; the private repository token stays server-side and the license is checked before every download.

## Admin panel
Create a Cloudflare Pages project connected to this repository: branch `main`, root directory `admin`, no build command, output directory `.`. Protect it with Cloudflare Access and set Worker `ALLOWED_ORIGIN` to the exact Pages origin.

## API routes
Public: `GET /api/health`, `POST /api/activate`, `GET /api/apps` (license header), `GET /api/apps/:slug/download` (license header).
Admin (Bearer token): `POST /admin/licenses`, `GET /admin/licenses`, `POST /admin/licenses/:id/revoke`, `POST /admin/apps`, `GET /admin/apps`.

## License rules
Keys are stored as SHA-256 hashes; expiry starts at first activation; durations are 3, 7, 30, 365 days or lifetime. Revocation applies on the next request. Current MVP has no customer accounts/device binding, so a key can be shared.

## Launch checklist
Protect the admin panel, keep all tokens private, verify APK signature/permissions/hash, use only authorized APKs, and review privacy/terms drafts before public launch.
