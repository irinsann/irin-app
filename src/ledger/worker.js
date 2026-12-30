// Ledger (app.example.invalid) Cloudflare Worker
// Full Cloudflare stack: Workers + Static Assets + D1 + R2 (assets.example.invalid & private backups) + Workers AI + Access + Cron

import { authenticateRequest } from "./auth.js";
import { parseBillImage, parseNaturalText } from "./ai.js";
import { buildCsvExport, exportAllTables, runDatabaseBackup } from "./backup.js";
import {
  addMonths,
  arrayBufferToBase64,
  clampDueDate,
  detectImageFormat,
  errorJson,
  generateId,
  getLocalDateParts,
  getOffsetMinutes,
  isValidDateStr,
  isValidMonthStr,
  json,
  logEvent,
  md5Hex,
  parseImageDimensions,
  splitInstallmentAmounts,
  toCents,
} from "./utils.js";

const MAX_IMAGE_BYTES = 50 * 1024 * 1024; // 50 MB original photo limit
const VALID_IMAGE_KINDS = new Set(["bill", "product", "card"]);
const IMAGE_KIND_TAG = {
  bill: "账单",
  product: "商品",
  card: "实体卡",
};

// ---------------- Helpers ----------------

async function readJsonBody(request) {
  try {
    return await request.json();
  } catch {
    return null;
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

// Lossless original upload to assets.example.invalid (shared R2 bucket image-metadata + D1 image-metadata)
async function uploadOriginalToPics(env, buffer, declaredMime, originalName, imageKind = "bill", note = "") {
  if (!env.PICS_BUCKET || !env.PICS_CDN_BASE_URL) {
    throw new Error("未配置图床 R2 存储桶 PICS_BUCKET 或 CDN 地址 PICS_CDN_BASE_URL。");
  }
  const fmt = detectImageFormat(buffer, declaredMime);
  if (!fmt) {
    const err = new Error("不支持的图片格式（支持 PNG / JPG / WebP / GIF / AVIF / HEIC / BMP / TIFF）。");
    err.status = 415;
    throw err;
  }

  const md5 = await md5Hex(buffer);
  const dims = parseImageDimensions(buffer, fmt.ext);
  const cdnBase = env.PICS_CDN_BASE_URL.replace(/\/+$/, "");
  const defaultTag = (env.PICS_DEFAULT_TAG || "记账").trim();
  const kindTag = IMAGE_KIND_TAG[imageKind] || "账单";

  let finalKey = `${md5}.${fmt.ext}`;
  let finalExt = fmt.ext;
  let finalMime = fmt.mime;
  let finalSize = buffer.byteLength;
  let finalWidth = dims.width;
  let finalHeight = dims.height;
  let finalName = (originalName || finalKey).slice(0, 200);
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
        finalWidth = existingPic.width ?? dims.width;
        finalHeight = existingPic.height ?? dims.height;
        finalName = existingPic.original_name || finalName;
        deduplicated = true;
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
          source: "app.example.invalid",
          imageKind,
        },
      });
    } else {
      deduplicated = true;
    }

    if (env.PICS_DB) {
      await env.PICS_DB.prepare(
        `INSERT OR IGNORE INTO images (md5, r2_key, ext, original_name, mime_type, size, width, height, note, created_at)
         VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`
      )
        .bind(
          md5,
          finalKey,
          finalExt,
          finalName,
          finalMime,
          finalSize,
          finalWidth,
          finalHeight,
          String(note || "").slice(0, 200),
          Date.now()
        )
        .run();
    }
  }

  if (env.PICS_DB) {
    await attachPicsTag(env.PICS_DB, md5, defaultTag).catch(() => {});
    await attachPicsTag(env.PICS_DB, md5, kindTag).catch(() => {});
  }

  return {
    md5,
    r2_key: finalKey,
    url: `${cdnBase}/${finalKey}`,
    mime_type: finalMime,
    size: finalSize,
    width: finalWidth,
    height: finalHeight,
    original_name: finalName,
    image_kind: imageKind,
    deduplicated,
  };
}

async function syncEntityAttachments(env, entityType, entityId, attachmentsList) {
  if (!Array.isArray(attachmentsList)) return;
  const now = new Date().toISOString();
  const stmts = [
    env.DB.prepare("DELETE FROM attachments WHERE entity_type = ? AND entity_id = ?").bind(
      entityType,
      entityId
    ),
  ];

  attachmentsList.slice(0, 12).forEach((att, idx) => {
    if (!att || typeof att.url !== "string" || !att.url.trim()) return;
    const kind = VALID_IMAGE_KINDS.has(att.image_kind) ? att.image_kind : "bill";
    stmts.push(
      env.DB.prepare(
        `INSERT INTO attachments (id, entity_type, entity_id, image_kind, md5, r2_key, url, mime_type, size, width, height, original_name, sort_order, created_at)
         VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`
      ).bind(
        att.id || generateId("att"),
        entityType,
        entityId,
        kind,
        String(att.md5 || ""),
        String(att.r2_key || ""),
        att.url.trim(),
        String(att.mime_type || "image/jpeg"),
        Number(att.size) || 0,
        att.width ?? null,
        att.height ?? null,
        String(att.original_name || "").slice(0, 200),
        idx,
        now
      )
    );
  });

  await env.DB.batch(stmts);
}

async function fetchAttachmentsMap(env, entityType, entityIds) {
  const map = new Map();
  if (!entityIds || entityIds.length === 0) return map;
  const unique = [...new Set(entityIds)];
  const placeholders = unique.map(() => "?").join(",");
  const rows = await env.DB.prepare(
    `SELECT * FROM attachments
     WHERE entity_type = ? AND entity_id IN (${placeholders})
     ORDER BY sort_order ASC, created_at ASC`
  )
    .bind(entityType, ...unique)
    .all();

  for (const r of rows.results || []) {
    if (!map.has(r.entity_id)) map.set(r.entity_id, []);
    map.get(r.entity_id).push(r);
  }
  return map;
}

async function recalcPrepaidCard(env, cardId) {
  if (!cardId) return;
  const card = await env.DB.prepare("SELECT id, opening_balance_cents FROM prepaid_cards WHERE id = ?")
    .bind(cardId)
    .first();
  if (!card) return;

  const agg = await env.DB.prepare(
    `SELECT
       COALESCE(SUM(CASE WHEN tx_type = 'prepaid_topup' THEN amount_cents ELSE 0 END), 0) AS paid,
       COALESCE(SUM(CASE WHEN tx_type = 'prepaid_topup' THEN bonus_cents ELSE 0 END), 0) AS bonus,
       COALESCE(SUM(CASE WHEN tx_type = 'prepaid_spend' THEN prepaid_deduct_cents ELSE 0 END), 0) AS spent
     FROM transactions
     WHERE prepaid_card_id = ? AND deleted_at IS NULL`
  )
    .bind(cardId)
    .first();

  const paid = Number(agg?.paid || 0);
  const bonus = Number(agg?.bonus || 0);
  const spent = Number(agg?.spent || 0);
  const balance = Number(card.opening_balance_cents || 0) + paid + bonus - spent;

  await env.DB.prepare(
    `UPDATE prepaid_cards
     SET balance_cents = ?, total_paid_cents = ?, total_bonus_cents = ?, total_spent_cents = ?, updated_at = ?
     WHERE id = ?`
  )
    .bind(balance, paid, bonus, spent, new Date().toISOString(), cardId)
    .run();
}

async function syncInstallmentStatus(env, installmentId) {
  if (!installmentId) return;
  const row = await env.DB.prepare(
    `SELECT
       COUNT(*) AS total,
       SUM(CASE WHEN status = 'pending' THEN 1 ELSE 0 END) AS pending
     FROM installment_schedules
     WHERE installment_id = ?`
  )
    .bind(installmentId)
    .first();
  const nextStatus = Number(row?.pending || 0) === 0 && Number(row?.total || 0) > 0 ? "completed" : "active";
  await env.DB.prepare("UPDATE installments SET status = ?, updated_at = ? WHERE id = ?")
    .bind(nextStatus, new Date().toISOString(), installmentId)
    .run();
}

