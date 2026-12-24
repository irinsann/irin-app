
export function json(data, status = 200, extraHeaders = {}) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store", ...extraHeaders },
  });
}
export function errorJson(message, status = 400, code = "BAD_REQUEST") {
  return json({ error: message, code }, status);
}
export function logEvent(level, event, details = {}) {
  const fn = level === "error" ? console.error : console.log;
  fn(JSON.stringify({ level, event, ts: new Date().toISOString(), ...details }));
}
export function generateId(prefix = "id") {
  const ts = Date.now().toString(36).padStart(9, "0");
  const bytes = new Uint8Array(6);
  crypto.getRandomValues(bytes);
  const rand = Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
  return `${prefix}_${ts}_${rand}`;
}
export async function md5Hex(arrayBuffer) {
  const hashBuf = await crypto.subtle.digest("MD5", arrayBuffer);
  return Array.from(new Uint8Array(hashBuf), (b) => b.toString(16).padStart(2, "0")).join("");
}
export function toCents(val) {
  if (val === null || val === undefined || val === "") return 0;
  const num = typeof val === "string" ? Number(val.replace(/[,，\s¥￥]/g, "")) : Number(val);
  if (!Number.isFinite(num)) return NaN;
  return Math.round(num * 100);
}
export function getOffsetMinutes(env) {
  const n = Number(env.TIMEZONE_OFFSET_MINUTES);
  return Number.isFinite(n) ? n : 480;
}
export function getLocalDateParts(date = new Date(), offsetMin = 480) {
  const shifted = new Date(date.getTime() + offsetMin * 60 * 1000);
  const y = shifted.getUTCFullYear();
  const m = String(shifted.getUTCMonth() + 1).padStart(2, "0");
  const d = String(shifted.getUTCDate()).padStart(2, "0");
  const hh = String(shifted.getUTCHours()).padStart(2, "0");
  const mm = String(shifted.getUTCMinutes()).padStart(2, "0");
  return { year: String(y), month: `${y}-${m}`, date: `${y}-${m}-${d}`, time: `${hh}:${mm}` };
}
export function isValidDateStr(s) {
  return typeof s === "string" && /^\d{4}-\d{2}-\d{2}$/.test(s);
}
export function isValidMonthStr(s) {
  return typeof s === "string" && /^\d{4}-\d{2}$/.test(s);
}
export function addMonths(ym, delta) {
  const [yStr, mStr] = ym.split("-");
  const total = Number(yStr) * 12 + (Number(mStr) - 1) + delta;
  const ny = Math.floor(total / 12);
  const nm = (total % 12) + 1;
  return `${String(ny).padStart(4, "0")}-${String(nm).padStart(2, "0")}`;
}
export function clampDueDate(ym, dueDay) {
  const [yStr, mStr] = ym.split("-");
  const y = Number(yStr);
  const m = Number(mStr);
  const lastDay = new Date(Date.UTC(y, m, 0)).getUTCDate();
  const day = Math.max(1, Math.min(lastDay, Math.round(Number(dueDay) || 10)));
  return `${ym}-${String(day).padStart(2, "0")}`;
}
export function splitInstallmentAmounts(principalCents, feeTotalCents, totalPeriods) {
  const basePrincipal = Math.floor(principalCents / totalPeriods);
  const remPrincipal = principalCents - basePrincipal * totalPeriods;
  const baseFee = Math.floor(feeTotalCents / totalPeriods);
  const remFee = feeTotalCents - baseFee * totalPeriods;
  const periods = [];
  for (let i = 0; i < totalPeriods; i++) {
    const p = basePrincipal + (i === 0 ? remPrincipal : 0);
    const f = baseFee + (i === 0 ? remFee : 0);
    periods.push({ period_no: i + 1, principal_cents: p, fee_cents: f, amount_cents: p + f });
  }
  return periods;
}
export function detectImageFormat(buffer, declaredMime = "") {
  const bytes = new Uint8Array(buffer);
  if (bytes.length < 12) return null;
  const readAscii = (off, len) => {
    let s = "";
    for (let i = 0; i < len && off + i < bytes.length; i++) s += String.fromCharCode(bytes[off + i]);
    return s;
  };
  if (bytes[0] === 0x89 && bytes[1] === 0x50 && bytes[2] === 0x4e && bytes[3] === 0x47 && bytes[4] === 0x0d && bytes[5] === 0x0a && bytes[6] === 0x1a && bytes[7] === 0x0a) return { mime: "image/png", ext: "png" };
  if (bytes[0] === 0xff && bytes[1] === 0xd8 && bytes[2] === 0xff) return { mime: "image/jpeg", ext: "jpg" };
  if (bytes[0] === 0x47 && bytes[1] === 0x49 && bytes[2] === 0x46 && bytes[3] === 0x38 && (bytes[4] === 0x37 || bytes[4] === 0x39) && bytes[5] === 0x61) return { mime: "image/gif", ext: "gif" };
  if (bytes[0] === 0x52 && bytes[1] === 0x49 && bytes[2] === 0x46 && bytes[3] === 0x46 && readAscii(8, 4) === "WEBP") return { mime: "image/webp", ext: "webp" };
  if (bytes[0] === 0x42 && bytes[1] === 0x4d) return { mime: "image/bmp", ext: "bmp" };
  if (bytes[4] === 0x66 && bytes[5] === 0x74 && bytes[6] === 0x79 && bytes[7] === 0x70) {
    const brand = readAscii(8, 4);
    const ftypLen = Math.min(((bytes[0] << 24) | (bytes[1] << 16) | (bytes[2] << 8) | bytes[3]) >>> 0, 64, bytes.length);
    const brands = readAscii(8, Math.max(4, ftypLen - 8));
    if (brand === "avif" || brand === "avis" || brands.includes("avif") || brands.includes("avis")) return { mime: "image/avif", ext: "avif" };
    if (["heic", "heix", "hevc", "hevx", "mif1", "msf1"].includes(brand)) return { mime: "image/heic", ext: "heic" };
  }
  if ((bytes[0] === 0x49 && bytes[1] === 0x49 && bytes[2] === 0x2a && bytes[3] === 0x00) || (bytes[0] === 0x4d && bytes[1] === 0x4d && bytes[2] === 0x00 && bytes[3] === 0x2a)) return { mime: "image/tiff", ext: "tiff" };
  const lower = (declaredMime || "").toLowerCase().split(";")[0].trim();
  if (lower === "image/x-icon" || lower === "image/vnd.microsoft.icon") return { mime: "image/x-icon", ext: "ico" };
  return null;
}
export function parseImageDimensions(buffer, ext) {
  const bytes = new Uint8Array(buffer);
  const view = new DataView(buffer);
  try {
    if (ext === "png" && bytes.length >= 24) return { width: view.getUint32(16, false), height: view.getUint32(20, false) };
    if (ext === "gif" && bytes.length >= 10) return { width: view.getUint16(6, true), height: view.getUint16(8, true) };
    if (ext === "jpg" && bytes.length >= 4) {
      let i = 2;
      while (i + 9 < bytes.length) {
        if (bytes[i] !== 0xff) { i++; continue; }
        const marker = bytes[i + 1];
        if (marker === 0xd8 || marker === 0xd9 || (marker >= 0xd0 && marker <= 0xd7)) { i += 2; continue; }
        if (i + 4 > bytes.length) break;
        const len = view.getUint16(i + 2, false);
        if ((marker >= 0xc0 && marker <= 0xc3) || (marker >= 0xc5 && marker <= 0xc7) || (marker >= 0xc9 && marker <= 0xcb) || (marker >= 0xcd && marker <= 0xcf)) {
          return { width: view.getUint16(i + 7, false), height: view.getUint16(i + 5, false) };
        }
        if (len < 2) break;
        i += 2 + len;
      }
    }
    if (ext === "webp" && bytes.length >= 30) {
      const chunk = String.fromCharCode(bytes[12], bytes[13], bytes[14], bytes[15]);
      if (chunk === "VP8 " && bytes.length >= 30) return { width: view.getUint16(26, true) & 0x3fff, height: view.getUint16(28, true) & 0x3fff };
      if (chunk === "VP8L" && bytes.length >= 25) { const bits = view.getUint32(21, true); return { width: (bits & 0x3fff) + 1, height: ((bits >> 14) & 0x3fff) + 1 }; }
      if (chunk === "VP8X" && bytes.length >= 30) return { width: 1 + (bytes[24] | (bytes[25] << 8) | (bytes[26] << 16)), height: 1 + (bytes[27] | (bytes[28] << 8) | (bytes[29] << 16)) };
    }
  } catch {}
  return { width: null, height: null };
}
export function arrayBufferToBase64(buffer) {
  const bytes = new Uint8Array(buffer);
  const chunkSize = 0x8000;
  const parts = [];
  for (let i = 0; i < bytes.length; i += chunkSize) parts.push(String.fromCharCode.apply(null, bytes.subarray(i, i + chunkSize)));
  return btoa(parts.join(""));
}
export function csvEscape(val) {
  const s = String(val ?? "");
  return /[",\r\n]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s;
}
