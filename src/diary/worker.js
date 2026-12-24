// Main Cloudflare Worker for 日迹 (Riji) personal diary
import { authenticateRequest } from "./auth.js";
import {
  deleteEntryVector,
  findRelatedEntries,
  generatePeriodSummary,
  recallMemories,
  syncPendingEmbeddings,
  upsertEntryVector,
} from "./ai.js";
import {
  addDays,
  detectImageFormat,
  errorJson,
  extractTags,
  formatLocalDate,
  generateId,
  getMonthRange,
  getOffsetMinutes,
  getWeekRange,
  isValidDateStr,
  json,
  md5Hex,
  sanitizeFtsQuery,
} from "./utils.js";

const MAX_MEDIA_BYTES = 50 * 1024 * 1024; // 50 MiB lossless image/video cap

function normalizeLocation(raw) {
  if (typeof raw !== "string") return null;
  const cleaned = raw.replace(/\s+/g, " ").trim().slice(0, 120);
  return cleaned || null;
}

function normalizeCoord(val, min, max) {
  if (val === null || val === undefined || val === "") return null;
  const num = Number(val);
  if (!Number.isFinite(num) || num < min || num > max) return null;
  return Math.round(num * 1e6) / 1e6;
}

function formatNominatimPlace(data) {
  const addr = data?.address || {};
  const city = addr.city || addr.municipality || addr.town || addr.county || addr.state || "";
  const district = addr.city_district || addr.district || addr.suburb || addr.borough || "";
  const spot =
    addr.amenity ||
    addr.building ||
    addr.tourism ||
    addr.leisure ||
    addr.shop ||
    addr.neighbourhood ||
    addr.quarter ||
    addr.village ||
    addr.road ||
    data?.name ||
    "";

  const parts = [];
  for (const p of [city, district, spot]) {
    const v = String(p || "").trim();
    if (!v || parts.includes(v)) continue;
    parts.push(v);
  }
  const joined = parts.slice(0, 3).join(" · ");
  if (joined) return normalizeLocation(joined);

  if (typeof data?.display_name === "string") {
    const compact = data.display_name
      .split(/[,，]/)
      .map((s) => s.trim())
      .filter(Boolean)
      .slice(0, 3)
      .join(" · ");
    return normalizeLocation(compact);
  }
  return null;
}

function formatEdgeLocation(cf) {
  if (!cf || typeof cf !== "object") return null;
  const rawParts = [];
  if (cf.country && cf.country !== "CN") rawParts.push(cf.country);
  if (cf.region) rawParts.push(cf.region);
  if (cf.city) rawParts.push(cf.city);
  const parts = [];
  for (const p of rawParts) {
    const v = String(p || "").trim();
    if (v && !parts.includes(v)) parts.push(v);
  }
  return normalizeLocation(parts.join(" · "));
}

async function hydrateEntries(env, rows) {
  if (!rows || rows.length === 0) return [];
  const ids = rows.map((r) => r.id);
  const placeholders = ids.map(() => "?").join(",");

  const [tagRes, mediaRes] = await Promise.all([
    env.DB.prepare(
      `SELECT entry_id, tag_name FROM entry_tags WHERE entry_id IN (${placeholders}) ORDER BY tag_name ASC`
    )
      .bind(...ids)
      .all(),
    env.DB.prepare(
      `SELECT em.entry_id, em.sort_order, m.md5, m.r2_key, m.ext, m.mime_type, m.size, m.width, m.height, m.original_name, m.public_url
       FROM entry_media em
       JOIN media m ON m.md5 = em.media_md5
       WHERE em.entry_id IN (${placeholders})
       ORDER BY em.sort_order ASC`
    )
      .bind(...ids)
      .all(),
  ]);

  const tagsByEntry = new Map();
  for (const t of tagRes.results || []) {
    if (!tagsByEntry.has(t.entry_id)) tagsByEntry.set(t.entry_id, []);
    tagsByEntry.get(t.entry_id).push(t.tag_name);
  }

  const mediaByEntry = new Map();
  for (const m of mediaRes.results || []) {
    if (!mediaByEntry.has(m.entry_id)) mediaByEntry.set(m.entry_id, []);
    mediaByEntry.get(m.entry_id).push({
      md5: m.md5,
      r2_key: m.r2_key,
      url: m.public_url || `/diary/api/media/${m.md5}.${m.ext}`,
      public_url: m.public_url || null,
      mime_type: m.mime_type,
      size: m.size,
      width: m.width,
      height: m.height,
      original_name: m.original_name,
    });
  }

  return rows.map((r) => ({
    ...r,
    pinned: Boolean(r.pinned),
    tags: tagsByEntry.get(r.id) || [],
    media: mediaByEntry.get(r.id) || [],
  }));
}

async function syncEntryTags(env, entryId, content, nowIso) {
  const tags = extractTags(content);
  const stmts = [env.DB.prepare("DELETE FROM entry_tags WHERE entry_id = ?").bind(entryId)];
  for (const tag of tags) {
    stmts.push(
      env.DB.prepare("INSERT OR IGNORE INTO diary_tags (name, created_at) VALUES (?, ?)").bind(tag, nowIso)
    );
    stmts.push(
      env.DB.prepare("INSERT OR IGNORE INTO entry_tags (entry_id, tag_name) VALUES (?, ?)").bind(
        entryId,
        tag
      )
    );
  }
  await env.DB.batch(stmts);
  return tags;
}

