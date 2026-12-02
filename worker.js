// RootIndex API: one Cloudflare Worker, no dependencies.
// Needs: STG (R2 bucket binding), TURSO_URL (text), TURSO_TOKEN (secret).
// Optional: SIGNING_KEY (secret). Without it TURSO_TOKEN is used to sign install tokens.

const VERSION = "1.0.0";
const MAX_RAW = 192 * 1024 * 1024; // largest image accepted, after unzipping
const MAX_GZ = 96 * 1024 * 1024; // largest upload body (gzip)
const NEED_INSTALLS = 3; // independent installs that sent the real bytes
const NEED_NETWORKS = 2; // ... from at least this many different networks
const TICKET_TTL = 3600;
const HEX64 = /^[0-9a-f]{64}$/;

const enc = new TextEncoder();
const ascii = (s) => [...s].map((c) => c.charCodeAt(0));
const MAGIC = {
  android: ascii("ANDROID!"),
  vendor: ascii("VNDRBOOT"),
  avb: ascii("AVB0"),
  dtbo: [0xd7, 0xb7, 0xab, 0x1e],
};
// Only these partitions can ever be stored. Identity, calibration and user data are not on the list.
const PARTS = {
  boot: MAGIC.android,
  init_boot: MAGIC.android,
  recovery: MAGIC.android,
  vendor_boot: MAGIC.vendor,
  vendor_kernel_boot: MAGIC.vendor,
  dtbo: MAGIC.dtbo,
};
const partInfo = (n) => PARTS[n] || (/^vbmeta(_[a-z0-9]+){0,3}$/.test(n) ? MAGIC.avb : null);
const normPart = (n) => String(n || "").trim().toLowerCase().replace(/_(a|b)$/, "");

// ───────────────────────────── small helpers ─────────────────────────────

const CORS = {
  "access-control-allow-origin": "*",
  "access-control-allow-headers": "authorization,content-type",
  "access-control-allow-methods": "GET,POST,PUT,OPTIONS",
};
const json = (o, s = 200, h = {}) =>
  new Response(JSON.stringify(o), {
    status: s,
    headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store", ...CORS, ...h },
  });
const fail = (s, code, detail) => json({ error: code, ...(detail ? { detail } : {}) }, s);

const hex = (buf) => [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, "0")).join("");
const sha256Hex = async (s) => hex(await crypto.subtle.digest("SHA-256", enc.encode(s)));
const safeEq = (a, b) => {
  if (a.length !== b.length) return false;
  let d = 0;
  for (let i = 0; i < a.length; i++) d |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return d === 0;
};

let hmacKey = null;
async function hmac(env, msg) {
  if (!hmacKey) {
    hmacKey = await crypto.subtle.importKey(
      "raw",
      enc.encode("rootindex-v1:" + (env.SIGNING_KEY || env.TURSO_TOKEN)),
      { name: "HMAC", hash: "SHA-256" },
      false,
      ["sign"]
    );
  }
  return hex(await crypto.subtle.sign("HMAC", hmacKey, enc.encode(msg)));
}

// ───────────────────────────── Turso (HTTP pipeline) ─────────────────────────────

