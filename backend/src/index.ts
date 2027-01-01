export interface Env {
  DB: D1Database;
  APK_BUCKET: R2Bucket;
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
async function requireLicense(request: Request, env: Env) {
  const key = request.headers.get("X-License-Key") || (await request.json().catch(() => ({})) as any).license;
  if (typeof key !== "string" || key.length < 8) return null;
  return activeLicense(key, env);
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
          "SELECT id, slug, name, description, category, version, size_bytes, icon_url, updated_at FROM apps WHERE published = 1 ORDER BY updated_at DESC"
        ).all();
        return cors(request, env, json({ apps: results || [] }));
      }

      const downloadMatch = path.match(/^\/api\/apps\/([a-zA-Z0-9_-]+)\/download$/);
      if (request.method === "GET" && downloadMatch) {
        const key = request.headers.get("X-License-Key") || url.searchParams.get("license") || "";
        const license = await activeLicense(key, env);
        if (!license || !license.activated_at) return cors(request, env, json({ error: "Active license required" }, 403));
        const app = await env.DB.prepare("SELECT name, version, r2_key FROM apps WHERE slug = ? AND published = 1")
          .bind(downloadMatch[1]).first<any>();
        if (!app) return cors(request, env, json({ error: "App not found" }, 404));
        const object = await env.APK_BUCKET.get(app.r2_key);
        if (!object) return cors(request, env, json({ error: "APK file unavailable" }, 404));
        const headers = new Headers();
        object.writeHttpMetadata(headers);
        headers.set("Content-Type", "application/vnd.android.package-archive");
        headers.set("Content-Disposition", `attachment; filename="${downloadMatch[1]}-${app.version}.apk"`);
        headers.set("Cache-Control", "private, no-store");
        return cors(request, env, new Response(object.body, { headers }));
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

      if (request.method === "POST" && path === "/admin/apps") {
        const body = await request.json() as any;
        if (body.rightsConfirmed !== true || body.policyConfirmed !== true) return cors(request, env, json({ error: "Confirm distribution rights and APKRON content policy compliance" }, 400));
        const required = ["slug", "name", "description", "category", "version", "r2Key"];
        if (required.some(k => typeof body[k] !== "string" || !body[k].trim())) return cors(request, env, json({ error: "Missing required app fields" }, 400));
        if (!/^[a-zA-Z0-9_-]{2,64}$/.test(body.slug) || !/^apks\/[a-zA-Z0-9_./-]{1,175}$/.test(body.r2Key) || body.r2Key.includes("..")) return cors(request, env, json({ error: "Invalid slug or R2 key (use apks/...)" }, 400));
        if (!/^[A-Za-z0-9.+_-]{1,32}$/.test(body.version)) return cors(request, env, json({ error: "Invalid version format" }, 400));
        const declaredSize = Number(body.sizeBytes ?? 0);
        if (!Number.isSafeInteger(declaredSize) || declaredSize < 0) return cors(request, env, json({ error: "Invalid file size" }, 400));
        if (body.iconUrl && (typeof body.iconUrl !== "string" || !body.iconUrl.startsWith("https://"))) return cors(request, env, json({ error: "Icon URL must use HTTPS" }, 400));
        const storedObject = await env.APK_BUCKET.head(body.r2Key);
        if (!storedObject) return cors(request, env, json({ error: "Upload the APK to R2 before publishing it" }, 409));
        const sizeBytes = declaredSize > 0 ? declaredSize : storedObject.size;
        await env.DB.prepare(
          "INSERT INTO apps (slug,name,description,category,version,size_bytes,icon_url,r2_key,published,updated_at) VALUES (?,?,?,?,?,?,?,?,?,?) ON CONFLICT(slug) DO UPDATE SET name=excluded.name,description=excluded.description,category=excluded.category,version=excluded.version,size_bytes=excluded.size_bytes,icon_url=excluded.icon_url,r2_key=excluded.r2_key,published=excluded.published,updated_at=excluded.updated_at"
        ).bind(body.slug, body.name.trim(), body.description.trim(), body.category.trim(), body.version, sizeBytes, body.iconUrl || null, body.r2Key, body.published === false ? 0 : 1, Math.floor(Date.now()/1000)).run();
        return cors(request, env, json({ ok: true }));
      }

      if (request.method === "GET" && path === "/admin/apps") {
        const { results } = await env.DB.prepare("SELECT * FROM apps ORDER BY updated_at DESC").all();
        return cors(request, env, json({ apps: results || [] }));
      }

      if (request.method === "POST" && path.startsWith("/admin/upload/")) {
        let key: string;
        try { key = decodeURIComponent(path.slice("/admin/upload/".length)); }
        catch { return cors(request, env, json({ error: "Invalid object key encoding" }, 400)); }
        if (!key.startsWith("apks/") || !/^[a-zA-Z0-9_./-]{1,180}$/.test(key) || key.includes("..")) return cors(request, env, json({ error: "Invalid object key; use apks/..." }, 400));
        const type = request.headers.get("Content-Type") || "";
        if (!type.includes("application/vnd.android.package-archive") && !type.includes("application/octet-stream")) return cors(request, env, json({ error: "Send an APK file as binary" }, 415));
        const length = Number(request.headers.get("Content-Length") || 0);
        if (length > 100 * 1024 * 1024) return cors(request, env, json({ error: "APK exceeds 100 MB limit" }, 413));
        if (!request.body) return cors(request, env, json({ error: "APK body is empty" }, 400));
        await env.APK_BUCKET.put(key, request.body, { httpMetadata: { contentType: "application/vnd.android.package-archive" } });
        return cors(request, env, json({ ok: true, key }));
      }

      return cors(request, env, json({ error: "Not found" }, 404));
    } catch (error) {
      return cors(request, env, json({ error: "Internal server error" }, 500));
    }
  }
};