async function syncEntryFts(env, entryId, content, location = null) {
  const indexedText = location ? `${content || ""}\n${location}`.trim() : content || "";
  await env.DB.batch([
    env.DB.prepare("DELETE FROM entries_fts WHERE entry_id = ?").bind(entryId),
    env.DB.prepare("INSERT INTO entries_fts (entry_id, content) VALUES (?, ?)").bind(
      entryId,
      indexedText
    ),
  ]);
}

async function cleanupOrphanMedia(env, candidateMd5s) {
  if (!candidateMd5s || candidateMd5s.length === 0) return;
  for (const md5 of candidateMd5s) {
    const ref = await env.DB.prepare(
      "SELECT COUNT(*) AS cnt FROM entry_media WHERE media_md5 = ?"
    )
      .bind(md5)
      .first();
    if ((ref?.cnt || 0) === 0) {
      const m = await env.DB.prepare("SELECT r2_key, public_url FROM media WHERE md5 = ?")
        .bind(md5)
        .first();
      // Only delete from private diary R2 bucket; never delete shared assets hosted on external image host
      if (m?.r2_key && !m.public_url && env.MEDIA) {
        await env.MEDIA.delete(m.r2_key).catch(() => {});
      }
      await env.DB.prepare("DELETE FROM media WHERE md5 = ?").bind(md5).run();
    }
  }
}

async function attachPicsTag(db, md5, tagName) {
  const cleaned = String(tagName || "").trim().slice(0, 32);
  if (!cleaned) return;
  const now = Date.now();
  await db
    .prepare("INSERT OR IGNORE INTO tags (name, created_at) VALUES (?, ?)")
    .bind(cleaned, now)
    .run();
  const tagRow = await db
    .prepare("SELECT id FROM tags WHERE name = ? COLLATE NOCASE")
    .bind(cleaned)
    .first();
  if (tagRow) {
    await db
      .prepare("INSERT OR IGNORE INTO image_tags (image_md5, tag_id) VALUES (?, ?)")
      .bind(md5, tagRow.id)
      .run();
  }
}

async function computeStreak(env, todayStr) {
  const rows = await env.DB.prepare(
    "SELECT DISTINCT entry_date FROM entries WHERE deleted_at IS NULL AND entry_date <= ? ORDER BY entry_date DESC LIMIT 366"
  )
    .bind(todayStr)
    .all();

  const dates = (rows.results || []).map((r) => r.entry_date);
  if (dates.length === 0) return 0;

  let expected = todayStr;
  if (dates[0] !== todayStr) {
    const yesterday = addDays(todayStr, -1);
    if (dates[0] !== yesterday) return 0;
    expected = yesterday;
  }

  let streak = 0;
  for (const d of dates) {
    if (d === expected) {
      streak++;
      expected = addDays(expected, -1);
    } else {
      break;
    }
  }
  return streak;
}

async function buildExportData(env) {
  const rows = await env.DB.prepare(
    "SELECT id, content, entry_date, created_at, updated_at, pinned, location, latitude, longitude FROM entries WHERE deleted_at IS NULL ORDER BY entry_date DESC, created_at DESC"
  ).all();
  return await hydrateEntries(env, rows.results || []);
}

function renderMarkdownExport(entries, host = "") {
  const titleSuffix = host ? ` (${host})` : "";
  const lines = [`# 私人日记归档${titleSuffix}`, ``, `导出时间：${new Date().toISOString()}`, `总计：${entries.length} 条碎片`, ``];
  let currentDate = null;
  for (const e of entries) {
    if (e.entry_date !== currentDate) {
      currentDate = e.entry_date;
      lines.push(`---`, ``, `## ${currentDate}`, ``);
    }
    const timePart = e.created_at.slice(11, 16);
    const locPart = e.location ? ` · ${e.location}` : "";
    lines.push(`### ${timePart}${locPart}${e.pinned ? " (置顶)" : ""}`, ``, e.content, ``);
    if (e.media?.length) {
      for (const m of e.media) {
        const target = m.public_url || m.r2_key;
        const isVideo = (m.mime_type || "").startsWith("video/");
        lines.push(isVideo ? `[▶ ${m.original_name || m.md5}](${target})` : `![${m.original_name || m.md5}](${target})`);
      }
      lines.push(``);
    }
  }
  return lines.join("\n");
}

