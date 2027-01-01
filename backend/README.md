# APKRON Cloudflare backend

## Architecture

- Cloudflare Workers: API routes and license validation
- D1: license hashes and app metadata
- R2: APK binary objects
- Static Cloudflare Pages site: admin panel in `../admin`

## One-time Cloudflare setup

1. Create a Cloudflare D1 database named `apkron-db`.
2. Copy its database ID into `wrangler.toml` at `database_id`.
3. Create an R2 bucket named `apkron-apks`.
4. Create a Cloudflare API token for deployment. For the first deployment, use a custom account-scoped token with Workers Admin and D1 Edit permissions, restricted to this account. Cloudflare requires Workers Admin when the Worker does not exist yet. After the first successful deployment, you can replace it with a narrower token using Workers Editor for the existing Worker plus D1 Edit for migrations.
5. Create a strong, unique admin secret (at least 32 random bytes). Never reuse a password.
6. In GitHub, open this repository's Settings → Secrets and variables → Actions, then add:
   - `CLOUDFLARE_API_TOKEN`: the Cloudflare API token
   - `CLOUDFLARE_ACCOUNT_ID`: the Cloudflare account ID
   - `APKRON_ADMIN_TOKEN`: the strong admin secret
7. Open GitHub Actions → **Deploy APKRON to Cloudflare** → **Run workflow**. This workflow applies D1 migrations, sets the Worker secret, and deploys the API.
8. Test `GET https://apkron-api.<your-subdomain>.workers.dev/api/health`.

Do not put API tokens or the admin secret in source code, the Android app, or ordinary chat messages.

## Deploy the admin panel

Create a Cloudflare Pages project connected to this repository:
- Production branch: `main`
- Root directory: `admin`
- Build command: leave empty
- Build output directory: `.`

Open the Pages URL, enter the Worker URL and the admin token. Restrict the admin site using Cloudflare Access before using it with real customers. Configure the Worker `ALLOWED_ORIGIN` variable to the exact admin Pages origin rather than `*`.

## Create and publish an app

1. Confirm the APK is yours or that you have explicit redistribution permission.
2. Inspect the APK's package name, signing certificate, version, requested permissions, and SHA-256 hash.
3. Upload the APK in the admin panel to an R2 key such as `apks/example.apk`.
4. Register the app using the exact same R2 key and confirm both policy checkboxes.
5. Check the app appears in the catalog.
6. Generate a license key and provide it privately to the customer.

## API routes

Public:
- `GET /api/health`
- `POST /api/activate` JSON: `{"license":"AKR-XXXX-XXXX-XXXX"}`
- `GET /api/apps` with `X-License-Key`
- `GET /api/apps/:slug/download` with `X-License-Key`

Admin (Bearer token):
- `POST /admin/licenses` JSON: `{"durationDays":3,"quantity":5}`; `null` means lifetime
- `GET /admin/licenses`
- `POST /admin/licenses/:id/revoke`
- `GET /admin/apps`
- `POST /admin/apps` JSON: `slug,name,description,category,version,r2Key,rightsConfirmed,policyConfirmed` and optional `sizeBytes,iconUrl,published`
- `POST /admin/upload/:r2Key` binary APK body

## License rules

- Keys are generated with cryptographically secure randomness.
- Only SHA-256 hashes are stored in D1; raw keys are returned only at creation.
- Time-limited expiry starts at first activation.
- Supported durations: 3, 7, 30, 365 days, or lifetime.
- Revocation takes effect on the next API request.
- Current MVP has no customer accounts or device binding: a valid key can be used on multiple devices. Treat keys as transferable and revoke compromised keys.

## Security and launch checklist

- Use a unique high-entropy ADMIN_TOKEN and keep it private.
- Protect the Pages admin site with Cloudflare Access.
- Set ALLOWED_ORIGIN to the admin site's exact origin.
- Use HTTPS only.
- Upload only APKs you own or are explicitly authorized to redistribute.
- Follow `../docs/CONTENT_POLICY.md`.
- Verify each APK's package name, signing certificate, version, requested permissions, and SHA-256 hash before publishing.
- Test with a non-production key before accepting customers.
- Add rate limiting, audit logging, and device/account binding before scaling.
- Review the privacy and terms drafts in `../docs/` before public launch.