async function getAccountsWithBalances(env, includeArchived = false) {
  const where = includeArchived ? "" : "WHERE a.archived = 0";
  const rows = await env.DB.prepare(
    `SELECT
       a.*,
       a.initial_balance_cents
         + COALESCE((SELECT SUM(t.amount_cents) FROM transactions t WHERE t.account_id = a.id AND t.deleted_at IS NULL AND t.tx_type = 'income'), 0)
         + COALESCE((SELECT SUM(t.amount_cents) FROM transactions t WHERE t.to_account_id = a.id AND t.deleted_at IS NULL AND t.tx_type = 'transfer'), 0)
         - COALESCE((SELECT SUM(t.amount_cents) FROM transactions t WHERE t.account_id = a.id AND t.deleted_at IS NULL AND t.tx_type IN ('expense', 'prepaid_topup', 'installment_payment', 'transfer')), 0)
       AS balance_cents
     FROM accounts a
     ${where}
     ORDER BY a.archived ASC, a.sort_order ASC, a.created_at ASC`
  ).all();
  return rows.results || [];
}

async function getPrepaidCardsHydrated(env, includeArchived = true) {
  const where = includeArchived ? "" : "WHERE archived = 0";
  const rows = await env.DB.prepare(
    `SELECT
       pc.*,
       (SELECT COUNT(*) FROM transactions t WHERE t.prepaid_card_id = pc.id AND t.deleted_at IS NULL AND t.tx_type = 'prepaid_spend') AS spend_count,
       (SELECT MAX(t.occurred_at) FROM transactions t WHERE t.prepaid_card_id = pc.id AND t.deleted_at IS NULL) AS last_used_at
     FROM prepaid_cards pc
     ${where}
     ORDER BY pc.archived ASC, pc.updated_at DESC`
  ).all();

  const cards = rows.results || [];
  const attMap = await fetchAttachmentsMap(env, "prepaid_card", cards.map((c) => c.id));
  return cards.map((c) => ({
    ...c,
    attachments: attMap.get(c.id) || [],
  }));
}

async function getMonthSummary(env, month) {
  const [txAgg, pendingInst, totalDebt, prepaidAgg] = await Promise.all([
    env.DB.prepare(
      `SELECT
         COALESCE(SUM(CASE WHEN tx_type IN ('expense', 'prepaid_topup', 'installment_payment') THEN amount_cents ELSE 0 END), 0) AS expense_cents,
         COALESCE(SUM(CASE WHEN tx_type = 'expense' THEN amount_cents ELSE 0 END), 0) AS ordinary_expense_cents,
         COALESCE(SUM(CASE WHEN tx_type = 'prepaid_topup' THEN amount_cents ELSE 0 END), 0) AS prepaid_topup_cents,
         COALESCE(SUM(CASE WHEN tx_type = 'installment_payment' THEN amount_cents ELSE 0 END), 0) AS installment_paid_cents,
         COALESCE(SUM(CASE WHEN tx_type = 'income' THEN amount_cents ELSE 0 END), 0) AS income_cents,
         COALESCE(SUM(CASE WHEN tx_type = 'prepaid_spend' THEN prepaid_deduct_cents ELSE 0 END), 0) AS prepaid_deduct_cents,
         COUNT(*) AS tx_count
       FROM transactions
       WHERE occurred_month = ? AND deleted_at IS NULL`
    )
      .bind(month)
      .first(),
    env.DB.prepare(
      `SELECT
         COALESCE(SUM(s.amount_cents), 0) AS pending_cents,
         COUNT(*) AS pending_count
       FROM installment_schedules s
       JOIN installments i ON i.id = s.installment_id
       WHERE s.due_month = ? AND s.status = 'pending' AND i.status = 'active'`
    )
      .bind(month)
      .first(),
    env.DB.prepare(
      `SELECT COALESCE(SUM(s.amount_cents), 0) AS total_debt_cents
       FROM installment_schedules s
       JOIN installments i ON i.id = s.installment_id
       WHERE s.status = 'pending' AND i.status = 'active'`
    ).first(),
    env.DB.prepare(
      `SELECT COALESCE(SUM(balance_cents), 0) AS total_prepaid_balance_cents
       FROM prepaid_cards
       WHERE archived = 0`
    ).first(),
  ]);

  const expense = Number(txAgg?.expense_cents || 0);
  const income = Number(txAgg?.income_cents || 0);
  const pendingMonthInst = Number(pendingInst?.pending_cents || 0);

  return {
    month,
    expense_cents: expense,
    ordinary_expense_cents: Number(txAgg?.ordinary_expense_cents || 0),
    prepaid_topup_cents: Number(txAgg?.prepaid_topup_cents || 0),
    installment_paid_cents: Number(txAgg?.installment_paid_cents || 0),
    income_cents: income,
    net_cents: income - expense,
    prepaid_deduct_cents: Number(txAgg?.prepaid_deduct_cents || 0),
    tx_count: Number(txAgg?.tx_count || 0),
    pending_installment_cents: pendingMonthInst,
    pending_installment_count: Number(pendingInst?.pending_count || 0),
    projected_expense_cents: expense + pendingMonthInst,
    total_debt_cents: Number(totalDebt?.total_debt_cents || 0),
    total_prepaid_balance_cents: Number(prepaidAgg?.total_prepaid_balance_cents || 0),
  };
}

async function getAiContext(env, todayStr) {
  const [accounts, categories, prepaidCards] = await Promise.all([
    env.DB.prepare("SELECT id, name, type FROM accounts WHERE archived = 0 ORDER BY sort_order ASC").all(),
    env.DB.prepare("SELECT id, name, kind FROM categories WHERE archived = 0 ORDER BY sort_order ASC").all(),
    env.DB.prepare("SELECT id, name, merchant, balance_cents FROM prepaid_cards WHERE archived = 0 ORDER BY updated_at DESC").all(),
  ]);
  return {
    today: todayStr,
    accounts: accounts.results || [],
    categories: categories.results || [],
    prepaid_cards: prepaidCards.results || [],
  };
}

