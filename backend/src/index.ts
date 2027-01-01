export interface Env {
  DB: D1Database;
  GITHUB_RELEASES_TOKEN: string;
  GITHUB_RELEASES_REPO: string;
  ADMIN_TOKEN: string;
  ALLOWED_ORIGIN?: string;
}

type LicenseRow = {
  id: number; key_hash: string; duration_days: number | null;
  activated_at: number | null; expires_at: number | null; revoked_at: number | null;
};

const json = (data: unknown, status = 200) =>
  new Response(JSON.stringify(data), {
    status,
    headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" }
  });

const cors = (request: Request, env: Env, response: Response) => {
  const origin = request.headers.get("Origin") || "";
  const allowed = env.ALLOWED_ORIGIN || "*";
  const headers = new Headers(response.headers);
  headers.set("Access-Control-Allow-Origin", allowed === "*" ? "*" : (origin === allowed ? origin : allowed));
  headers.set("Access-Control-Allow-Methods", "GET,POST,PUT,DELETE,OPTIONS");
  headers.set("Access-Control-Allow-Headers", "Content-Type, Authorization, X-License-Key");
  headers.set("Vary", "Origin");
  return new Response(response.body, { status: response.status, headers });
};

async function sha256(value: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(value.trim().toUpperCase()));
  return [...new Uint8Array(digest)].map(b => b.toString(16).padStart(2, "0")).join("");
}
function randomKey() {
  const bytes = crypto.getRandomValues(new Uint8Array(12));
  const hex = [...bytes].map(b => b.toString(16).padStart(2, "0")).join("").toUpperCase();
  return `AKR-${hex.slice(0, 4)}-${hex.slice(4, 8)}-${hex.slice(8, 12)}`;
}
function admin(request: Request, env: Env) {
  return !!env.ADMIN_TOKEN && request.headers.get("Authorization") === `Bearer ${env.ADMIN_TOKEN}`;
}
async function activeLicense(key: string, env: Env): Promise<LicenseRow | null> {
  const hash = await sha256(key);
  const row = await env.DB.prepare(
    "SELECT id, key_hash, duration_days, activated_at, expires_at, revoked_at FROM licenses WHERE key_hash = ?"
  ).bind(hash).first<LicenseRow>();
  if (!row || row.revoked_at) return null;
  const now = Math.floor(Date.now() / 1000);
  if (row.expires_at && row.expires_at <= now) return null;
  return row;
}
export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    if (request.method === "OPTIONS") return cors(request, env, new Response(null, { status: 204 }));
    const url = new URL(request.url);
    const path = url.pathname.replace(/\/+$/, "") || "/";
    try {
      if (request.method === "GET" && path === "/api/health") {
        return cors(request, env, json({ ok: true, service: "APKRON API", version: "0.1.0" }));
      }

      if (request.method === "POST" && path === "/api/activate") {
        const body = await request.json() as { license?: string };
        if (!body.license || typeof body.license !== "string") return cors(request, env, json({ error: "License required" }, 400));
        const hash = await sha256(body.license);
        const now = Math.floor(Date.now() / 1000);
        const found = await env.DB.prepare("SELECT id, duration_days, activated_at, expires_at, revoked_at FROM licenses WHERE key_hash = ?")
          .bind(hash).first<any>();
        if (!found || found.revoked_at) return cors(request, env, json({ error: "Invalid or revoked license" }, 403));
        if (!found.activated_at) {
          const expiry = found.duration_days === null ? null : now + found.duration_days * 86400;
          await env.DB.prepare("UPDATE licenses SET activated_at = ?, expires_at = ? WHERE id = ? AND activated_at IS NULL")
            .bind(now, expiry, found.id).run();
        }
        const current = await activeLicense(body.license, env);
        if (!current) return cors(request, env, json({ error: "License expired" }, 403));
        return cors(request, env, json({ ok: true, activated: true, expiresAt: current.expires_at, lifetime: current.expires_at === null }));
      }

      if (request.method === "GET" && path === "/api/apps") {
        const key = request.headers.get("X-License-Key") || url.searchParams.get("license") || "";
        const license = await activeLicense(key, env);
        if (!license || !license.activated_at) return cors(request, env, json({ error: "Active license required" }, 403));
        const { results } = await env.DB.prepare(
          "SELECT id, slug, name, description, category, version, size_bytes, icon_url, file_name, updated_at FROM apps WHERE published = 1 ORDER BY updated_at DESC"
        ).all();
        return cors(request, env, json({ apps: results || [] }));
      }

      const downloadMatch = path.match(/^\/api\/apps\/([a-zA-Z0-9_-]+)\/download$/);
      if (request.method === "GET" && downloadMatch) {
        const key = request.headers.get("X-License-Key") || url.searchParams.get("license") || "";
        const license = await activeLicense(key, env);
        if (!license || !license.activated_at) return cors(request, env, json({ error: "Active license required" }, 403));
        const app = await env.DB.prepare("SELECT name, version, r2_key, file_name FROM apps WHERE slug = ? AND published = 1")
          .bind(downloadMatch[1]).first<any>();
        if (!app) return cors(request, env, json({ error: "App not found" }, 404));
        const assetId = Number(app.r2_key);
        if (!Number.isSafeInteger(assetId) || assetId <= 0) return cors(request, env, json({ error: "Invalid release asset configuration" }, 500));
        const assetMetadataResponse = await fetch(`https://api.github.com/repos/${env.GITHUB_RELEASES_REPO}/releases/assets/${assetId}`, {
          headers: {
            "Authorization": `Bearer ${env.GITHUB_RELEASES_TOKEN}`,
            "Accept": "application/vnd.github+json",
            "X-GitHub-Api-Version": "2022-11-28",
            "User-Agent": "APKRON"
          }
        });
        if (!assetMetadataResponse.ok) return cors(request, env, json({ error: "GitHub release asset metadata unavailable" }, 502));
        const assetMetadata = await assetMetadataResponse.json() as { name?: string };
        const originalFileName = String(assetMetadata.name || "");
        if (!/\.(apk|xapk)$/i.test(originalFileName)) {
          return cors(request, env, json({ error: "The selected release asset is not an APK or XAPK" }, 409));
        }
        const configuredFileName = String(app.file_name || originalFileName);
        const configuredExtension = configuredFileName.toLowerCase().endsWith(".xapk") ? ".xapk" : ".apk";
        const baseName = originalFileName.replace(/\.(apk|xapk)$/i, "").replace(/[^a-zA-Z0-9._-]/g, "_");
        const fileName = `${baseName}${configuredExtension}`;
        const isXapk = configuredExtension === ".xapk";
        const upstream = await fetch(`https://api.github.com/repos/${env.GITHUB_RELEASES_REPO}/releases/assets/${assetId}`, {
          headers: {
            "Authorization": `Bearer ${env.GITHUB_RELEASES_TOKEN}`,
            "Accept": "application/octet-stream",
            "X-GitHub-Api-Version": "2022-11-28",
            "User-Agent": "APKRON"
          },
          redirect: "follow"
        });
        if (!upstream.ok || !upstream.body) return cors(request, env, json({ error: "GitHub release asset unavailable" }, 502));
        const headers = new Headers();
        headers.set("Content-Type", isXapk ? "application/octet-stream" : "application/vnd.android.package-archive");
        headers.set("Content-Disposition", `attachment; filename="${fileName}"`);
        headers.set("Cache-Control", "private, no-store");
        const length = upstream.headers.get("Content-Length");
        if (length) headers.set("Content-Length", length);
        return cors(request, env, new Response(upstream.body, { headers }));
      }

      if (path.startsWith("/admin/") && !admin(request, env)) return cors(request, env, json({ error: "Unauthorized" }, 401));

      if (request.method === "POST" && path === "/admin/licenses") {
        const body = await request.json() as { durationDays?: number | null; quantity?: number };
        const validDurations = [3, 7, 30, 365, null];
        if (!validDurations.includes(body.durationDays ?? 30)) return cors(request, env, json({ error: "Duration must be 3, 7, 30, 365 or null for lifetime" }, 400));
        const quantity = Math.min(100, Math.max(1, Math.floor(body.quantity || 1)));
        const keys: string[] = [];
        for (let i = 0; i < quantity; i++) {
          const key = randomKey();
          await env.DB.prepare("INSERT INTO licenses (key_hash, duration_days, created_at) VALUES (?, ?, ?)")
            .bind(await sha256(key), body.durationDays === undefined ? 30 : body.durationDays, Math.floor(Date.now() / 1000)).run();
          keys.push(key);
        }
        return cors(request, env, json({ licenses: keys }));
      }

      if (request.method === "GET" && path === "/admin/licenses") {
        const { results } = await env.DB.prepare(
          "SELECT id, duration_days, created_at, activated_at, expires_at, revoked_at FROM licenses ORDER BY id DESC LIMIT 250"
        ).all();
        return cors(request, env, json({ licenses: results || [] }));
      }

      const revokeMatch = path.match(/^\/admin\/licenses\/(\d+)\/revoke$/);
      if (request.method === "POST" && revokeMatch) {
        await env.DB.prepare("UPDATE licenses SET revoked_at = ? WHERE id = ?")
          .bind(Math.floor(Date.now() / 1000), Number(revokeMatch[1])).run();
        return cors(request, env, json({ ok: true }));
      }

      if (request.method === "GET" && path === "/admin/release-assets") {
        const releasesResponse = await fetch(`https://api.github.com/repos/${env.GITHUB_RELEASES_REPO}/releases?per_page=100`, {
          headers: {
            "Authorization": `Bearer ${env.GITHUB_RELEASES_TOKEN}`,
            "Accept": "application/vnd.github+json",
            "X-GitHub-Api-Version": "2022-11-28",
            "User-Agent": "APKRON"
          }
        });
        if (!releasesResponse.ok) {
          const upstreamBody = await releasesResponse.text().catch(() => "");
          let upstreamMessage = "";
          try {
            const parsed = JSON.parse(upstreamBody) as { message?: string };
            upstreamMessage = parsed.message || "";
          } catch {
            upstreamMessage = upstreamBody.slice(0, 180);
          }
          return cors(request, env, json({
            error: "GitHub Releases request failed",
            githubStatus: releasesResponse.status,
            githubMessage: upstreamMessage || "No additional details",
            repositoryConfigured: !!env.GITHUB_RELEASES_REPO,
            tokenConfigured: !!env.GITHUB_RELEASES_TOKEN
          }, 502));
        }
        const releases = await releasesResponse.json() as Array<{ tag_name?: string; name?: string; assets?: Array<{ id: number; name: string; size: number; content_type?: string }> }>;
        if (!Array.isArray(releases)) return cors(request, env, json({ error: "GitHub returned an unexpected Releases response" }, 502));
        const assets = releases.flatMap(release => (release.assets || [])
          .filter(asset => /\.(apk|xapk)$/i.test(asset.name))
          .map(asset => ({ id: asset.id, name: asset.name, size: asset.size, release: release.name || release.tag_name || "" })));
        return cors(request, env, json({ assets }));
      }

      if (request.method === "POST" && path === "/admin/apps") {
        const body = await request.json() as any;
        if (body.rightsConfirmed !== true || body.policyConfirmed !== true) return cors(request, env, json({ error: "Confirm distribution rights and APKRON content policy compliance" }, 400));
        const required = ["slug", "name", "description", "category", "version", "releaseAssetId"];
        if (required.some(k => typeof body[k] !== "string" || !body[k].trim())) return cors(request, env, json({ error: "Missing required app fields" }, 400));
        if (!/^[a-zA-Z0-9_-]{2,64}$/.test(body.slug) || !/^\d{1,15}$/.test(String(body.releaseAssetId))) return cors(request, env, json({ error: "Invalid slug or GitHub release asset ID" }, 400));
        if (!/^[A-Za-z0-9.+_-]{1,32}$/.test(body.version)) return cors(request, env, json({ error: "Invalid version format" }, 400));
        const declaredSize = Number(body.sizeBytes ?? 0);
        if (!Number.isSafeInteger(declaredSize) || declaredSize < 0) return cors(request, env, json({ error: "Invalid file size" }, 400));
        if (body.iconUrl && (typeof body.iconUrl !== "string" || !body.iconUrl.startsWith("https://"))) return cors(request, env, json({ error: "Icon URL must use HTTPS" }, 400));
        const assetId = Number(body.releaseAssetId);
        const assetResponse = await fetch(`https://api.github.com/repos/${env.GITHUB_RELEASES_REPO}/releases/assets/${assetId}`, {
          headers: {
            "Authorization": `Bearer ${env.GITHUB_RELEASES_TOKEN}`,
            "Accept": "application/vnd.github+json",
            "X-GitHub-Api-Version": "2022-11-28",
            "User-Agent": "APKRON"
          }
        });
        if (!assetResponse.ok) return cors(request, env, json({ error: "GitHub release asset not found or not accessible" }, 409));
        const asset = await assetResponse.json() as { size?: number; name?: string; content_type?: string };
        if (!asset.name || !/\.(apk|xapk)$/i.test(asset.name)) return cors(request, env, json({ error: "The selected GitHub release asset must be an APK or XAPK" }, 400));
        const fileType = body.fileType === "xapk" ? "xapk" : body.fileType === "apk" ? "apk" : (asset.name.toLowerCase().endsWith(".xapk") ? "xapk" : "apk");
        const storedFileName = asset.name.replace(/\.(apk|xapk)$/i, `.${fileType}`);
        const sizeBytes = declaredSize > 0 ? declaredSize : Number(asset.size || 0);
        await env.DB.prepare(
          "INSERT INTO apps (slug,name,description,category,version,size_bytes,icon_url,r2_key,file_name,published,updated_at) VALUES (?,?,?,?,?,?,?,?,?,?,?) ON CONFLICT(slug) DO UPDATE SET name=excluded.name,description=excluded.description,category=excluded.category,version=excluded.version,size_bytes=excluded.size_bytes,icon_url=excluded.icon_url,r2_key=excluded.r2_key,file_name=excluded.file_name,published=excluded.published,updated_at=excluded.updated_at"
        ).bind(body.slug, body.name.trim(), body.description.trim(), body.category.trim(), body.version, sizeBytes, body.iconUrl || null, String(assetId), storedFileName, body.published === false ? 0 : 1, Math.floor(Date.now()/1000)).run();
        return cors(request, env, json({ ok: true }));
      }

      if (request.method === "GET" && path === "/admin/apps") {
        const { results } = await env.DB.prepare("SELECT * FROM apps ORDER BY updated_at DESC").all();
        return cors(request, env, json({ apps: results || [] }));
      }



      return cors(request, env, json({ error: "Not found" }, 404));
    } catch (error) {
      return cors(request, env, json({ error: "Internal server error" }, 500));
    }
  }
};