const tursoBase = (env) => env.TURSO_URL.trim().replace(/^libsql:\/\//, "https://").replace(/\/+$/, "");

function arg(v) {
  if (v === null || v === undefined) return { type: "null" };
  if (typeof v === "number") return Number.isInteger(v) ? { type: "integer", value: String(v) } : { type: "float", value: v };
  return { type: "text", value: String(v) };
}

// Runs the statements in order, in one round trip. Returns one array of row objects per statement.
async function pipeline(env, stmts) {
  const body = {
    requests: [
      ...stmts.map(([sql, args = []]) => ({ type: "execute", stmt: { sql, args: args.map(arg) } })),
      { type: "close" },
    ],
  };
  const r = await fetch(tursoBase(env) + "/v2/pipeline", {
    method: "POST",
    headers: { Authorization: "Bearer " + env.TURSO_TOKEN, "Content-Type": "application/json" },
    body: JSON.stringify(body),
  });
  if (!r.ok) throw new Error("turso http " + r.status + " " + (await r.text()).slice(0, 200));
  const data = await r.json();
  const out = [];
  for (const res of data.results.slice(0, stmts.length)) {
    if (res.type !== "ok") throw new Error("turso: " + ((res.error && res.error.message) || "error"));
    const rs = res.response.result;
    const cols = rs.cols.map((c) => c.name);
    out.push(
      rs.rows.map((row) =>
        Object.fromEntries(row.map((c, i) => [cols[i], c.type === "null" ? null : c.type === "integer" ? Number(c.value) : c.value]))
      )
    );
  }
  return out;
}
const q = async (env, sql, args) => (await pipeline(env, [[sql, args]]))[0];

const SCHEMA = [
  `CREATE TABLE IF NOT EXISTS meta (k TEXT PRIMARY KEY, v TEXT)`,
  `CREATE TABLE IF NOT EXISTS installs (id TEXT PRIMARY KEY, created INTEGER NOT NULL)`,
  `CREATE TABLE IF NOT EXISTS builds (
     build_key TEXT PRIMARY KEY,
     fingerprint TEXT NOT NULL,
     vbmeta_digest TEXT NOT NULL DEFAULT '',
     brand TEXT, manufacturer TEXT, model TEXT, device TEXT, product TEXT, board TEXT, region TEXT,
     display_id TEXT, incremental TEXT, android TEXT, sdk INTEGER, security_patch TEXT, slot TEXT,
     first_seen INTEGER NOT NULL, last_seen INTEGER NOT NULL)`,
  `CREATE INDEX IF NOT EXISTS ix_builds_fp ON builds(fingerprint)`,
  `CREATE INDEX IF NOT EXISTS ix_builds_model ON builds(brand, model)`,
  `CREATE INDEX IF NOT EXISTS ix_builds_device ON builds(device)`,
  `CREATE TABLE IF NOT EXISTS blobs (
     sha256 TEXT PRIMARY KEY,
     size INTEGER NOT NULL,
     gz_size INTEGER,
     state TEXT NOT NULL DEFAULT 'pending',
     created INTEGER NOT NULL,
     stored INTEGER)`,
  `CREATE TABLE IF NOT EXISTS build_images (
     build_key TEXT NOT NULL, part TEXT NOT NULL, sha256 TEXT NOT NULL,
     installs INTEGER NOT NULL DEFAULT 0, networks INTEGER NOT NULL DEFAULT 0,
     first_seen INTEGER NOT NULL, last_seen INTEGER NOT NULL,
     PRIMARY KEY (build_key, part, sha256))`,
  `CREATE INDEX IF NOT EXISTS ix_bi_sha ON build_images(sha256)`,
  `CREATE TABLE IF NOT EXISTS reports (
     install_id TEXT NOT NULL, build_key TEXT NOT NULL, part TEXT NOT NULL, sha256 TEXT NOT NULL,
     net TEXT, ts INTEGER NOT NULL,
     PRIMARY KEY (install_id, build_key, part, sha256))`,
  `CREATE TABLE IF NOT EXISTS limits (k TEXT PRIMARY KEY, n INTEGER NOT NULL, ts INTEGER NOT NULL)`,
  `INSERT OR IGNORE INTO meta(k, v) VALUES ('schema', '1')`,
];
let schemaReady = null;
function ensureSchema(env) {
  if (!schemaReady) {
    schemaReady = pipeline(env, SCHEMA.map((s) => [s])).catch((e) => {
      schemaReady = null;
      throw e;
    });
  }
  return schemaReady;
}

// ───────────────────────────── identity, tokens, limits ─────────────────────────────

async function netOf(env, req) {
  return (await hmac(env, "net:" + (req.headers.get("CF-Connecting-IP") || "?"))).slice(0, 12);
}

async function who(req, env) {
  const m = (req.headers.get("authorization") || "").match(/^Bearer ([0-9a-f]{32})\.([0-9a-f]{32})$/);
  if (!m) return null;
  return safeEq((await hmac(env, m[1])).slice(0, 32), m[2]) ? { id: m[1] } : null;
}

async function hit(env, ctx, key, max, windowSec) {
  const now = Math.floor(Date.now() / 1000);
  const k = key + ":" + Math.floor(now / windowSec);
  const [r] = await q(env, "INSERT INTO limits(k, n, ts) VALUES (?, 1, ?) ON CONFLICT(k) DO UPDATE SET n = n + 1 RETURNING n", [k, now]);
  if (Math.random() < 0.02) ctx.waitUntil(q(env, "DELETE FROM limits WHERE ts < ?", [now - 86400]).catch(() => {}));
  return r.n <= max;
}

async function ticketFor(env, id, key, part, sha, exp) {
  return exp + "." + (await hmac(env, `t|${id}|${key}|${part}|${sha}|${exp}`)).slice(0, 32);
}
async function ticketOk(env, id, key, part, sha, ticket) {
  const exp = Number(String(ticket).split(".")[0]);
  if (!Number.isInteger(exp) || exp < Math.floor(Date.now() / 1000)) return false;
  return safeEq(await ticketFor(env, id, key, part, sha, exp), String(ticket));
}

function cleanIdentity(i) {
  if (!i || typeof i !== "object") return null;
  const s = (v, m) => String(v ?? "").trim().slice(0, m);
  const fingerprint = s(i.fingerprint, 300);
  if (fingerprint.length < 10) return null;
  const vbmeta_digest = s(i.vbmeta_digest, 128).toLowerCase();
  if (vbmeta_digest && !/^[0-9a-f]{40,128}$/.test(vbmeta_digest)) return null;
  const sdk = Number.isInteger(i.sdk) && i.sdk > 0 && i.sdk < 100 ? i.sdk : null;
  return {
    fingerprint, vbmeta_digest, sdk,
    brand: s(i.brand, 60), manufacturer: s(i.manufacturer, 60), model: s(i.model, 80),
    device: s(i.device, 80), product: s(i.product, 80), board: s(i.board, 80), region: s(i.region, 40),
    display_id: s(i.display_id, 120), incremental: s(i.incremental, 80), android: s(i.android, 20),
    security_patch: s(i.security_patch, 20), slot: s(i.slot, 4).replace(/^_/, ""),
  };
}
const buildKeyOf = (fingerprint, vbmetaDigest) => sha256Hex(fingerprint + "|" + (vbmetaDigest || "").toLowerCase());

const tierOf = (r) => (r.installs >= NEED_INSTALLS && r.networks >= NEED_NETWORKS ? "confirmed" : "unverified");

// ───────────────────────────── endpoints ─────────────────────────────

async function health(env) {
  const c = { version: VERSION, stg: !!env.STG, turso_url: !!env.TURSO_URL, turso_token: !!env.TURSO_TOKEN };
  if (c.stg && c.turso_url && c.turso_token) {
    try {
      await ensureSchema(env);
      await q(env, "SELECT 1 AS ok");
      c.db = "ok";
    } catch (e) {
      c.db = "error: " + String(e.message).slice(0, 160);
    }
    try {
      await env.STG.list({ limit: 1 });
      c.r2 = "ok";
    } catch (e) {
      c.r2 = "error: " + String(e.message).slice(0, 160);
    }
  }
  c.ok = c.db === "ok" && c.r2 === "ok";
  return json(c, c.ok ? 200 : 503);
}

async function register(req, env, ctx) {
  if (!(await hit(env, ctx, "reg:" + (await netOf(env, req)), 20, 3600))) return fail(429, "rate_limited");
  const id = crypto.randomUUID().replace(/-/g, "");
  await q(env, "INSERT INTO installs(id, created) VALUES (?, ?)", [id, Math.floor(Date.now() / 1000)]);
  return json({ install_id: id, token: id + "." + (await hmac(env, id)).slice(0, 32) });
}

async function imagesOf(env, key) {
  const rows = await q(
    env,
    `SELECT bi.part, bi.sha256, bi.installs, bi.networks, b.size
       FROM build_images bi JOIN blobs b ON b.sha256 = bi.sha256
      WHERE bi.build_key = ? AND b.state = 'stored'
      ORDER BY bi.part, bi.installs DESC, bi.first_seen ASC`,
    [key]
  );
  const count = {};
  for (const r of rows) count[r.part] = (count[r.part] || 0) + 1;
  const seen = {};
  return rows.map((r) => {
    const first = !seen[r.part];
    seen[r.part] = true;
    return {
      part: r.part, sha256: r.sha256, size: r.size, installs: r.installs, networks: r.networks,
      tier: tierOf(r), conflict: count[r.part] > 1, recommended: first,
      download: "/v1/blob/" + r.sha256,
    };
  });
}

const pubBuild = (b) => ({
  build_key: b.build_key, fingerprint: b.fingerprint, vbmeta_digest: b.vbmeta_digest, brand: b.brand,
  manufacturer: b.manufacturer, model: b.model, device: b.device, product: b.product, board: b.board,
  region: b.region, display_id: b.display_id, incremental: b.incremental, android: b.android, sdk: b.sdk,
  security_patch: b.security_patch, first_seen: b.first_seen, last_seen: b.last_seen,
});

async function match(env, p) {
  const fingerprint = (p.get("fingerprint") || "").trim();
  const vd = (p.get("vbmeta_digest") || "").trim().toLowerCase();
  const out = { exact: null, same_fingerprint: [], other_builds: [] };
  let brand = p.get("brand") || "", model = p.get("model") || "";
  if (fingerprint) {
    if (vd) {
      const key = await buildKeyOf(fingerprint, vd);
      const [b] = await q(env, "SELECT * FROM builds WHERE build_key = ?", [key]);
      if (b) {
        out.exact = { build: pubBuild(b), images: await imagesOf(env, key) };
        brand = brand || b.brand;
        model = model || b.model;
      }
    }
    const same = await q(env, "SELECT * FROM builds WHERE fingerprint = ? AND build_key != ? ORDER BY last_seen DESC LIMIT 10", [
      fingerprint,
      out.exact ? out.exact.build.build_key : "",
    ]);
    out.same_fingerprint = same.map(pubBuild);
    if (!model && same[0]) {
      brand = brand || same[0].brand;
      model = same[0].model;
    }
  }
  if (model) {
    const rows = await q(
      env,
      `SELECT build_key, fingerprint, display_id, incremental, android, security_patch
         FROM builds WHERE model = ? COLLATE NOCASE AND (? = '' OR brand = ? COLLATE NOCASE)
         ORDER BY security_patch DESC, last_seen DESC LIMIT 20`,
      [model, brand, brand]
    );
    out.other_builds = rows;
  }
  return json(out);
}

async function listBuilds(env, p) {
  const where = [], args = [];
  for (const f of ["brand", "model", "device"]) {
    const v = (p.get(f) || "").trim();
    if (v) {
      where.push(`${f} = ? COLLATE NOCASE`);
      args.push(v);
    }
  }
  const limit = Math.min(Math.max(parseInt(p.get("limit") || "50", 10) || 50, 1), 200);
  const rows = await q(
    env,
    `SELECT build_key, fingerprint, brand, model, device, display_id, android, security_patch, last_seen,
            (SELECT COUNT(DISTINCT bi.part) FROM build_images bi JOIN blobs b ON b.sha256 = bi.sha256
              WHERE bi.build_key = builds.build_key AND b.state = 'stored') AS images
       FROM builds ${where.length ? "WHERE " + where.join(" AND ") : ""}
      ORDER BY last_seen DESC LIMIT ${limit}`,
    args
  );
  return json({ builds: rows });
}

async function stats(env) {
  const [r] = await q(
    env,
    `SELECT (SELECT COUNT(*) FROM builds) AS builds,
            (SELECT COUNT(*) FROM blobs WHERE state = 'stored') AS files,
            (SELECT COALESCE(SUM(size), 0) FROM blobs WHERE state = 'stored') AS raw_bytes,
            (SELECT COALESCE(SUM(gz_size), 0) FROM blobs WHERE state = 'stored') AS stored_bytes,
            (SELECT COUNT(*) FROM build_images WHERE installs >= ? AND networks >= ?) AS confirmed,
            (SELECT COUNT(*) FROM installs) AS installs`,
    [NEED_INSTALLS, NEED_NETWORKS]
  );
  return json(r, 200, { "cache-control": "public, max-age=60" });
}

// An app says "this build has these images". The reply says, per image, whether the server wants the bytes.
async function report(req, env, ctx, me) {
  if (!(await hit(env, ctx, "rep:" + me.id, 120, 3600))) return fail(429, "rate_limited");
  let body;
  try {
    body = await req.json();
  } catch {
    return fail(400, "bad_json");
  }
  const id = cleanIdentity(body.identity);
  if (!id || !id.model) return fail(400, "bad_identity");
  const list = Array.isArray(body.images) ? body.images : [];
  if (!list.length || list.length > 16) return fail(400, "bad_images");
  const imgs = new Map();
  for (const it of list) {
    const part = normPart(it && it.part);
    const sha = String((it && it.sha256) || "").toLowerCase();
    const size = Number(it && it.size);
    if (!partInfo(part)) return fail(400, "partition_not_allowed", String(it && it.part));
    if (!HEX64.test(sha) || !Number.isInteger(size) || size < 1 || size > MAX_RAW) return fail(400, "bad_image", part);
    imgs.set(part, { part, sha, size });
  }

  const key = await buildKeyOf(id.fingerprint, id.vbmeta_digest);
  const now = Math.floor(Date.now() / 1000);
  const st = [
    [
      `INSERT INTO builds(build_key, fingerprint, vbmeta_digest, brand, manufacturer, model, device, product, board, region,
                         display_id, incremental, android, sdk, security_patch, slot, first_seen, last_seen)
       VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
       ON CONFLICT(build_key) DO UPDATE SET last_seen = excluded.last_seen`,
      [key, id.fingerprint, id.vbmeta_digest, id.brand, id.manufacturer, id.model, id.device, id.product, id.board, id.region,
       id.display_id, id.incremental, id.android, id.sdk, id.security_patch, id.slot, now, now],
    ],
  ];
  for (const m of imgs.values()) {
    st.push(["INSERT OR IGNORE INTO blobs(sha256, size, state, created) VALUES (?, ?, 'pending', ?)", [m.sha, m.size, now]]);
    st.push(["INSERT OR IGNORE INTO build_images(build_key, part, sha256, first_seen, last_seen) VALUES (?,?,?,?,?)", [key, m.part, m.sha, now, now]]);
  }
  await pipeline(env, st);

  const shas = [...new Set([...imgs.values()].map((m) => m.sha))];
  const [blobs, pairs, mine] = await pipeline(env, [
    [`SELECT sha256, size, state FROM blobs WHERE sha256 IN (${shas.map(() => "?").join(",")})`, shas],
    ["SELECT part, sha256, installs, networks FROM build_images WHERE build_key = ?", [key]],
    ["SELECT part, sha256 FROM reports WHERE install_id = ? AND build_key = ?", [me.id, key]],
  ]);
  const blobBy = Object.fromEntries(blobs.map((b) => [b.sha256, b]));
  const pairBy = Object.fromEntries(pairs.map((r) => [r.part + "|" + r.sha256, r]));
  const done = new Set(mine.map((r) => r.part + "|" + r.sha256));

  const exp = now + TICKET_TTL;
  const result = [];
  for (const m of imgs.values()) {
    const b = blobBy[m.sha];
    if (!b || b.size !== m.size) return fail(409, "size_conflict", m.part);
    if (b.state === "revoked") {
      result.push({ part: m.part, sha256: m.sha, status: "revoked" });
      continue;
    }
    const pair = pairBy[m.part + "|" + m.sha];
    if (done.has(m.part + "|" + m.sha)) {
      result.push({ part: m.part, sha256: m.sha, status: "counted" });
    } else if (b.state === "stored" && pair && tierOf(pair) === "confirmed") {
      result.push({ part: m.part, sha256: m.sha, status: "have" });
    } else {
      const ticket = await ticketFor(env, me.id, key, m.part, m.sha, exp);
      result.push({
        part: m.part, sha256: m.sha, status: "upload", max_gzip_bytes: MAX_GZ,
        upload_url: `/v1/blob/${m.sha}?build=${key}&part=${m.part}&ticket=${ticket}`,
      });
    }
  }
  return json({ build_key: key, images: result });
}

// The bytes. The server unzips, hashes, checks the header magic and only then keeps anything.
async function putBlob(req, env, ctx, me, sha) {
  const url = new URL(req.url);
  const key = url.searchParams.get("build") || "";
  const part = normPart(url.searchParams.get("part"));
  const info = partInfo(part);
  if (!HEX64.test(sha) || !HEX64.test(key) || !info) return fail(400, "bad_request");
  if (!(await ticketOk(env, me.id, key, part, sha, url.searchParams.get("ticket") || ""))) return fail(403, "bad_ticket");
  const netId = await netOf(env, req);
  if (!(await hit(env, ctx, "up:" + me.id, 60, 3600)) || !(await hit(env, ctx, "upnet:" + netId, 300, 86400))) return fail(429, "rate_limited");

  const len = Number(req.headers.get("content-length") || 0);
  if (!len) return fail(411, "length_required");
  if (len > MAX_GZ) return fail(413, "too_large");

  const [row] = await q(env, "SELECT size, state FROM blobs WHERE sha256 = ?", [sha]);
  if (!row) return fail(404, "not_declared");
  if (row.state === "revoked") return fail(410, "revoked");
  const gz = await req.arrayBuffer();
  if (gz.byteLength > MAX_GZ) return fail(413, "too_large");

  let size = 0, headLen = 0;
  const head = new Uint8Array(16);
  const counter = new TransformStream({
    transform(chunk, ctl) {
      if (headLen < 16) {
        const n = Math.min(16 - headLen, chunk.length);
        head.set(chunk.subarray(0, n), headLen);
        headLen += n;
      }
      size += chunk.length;
      if (size > MAX_RAW || size > row.size) throw new Error("too_big");
      ctl.enqueue(chunk);
    },
  });
  const ds = new crypto.DigestStream("SHA-256");
  ds.digest.catch(() => {});
  try {
    await new Response(gz).body.pipeThrough(new DecompressionStream("gzip")).pipeThrough(counter).pipeTo(ds);
  } catch {
    return fail(400, "bad_gzip_or_size");
  }
  if (hex(await ds.digest) !== sha) return fail(422, "hash_mismatch");
  if (size !== row.size) return fail(422, "size_mismatch");
  if (!info.every((b, i) => head[i] === b)) return fail(422, "bad_magic");

  const objKey = `blobs/${sha.slice(0, 2)}/${sha}.gz`;
  if (!(await env.STG.head(objKey))) {
    await env.STG.put(objKey, gz, {
      httpMetadata: { contentType: "application/gzip" },
      customMetadata: { sha256: sha, raw_size: String(size) },
    });
  }
  const now = Math.floor(Date.now() / 1000);
  const [, , , res] = await pipeline(env, [
    ["UPDATE blobs SET state = 'stored', gz_size = ?, stored = COALESCE(stored, ?) WHERE sha256 = ? AND state != 'revoked'", [gz.byteLength, now, sha]],
    ["INSERT OR IGNORE INTO reports(install_id, build_key, part, sha256, net, ts) VALUES (?,?,?,?,?,?)", [me.id, key, part, sha, netId, now]],
    [
      `UPDATE build_images SET
         installs = (SELECT COUNT(DISTINCT install_id) FROM reports WHERE build_key = ? AND part = ? AND sha256 = ?),
         networks = (SELECT COUNT(DISTINCT net) FROM reports WHERE build_key = ? AND part = ? AND sha256 = ?),
         last_seen = ?
       WHERE build_key = ? AND part = ? AND sha256 = ?`,
      [key, part, sha, key, part, sha, now, key, part, sha],
    ],
    ["SELECT installs, networks FROM build_images WHERE build_key = ? AND part = ? AND sha256 = ?", [key, part, sha]],
  ]);
  const r = res[0] || { installs: 0, networks: 0 };
  return json({ ok: true, tier: tierOf(r), installs: r.installs, networks: r.networks });
}

async function getBlob(env, sha, url) {
  if (!HEX64.test(sha)) return fail(400, "bad_hash");
  const [row] = await q(env, "SELECT size, state FROM blobs WHERE sha256 = ?", [sha]);
  if (!row || row.state === "pending") return fail(404, "not_found");
  if (row.state === "revoked") return fail(410, "revoked");
  const obj = await env.STG.get(`blobs/${sha.slice(0, 2)}/${sha}.gz`);
  if (!obj) return fail(404, "not_found");
  const base = { ...CORS, "cache-control": "public, max-age=31536000, immutable", "x-sha256": sha, "x-raw-size": String(row.size) };
  if (url.searchParams.get("decompress") === "1") {
    const name = (url.searchParams.get("name") || sha.slice(0, 12)).replace(/[^A-Za-z0-9._-]/g, "_");
    return new Response(obj.body.pipeThrough(new DecompressionStream("gzip")), {
      headers: { ...base, "content-type": "application/octet-stream", "content-length": String(row.size), "content-disposition": `attachment; filename="${name}.img"` },
    });
  }
  return new Response(obj.body, {
    headers: { ...base, "content-type": "application/gzip", "content-length": String(obj.size), etag: `"${sha}"` },
  });
}

// ───────────────────────────── router ─────────────────────────────

export default {
  async fetch(req, env, ctx) {
    const url = new URL(req.url);
    const path = url.pathname.replace(/\/+$/, "") || "/";
    const m = req.method;
    try {
      if (m === "OPTIONS") return new Response(null, { status: 204, headers: CORS });
      if (path === "/") {
        return json({
          name: "RootIndex API", version: VERSION,
          endpoints: ["GET /v1/health", "POST /v1/register", "GET /v1/match", "GET /v1/builds", "GET /v1/build/:key",
                      "GET /v1/stats", "POST /v1/report", "PUT /v1/blob/:sha256", "GET /v1/blob/:sha256"],
        });
      }
      if (path === "/v1/health") return await health(env);

      const missing = ["STG", "TURSO_URL", "TURSO_TOKEN"].filter((k) => !env[k]);
      if (missing.length) return fail(500, "misconfigured", "missing: " + missing.join(", "));
      await ensureSchema(env);

      if (path === "/v1/register" && m === "POST") return await register(req, env, ctx);
      if (path === "/v1/match" && m === "GET") return await match(env, url.searchParams);
      if (path === "/v1/builds" && m === "GET") return await listBuilds(env, url.searchParams);
      if (path === "/v1/stats" && m === "GET") return await stats(env);

      let g;
      if ((g = path.match(/^\/v1\/build\/([0-9a-f]{64})$/)) && m === "GET") {
        const [b] = await q(env, "SELECT * FROM builds WHERE build_key = ?", [g[1]]);
        return b ? json({ build: pubBuild(b), images: await imagesOf(env, g[1]) }) : fail(404, "not_found");
      }
      if ((g = path.match(/^\/v1\/blob\/([0-9a-f]{64})$/))) {
        if (m === "GET") return await getBlob(env, g[1], url);
        if (m === "PUT") {
          const me = await who(req, env);
          return me ? await putBlob(req, env, ctx, me, g[1]) : fail(401, "unauthorized");
        }
      }
      if (path === "/v1/report" && m === "POST") {
        const me = await who(req, env);
        return me ? await report(req, env, ctx, me) : fail(401, "unauthorized");
      }
      return fail(404, "not_found");
    } catch (e) {
      return fail(500, "internal", String((e && e.message) || e).slice(0, 200));
    }
  },
};
