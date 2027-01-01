# APKRON API (starter)

## Endpoints

Public:
- `GET /api/health`
- `POST /api/activate` JSON: `{"license":"AKR-XXXX-XXXX-XXXX"}`
- `GET /api/apps` with `X-License-Key` header
- `GET /api/apps/:slug/download` with `X-License-Key` header

Admin (send `Authorization: Bearer ADMIN_TOKEN`):
- `POST /admin/licenses` JSON: `{"durationDays":3,"quantity":5}`; use `null` for lifetime
- `GET /admin/licenses`
- `POST /admin/licenses/:id/revoke`
- `GET /admin/apps`
- `POST /admin/apps` JSON fields: `slug,name,description,category,version,r2Key` and optional `sizeBytes,iconUrl,published`
- `POST /admin/upload/:r2Key` binary APK body

## Deployment checklist

1. Create a Cloudflare D1 database named `apkron-db`.
2. Create a Cloudflare R2 bucket named `apkron-apks`.
3. Copy the D1 database ID into `wrangler.toml`.
4. From this folder run `npm install`.
5. Run `npx wrangler d1 migrations apply apkron-db --remote`.
6. Set the admin secret: `npx wrangler secret put ADMIN_TOKEN`.
7. Deploy: `npm run deploy`.
8. Set the Worker URL and admin token in the admin page.

The app's activation and catalog screens are not connected to this API yet. Do not treat the current client-side demo activation as real access control.

## Security notes

- License keys are stored as SHA-256 hashes; the raw key is returned only when created.
- Time-limited expiry begins on first activation.
- Lifetime licenses use a null expiry.
- Admin routes require a secret bearer token. Keep it private and rotate it if exposed.
- The starter has no customer accounts/device binding; each valid key can be used on multiple devices. Add abuse controls before public launch.
- Only upload APKs you own or are authorized to distribute. Verify APK signatures and hashes before publishing.