// ---------------- API Router ----------------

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
  const localNow = getLocalDateParts(new Date(), offsetMin);

  // 1. GET /api/bootstrap
  if (method === "GET" && path === "/api/bootstrap") {
    const monthParam = url.searchParams.get("month");
    const targetMonth = isValidMonthStr(monthParam) ? monthParam : localNow.month;
    const [accounts, categories, prepaidCards, summary] = await Promise.all([
      getAccountsWithBalances(env, false),
      env.DB.prepare("SELECT * FROM categories WHERE archived = 0 ORDER BY kind ASC, sort_order ASC").all(),
      getPrepaidCardsHydrated(env, true),
      getMonthSummary(env, targetMonth),
    ]);

    return json({
      user: { email: auth.email, source: auth.source },
      today: localNow.date,
      current_time: localNow.time,
      current_month: localNow.month,
      accounts,
      categories: categories.results || [],
      prepaid_cards: prepaidCards,
      summary,
      pics_cdn_base: (env.PICS_CDN_BASE_URL || "").replace(/\/+$/, ""),
    });
  }

  // 2. POST /api/uploads (Lossless original upload to assets.example.invalid)
  if (method === "POST" && path === "/api/uploads") {
    const ct = request.headers.get("content-type") || "";
    if (!ct.includes("multipart/form-data")) {
      return errorJson("请使用 multipart/form-data 上传图片。", 400);
    }
    const form = await request.formData();
    const file = form.get("file");
    if (!file || typeof file === "string") {
      return errorJson("缺少图片文件字段 file。", 400);
    }
    if (file.size > MAX_IMAGE_BYTES) {
      return errorJson("单张图片大小不能超过 50 MB。", 413, "FILE_TOO_LARGE");
    }
    const buffer = await file.arrayBuffer();
    if (!buffer.byteLength) return errorJson("上传文件为空。", 400);

    const rawKind = String(form.get("image_kind") || "bill").trim();
    const imageKind = VALID_IMAGE_KINDS.has(rawKind) ? rawKind : "bill";
    const note = String(form.get("note") || "").trim();

    try {
      const uploaded = await uploadOriginalToPics(env, buffer, file.type || "", file.name || "", imageKind, note);
      return json({ attachment: uploaded }, 201);
    } catch (err) {
      logEvent("error", "upload_pics_error", { message: String(err) });
      return errorJson(err.message || "图片上传失败。", err.status || 500);
    }
  }

  // 3. POST /api/ai/parse-text
  if (method === "POST" && path === "/api/ai/parse-text") {
    const body = await readJsonBody(request);
    const text = String(body?.text || "").trim();
    if (!text) return errorJson("请输入要解析的记账文本。", 400);
    if (text.length > 500) return errorJson("输入文本过长（最多 500 字）。", 400);

    try {
      const aiCtx = await getAiContext(env, localNow.date);
      const result = await parseNaturalText(env, text, aiCtx, body.modelOnly === true);
      return json({ ...result, ai_raw: text });
    } catch (err) {
      logEvent("error", "ai_parse_text_failed", { message: String(err) });
      return errorJson(`AI 解析失败：${err.message}`, 502, "AI_ERROR");
    }
  }

  // 4. POST /api/ai/parse-image (Save original untouched to assets.example.invalid + OCR via Workers AI)
  if (method === "POST" && path === "/api/ai/parse-image") {
    const ct = request.headers.get("content-type") || "";
    if (!ct.includes("multipart/form-data")) {
      return errorJson("请使用 multipart/form-data 上传账单图片。", 400);
    }
    const form = await request.formData();
    const file = form.get("file");
    if (!file || typeof file === "string") {
      return errorJson("缺少图片文件字段 file。", 400);
    }
    if (file.size > MAX_IMAGE_BYTES) {
      return errorJson("图片大小不能超过 50 MB。", 413);
    }

    const origBuffer = await file.arrayBuffer();
    if (!origBuffer.byteLength) return errorJson("图片内容为空。", 400);

    const rawKind = String(form.get("image_kind") || "bill").trim();
    const imageKind = VALID_IMAGE_KINDS.has(rawKind) ? rawKind : "bill";
    const hintText = String(form.get("hint") || "").trim().slice(0, 300);

    // Optional browser-resized copy used ONLY for AI inference (original goes untouched to assets.example.invalid)
    const aiCopy = form.get("ai_image");
    let aiBuffer = origBuffer;
    let aiMime = file.type || "image/jpeg";
    if (aiCopy && typeof aiCopy !== "string" && aiCopy.size > 0 && aiCopy.size <= 4 * 1024 * 1024) {
      aiBuffer = await aiCopy.arrayBuffer();
      aiMime = aiCopy.type || "image/jpeg";
    }

    let attachment;
    try {
      attachment = await uploadOriginalToPics(env, origBuffer, file.type || "", file.name || "", imageKind, hintText);
    } catch (err) {
      return errorJson(err.message || "原图上传到图床 失败。", err.status || 500);
    }

    if (aiBuffer.byteLength > 4.5 * 1024 * 1024) {
      return json({
        attachment,
        draft: null,
        warning: "原图已成功保存至图床，但图片体积较大未能完成 AI 识图，请手动确认金额。",
      });
    }

    try {
      const fmt = detectImageFormat(aiBuffer, aiMime);
      const mimeForAi = fmt?.mime || attachment.mime_type || "image/jpeg";
      const dataUrl = `data:${mimeForAi};base64,${arrayBufferToBase64(aiBuffer)}`;
      const aiCtx = await getAiContext(env, localNow.date);
      const result = await parseBillImage(env, dataUrl, hintText, aiCtx);
      return json({
        ...result,
        attachment,
        ai_raw: hintText || "[账单截图识图]",
      });
    } catch (err) {
      logEvent("error", "ai_parse_image_failed", { message: String(err) });
      return json({
        attachment,
        draft: null,
        warning: `原图已保存至图床，但 AI 识图失败（${err.message}），请手动填写金额。`,
      });
    }
  }

  // 5. Transactions CRUD
  if (method === "GET" && path === "/api/transactions") {
    const requestedMonth = url.searchParams.get("month");
    const monthParam = requestedMonth === "current" ? localNow.month : requestedMonth;
    const q = (url.searchParams.get("q") || "").trim();
    const txType = (url.searchParams.get("tx_type") || "").trim();
    const categoryId = (url.searchParams.get("category_id") || "").trim();
    const accountId = (url.searchParams.get("account_id") || "").trim();
    const prepaidCardId = (url.searchParams.get("prepaid_card_id") || "").trim();
    const limit = Math.max(1, Math.min(500, Number(url.searchParams.get("limit")) || 200));

    const where = ["t.deleted_at IS NULL"];
    const binds = [];

    if (monthParam && isValidMonthStr(monthParam)) {
      where.push("t.occurred_month = ?");
      binds.push(monthParam);
    }
    if (txType) {
      where.push("t.tx_type = ?");
      binds.push(txType);
    }
    if (categoryId) {
      where.push("t.category_id = ?");
      binds.push(categoryId);
    }
    if (accountId) {
      where.push("(t.account_id = ? OR t.to_account_id = ?)");
      binds.push(accountId, accountId);
    }
    if (prepaidCardId) {
      where.push("t.prepaid_card_id = ?");
      binds.push(prepaidCardId);
    }
    if (q) {
      where.push("(t.title LIKE ? OR t.note LIKE ? OR c.name LIKE ? OR pc.name LIKE ?)");
      const like = `%${q}%`;
      binds.push(like, like, like, like);
    }

    const rows = await env.DB.prepare(
      `SELECT
         t.*,
         c.name AS category_name, c.icon AS category_icon, c.color AS category_color,
         a.name AS account_name, a.icon AS account_icon,
         ta.name AS to_account_name, ta.icon AS to_account_icon,
         pc.name AS prepaid_card_name, pc.color AS prepaid_card_color,
         i.title AS installment_title, i.total_periods AS installment_total_periods,
         s.period_no AS installment_period_no
       FROM transactions t
       LEFT JOIN categories c ON c.id = t.category_id
       LEFT JOIN accounts a ON a.id = t.account_id
       LEFT JOIN accounts ta ON ta.id = t.to_account_id
       LEFT JOIN prepaid_cards pc ON pc.id = t.prepaid_card_id
       LEFT JOIN installments i ON i.id = t.installment_id
       LEFT JOIN installment_schedules s ON s.id = t.schedule_id
       WHERE ${where.join(" AND ")}
       ORDER BY t.occurred_at DESC, t.occurred_time DESC, t.created_at DESC
       LIMIT ?`
    )
      .bind(...binds, limit)
      .all();

    const list = rows.results || [];
    const attMap = await fetchAttachmentsMap(env, "transaction", list.map((r) => r.id));
    const hydrated = list.map((r) => ({ ...r, attachments: attMap.get(r.id) || [] }));

    // Initial page load gets the summary from bootstrap in parallel. Do not query it twice.
    const skipSummary = requestedMonth === "current" && url.searchParams.get("summary") === "0";
    const summary = !skipSummary && monthParam && isValidMonthStr(monthParam) ? await getMonthSummary(env, monthParam) : null;
    return json({ transactions: hydrated, summary, month: isValidMonthStr(monthParam) ? monthParam : null });
  }

  if (method === "POST" && path === "/api/transactions") {
    const body = await readJsonBody(request);
    if (!body) return errorJson("请求体不是合法 JSON。", 400);

    const txType = body.tx_type || "expense";
    const allowed = new Set(["expense", "income", "transfer", "prepaid_topup", "prepaid_spend"]);
    if (!allowed.has(txType)) {
      return errorJson("不支持的流水类型。", 400);
    }

    const occurredAt = isValidDateStr(body.occurred_at) ? body.occurred_at : localNow.date;
    const occurredTime =
      typeof body.occurred_time === "string" && /^\d{2}:\d{2}$/.test(body.occurred_time.trim())
        ? body.occurred_time.trim()
        : localNow.time;
    const occurredMonth = occurredAt.slice(0, 7);

    let amountCents = 0;
    let prepaidDeductCents = 0;
    let bonusCents = 0;

    if (txType === "prepaid_spend") {
      // Stored-value card spend: amount_cents = 0 (not double-counted as expense); prepaid_deduct_cents recorded
      const rawDeduct = body.prepaid_deduct_cents ?? toCents(body.prepaid_deduct ?? body.amount);
      prepaidDeductCents = Math.round(Number(rawDeduct));
      if (!Number.isFinite(prepaidDeductCents) || prepaidDeductCents <= 0) {
        return errorJson("请输入有效的储值卡消费减免金额。", 400);
      }
      if (!body.prepaid_card_id) {
        return errorJson("请选择使用的储值卡。", 400);
      }
      amountCents = 0;
    } else if (txType === "prepaid_topup") {
      // Stored-value card top-up: actual paid counts as current-month expense
      const rawPaid = body.amount_cents ?? toCents(body.amount);
      amountCents = Math.round(Number(rawPaid));
      bonusCents = Math.max(0, Math.round(Number(body.bonus_cents ?? toCents(body.bonus || 0)) || 0));
      if (!Number.isFinite(amountCents) || amountCents < 0 || amountCents + bonusCents <= 0) {
        return errorJson("请输入有效的储值卡充值金额。", 400);
      }
      if (!body.prepaid_card_id) {
        return errorJson("请选择要充值的储值卡。", 400);
      }
    } else {
      const rawAmt = body.amount_cents ?? toCents(body.amount);
      amountCents = Math.round(Number(rawAmt));
      if (!Number.isFinite(amountCents) || amountCents <= 0) {
        return errorJson("请输入大于 0 的有效金额。", 400);
      }
      if (txType === "transfer" && (!body.account_id || !body.to_account_id || body.account_id === body.to_account_id)) {
        return errorJson("转账需要选择两个不同的账户。", 400);
      }
    }

    const id = generateId("tx");
    const now = new Date().toISOString();
    const categoryId =
      body.category_id ||
      (txType === "prepaid_topup" ? "cat_prepaid_topup" : txType === "income" ? "cat_other_inc" : txType === "transfer" ? null : "cat_other_exp");
    const title = String(body.title || "").trim().slice(0, 100);
    const note = String(body.note || "").trim().slice(0, 500);
    const aiRaw = body.ai_raw ? String(body.ai_raw).slice(0, 500) : null;

    await env.DB.prepare(
      `INSERT INTO transactions (
         id, tx_type, amount_cents, prepaid_deduct_cents, bonus_cents,
         occurred_at, occurred_time, occurred_month,
         account_id, to_account_id, prepaid_card_id, category_id,
         title, note, ai_raw, created_at, updated_at
       ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`
    )
      .bind(
        id,
        txType,
        amountCents,
        prepaidDeductCents,
        bonusCents,
        occurredAt,
        occurredTime,
        occurredMonth,
        body.account_id || null,
        txType === "transfer" ? body.to_account_id || null : null,
        txType === "prepaid_topup" || txType === "prepaid_spend" ? body.prepaid_card_id || null : null,
        categoryId,
        title,
        note,
        aiRaw,
        now,
        now
      )
      .run();

    if (body.prepaid_card_id && (txType === "prepaid_topup" || txType === "prepaid_spend")) {
      await recalcPrepaidCard(env, body.prepaid_card_id);
    }

    if (Array.isArray(body.attachments) && body.attachments.length > 0) {
      await syncEntityAttachments(env, "transaction", id, body.attachments);
    }

    return json({ id, occurred_month: occurredMonth }, 201);
  }

  const txMatch = path.match(/^\/api\/transactions\/([^/]+)$/);
  if (txMatch) {
    const txId = decodeURIComponent(txMatch[1]);
    const existing = await env.DB.prepare("SELECT * FROM transactions WHERE id = ? AND deleted_at IS NULL")
      .bind(txId)
      .first();
    if (!existing) return errorJson("流水记录不存在。", 404, "NOT_FOUND");

    if (method === "PATCH") {
      const body = await readJsonBody(request);
      if (!body) return errorJson("请求体不是合法 JSON。", 400);

      const occurredAt = isValidDateStr(body.occurred_at) ? body.occurred_at : existing.occurred_at;
      const occurredTime =
        typeof body.occurred_time === "string" && /^\d{2}:\d{2}$/.test(body.occurred_time.trim())
          ? body.occurred_time.trim()
          : existing.occurred_time;
      const occurredMonth = occurredAt.slice(0, 7);

      let amountCents = existing.amount_cents;
      let prepaidDeductCents = existing.prepaid_deduct_cents;
      let bonusCents = existing.bonus_cents;

      if (existing.tx_type === "prepaid_spend") {
        if (body.prepaid_deduct !== undefined || body.amount !== undefined || body.prepaid_deduct_cents !== undefined) {
          const val = body.prepaid_deduct_cents ?? toCents(body.prepaid_deduct ?? body.amount);
          if (!Number.isFinite(val) || val <= 0) return errorJson("减免金额无效。", 400);
          prepaidDeductCents = Math.round(val);
        }
        amountCents = 0;
      } else {
        if (body.amount !== undefined || body.amount_cents !== undefined) {
          const val = body.amount_cents ?? toCents(body.amount);
          if (!Number.isFinite(val) || val < 0) return errorJson("金额无效。", 400);
          amountCents = Math.round(val);
        }
        if (existing.tx_type === "prepaid_topup" && (body.bonus !== undefined || body.bonus_cents !== undefined)) {
          bonusCents = Math.max(0, Math.round(Number(body.bonus_cents ?? toCents(body.bonus)) || 0));
        }
      }

      const nextCardId = body.prepaid_card_id !== undefined ? body.prepaid_card_id || null : existing.prepaid_card_id;
      const now = new Date().toISOString();

      await env.DB.prepare(
        `UPDATE transactions
         SET amount_cents = ?, prepaid_deduct_cents = ?, bonus_cents = ?,
             occurred_at = ?, occurred_time = ?, occurred_month = ?,
             account_id = ?, to_account_id = ?, prepaid_card_id = ?, category_id = ?,
             title = ?, note = ?, updated_at = ?
         WHERE id = ?`
      )
        .bind(
          amountCents,
          prepaidDeductCents,
          bonusCents,
          occurredAt,
          occurredTime,
          occurredMonth,
          body.account_id !== undefined ? body.account_id || null : existing.account_id,
          body.to_account_id !== undefined ? body.to_account_id || null : existing.to_account_id,
          nextCardId,
          body.category_id !== undefined ? body.category_id || null : existing.category_id,
          body.title !== undefined ? String(body.title).trim().slice(0, 100) : existing.title,
          body.note !== undefined ? String(body.note).trim().slice(0, 500) : existing.note,
          now,
          txId
        )
        .run();

      if (existing.prepaid_card_id) await recalcPrepaidCard(env, existing.prepaid_card_id);
      if (nextCardId && nextCardId !== existing.prepaid_card_id) await recalcPrepaidCard(env, nextCardId);

      if (Array.isArray(body.attachments)) {
        await syncEntityAttachments(env, "transaction", txId, body.attachments);
      }

      return json({ updated: true, id: txId });
    }

    if (method === "DELETE") {
      const now = new Date().toISOString();
      await env.DB.prepare("UPDATE transactions SET deleted_at = ?, updated_at = ? WHERE id = ?")
        .bind(now, now, txId)
        .run();

      if (existing.prepaid_card_id) {
        await recalcPrepaidCard(env, existing.prepaid_card_id);
      }
      // If deleting an installment repayment transaction, revert the schedule period back to pending
      if (existing.schedule_id) {
        await env.DB.prepare(
          "UPDATE installment_schedules SET status = 'pending', paid_at = NULL, transaction_id = NULL WHERE id = ?"
        )
          .bind(existing.schedule_id)
          .run();
        if (existing.installment_id) {
          await syncInstallmentStatus(env, existing.installment_id);
        }
      }

      return json({ deleted: true, id: txId });
    }
  }

  // 6. Prepaid Cards (储值卡)
  if (method === "GET" && path === "/api/prepaid-cards") {
    const cards = await getPrepaidCardsHydrated(env, true);
    return json({ prepaid_cards: cards });
  }

  if (method === "POST" && path === "/api/prepaid-cards") {
    const body = await readJsonBody(request);
    if (!body) return errorJson("请求体不是合法 JSON。", 400);
    const name = String(body.name || "").trim().slice(0, 80);
    if (!name) return errorJson("请填写储值卡名称。", 400);

    const id = generateId("card");
    const now = new Date().toISOString();
    const openingCents = Math.max(0, Math.round(Number(body.opening_balance_cents ?? toCents(body.opening_balance || 0)) || 0));
    const initialPaidCents = Math.max(0, Math.round(Number(body.initial_paid_cents ?? toCents(body.initial_paid || 0)) || 0));
    const initialBonusCents = Math.max(0, Math.round(Number(body.initial_bonus_cents ?? toCents(body.initial_bonus || 0)) || 0));

    await env.DB.prepare(
      `INSERT INTO prepaid_cards (
         id, name, merchant, opening_balance_cents, balance_cents,
         total_paid_cents, total_bonus_cents, total_spent_cents,
         card_number, note, color, archived, created_at, updated_at
       ) VALUES (?, ?, ?, ?, ?, 0, 0, 0, ?, ?, ?, 0, ?, ?)`
    )
      .bind(
        id,
        name,
        String(body.merchant || "").trim().slice(0, 80),
        openingCents,
        openingCents,
        String(body.card_number || "").trim().slice(0, 80),
        String(body.note || "").trim().slice(0, 400),
        String(body.color || "#0f766e").slice(0, 20),
        now,
        now
      )
      .run();

    // If created with an initial top-up, record it as a prepaid_topup expense immediately
    if (initialPaidCents > 0 || initialBonusCents > 0) {
      const occurredAt = isValidDateStr(body.occurred_at) ? body.occurred_at : localNow.date;
      const txId = generateId("tx");
      await env.DB.prepare(
        `INSERT INTO transactions (
           id, tx_type, amount_cents, prepaid_deduct_cents, bonus_cents,
           occurred_at, occurred_time, occurred_month,
           account_id, prepaid_card_id, category_id, title, note, created_at, updated_at
         ) VALUES (?, 'prepaid_topup', ?, 0, ?, ?, ?, ?, ?, ?, 'cat_prepaid_topup', ?, ?, ?, ?)`
      )
        .bind(
          txId,
          initialPaidCents,
          initialBonusCents,
          occurredAt,
          localNow.time,
          occurredAt.slice(0, 7),
          body.account_id || null,
          id,
          `${name} 办卡充值`,
          initialBonusCents > 0 ? `实付 ¥${(initialPaidCents / 100).toFixed(2)}，赠金 ¥${(initialBonusCents / 100).toFixed(2)}` : "",
          now,
          now
        )
        .run();
      await recalcPrepaidCard(env, id);
    }

    if (Array.isArray(body.attachments) && body.attachments.length > 0) {
      const normalized = body.attachments.map((a) => ({ ...a, image_kind: a.image_kind || "card" }));
      await syncEntityAttachments(env, "prepaid_card", id, normalized);
    }

    return json({ id }, 201);
  }

  const cardMatch = path.match(/^\/api\/prepaid-cards\/([^/]+)(?:\/(topup|spend))?$/);
  if (cardMatch) {
    const cardId = decodeURIComponent(cardMatch[1]);
    const action = cardMatch[2] || "";
    const card = await env.DB.prepare("SELECT * FROM prepaid_cards WHERE id = ?").bind(cardId).first();
    if (!card) return errorJson("储值卡不存在。", 404, "NOT_FOUND");

    if (!action && method === "PATCH") {
      const body = await readJsonBody(request);
      if (!body) return errorJson("请求体不是合法 JSON。", 400);
      const nextOpening =
        body.opening_balance !== undefined || body.opening_balance_cents !== undefined
          ? Math.max(0, Math.round(Number(body.opening_balance_cents ?? toCents(body.opening_balance)) || 0))
          : card.opening_balance_cents;

      await env.DB.prepare(
        `UPDATE prepaid_cards
         SET name = ?, merchant = ?, card_number = ?, note = ?, color = ?, archived = ?, opening_balance_cents = ?, updated_at = ?
         WHERE id = ?`
      )
        .bind(
          body.name !== undefined ? String(body.name).trim().slice(0, 80) : card.name,
          body.merchant !== undefined ? String(body.merchant).trim().slice(0, 80) : card.merchant,
          body.card_number !== undefined ? String(body.card_number).trim().slice(0, 80) : card.card_number,
          body.note !== undefined ? String(body.note).trim().slice(0, 400) : card.note,
          body.color !== undefined ? String(body.color).slice(0, 20) : card.color,
          body.archived !== undefined ? (body.archived ? 1 : 0) : card.archived,
          nextOpening,
          new Date().toISOString(),
          cardId
        )
        .run();

      await recalcPrepaidCard(env, cardId);
      if (Array.isArray(body.attachments)) {
        const normalized = body.attachments.map((a) => ({ ...a, image_kind: a.image_kind || "card" }));
        await syncEntityAttachments(env, "prepaid_card", cardId, normalized);
      }
      return json({ updated: true, id: cardId });
    }

    if (!action && method === "DELETE") {
      const cnt = await env.DB.prepare(
        "SELECT COUNT(*) AS cnt FROM transactions WHERE prepaid_card_id = ? AND deleted_at IS NULL"
      )
        .bind(cardId)
        .first();
      if (Number(cnt?.cnt || 0) > 0) {
        await env.DB.prepare("UPDATE prepaid_cards SET archived = 1, updated_at = ? WHERE id = ?")
          .bind(new Date().toISOString(), cardId)
          .run();
        return json({ archived: true, id: cardId });
      }
      await env.DB.batch([
        env.DB.prepare("DELETE FROM attachments WHERE entity_type = 'prepaid_card' AND entity_id = ?").bind(cardId),
        env.DB.prepare("DELETE FROM prepaid_cards WHERE id = ?").bind(cardId),
      ]);
      return json({ deleted: true, id: cardId });
    }

    if (action === "topup" && method === "POST") {
      const body = await readJsonBody(request);
      if (!body) return errorJson("请求体不是合法 JSON。", 400);
      const paidCents = Math.round(Number(body.amount_cents ?? toCents(body.amount)));
      const bonusCents = Math.max(0, Math.round(Number(body.bonus_cents ?? toCents(body.bonus || 0)) || 0));
      if (!Number.isFinite(paidCents) || paidCents < 0 || paidCents + bonusCents <= 0) {
        return errorJson("请输入有效的充值金额。", 400);
      }
      const occurredAt = isValidDateStr(body.occurred_at) ? body.occurred_at : localNow.date;
      const txId = generateId("tx");
      const now = new Date().toISOString();
      const title = String(body.title || `${card.name} 充值`).trim().slice(0, 100);
      const note = String(body.note || (bonusCents > 0 ? `实付 ¥${(paidCents / 100).toFixed(2)}，赠金 ¥${(bonusCents / 100).toFixed(2)}` : "")).trim().slice(0, 500);

      await env.DB.prepare(
        `INSERT INTO transactions (
           id, tx_type, amount_cents, prepaid_deduct_cents, bonus_cents,
           occurred_at, occurred_time, occurred_month,
           account_id, prepaid_card_id, category_id, title, note, created_at, updated_at
         ) VALUES (?, 'prepaid_topup', ?, 0, ?, ?, ?, ?, ?, ?, 'cat_prepaid_topup', ?, ?, ?, ?)`
      )
        .bind(
          txId,
          paidCents,
          bonusCents,
          occurredAt,
          localNow.time,
          occurredAt.slice(0, 7),
          body.account_id || null,
          cardId,
          title,
          note,
          now,
          now
        )
        .run();

      await recalcPrepaidCard(env, cardId);
      if (Array.isArray(body.attachments) && body.attachments.length > 0) {
        await syncEntityAttachments(env, "transaction", txId, body.attachments);
      }
      return json({ id: txId, card_id: cardId }, 201);
    }

    if (action === "spend" && method === "POST") {
      const body = await readJsonBody(request);
      if (!body) return errorJson("请求体不是合法 JSON。", 400);
      const deductCents = Math.round(Number(body.deduct_cents ?? toCents(body.amount)));
      if (!Number.isFinite(deductCents) || deductCents <= 0) {
        return errorJson("请输入有效的储值卡消费金额。", 400);
      }
      const occurredAt = isValidDateStr(body.occurred_at) ? body.occurred_at : localNow.date;
      const txId = generateId("tx");
      const now = new Date().toISOString();
      const title = String(body.title || `${card.name} 消费`).trim().slice(0, 100);
      const note = String(body.note || "").trim().slice(0, 500);

      await env.DB.prepare(
        `INSERT INTO transactions (
           id, tx_type, amount_cents, prepaid_deduct_cents, bonus_cents,
           occurred_at, occurred_time, occurred_month,
           prepaid_card_id, category_id, title, note, created_at, updated_at
         ) VALUES (?, 'prepaid_spend', 0, ?, 0, ?, ?, ?, ?, ?, ?, ?, ?, ?)`
      )
        .bind(
          txId,
          deductCents,
          occurredAt,
          localNow.time,
          occurredAt.slice(0, 7),
          cardId,
          body.category_id || "cat_other_exp",
          title,
          note,
          now,
          now
        )
        .run();

      await recalcPrepaidCard(env, cardId);
      if (Array.isArray(body.attachments) && body.attachments.length > 0) {
        await syncEntityAttachments(env, "transaction", txId, body.attachments);
      }
      return json({ id: txId, card_id: cardId }, 201);
    }
  }

  // 7. Debt & Installments (债务板块与分期账单)
  if (method === "GET" && path === "/api/debt/overview") {
    const [instRows, schedRows] = await Promise.all([
      env.DB.prepare(
        `SELECT i.*, c.name AS category_name, c.icon AS category_icon, a.name AS account_name, a.icon AS account_icon
         FROM installments i
         LEFT JOIN categories c ON c.id = i.category_id
         LEFT JOIN accounts a ON a.id = i.account_id
         ORDER BY CASE WHEN i.status = 'active' THEN 0 ELSE 1 END, i.created_at DESC`
      ).all(),
      env.DB.prepare(
        `SELECT s.*, i.title AS installment_title, i.merchant AS installment_merchant,
                i.total_periods, i.account_id, i.category_id, i.status AS installment_status
         FROM installment_schedules s
         JOIN installments i ON i.id = s.installment_id
         ORDER BY s.due_month ASC, s.due_date ASC, s.period_no ASC`
      ).all(),
    ]);

    const instList = instRows.results || [];
    const schedList = schedRows.results || [];
    const attMap = await fetchAttachmentsMap(env, "installment", instList.map((i) => i.id));

    const instById = new Map();
    const schedByInst = new Map();

    for (const inst of instList) {
      const hydrated = {
        ...inst,
        attachments: attMap.get(inst.id) || [],
        paid_periods: 0,
        remaining_periods: 0,
        paid_cents: 0,
        remaining_cents: 0,
        next_due_date: null,
        next_due_cents: 0,
        schedules: [],
      };
      instById.set(inst.id, hydrated);
      schedByInst.set(inst.id, []);
    }

    let totalDebtCents = 0;
    let currentMonthPendingCents = 0;
    let currentMonthPaidCents = 0;
    const nextMonth = addMonths(localNow.month, 1);
    let nextMonthPendingCents = 0;

    const monthMap = new Map();

    for (const s of schedList) {
      const parent = instById.get(s.installment_id);
      if (parent) {
        parent.schedules.push(s);
        if (s.status === "paid") {
          parent.paid_periods++;
          parent.paid_cents += s.amount_cents;
        } else if (s.status === "pending" && parent.status === "active") {
          parent.remaining_periods++;
          parent.remaining_cents += s.amount_cents;
          if (!parent.next_due_date) {
            parent.next_due_date = s.due_date;
            parent.next_due_cents = s.amount_cents;
          }
        }
      }

      if (s.installment_status === "cancelled") continue;

      if (s.status === "pending" && s.installment_status === "active") {
        totalDebtCents += s.amount_cents;
        if (s.due_month === localNow.month) currentMonthPendingCents += s.amount_cents;
        if (s.due_month === nextMonth) nextMonthPendingCents += s.amount_cents;
      } else if (s.status === "paid" && s.due_month === localNow.month) {
        currentMonthPaidCents += s.amount_cents;
      }

      // Include current month, future months, and any overdue pending months in monthly view
      if (s.due_month >= localNow.month || s.status === "pending") {
        if (!monthMap.has(s.due_month)) {
          monthMap.set(s.due_month, {
            month: s.due_month,
            total_cents: 0,
            pending_cents: 0,
            paid_cents: 0,
            item_count: 0,
            pending_count: 0,
            items: [],
          });
        }
        const m = monthMap.get(s.due_month);
        m.total_cents += s.amount_cents;
        m.item_count++;
        if (s.status === "pending") {
          m.pending_cents += s.amount_cents;
          m.pending_count++;
        } else if (s.status === "paid") {
          m.paid_cents += s.amount_cents;
        }
        const productImg = (attMap.get(s.installment_id) || [])[0]?.url || null;
        m.items.push({
          schedule_id: s.id,
          installment_id: s.installment_id,
          title: s.installment_title,
          merchant: s.installment_merchant,
          period_no: s.period_no,
          total_periods: s.total_periods,
          due_date: s.due_date,
          due_month: s.due_month,
          principal_cents: s.principal_cents,
          fee_cents: s.fee_cents,
          amount_cents: s.amount_cents,
          status: s.status,
          paid_at: s.paid_at,
          account_id: s.account_id,
          product_image_url: productImg,
        });
      }
    }

    const monthlySchedule = Array.from(monthMap.values()).sort((a, b) => a.month.localeCompare(b.month));
    const installments = Array.from(instById.values());

    return json({
      current_month: localNow.month,
      next_month: nextMonth,
      total_debt_cents: totalDebtCents,
      current_month_pending_cents: currentMonthPendingCents,
      current_month_paid_cents: currentMonthPaidCents,
      next_month_pending_cents: nextMonthPendingCents,
      active_count: installments.filter((i) => i.status === "active").length,
      completed_count: installments.filter((i) => i.status === "completed").length,
      monthly_schedule: monthlySchedule,
      installments,
    });
  }

  if (method === "POST" && path === "/api/installments") {
    const body = await readJsonBody(request);
    if (!body) return errorJson("请求体不是合法 JSON。", 400);

    const title = String(body.title || "").trim().slice(0, 100);
    if (!title) return errorJson("请填写分期商品或项目名称。", 400);

    const principalCents = Math.round(Number(body.principal_cents ?? toCents(body.principal ?? body.total_amount)));
    const feeTotalCents = Math.max(0, Math.round(Number(body.fee_total_cents ?? toCents(body.fee_total || 0)) || 0));
    const totalPeriods = Math.round(Number(body.total_periods));
    const startMonth = isValidMonthStr(body.start_month) ? body.start_month : localNow.month;
    const dueDay = Math.max(1, Math.min(28, Math.round(Number(body.due_day) || 10)));
    const alreadyPaidPeriods = Math.max(0, Math.min(totalPeriods - 1, Math.round(Number(body.already_paid_periods) || 0)));

    if (!Number.isFinite(principalCents) || principalCents <= 0) {
      return errorJson("请输入有效的分期总本金。", 400);
    }
    if (!Number.isFinite(totalPeriods) || totalPeriods < 2 || totalPeriods > 120) {
      return errorJson("分期期数需在 2 到 120 期之间。", 400);
    }

    const id = generateId("inst");
    const now = new Date().toISOString();
    const totalCents = principalCents + feeTotalCents;
    const periods = splitInstallmentAmounts(principalCents, feeTotalCents, totalPeriods);

    const stmts = [
      env.DB.prepare(
        `INSERT INTO installments (
           id, title, merchant, category_id, account_id,
           principal_cents, fee_total_cents, total_cents, total_periods,
           start_month, due_day, status, note, created_at, updated_at
         ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'active', ?, ?, ?)`
      ).bind(
        id,
        title,
        String(body.merchant || "").trim().slice(0, 80),
        body.category_id || "cat_installment",
        body.account_id || null,
        principalCents,
        feeTotalCents,
        totalCents,
        totalPeriods,
        startMonth,
        dueDay,
        String(body.note || "").trim().slice(0, 400),
        now,
        now
      ),
    ];

    for (const p of periods) {
      const dueMonth = addMonths(startMonth, p.period_no - 1);
      const dueDate = clampDueDate(dueMonth, dueDay);
      const isAlreadyPaid = p.period_no <= alreadyPaidPeriods;
      stmts.push(
        env.DB.prepare(
          `INSERT INTO installment_schedules (
             id, installment_id, period_no, due_month, due_date,
             principal_cents, fee_cents, amount_cents, status, paid_at
           ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`
        ).bind(
          generateId("sch"),
          id,
          p.period_no,
          dueMonth,
          dueDate,
          p.principal_cents,
          p.fee_cents,
          p.amount_cents,
          isAlreadyPaid ? "paid" : "pending",
          isAlreadyPaid ? dueDate : null
        )
      );
    }

    await env.DB.batch(stmts);

    if (Array.isArray(body.attachments) && body.attachments.length > 0) {
      const normalized = body.attachments.map((a) => ({ ...a, image_kind: a.image_kind || "product" }));
      await syncEntityAttachments(env, "installment", id, normalized);
    }

    return json({ id }, 201);
  }

  const instSchedMatch = path.match(/^\/api\/installments\/([^/]+)\/schedules\/([^/]+)\/(pay|unpay)$/);
  if (instSchedMatch && method === "POST") {
    const instId = decodeURIComponent(instSchedMatch[1]);
    const schId = decodeURIComponent(instSchedMatch[2]);
    const action = instSchedMatch[3];

    const inst = await env.DB.prepare("SELECT * FROM installments WHERE id = ?").bind(instId).first();
    if (!inst) return errorJson("分期项目不存在。", 404);
    const sch = await env.DB.prepare("SELECT * FROM installment_schedules WHERE id = ? AND installment_id = ?")
      .bind(schId, instId)
      .first();
    if (!sch) return errorJson("分期期次不存在。", 404);

    if (action === "pay") {
      if (sch.status === "paid") return json({ already_paid: true });
      const body = (await readJsonBody(request)) || {};
      const occurredAt = isValidDateStr(body.occurred_at)
        ? body.occurred_at
        : sch.due_month === localNow.month
          ? localNow.date
          : sch.due_date;
      const accountId = body.account_id || inst.account_id || null;
      const txId = generateId("tx");
      const now = new Date().toISOString();

      await env.DB.batch([
        env.DB.prepare(
          `INSERT INTO transactions (
             id, tx_type, amount_cents, prepaid_deduct_cents, bonus_cents,
             occurred_at, occurred_time, occurred_month,
             account_id, category_id, installment_id, schedule_id,
             title, note, created_at, updated_at
           ) VALUES (?, 'installment_payment', ?, 0, 0, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`
        ).bind(
          txId,
          sch.amount_cents,
          occurredAt,
          localNow.time,
          occurredAt.slice(0, 7),
          accountId,
          inst.category_id || "cat_installment",
          instId,
          schId,
          `${inst.title}（第 ${sch.period_no}/${inst.total_periods} 期）`,
          sch.fee_cents > 0 ? `含手续费 ¥${(sch.fee_cents / 100).toFixed(2)}` : "免息分期",
          now,
          now
        ),
        env.DB.prepare(
          "UPDATE installment_schedules SET status = 'paid', paid_at = ?, transaction_id = ? WHERE id = ?"
        ).bind(occurredAt, txId, schId),
      ]);

      await syncInstallmentStatus(env, instId);
      return json({ paid: true, transaction_id: txId });
    }

    if (action === "unpay") {
      if (sch.status !== "paid") return json({ already_pending: true });
      const now = new Date().toISOString();
      const stmts = [
        env.DB.prepare(
          "UPDATE installment_schedules SET status = 'pending', paid_at = NULL, transaction_id = NULL WHERE id = ?"
        ).bind(schId),
      ];
      if (sch.transaction_id) {
        stmts.push(
          env.DB.prepare("UPDATE transactions SET deleted_at = ?, updated_at = ? WHERE id = ?").bind(
            now,
            now,
            sch.transaction_id
          )
        );
      }
      await env.DB.batch(stmts);
      await syncInstallmentStatus(env, instId);
      return json({ unpaid: true });
    }
  }

  const instMatch = path.match(/^\/api\/installments\/([^/]+)(?:\/(settle))?$/);
  if (instMatch) {
    const instId = decodeURIComponent(instMatch[1]);
    const action = instMatch[2] || "";
    const inst = await env.DB.prepare("SELECT * FROM installments WHERE id = ?").bind(instId).first();
    if (!inst) return errorJson("分期项目不存在。", 404);

    if (action === "settle" && method === "POST") {
      const body = (await readJsonBody(request)) || {};
      const pendingRows = await env.DB.prepare(
        "SELECT * FROM installment_schedules WHERE installment_id = ? AND status = 'pending' ORDER BY period_no ASC"
      )
        .bind(instId)
        .all();
      const list = pendingRows.results || [];
      if (list.length === 0) return json({ settled: true, amount_cents: 0 });

      const remainingCents = list.reduce((sum, r) => sum + Number(r.amount_cents || 0), 0);
      const occurredAt = isValidDateStr(body.occurred_at) ? body.occurred_at : localNow.date;
      const txId = generateId("tx");
      const now = new Date().toISOString();

      await env.DB.batch([
        env.DB.prepare(
          `INSERT INTO transactions (
             id, tx_type, amount_cents, prepaid_deduct_cents, bonus_cents,
             occurred_at, occurred_time, occurred_month,
             account_id, category_id, installment_id,
             title, note, created_at, updated_at
           ) VALUES (?, 'installment_payment', ?, 0, 0, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`
        ).bind(
          txId,
          remainingCents,
          occurredAt,
          localNow.time,
          occurredAt.slice(0, 7),
          body.account_id || inst.account_id || null,
          inst.category_id || "cat_installment",
          instId,
          `${inst.title}（提前结清剩余 ${list.length} 期）`,
          `一次性结清第 ${list[0].period_no}-${list[list.length - 1].period_no} 期`,
          now,
          now
        ),
        env.DB.prepare(
          "UPDATE installment_schedules SET status = 'paid', paid_at = ?, transaction_id = ? WHERE installment_id = ? AND status = 'pending'"
        ).bind(occurredAt, txId, instId),
        env.DB.prepare("UPDATE installments SET status = 'completed', updated_at = ? WHERE id = ?").bind(
          now,
          instId
        ),
      ]);

      return json({ settled: true, transaction_id: txId, amount_cents: remainingCents });
    }

    if (!action && method === "PATCH") {
      const body = await readJsonBody(request);
      if (!body) return errorJson("请求体不是合法 JSON。", 400);
      await env.DB.prepare(
        `UPDATE installments
         SET title = ?, merchant = ?, category_id = ?, account_id = ?, note = ?, updated_at = ?
         WHERE id = ?`
      )
        .bind(
          body.title !== undefined ? String(body.title).trim().slice(0, 100) : inst.title,
          body.merchant !== undefined ? String(body.merchant).trim().slice(0, 80) : inst.merchant,
          body.category_id !== undefined ? body.category_id || null : inst.category_id,
          body.account_id !== undefined ? body.account_id || null : inst.account_id,
          body.note !== undefined ? String(body.note).trim().slice(0, 400) : inst.note,
          new Date().toISOString(),
          instId
        )
        .run();

      if (Array.isArray(body.attachments)) {
        const normalized = body.attachments.map((a) => ({ ...a, image_kind: a.image_kind || "product" }));
        await syncEntityAttachments(env, "installment", instId, normalized);
      }
      return json({ updated: true, id: instId });
    }

    if (!action && method === "DELETE") {
      await env.DB.batch([
        env.DB.prepare("DELETE FROM attachments WHERE entity_type = 'installment' AND entity_id = ?").bind(instId),
        env.DB.prepare("DELETE FROM installment_schedules WHERE installment_id = ?").bind(instId),
        env.DB.prepare("DELETE FROM installments WHERE id = ?").bind(instId),
      ]);
      return json({ deleted: true, id: instId });
    }
  }

  // 8. Accounts & Categories Management
  if (method === "GET" && path === "/api/accounts") {
    return json({ accounts: await getAccountsWithBalances(env, true) });
  }

  if (method === "POST" && path === "/api/accounts") {
    const body = await readJsonBody(request);
    const name = String(body?.name || "").trim().slice(0, 60);
    if (!name) return errorJson("请填写账户名称。", 400);
    const id = generateId("acc");
    const now = new Date().toISOString();
    const initialCents = Math.round(Number(body.initial_balance_cents ?? toCents(body.initial_balance || 0)) || 0);
    await env.DB.prepare(
      `INSERT INTO accounts (id, name, type, icon, color, initial_balance_cents, sort_order, archived, created_at, updated_at)
       VALUES (?, ?, ?, ?, ?, ?, 60, 0, ?, ?)`
    )
      .bind(
        id,
        name,
        String(body.type || "ewallet").slice(0, 20),
        String(body.icon || "💳").slice(0, 8),
        String(body.color || "#2563eb").slice(0, 20),
        initialCents,
        now,
        now
      )
      .run();
    return json({ id }, 201);
  }

  const accMatch = path.match(/^\/api\/accounts\/([^/]+)$/);
  if (accMatch && method === "PATCH") {
    const accId = decodeURIComponent(accMatch[1]);
    const existing = await env.DB.prepare("SELECT * FROM accounts WHERE id = ?").bind(accId).first();
    if (!existing) return errorJson("账户不存在。", 404);
    const body = (await readJsonBody(request)) || {};
    const initialCents =
      body.initial_balance !== undefined || body.initial_balance_cents !== undefined
        ? Math.round(Number(body.initial_balance_cents ?? toCents(body.initial_balance)) || 0)
        : existing.initial_balance_cents;
    await env.DB.prepare(
      `UPDATE accounts SET name = ?, icon = ?, color = ?, initial_balance_cents = ?, archived = ?, updated_at = ? WHERE id = ?`
    )
      .bind(
        body.name !== undefined ? String(body.name).trim().slice(0, 60) : existing.name,
        body.icon !== undefined ? String(body.icon).slice(0, 8) : existing.icon,
        body.color !== undefined ? String(body.color).slice(0, 20) : existing.color,
        initialCents,
        body.archived !== undefined ? (body.archived ? 1 : 0) : existing.archived,
        new Date().toISOString(),
        accId
      )
      .run();
    return json({ updated: true, id: accId });
  }

  if (method === "POST" && path === "/api/categories") {
    const body = await readJsonBody(request);
    const name = String(body?.name || "").trim().slice(0, 40);
    const kind = body?.kind === "income" ? "income" : "expense";
    if (!name) return errorJson("请填写分类名称。", 400);
    const id = generateId("cat");
    await env.DB.prepare(
      `INSERT INTO categories (id, name, kind, icon, color, sort_order, is_system, archived, created_at)
       VALUES (?, ?, ?, ?, ?, 90, 0, 0, ?)`
    )
      .bind(id, name, kind, String(body.icon || "🏷️").slice(0, 8), String(body.color || "#64748b").slice(0, 20), new Date().toISOString())
      .run();
    return json({ id }, 201);
  }

  // 9. Stats & Analytics
  if (method === "GET" && path === "/api/stats") {
    const monthParam = url.searchParams.get("month");
    const targetMonth = isValidMonthStr(monthParam) ? monthParam : localNow.month;
    const targetYear = targetMonth.slice(0, 4);

    const [summary, expCats, prepaidCats, dailyRows, yearlyRows, accounts] = await Promise.all([
      getMonthSummary(env, targetMonth),
      env.DB.prepare(
        `SELECT
           COALESCE(c.id, 'uncategorized') AS category_id,
           COALESCE(c.name, '未分类') AS name,
           COALESCE(c.icon, '🧾') AS icon,
           COALESCE(c.color, '#64748b') AS color,
           SUM(t.amount_cents) AS total_cents,
           COUNT(*) AS count
         FROM transactions t
         LEFT JOIN categories c ON c.id = t.category_id
         WHERE t.occurred_month = ? AND t.deleted_at IS NULL
           AND t.tx_type IN ('expense', 'prepaid_topup', 'installment_payment')
         GROUP BY COALESCE(c.id, 'uncategorized')
         ORDER BY total_cents DESC`
      )
        .bind(targetMonth)
        .all(),
      env.DB.prepare(
        `SELECT
           COALESCE(c.id, 'uncategorized') AS category_id,
           COALESCE(c.name, '未分类') AS name,
           COALESCE(c.icon, '🎫') AS icon,
           COALESCE(c.color, '#0f766e') AS color,
           SUM(t.prepaid_deduct_cents) AS total_cents,
           COUNT(*) AS count
         FROM transactions t
         LEFT JOIN categories c ON c.id = t.category_id
         WHERE t.occurred_month = ? AND t.deleted_at IS NULL
           AND t.tx_type = 'prepaid_spend'
         GROUP BY COALESCE(c.id, 'uncategorized')
         ORDER BY total_cents DESC`
      )
        .bind(targetMonth)
        .all(),
      env.DB.prepare(
        `SELECT
           occurred_at AS date,
           SUM(CASE WHEN tx_type IN ('expense', 'prepaid_topup', 'installment_payment') THEN amount_cents ELSE 0 END) AS expense_cents,
           SUM(CASE WHEN tx_type = 'income' THEN amount_cents ELSE 0 END) AS income_cents
         FROM transactions
         WHERE occurred_month = ? AND deleted_at IS NULL
         GROUP BY occurred_at
         ORDER BY occurred_at ASC`
      )
        .bind(targetMonth)
        .all(),
      env.DB.prepare(
        `SELECT
           occurred_month AS month,
           SUM(CASE WHEN tx_type IN ('expense', 'prepaid_topup', 'installment_payment') THEN amount_cents ELSE 0 END) AS expense_cents,
           SUM(CASE WHEN tx_type = 'income' THEN amount_cents ELSE 0 END) AS income_cents
         FROM transactions
         WHERE substr(occurred_month, 1, 4) = ? AND deleted_at IS NULL
         GROUP BY occurred_month
         ORDER BY occurred_month ASC`
      )
        .bind(targetYear)
        .all(),
      getAccountsWithBalances(env, false),
    ]);

    const liquidAssetsCents = accounts.reduce((sum, a) => sum + Number(a.balance_cents || 0), 0);

    return json({
      month: targetMonth,
      year: targetYear,
      summary,
      expense_by_category: expCats.results || [],
      prepaid_spend_by_category: prepaidCats.results || [],
      daily_series: dailyRows.results || [],
      yearly_series: yearlyRows.results || [],
      assets: {
        liquid_assets_cents: liquidAssetsCents,
        prepaid_balance_cents: summary.total_prepaid_balance_cents,
        total_debt_cents: summary.total_debt_cents,
        net_worth_cents: liquidAssetsCents + summary.total_prepaid_balance_cents - summary.total_debt_cents,
        accounts,
      },
    });
  }

  // 10. Backups & Export (D1 -> Private R2)
  if (method === "GET" && path === "/api/backups") {
    const rows = await env.DB.prepare("SELECT * FROM backup_logs ORDER BY created_at DESC LIMIT 50").all();
    return json({
      backups: (rows.results || []).map((r) => ({
        ...r,
        counts: (() => {
          try {
            return JSON.parse(r.row_counts_json);
          } catch {
            return {};
          }
        })(),
      })),
    });
  }

  if (method === "POST" && path === "/api/backups/run") {
    try {
      const created = await runDatabaseBackup(env, "manual");
      return json({ backup: created }, 201);
    } catch (err) {
      logEvent("error", "manual_backup_error", { message: String(err) });
      return errorJson(`备份失败：${err.message}`, 500);
    }
  }

  const bakDownloadMatch = path.match(/^\/api\/backups\/([^/]+)\/download$/);
  if (bakDownloadMatch && method === "GET") {
    const bakId = decodeURIComponent(bakDownloadMatch[1]);
    const row = await env.DB.prepare("SELECT * FROM backup_logs WHERE id = ?").bind(bakId).first();
    if (!row) return errorJson("备份记录不存在。", 404);
    const obj = await env.BACKUPS.get(row.r2_key);
    if (!obj) return errorJson("备份文件在 R2 中已不存在。", 404);
    const filename = row.r2_key.split("/").pop() || `${bakId}.json`;
    return new Response(obj.body, {
      status: 200,
      headers: {
        "content-type": "application/json; charset=utf-8",
        "content-disposition": `attachment; filename="${filename}"`,
        "cache-control": "no-store",
      },
    });
  }

  if (method === "GET" && path === "/api/export") {
    const format = (url.searchParams.get("format") || "json").toLowerCase();
    if (format === "csv") {
      const csv = await buildCsvExport(env);
      return new Response(csv, {
        status: 200,
        headers: {
          "content-type": "text/csv; charset=utf-8",
          "content-disposition": `attachment; filename="ledger-${localNow.date}.csv"`,
          "cache-control": "no-store",
        },
      });
    }
    const { data, counts } = await exportAllTables(env);
    const payload = JSON.stringify(
      {
        schema_version: 1,
        app: "ledger-irin (app.example.invalid)",
        exported_at: new Date().toISOString(),
        counts,
        data,
      },
      null,
      2
    );
    return new Response(payload, {
      status: 200,
      headers: {
        "content-type": "application/json; charset=utf-8",
        "content-disposition": `attachment; filename="ledger-${localNow.date}.json"`,
        "cache-control": "no-store",
      },
    });
  }

  return errorJson("接口不存在。", 404, "NOT_FOUND");
}

// ---------------- Worker Export ----------------

export default {
  async fetch(request, env, ctx) {
    const url = new URL(request.url);
    try {
      if (url.pathname.startsWith("/api/")) {
        return await handleApi(request, env, ctx);
      }

      // Public landing page at "/" (reflects active Access session if already signed in)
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

      // Protected ledger application at "/app"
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
        return await env.ASSETS.fetch(request);
      }

      return new Response("Not Found", { status: 404 });
    } catch (err) {
      logEvent("error", "unhandled_worker_error", {
        path: url.pathname,
        method: request.method,
        message: err?.message || String(err),
      });
      return errorJson("服务器内部错误，请稍后重试。", 500, "INTERNAL_ERROR");
    }
  },

  async scheduled(controller, env, ctx) {
    ctx.waitUntil(
      runDatabaseBackup(env, "cron").catch((err) => {
        logEvent("error", "scheduled_backup_failed", {
          cron: controller.cron,
          message: err?.message || String(err),
        });
      })
    );
  },
};
