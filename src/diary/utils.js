// Utility helpers for 日迹 (Riji) diary Worker

export function json(data, status = 200, extraHeaders = {}) {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "content-type": "application/json; charset=utf-8",
      "cache-control": "no-store",
      ...extraHeaders,
    },
  });
}

export function errorJson(message, status = 400, code = "BAD_REQUEST") {
  return json({ error: message, code }, status);
}

export function generateId() {
  // Time-sortable prefix + random suffix for clean chronological ordering
  const ts = Date.now().toString(36).padStart(9, "0");
  const bytes = new Uint8Array(8);
  crypto.getRandomValues(bytes);
  const rand = Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
  return `${ts}_${rand}`;
}

export async function md5Hex(arrayBuffer) {
  const hashBuf = await crypto.subtle.digest("MD5", arrayBuffer);
  return Array.from(new Uint8Array(hashBuf), (b) => b.toString(16).padStart(2, "0")).join("");
}

export function detectImageFormat(buffer, declaredMime = "", filename = "") {
  const bytes = new Uint8Array(buffer);
  if (bytes.length < 12) return null;

  const readAscii = (off, len) => {
    let s = "";
    for (let i = 0; i < len && off + i < bytes.length; i++) s += String.fromCharCode(bytes[off + i]);
    return s;
  };

  // PNG: 89 50 4E 47 0D 0A 1A 0A
  if (
    bytes[0] === 0x89 &&
    bytes[1] === 0x50 &&
    bytes[2] === 0x4e &&
    bytes[3] === 0x47 &&
    bytes[4] === 0x0d &&
    bytes[5] === 0x0a &&
    bytes[6] === 0x1a &&
    bytes[7] === 0x0a
  ) {
    return { mime: "image/png", ext: "png", kind: "image" };
  }

  // JPEG: FF D8 FF
  if (bytes[0] === 0xff && bytes[1] === 0xd8 && bytes[2] === 0xff) {
    return { mime: "image/jpeg", ext: "jpg", kind: "image" };
  }

  // GIF: GIF87a / GIF89a
  if (
    bytes[0] === 0x47 &&
    bytes[1] === 0x49 &&
    bytes[2] === 0x46 &&
    bytes[3] === 0x38 &&
    (bytes[4] === 0x37 || bytes[4] === 0x39) &&
    bytes[5] === 0x61
  ) {
    return { mime: "image/gif", ext: "gif", kind: "image" };
  }

  // RIFF container: WebP (image) or AVI (video)
  if (
    bytes[0] === 0x52 &&
    bytes[1] === 0x49 &&
    bytes[2] === 0x46 &&
    bytes[3] === 0x46
  ) {
    const riffType = readAscii(8, 4);
    if (riffType === "WEBP") {
      return { mime: "image/webp", ext: "webp", kind: "image" };
    }
    if (riffType === "AVI ") {
      return { mime: "video/x-msvideo", ext: "avi", kind: "video" };
    }
  }

  // BMP: BM
  if (bytes[0] === 0x42 && bytes[1] === 0x4d) {
    return { mime: "image/bmp", ext: "bmp", kind: "image" };
  }

  // ISO BMFF (AVIF / HEIC / HEIF images; MP4 / MOV / 3GP videos): ....ftyp<brand>
  if (
    bytes[4] === 0x66 &&
    bytes[5] === 0x74 &&
    bytes[6] === 0x79 &&
    bytes[7] === 0x70
  ) {
    const brand = readAscii(8, 4);
    const ftypLen = Math.min(((bytes[0] << 24) | (bytes[1] << 16) | (bytes[2] << 8) | bytes[3]) >>> 0, 64, bytes.length);
    const brands = readAscii(8, Math.max(4, ftypLen - 8));
    if (brand === "avif" || brand === "avis" || brands.includes("avif") || brands.includes("avis")) {
      return { mime: "image/avif", ext: "avif", kind: "image" };
    }
    if (["heic", "heix", "hevc", "hevx", "mif1", "msf1"].includes(brand)) {
      return { mime: "image/heic", ext: "heic", kind: "image" };
    }
    if (brand === "qt  " || brands.includes("qt  ")) {
      return { mime: "video/quicktime", ext: "mov", kind: "video" };
    }
    if (/3gp|3g2/.test(brand.toLowerCase())) {
      return { mime: "video/3gpp", ext: "3gp", kind: "video" };
    }
    if (
      ["isom", "iso2", "iso5", "iso6", "mp41", "mp42", "avc1", "hvc1", "hev1", "M4V ", "M4VP", "mp71", "dash", "msnv", "av01", "f4v "].includes(brand) ||
      /(isom|iso2|mp41|mp42|avc1|hvc1|hev1|M4V|dash|av01)/.test(brands) ||
      (declaredMime || "").toLowerCase().startsWith("video/")
    ) {
      return { mime: "video/mp4", ext: "mp4", kind: "video" };
    }
  }

  // WebM / Matroska MKV (EBML header: 1A 45 DF A3)
  if (bytes[0] === 0x1a && bytes[1] === 0x45 && bytes[2] === 0xdf && bytes[3] === 0xa3) {
    const headerAscii = readAscii(0, Math.min(bytes.length, 64)).toLowerCase();
    if (headerAscii.includes("webm")) {
      return { mime: "video/webm", ext: "webm", kind: "video" };
    }
    return { mime: "video/x-matroska", ext: "mkv", kind: "video" };
  }

  // OGG Video (OggS)
  if (bytes[0] === 0x4f && bytes[1] === 0x67 && bytes[2] === 0x67 && bytes[3] === 0x53) {
    const headerAscii = readAscii(0, Math.min(bytes.length, 64)).toLowerCase();
    const lowerMime = (declaredMime || "").toLowerCase();
    if (lowerMime.startsWith("video/") || /\.ogv$/i.test(filename || "") || headerAscii.includes("theora") || headerAscii.includes("vp80")) {
      return { mime: "video/ogg", ext: "ogv", kind: "video" };
    }
  }

  // TIFF: II*\0 or MM\0*
  if (
    (bytes[0] === 0x49 && bytes[1] === 0x49 && bytes[2] === 0x2a && bytes[3] === 0x00) ||
    (bytes[0] === 0x4d && bytes[1] === 0x4d && bytes[2] === 0x00 && bytes[3] === 0x2a)
  ) {
    return { mime: "image/tiff", ext: "tiff", kind: "image" };
  }

  // Fallback for valid safe raster MIME if declared explicitly (reject SVG for security)
  const lower = (declaredMime || "").toLowerCase().split(";")[0].trim();
  const safeMap = {
    "image/jxl": { mime: "image/jxl", ext: "jxl", kind: "image" },
    "image/x-icon": { mime: "image/x-icon", ext: "ico", kind: "image" },
  };
  if (safeMap[lower]) return safeMap[lower];

  return null;
}