async function handleApi(request, env, ctx) {
  const url = new URL(request.url);
  const path = url.pathname;
  const method = request.method.toUpperCase();

  // Defense-in-depth Cloudflare Access JWT verification
  const auth = await authenticateRequest(request, env);
  if (!auth.ok) {
    return errorJson(auth.error, auth.status, "UNAUTHORIZED");
  }

  const offsetMin = getOffsetMinutes(env);
  const todayStr = formatLocalDate(new Date(), offsetMin);

  // GET /api/me
  if (method === "GET" && path === "/api/me") {
    const [stats, imgStats, streak] = await Promise.all([
      env.DB.prepare(
        `SELECT
           COUNT(*) AS total_entries,
           COUNT(DISTINCT entry_date) AS total_days,
           SUM(CASE WHEN embedding_status = 'indexed' THEN 1 ELSE 0 END) AS indexed_count,
           SUM(CASE WHEN embedding_status IN ('pending', 'failed') THEN 1 ELSE 0 END) AS pending_count
         FROM entries WHERE deleted_at IS NULL`
      ).first(),
      env.DB.prepare("SELECT COUNT(*) AS total_images, COALESCE(SUM(size), 0) AS total_bytes FROM media").first(),
      computeStreak(env, todayStr),
    ]);

    return json({
      email: auth.email,
      today: todayStr,
      stats: {
        total_entries: stats?.total_entries || 0,
        total_days: stats?.total_days || 0,
        indexed_count: stats?.indexed_count || 0,
        pending_count: stats?.pending_count || 0,
        total_images: imgStats?.total_images || 0,
        total_bytes: imgStats?.total_bytes || 0,
        streak_days: streak,
      },
    });
  }

  // GET /api/geo/reverse (Reverse geocode GPS coords via OSM Nominatim, with Cloudflare edge city fallback)
  if (method === "GET" && path === "/api/geo/reverse") {
    const lat = normalizeCoord(url.searchParams.get("lat"), -90, 90);
    const lng = normalizeCoord(url.searchParams.get("lng"), -180, 180);

    if (lat !== null && lng !== null) {
      try {
        const nomUrl = `https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat=${lat.toFixed(5)}&lon=${lng.toFixed(5)}&zoom=16&addressdetails=1&accept-language=zh-CN`;
        const res = await fetch(nomUrl, {
          headers: {
            "User-Agent": "RijiDiary/1.0 (+https://github.com/irinsann/diary)",
            "Accept-Language": "zh-CN,zh;q=0.9",
          },
          signal: AbortSignal.timeout(5000),
        });
        if (res.ok) {
          const data = await res.json();
          const place = formatNominatimPlace(data);
          if (place) {
            return json({ location: place, latitude: lat, longitude: lng, source: "gps" });
          }
        }
      } catch (err) {
        console.warn(JSON.stringify({ event: "geo_reverse_failed", error: String(err) }));
      }

      const edgeFallback = formatEdgeLocation(request.cf);
      return json({
        location: edgeFallback || `${lat.toFixed(4)}, ${lng.toFixed(4)}`,
        latitude: lat,
        longitude: lng,
        source: edgeFallback ? "edge" : "coords",
      });
    }

    const edgePlace = formatEdgeLocation(request.cf);
    const cfLat = normalizeCoord(request.cf?.latitude, -90, 90);
    const cfLng = normalizeCoord(request.cf?.longitude, -180, 180);
    return json({
      location: edgePlace || "",
      latitude: cfLat,
      longitude: cfLng,
      source: edgePlace ? "edge" : "none",
    });
  }

  // GET /api/entries
  if (method === "GET" && path === "/api/entries") {
    const date = url.searchParams.get("date");
    const month = url.searchParams.get("month");
    const tag = url.searchParams.get("tag");
    const location = normalizeLocation(url.searchParams.get("location"));
    const q = (url.searchParams.get("q") || "").trim();
    const trash = url.searchParams.get("trash") === "1";
    const limit = Math.min(100, Math.max(1, Number(url.searchParams.get("limit") || 30)));
    const offset = Math.max(0, Number(url.searchParams.get("offset") || 0));

    const where = [trash ? "e.deleted_at IS NOT NULL" : "e.deleted_at IS NULL"];
    const params = [];

    if (date && isValidDateStr(date)) {
      where.push("e.entry_date = ?");
      params.push(date);
    } else if (month && /^\d{4}-\d{2}$/.test(month)) {
      where.push("e.entry_date LIKE ?");
      params.push(`${month}-%`);
    }

    if (tag) {
      where.push("EXISTS (SELECT 1 FROM entry_tags et WHERE et.entry_id = e.id AND et.tag_name = ?)");
      params.push(tag);
    }

    if (location) {
      where.push("e.location = ?");
      params.push(location);
    }

    if (q) {
      const ftsQ = sanitizeFtsQuery(q);
      if (ftsQ) {
        where.push(
          "(e.content LIKE ? OR e.location LIKE ? OR e.id IN (SELECT entry_id FROM entries_fts WHERE entries_fts MATCH ?))"
        );
        params.push(`%${q}%`, `%${q}%`, ftsQ);
      } else {
        where.push("(e.content LIKE ? OR e.location LIKE ?)");
        params.push(`%${q}%`, `%${q}%`);
      }
    }

    const whereSql = where.join(" AND ");
    const [listRes, countRes] = await Promise.all([
      env.DB.prepare(
        `SELECT e.id, e.content, e.entry_date, e.created_at, e.updated_at, e.deleted_at, e.pinned, e.embedding_status, e.location, e.latitude, e.longitude
         FROM entries e
         WHERE ${whereSql}
         ORDER BY ${trash ? "e.deleted_at DESC" : "e.pinned DESC, e.entry_date DESC, e.created_at DESC"}
         LIMIT ? OFFSET ?`
      )
        .bind(...params, limit + 1, offset)
        .all(),
      env.DB.prepare(`SELECT COUNT(*) AS total FROM entries e WHERE ${whereSql}`)
        .bind(...params)
        .first(),
    ]);

    const rawRows = listRes.results || [];
    const hasMore = rawRows.length > limit;
    const pageRows = hasMore ? rawRows.slice(0, limit) : rawRows;
    const entries = await hydrateEntries(env, pageRows);

    return json({
      entries,
      total: countRes?.total || 0,
      has_more: hasMore,
      next_offset: hasMore ? offset + limit : null,
    });
  }

  // POST /api/entries
  if (method === "POST" && path === "/api/entries") {
    let body;
    try {
      body = await request.json();
    } catch {
      return errorJson("请求体不是合法的 JSON。", 400);
    }

    const content = typeof body.content === "string" ? body.content.trim() : "";
    const mediaMd5s = Array.isArray(body.media_md5s)
      ? [...new Set(body.media_md5s.filter((x) => typeof x === "string" && /^[a-f0-9]{32}$/.test(x)))]
      : [];

    if (!content && mediaMd5s.length === 0) {
      return errorJson("内容和图片不能同时为空。", 400);
    }
    if (content.length > 50000) {
      return errorJson("单条日记内容不能超过 50,000 字。", 400);
    }

    const entryDate = isValidDateStr(body.entry_date) ? body.entry_date : todayStr;
    const pinned = body.pinned ? 1 : 0;
    const location = normalizeLocation(body.location);
    const latitude = location ? normalizeCoord(body.latitude, -90, 90) : null;
    const longitude = location ? normalizeCoord(body.longitude, -180, 180) : null;
    const id = generateId();
    const now = new Date().toISOString();

    await env.DB.prepare(
      `INSERT INTO entries (id, content, entry_date, created_at, updated_at, pinned, embedding_status, location, latitude, longitude)
       VALUES (?, ?, ?, ?, ?, ?, 'pending', ?, ?, ?)`
    )
      .bind(id, content, entryDate, now, now, pinned, location, latitude, longitude)
      .run();

    await syncEntryTags(env, id, content, now);
    await syncEntryFts(env, id, content, location);

    if (mediaMd5s.length > 0) {
      const mediaStmts = mediaMd5s.map((md5, idx) =>
        env.DB.prepare(
          "INSERT OR IGNORE INTO entry_media (entry_id, media_md5, sort_order) VALUES (?, ?, ?)"
        ).bind(id, md5, idx)
      );
      await env.DB.batch(mediaStmts);
    }

    const createdRow = await env.DB.prepare(
      "SELECT id, content, entry_date, created_at, updated_at, deleted_at, pinned, embedding_status, location, latitude, longitude FROM entries WHERE id = ?"
    )
      .bind(id)
      .first();
    const [hydrated] = await hydrateEntries(env, [createdRow]);

    // Non-blocking vector embedding
    ctx.waitUntil(upsertEntryVector(env, createdRow));

    return json({ entry: hydrated }, 201);
  }

  // Entry-specific routes: /api/entries/:id[/action]
  const entryMatch = path.match(/^\/api\/entries\/([a-zA-Z0-9_-]+)(?:\/(restore|related))?$/);
  if (entryMatch) {
    const entryId = entryMatch[1];
    const action = entryMatch[2];

    if (method === "GET" && action === "related") {
      const related = await findRelatedEntries(env, entryId, 5);
      return json({ related });
    }

    if (method === "POST" && action === "restore") {
      const row = await env.DB.prepare(
        "SELECT id, content, entry_date, location FROM entries WHERE id = ? AND deleted_at IS NOT NULL"
      )
        .bind(entryId)
        .first();
      if (!row) return errorJson("回收站中未找到该条目。", 404, "NOT_FOUND");

      await env.DB.prepare(
        "UPDATE entries SET deleted_at = NULL, embedding_status = 'pending', updated_at = ? WHERE id = ?"
      )
        .bind(new Date().toISOString(), entryId)
        .run();
      await syncEntryFts(env, entryId, row.content, row.location);
      ctx.waitUntil(upsertEntryVector(env, row));

      const restored = await env.DB.prepare(
        "SELECT id, content, entry_date, created_at, updated_at, deleted_at, pinned, embedding_status, location, latitude, longitude FROM entries WHERE id = ?"
      )
        .bind(entryId)
        .first();
      const [hydrated] = await hydrateEntries(env, [restored]);
      return json({ entry: hydrated });
    }

    if (method === "PATCH" && !action) {
      const existing = await env.DB.prepare(
        "SELECT * FROM entries WHERE id = ? AND deleted_at IS NULL"
      )
        .bind(entryId)
        .first();
      if (!existing) return errorJson("日记不存在或已被删除。", 404, "NOT_FOUND");

      let body;
      try {
        body = await request.json();
      } catch {
        return errorJson("请求体不是合法的 JSON。", 400);
      }

      const content = typeof body.content === "string" ? body.content.trim() : existing.content;
      const entryDate = isValidDateStr(body.entry_date) ? body.entry_date : existing.entry_date;
      const pinned = typeof body.pinned === "boolean" ? (body.pinned ? 1 : 0) : existing.pinned;
      const hasLocation = Object.prototype.hasOwnProperty.call(body, "location");
      const location = hasLocation ? normalizeLocation(body.location) : existing.location;
      let latitude = existing.latitude;
      let longitude = existing.longitude;
      if (hasLocation) {
        if (!location) {
          latitude = null;
          longitude = null;
        } else if (
          Object.prototype.hasOwnProperty.call(body, "latitude") ||
          Object.prototype.hasOwnProperty.call(body, "longitude")
        ) {
          latitude = normalizeCoord(body.latitude, -90, 90);
          longitude = normalizeCoord(body.longitude, -180, 180);
        } else if (location !== existing.location) {
          latitude = null;
          longitude = null;
        }
      }
      const now = new Date().toISOString();
      const contentChanged =
        content !== existing.content ||
        entryDate !== existing.entry_date ||
        location !== existing.location;

      await env.DB.prepare(
        `UPDATE entries
         SET content = ?, entry_date = ?, pinned = ?, location = ?, latitude = ?, longitude = ?, updated_at = ?,
             embedding_status = CASE WHEN ? THEN 'pending' ELSE embedding_status END
         WHERE id = ?`
      )
        .bind(
          content,
          entryDate,
          pinned,
          location,
          latitude,
          longitude,
          now,
          contentChanged ? 1 : 0,
          entryId
        )
        .run();

      if (typeof body.content === "string") {
        await syncEntryTags(env, entryId, content, now);
      }
      if (typeof body.content === "string" || hasLocation) {
        await syncEntryFts(env, entryId, content, location);
      }

      if (Array.isArray(body.media_md5s)) {
        const prevMedia = await env.DB.prepare(
          "SELECT media_md5 FROM entry_media WHERE entry_id = ?"
        )
          .bind(entryId)
          .all();
        const prevList = (prevMedia.results || []).map((r) => r.media_md5);
        const nextList = [
          ...new Set(body.media_md5s.filter((x) => typeof x === "string" && /^[a-f0-9]{32}$/.test(x))),
        ];

        const stmts = [env.DB.prepare("DELETE FROM entry_media WHERE entry_id = ?").bind(entryId)];
        nextList.forEach((md5, idx) => {
          stmts.push(
            env.DB.prepare(
              "INSERT OR IGNORE INTO entry_media (entry_id, media_md5, sort_order) VALUES (?, ?, ?)"
            ).bind(entryId, md5, idx)
          );
        });
        await env.DB.batch(stmts);

        const removed = prevList.filter((m) => !nextList.includes(m));
        if (removed.length > 0) {
          ctx.waitUntil(cleanupOrphanMedia(env, removed));
        }
      }

      const updatedRow = await env.DB.prepare(
        "SELECT id, content, entry_date, created_at, updated_at, deleted_at, pinned, embedding_status, location, latitude, longitude FROM entries WHERE id = ?"
      )
        .bind(entryId)
        .first();
      const [hydrated] = await hydrateEntries(env, [updatedRow]);

      if (contentChanged) {
        ctx.waitUntil(upsertEntryVector(env, updatedRow));
      }

      return json({ entry: hydrated });
    }

    if (method === "DELETE" && !action) {
      const permanent = url.searchParams.get("permanent") === "1";
      const existing = await env.DB.prepare("SELECT id, deleted_at FROM entries WHERE id = ?")
        .bind(entryId)
        .first();
      if (!existing) return errorJson("日记不存在。", 404, "NOT_FOUND");

      if (permanent || existing.deleted_at) {
        const linked = await env.DB.prepare(
          "SELECT media_md5 FROM entry_media WHERE entry_id = ?"
        )
          .bind(entryId)
          .all();
        const md5s = (linked.results || []).map((r) => r.media_md5);

        await env.DB.batch([
          env.DB.prepare("DELETE FROM entries_fts WHERE entry_id = ?").bind(entryId),
          env.DB.prepare("DELETE FROM entry_tags WHERE entry_id = ?").bind(entryId),
          env.DB.prepare("DELETE FROM entry_media WHERE entry_id = ?").bind(entryId),
          env.DB.prepare("DELETE FROM entries WHERE id = ?").bind(entryId),
        ]);
        ctx.waitUntil(Promise.all([deleteEntryVector(env, entryId), cleanupOrphanMedia(env, md5s)]));
        return json({ deleted: true, permanent: true });
      } else {
        const now = new Date().toISOString();
        await env.DB.batch([
          env.DB.prepare("UPDATE entries SET deleted_at = ?, updated_at = ? WHERE id = ?").bind(
            now,
            now,
            entryId
          ),
          env.DB.prepare("DELETE FROM entries_fts WHERE entry_id = ?").bind(entryId),
        ]);
        ctx.waitUntil(deleteEntryVector(env, entryId));
        return json({ deleted: true, permanent: false });
      }
    }
  }

  // GET /api/calendar
  if (method === "GET" && path === "/api/calendar") {
    const startParam = url.searchParams.get("start");
    const endParam = url.searchParams.get("end");
    const start = isValidDateStr(startParam) ? startParam : addDays(todayStr, -365);
    const end = isValidDateStr(endParam) ? endParam : todayStr;

    const rows = await env.DB.prepare(
      `SELECT entry_date, COUNT(*) AS count
       FROM entries
       WHERE deleted_at IS NULL AND entry_date >= ? AND entry_date <= ?
       GROUP BY entry_date
       ORDER BY entry_date ASC`
    )
      .bind(start, end)
      .all();

    const counts = {};
    let total = 0;
    for (const r of rows.results || []) {
      counts[r.entry_date] = r.count;
      total += r.count;
    }

    return json({ start, end, today: todayStr, total, counts });
  }

  // GET /api/on-this-day
  if (method === "GET" && path === "/api/on-this-day") {
    const dateParam = url.searchParams.get("date");
    const baseDate = isValidDateStr(dateParam) ? dateParam : todayStr;
    const mmdd = baseDate.slice(5); // MM-DD
    const currentYear = baseDate.slice(0, 4);

    const rows = await env.DB.prepare(
      `SELECT id, content, entry_date, created_at, updated_at, deleted_at, pinned, embedding_status, location, latitude, longitude
       FROM entries
       WHERE deleted_at IS NULL AND substr(entry_date, 6, 5) = ? AND substr(entry_date, 1, 4) < ?
       ORDER BY entry_date DESC, created_at DESC
       LIMIT 20`
    )
      .bind(mmdd, currentYear)
      .all();

    const entries = await hydrateEntries(env, rows.results || []);
    return json({ mmdd, entries });
  }

  // GET /api/tags
  if (method === "GET" && path === "/api/tags") {
    const rows = await env.DB.prepare(
      `SELECT et.tag_name AS name, COUNT(*) AS count
       FROM entry_tags et
       JOIN entries e ON e.id = et.entry_id
       WHERE e.deleted_at IS NULL
       GROUP BY et.tag_name
       ORDER BY count DESC, et.tag_name ASC
       LIMIT 100`
    ).all();

    return json({ tags: rows.results || [] });
  }

  // POST /api/media/upload (Lossless binary upload to R2, MD5 content-addressed)
  if (method === "POST" && path === "/api/media/upload") {
    let buffer;
    let declaredMime = "";
    let originalName = "";
    let width = null;
    let height = null;

    const ct = request.headers.get("content-type") || "";
    if (ct.includes("multipart/form-data")) {
      const form = await request.formData();
      const file = form.get("file");
      if (!file || typeof file === "string") {
        return errorJson("未检测到媒体文件字段 file。", 400);
      }
      if (file.size > MAX_MEDIA_BYTES) {
        return errorJson("单个图片或视频不能超过 50 MB。", 413, "FILE_TOO_LARGE");
      }
      buffer = await file.arrayBuffer();
      declaredMime = file.type || "";
      originalName = (file.name || "").slice(0, 200);
      const w = Number(form.get("width"));
      const h = Number(form.get("height"));
      if (Number.isFinite(w) && w > 0) width = Math.round(w);
      if (Number.isFinite(h) && h > 0) height = Math.round(h);
    } else {
      buffer = await request.arrayBuffer();
      if (buffer.byteLength > MAX_MEDIA_BYTES) {
        return errorJson("单个图片或视频不能超过 50 MB。", 413, "FILE_TOO_LARGE");
      }
      declaredMime = ct;
      originalName = decodeURIComponent(request.headers.get("x-file-name") || "").slice(0, 200);
    }

    if (!buffer || buffer.byteLength === 0) {
      return errorJson("上传文件为空。", 400);
    }

    const fmt = detectImageFormat(buffer, declaredMime, originalName);
    if (!fmt) {
      return errorJson(
        "不支持的媒体格式（支持 PNG / JPG / WebP / GIF / AVIF / HEIC / BMP / TIFF 图片及 MP4 / MOV / WebM / MKV / OGV / AVI 视频）。",
        415
      );
    }

    const md5 = await md5Hex(buffer);

    // Optional external image host mode (e.g. cf-pics same-account R2 + D1 integration)
    if (env.PICS_BUCKET && env.PICS_CDN_BASE_URL) {
      const cdnBase = env.PICS_CDN_BASE_URL.replace(/\/+$/, "");
      const defaultTag = (env.PICS_DEFAULT_TAG || "").trim();
      let finalKey = `${md5}.${fmt.ext}`;
      let finalExt = fmt.ext;
      let finalMime = fmt.mime;
      let finalSize = buffer.byteLength;
      let finalWidth = width;
      let finalHeight = height;
      let finalName = originalName || finalKey;
      let deduplicated = false;

      if (env.PICS_DB) {
        const existingPic = await env.PICS_DB.prepare("SELECT * FROM images WHERE md5 = ?")
          .bind(md5)
          .first();
        if (existingPic) {
          const head = await env.PICS_BUCKET.head(existingPic.r2_key);
          if (head) {
            finalKey = existingPic.r2_key;
            finalExt = existingPic.ext || fmt.ext;
            finalMime = existingPic.mime_type || fmt.mime;
            finalSize = existingPic.size || buffer.byteLength;
            finalWidth = existingPic.width ?? width;
            finalHeight = existingPic.height ?? height;
            finalName = existingPic.original_name || finalName;
            deduplicated = true;
            if (defaultTag) {
              await attachPicsTag(env.PICS_DB, md5, defaultTag).catch(() => {});
            }
          }
        }
      }

      if (!deduplicated) {
        const existingHead = await env.PICS_BUCKET.head(finalKey);
        if (!existingHead) {
          await env.PICS_BUCKET.put(finalKey, buffer, {
            md5,
            httpMetadata: {
              contentType: fmt.mime,
              cacheControl: "public, max-age=31536000, immutable",
            },
            customMetadata: {
              originalName: finalName,
            },
          });
        } else {
          deduplicated = true;
        }

        if (env.PICS_DB) {
          const createdAtMs = Date.now();
          await env.PICS_DB.prepare(
            `INSERT OR IGNORE INTO images (md5, r2_key, ext, original_name, mime_type, size, width, height, note, created_at)
             VALUES (?, ?, ?, ?, ?, ?, ?, ?, '', ?)`
          )
            .bind(md5, finalKey, finalExt, finalName, finalMime, finalSize, finalWidth, finalHeight, createdAtMs)
            .run();
          if (defaultTag) {
            await attachPicsTag(env.PICS_DB, md5, defaultTag).catch(() => {});
          }
        }
      }

      const publicUrl = `${cdnBase}/${finalKey}`;
      const now = new Date().toISOString();
      await env.DB.prepare(
        `INSERT INTO media (md5, r2_key, ext, mime_type, size, width, height, original_name, public_url, created_at)
         VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
         ON CONFLICT(md5) DO UPDATE SET
           r2_key = excluded.r2_key,
           ext = excluded.ext,
           mime_type = excluded.mime_type,
           size = excluded.size,
           width = COALESCE(excluded.width, media.width),
           height = COALESCE(excluded.height, media.height),
           public_url = excluded.public_url`
      )
        .bind(md5, finalKey, finalExt, finalMime, finalSize, finalWidth, finalHeight, originalName, publicUrl, now)
        .run();

      return json(
        {
          media: {
            md5,
            r2_key: finalKey,
            url: publicUrl,
            public_url: publicUrl,
            mime_type: finalMime,
            size: finalSize,
            width: finalWidth,
            height: finalHeight,
            original_name: originalName,
            deduplicated,
          },
        },
        deduplicated ? 200 : 201
      );
    }

    const r2Key = `images/${md5}.${fmt.ext}`;

    // Deduplicate lossless content by MD5
    const existing = await env.DB.prepare("SELECT * FROM media WHERE md5 = ?").bind(md5).first();
    if (existing) {
      // Ensure object still exists in R2
      const head = await env.MEDIA.head(existing.r2_key);
      if (head) {
        return json({
          media: {
            md5: existing.md5,
            r2_key: existing.r2_key,
            url: existing.public_url || `/diary/api/media/${existing.md5}.${existing.ext}`,
            public_url: existing.public_url || null,
            mime_type: existing.mime_type,
            size: existing.size,
            width: existing.width,
            height: existing.height,
            original_name: existing.original_name,
            deduplicated: true,
          },
        });
      }
    }

    // Store raw lossless bytes in R2 with MD5 integrity verification
    await env.MEDIA.put(r2Key, buffer, {
      md5,
      httpMetadata: {
        contentType: fmt.mime,
        cacheControl: "private, max-age=31536000, immutable",
      },
      customMetadata: {
        md5,
        originalName: originalName || `${md5}.${fmt.ext}`,
      },
    });

    const now = new Date().toISOString();
    await env.DB.prepare(
      `INSERT INTO media (md5, r2_key, ext, mime_type, size, width, height, original_name, public_url, created_at)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?, NULL, ?)
       ON CONFLICT(md5) DO UPDATE SET
         r2_key = excluded.r2_key,
         mime_type = excluded.mime_type,
         size = excluded.size,
         width = COALESCE(excluded.width, media.width),
         height = COALESCE(excluded.height, media.height)`
    )
      .bind(md5, r2Key, fmt.ext, fmt.mime, buffer.byteLength, width, height, originalName, now)
      .run();

    return json(
      {
        media: {
          md5,
          r2_key: r2Key,
          url: `/diary/api/media/${md5}.${fmt.ext}`,
          public_url: null,
          mime_type: fmt.mime,
          size: buffer.byteLength,
          width,
          height,
          original_name: originalName,
          deduplicated: false,
        },
      },
      201
    );
  }

  // GET /api/media/:md5.:ext
  const mediaMatch = path.match(/^\/api\/media\/([a-f0-9]{32}\.[a-z0-9]{2,5})$/);
  if (method === "GET" && mediaMatch) {
    const filename = mediaMatch[1];
    const md5Part = filename.split(".")[0];
    const etag = `"${md5Part}"`;
    if (request.headers.get("if-none-match") === etag) {
      return new Response(null, {
        status: 304,
        headers: {
          etag,
          "cache-control": "private, max-age=31536000, immutable",
        },
      });
    }

    const rangeHeader = request.headers.get("range");
    const obj = env.MEDIA
      ? await env.MEDIA.get(`images/${filename}`, rangeHeader ? { range: request.headers } : undefined)
      : null;
    if (!obj) {
      const row = await env.DB.prepare("SELECT public_url FROM media WHERE md5 = ?")
        .bind(md5Part)
        .first();
      if (row?.public_url) {
        return Response.redirect(row.public_url, 302);
      }
      return errorJson("媒体文件不存在。", 404, "NOT_FOUND");
    }

    const headers = new Headers();
    obj.writeHttpMetadata(headers);
    headers.set("etag", etag);
    headers.set("accept-ranges", "bytes");
    headers.set("cache-control", "private, max-age=31536000, immutable");
    headers.set("x-content-type-options", "nosniff");

    if (rangeHeader && obj.range && typeof obj.range.offset === "number") {
      const start = obj.range.offset;
      const length = obj.range.length ?? obj.size - start;
      const end = start + length - 1;
      headers.set("content-range", `bytes ${start}-${end}/${obj.size}`);
      headers.set("content-length", String(length));
      return new Response(obj.body, { status: 206, headers });
    }

    if (obj.size != null) headers.set("content-length", String(obj.size));
    return new Response(obj.body, { status: 200, headers });
  }

  // POST /api/ai/recall
  if (method === "POST" && path === "/api/ai/recall") {
    let body;
    try {
      body = await request.json();
    } catch {
      return errorJson("请求体不是合法的 JSON。", 400);
    }
    const result = await recallMemories(env, {
      query: body.query,
      year: body.year,
      limit: Math.min(12, Math.max(3, Number(body.limit || 8))),
    });
    return json(result);
  }

  // GET /api/ai/summaries
  if (method === "GET" && path === "/api/ai/summaries") {
    const rows = await env.DB.prepare(
      "SELECT * FROM ai_summaries ORDER BY end_date DESC, created_at DESC LIMIT 36"
    ).all();
    const summaries = (rows.results || []).map((r) => ({
      ...r,
      highlights: r.highlights_json ? JSON.parse(r.highlights_json) : null,
    }));
    return json({ summaries });
  }

  // POST /api/ai/summaries/generate
  if (method === "POST" && path === "/api/ai/summaries/generate") {
    let body = {};
    try {
      body = await request.json();
    } catch {
      body = {};
    }

    const periodType = ["week", "month", "custom"].includes(body.period_type)
      ? body.period_type
      : "week";
    const force = Boolean(body.force);
    let startDate;
    let endDate;
    let periodKey;

    if (periodType === "week") {
      const refDate = isValidDateStr(body.date) ? body.date : todayStr;
      ({ startDate, endDate, periodKey } = getWeekRange(refDate));
    } else if (periodType === "month") {
      const ym = /^\d{4}-\d{2}$/.test(body.month || "") ? body.month : todayStr.slice(0, 7);
      ({ startDate, endDate, periodKey } = getMonthRange(ym));
    } else {
      if (!isValidDateStr(body.start_date) || !isValidDateStr(body.end_date)) {
        return errorJson("自定义总结需要合法的 start_date 和 end_date (YYYY-MM-DD)。", 400);
      }
      startDate = body.start_date;
      endDate = body.end_date;
      if (startDate > endDate) {
        return errorJson("开始日期不能晚于结束日期。", 400);
      }
      periodKey = `${startDate}..${endDate}`;
    }

    const summary = await generatePeriodSummary(env, {
      periodType,
      periodKey,
      startDate,
      endDate,
      force,
    });
    return json({ summary });
  }

  // POST /api/ai/reindex
  if (method === "POST" && path === "/api/ai/reindex") {
    const result = await syncPendingEmbeddings(env, 30);
    return json(result);
  }

  // GET /api/export
  if (method === "GET" && path === "/api/export") {
    const format = url.searchParams.get("format") === "json" ? "json" : "md";
    const entries = await buildExportData(env);

    if (format === "json") {
      return new Response(
        JSON.stringify({ exported_at: new Date().toISOString(), count: entries.length, entries }, null, 2),
        {
          status: 200,
          headers: {
            "content-type": "application/json; charset=utf-8",
            "content-disposition": `attachment; filename="diary-${todayStr}.json"`,
            "cache-control": "no-store",
          },
        }
      );
    }

    const md = renderMarkdownExport(entries, url.host);
    return new Response(md, {
      status: 200,
      headers: {
        "content-type": "text/markdown; charset=utf-8",
        "content-disposition": `attachment; filename="diary-${todayStr}.md"`,
        "cache-control": "no-store",
      },
    });
  }

  return errorJson("接口不存在。", 404, "NOT_FOUND");
}

