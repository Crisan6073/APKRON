# APKRON Cloudflare backend

## Architecture

- Cloudflare Workers: API routes and license validation
- D1: license hashes and app metadata
- R2: APK binary objects
- Static Cloudflare Pages site: admin panel in `../admin`

## Deploy the API

1. In Cloudflare, create a D1 database named `apkron-db`.
2. Create an R2 bucket named `apkron-apks`.
3. Copy the D1 database ID into `wrangler.toml` at `database_id`.
4. Install dependencies from this folder: `npm install`.
5. Apply the schema: `npx wrangler d1 migrations apply apkron-db --remote`.
6. Set a long random admin secret: `npx wrangler secret put ADMIN_TOKEN`.
7. Deploy: `npm run deploy`.
8. Test `GET https://YOUR-WORKER-URL/api/health`.

Do not put the admin token in source code, GitHub, or the Android app.

## Deploy the admin panel

Create a Cloudflare Pages project connected to this repository:
- Production branch: `main`
- Root directory: `admin`
- Build command: leave empty
- Build output directory: `.`

Open the Pages URL, enter the Worker URL and the admin token. Restrict access to the admin site using Cloudflare Access before using it with real customers. Configure the Worker `ALLOWED_ORIGIN` variable to the exact admin Pages origin rather than `*`.

## Create and publish an app

1. Upload the APK in the admin panel to an R2 key such as `apks/example.apk`.
2. Register the app using the exact same R2 key.
3. Check the app appears under published apps.
4. Generate a license key and provide it privately to the customer.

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
- `POST /admin/apps` JSON: `slug,name,description,category,version,r2Key` and optional `sizeBytes,iconUrl,published`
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
- Verify each APK's package name, signing certificate, version, requested permissions, and SHA-256 hash before publishing.
- Test with a non-production key before accepting customers.
- Add rate limiting, audit logging, and device/account binding before scaling.