export const detectMediaFormat = detectImageFormat;

export function extractTags(content) {
  if (!content) return [];
  // Strip fenced code blocks and inline code so code tokens aren't treated as tags
  const cleaned = content
    .replace(/```[\s\S]*?```/g, " ")
    .replace(/`[^`]*`/g, " ")
    .replace(/https?:\/\/\S+/g, " ");

  const tagSet = new Set();
  // Match #tag preceded by start-of-line, whitespace, or CJK/common punctuation; allow CJK, letters, numbers, _, -, /
  const regex = /(?:^|[\s(（【「『。，！？；：、…])#([\p{L}\p{N}_][\p{L}\p{N}_/-]{0,39})/gu;
  let match;
  while ((match = regex.exec(cleaned)) !== null) {
    const raw = match[1].replace(/^\/+|\/+$/g, "");
    if (raw && !/^\d+$/.test(raw)) {
      tagSet.add(raw);
    }
  }
  return Array.from(tagSet);
}

export function getOffsetMinutes(env) {
  const n = Number(env?.TIMEZONE_OFFSET_MINUTES ?? 480);
  return Number.isFinite(n) ? n : 480;
}

export function formatLocalDate(date = new Date(), offsetMinutes = 480) {
  const shifted = new Date(date.getTime() + offsetMinutes * 60_000);
  const y = shifted.getUTCFullYear();
  const m = String(shifted.getUTCMonth() + 1).padStart(2, "0");
  const d = String(shifted.getUTCDate()).padStart(2, "0");
  return `${y}-${m}-${d}`;
}

export function isValidDateStr(s) {
  return typeof s === "string" && /^\d{4}-\d{2}-\d{2}$/.test(s);
}

export function addDays(dateStr, deltaDays) {
  const [y, m, d] = dateStr.split("-").map(Number);
  const dt = new Date(Date.UTC(y, m - 1, d + deltaDays));
  return `${dt.getUTCFullYear()}-${String(dt.getUTCMonth() + 1).padStart(2, "0")}-${String(dt.getUTCDate()).padStart(2, "0")}`;
}

export function getWeekRange(dateStr) {
  // ISO week: Monday to Sunday
  const [y, m, d] = dateStr.split("-").map(Number);
  const dt = new Date(Date.UTC(y, m - 1, d));
  const day = dt.getUTCDay() || 7; // 1 (Mon) .. 7 (Sun)
  const mon = new Date(Date.UTC(y, m - 1, d - (day - 1)));
  const sun = new Date(Date.UTC(y, m - 1, d + (7 - day)));

  // ISO week number
  const thursday = new Date(Date.UTC(mon.getUTCFullYear(), mon.getUTCMonth(), mon.getUTCDate() + 3));
  const yearStart = new Date(Date.UTC(thursday.getUTCFullYear(), 0, 1));
  const weekNo = Math.ceil(((thursday - yearStart) / 86_400_000 + 1) / 7);
  const periodKey = `${thursday.getUTCFullYear()}-W${String(weekNo).padStart(2, "0")}`;

  const fmt = (x) =>
    `${x.getUTCFullYear()}-${String(x.getUTCMonth() + 1).padStart(2, "0")}-${String(x.getUTCDate()).padStart(2, "0")}`;
  return { startDate: fmt(mon), endDate: fmt(sun), periodKey };
}

export function getMonthRange(ym) {
  const [y, m] = ym.split("-").map(Number);
  const lastDay = new Date(Date.UTC(y, m, 0)).getUTCDate();
  const mm = String(m).padStart(2, "0");
  return {
    startDate: `${y}-${mm}-01`,
    endDate: `${y}-${mm}-${String(lastDay).padStart(2, "0")}`,
    periodKey: `${y}-${mm}`,
  };
}

export function sanitizeFtsQuery(raw) {
  if (!raw) return "";
  const tokens = raw
    .trim()
    .split(/\s+/)
    .map((t) => t.replace(/["'*^(){}[\]:-]/g, ""))
    .filter(Boolean);
  if (!tokens.length) return "";
  return tokens.map((t) => `"${t}"`).join(" AND ");
}