export default {
  async fetch(request, env, ctx) {
    const url = new URL(request.url);
    if (url.pathname.startsWith("/api/")) {
      try {
        return await handleApi(request, env, ctx);
      } catch (err) {
        console.error(
          JSON.stringify({
            event: "api_unhandled_error",
            path: url.pathname,
            method: request.method,
            error: String(err?.stack || err),
          })
        );
        return errorJson("服务器处理失败，请稍后重试。", 500, "INTERNAL_ERROR");
      }
    }

    // Public editorial landing page at "/" (reflects active Access session if already signed in)
    if (url.pathname === "/" || url.pathname === "/index.html") {
      if (!env.ASSETS) return new Response("Not Found", { status: 404 });
      const assetRes = await env.ASSETS.fetch(new Request(new URL("/index.html", url), { method: "GET" }));
      let html = await assetRes.text();
      try {
        const auth = await authenticateRequest(request, env);
        if (auth.ok) {
          html = html.replace('data-authenticated="false"', 'data-authenticated="true"');
        }
      } catch {
        // Ignore auth errors on public landing page
      }
      return new Response(html, {
        status: 200,
        headers: {
          "content-type": "text/html; charset=utf-8",
          "cache-control": "private, no-store",
        },
      });
    }

    // Protected diary application at "/app" (gated by Cloudflare Access + Worker JWT verification)
    if (url.pathname === "/app" || url.pathname === "/app/" || url.pathname.startsWith("/app/")) {
      const auth = await authenticateRequest(request, env);
      if (!auth.ok) {
        return Response.redirect(new URL("/", url).toString(), 302);
      }
      if (!env.ASSETS) return new Response("Not Found", { status: 404 });
      const assetRes = await env.ASSETS.fetch(new Request(new URL("/app.html", url), { method: "GET" }));
      return new Response(assetRes.body, {
        status: assetRes.status,
        headers: {
          "content-type": "text/html; charset=utf-8",
          "cache-control": "private, no-store",
        },
      });
    }

    if (env.ASSETS) {
      return env.ASSETS.fetch(request);
    }
    return new Response("Not Found", { status: 404 });
  },

  async scheduled(controller, env, ctx) {
    const offsetMin = getOffsetMinutes(env);
    const todayStr = formatLocalDate(new Date(), offsetMin);

    const job = async () => {
      // 1. Always catch up any pending/failed vector embeddings
      const syncRes = await syncPendingEmbeddings(env, 40);

      // 2. Weekly cron (Sunday 23:00 UTC+8): weekly AI summary + R2 snapshot backup
      if (controller.cron === "0 15 * * SUN") {
        const week = getWeekRange(todayStr);
        await generatePeriodSummary(env, { periodType: "week", ...week, force: false });

        const entries = await buildExportData(env);
        if (entries.length > 0 && env.MEDIA) {
          await Promise.all([
            env.MEDIA.put(
              `backups/diary-${todayStr}.json`,
              JSON.stringify({ exported_at: new Date().toISOString(), entries }, null, 2),
              { httpMetadata: { contentType: "application/json; charset=utf-8" } }
            ),
            env.MEDIA.put(`backups/diary-${todayStr}.md`, renderMarkdownExport(entries), {
              httpMetadata: { contentType: "text/markdown; charset=utf-8" },
            }),
          ]);
        }
      }

      // 3. Monthly cron (1st of month 00:00 UTC+8): summarize previous month
      if (controller.cron === "0 16 1 * *") {
        const prevMonthDate = addDays(todayStr, -1);
        const month = getMonthRange(prevMonthDate.slice(0, 7));
        await generatePeriodSummary(env, { periodType: "month", ...month, force: false });
      }

      console.log(JSON.stringify({ event: "cron_complete", cron: controller.cron, syncRes }));
    };

    ctx.waitUntil(job());
  },
};
