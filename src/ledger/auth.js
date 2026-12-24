// Cloudflare Access RS256 JWT verification + optional Bearer API token
// Defense-in-depth inside Worker, using native Web Crypto API.

const JWKS_TTL_MS = 15 * 60 * 1000;
const jwksCache = new Map();

function base64UrlToUint8Array(b64url) {
  const padLen = (4 - (b64url.length % 4)) % 4;
  const b64 = (b64url + "=".repeat(padLen)).replace(/-/g, "+").replace(/_/g, "/");
  const bin = atob(b64);
  const arr = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) arr[i] = bin.charCodeAt(i);
  return arr;
}

function decodeJwtPart(b64url) {
  return JSON.parse(new TextDecoder().decode(base64UrlToUint8Array(b64url)));
}

function getCookie(cookieHeader, name) {
  if (!cookieHeader) return null;
  for (const part of cookieHeader.split(";")) {
    const idx = part.indexOf("=");
    if (idx === -1) continue;
    if (part.slice(0, idx).trim() === name) {
      return decodeURIComponent(part.slice(idx + 1).trim());
    }
  }
  return null;
}

async function timingSafeEqualStr(a, b) {
  if (typeof a !== "string" || typeof b !== "string") return false;
  const enc = new TextEncoder();
  const [ha, hb] = await Promise.all([
    crypto.subtle.digest("SHA-256", enc.encode(a)),
    crypto.subtle.digest("SHA-256", enc.encode(b)),
  ]);
  return crypto.subtle.timingSafeEqual(ha, hb);
}

async function fetchJwks(teamDomain, forceRefresh = false) {
  const host = teamDomain.replace(/^https?:\/\//i, "").replace(/\/+$/, "");
  const now = Date.now();
  const cached = jwksCache.get(host);
  if (!forceRefresh && cached && now - cached.fetchedAt < JWKS_TTL_MS) {
    return cached.keys;
  }

  const res = await fetch(`https://${host}/cdn-cgi/access/certs`, {
    cf: { cacheTtl: 900, cacheEverything: true },
  });
  if (!res.ok) {
    throw new Error(`Failed to fetch Access certs (${res.status})`);
  }
  const data = await res.json();
  const keys = new Map();
  for (const jwk of data.keys || []) {
    if (jwk.kty === "RSA" && jwk.kid) {
      const cryptoKey = await crypto.subtle.importKey(
        "jwk",
        jwk,
        { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
        false,
        ["verify"]
      );
      keys.set(jwk.kid, cryptoKey);
    }
  }
  jwksCache.set(host, { keys, fetchedAt: now });
  return keys;
}

export async function authenticateRequest(request, env) {
  const teamDomain = (env.ACCESS_TEAM_DOMAIN || "").replace(/^https?:\/\//i, "").replace(/\/+$/, "");
  const expectedAud = (env.ACCESS_AUD || "").trim();
  const ownerEmail = (env.OWNER_EMAIL || "").toLowerCase().trim();

  // Local dev bypass strictly limited to localhost
  const url = new URL(request.url);
  if (
    env.DEV_BYPASS_AUTH === "true" &&
    (url.hostname === "localhost" || url.hostname === "127.0.0.1")
  ) {
    return { ok: true, email: ownerEmail || "local@dev", source: "dev-bypass" };
  }

  // Optional API token (for iOS Shortcuts / quick entry)
  if (env.API_TOKEN) {
    const authHeader = request.headers.get("Authorization") || "";
    const bearer = authHeader.match(/^Bearer\s+(.+)$/i)?.[1]?.trim() || request.headers.get("X-API-Key")?.trim();
    if (bearer && (await timingSafeEqualStr(bearer, env.API_TOKEN))) {
      return { ok: true, email: ownerEmail || "api-token", source: "api-token" };
    }
  }

  const token =
    request.headers.get("Cf-Access-Jwt-Assertion") ||
    getCookie(request.headers.get("Cookie"), "CF_Authorization");

  if (!token) {
    return { ok: false, status: 401, error: "需要通过 Cloudflare Access 登录后访问。" };
  }

  const segments = token.split(".");
  if (segments.length !== 3) {
    return { ok: false, status: 401, error: "Access 凭据格式无效。" };
  }

  let header;
  let payload;
  try {
    header = decodeJwtPart(segments[0]);
    payload = decodeJwtPart(segments[1]);
  } catch {
    return { ok: false, status: 401, error: "Access 凭据解析失败。" };
  }

  if (header.alg !== "RS256" || !header.kid) {
    return { ok: false, status: 401, error: "不支持的 Access 签名算法。" };
  }

  const nowSec = Math.floor(Date.now() / 1000);
  if (typeof payload.exp === "number" && payload.exp < nowSec - 30) {
    return { ok: false, status: 401, error: "登录会话已过期，请刷新页面重新验证。" };
  }
  if (typeof payload.nbf === "number" && payload.nbf > nowSec + 60) {
    return { ok: false, status: 401, error: "Access 凭据尚未生效。" };
  }

  if (teamDomain) {
    const expectedIss = `https://${teamDomain}`;
    if (payload.iss !== expectedIss) {
      return { ok: false, status: 403, error: "Access 签发域不匹配。" };
    }
  }

  if (expectedAud) {
    const audList = Array.isArray(payload.aud) ? payload.aud : [payload.aud];
    if (!audList.includes(expectedAud)) {
      return { ok: false, status: 403, error: "Access 应用受众不匹配。" };
    }
  }

  try {
    let keys = await fetchJwks(teamDomain, false);
    let key = keys.get(header.kid);
    if (!key) {
      keys = await fetchJwks(teamDomain, true);
      key = keys.get(header.kid);
    }
    if (!key) {
      return { ok: false, status: 401, error: "未找到对应的 Access 验签公钥。" };
    }

    const signedData = new TextEncoder().encode(`${segments[0]}.${segments[1]}`);
    const signature = base64UrlToUint8Array(segments[2]);
    const valid = await crypto.subtle.verify("RSASSA-PKCS1-v1_5", key, signature, signedData);
    if (!valid) {
      return { ok: false, status: 401, error: "Access 凭据签名验证失败。" };
    }
  } catch (err) {
    return { ok: false, status: 503, error: `Access 验签服务暂不可用: ${err.message}` };
  }

  const email = String(payload.email || request.headers.get("Cf-Access-Authenticated-User-Email") || "")
    .toLowerCase()
    .trim();

  if (ownerEmail && email && email !== ownerEmail) {
    return { ok: false, status: 403, error: "当前账号无权访问此记账本。" };
  }

  return {
    ok: true,
    email: email || ownerEmail || "owner",
    source: "cloudflare-access",
  };
}
