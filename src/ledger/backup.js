// D1 full snapshot backup to private R2 bucket (scheduled cron & manual) + CSV/JSON export

import { csvEscape, generateId, getLocalDateParts, getOffsetMinutes, logEvent } from "./utils.js";

export async function exportAllTables(env) {
  const [
    accounts,
    categories,
    prepaid_cards,
    installments,
    installment_schedules,
    transactions,
    attachments,
  ] = await Promise.all([
    env.DB.prepare("SELECT * FROM accounts ORDER BY sort_order ASC, created_at ASC").all(),
    env.DB.prepare("SELECT * FROM categories ORDER BY kind ASC, sort_order ASC, created_at ASC").all(),
    env.DB.prepare("SELECT * FROM prepaid_cards ORDER BY archived ASC, created_at DESC").all(),
    env.DB.prepare("SELECT * FROM installments ORDER BY created_at DESC").all(),
    env.DB.prepare("SELECT * FROM installment_schedules ORDER BY due_month ASC, period_no ASC").all(),
    env.DB.prepare("SELECT * FROM transactions ORDER BY occurred_at DESC, created_at DESC").all(),
    env.DB.prepare("SELECT * FROM attachments ORDER BY created_at DESC").all(),
  ]);

  const data = {
    accounts: accounts.results || [],
    categories: categories.results || [],
    prepaid_cards: prepaid_cards.results || [],
    installments: installments.results || [],
    installment_schedules: installment_schedules.results || [],
    transactions: transactions.results || [],
    attachments: attachments.results || [],
  };

  const counts = {
    accounts: data.accounts.length,
    categories: data.categories.length,
    prepaid_cards: data.prepaid_cards.length,
    installments: data.installments.length,
    installment_schedules: data.installment_schedules.length,
    transactions: data.transactions.filter((t) => !t.deleted_at).length,
    attachments: data.attachments.length,
  };

  return { data, counts };
}

export async function runDatabaseBackup(env, triggerType = "cron") {
  if (!env.BACKUPS) {
    throw new Error("未配置私有 R2 备份桶 BACKUPS。");
  }

  const now = new Date();
  const offsetMin = getOffsetMinutes(env);
  const local = getLocalDateParts(now, offsetMin);
  const { data, counts } = await exportAllTables(env);

  const snapshot = {
    schema_version: 1,
    app: "ledger-irin (app.example.invalid)",
    exported_at: now.toISOString(),
    local_date: local.date,
    trigger_type: triggerType,
    counts,
    data,
  };

  const payload = JSON.stringify(snapshot, null, 2);
  const bytes = new TextEncoder().encode(payload);
  const id = generateId("bak");
  const stamp = `${local.date}_${local.time.replace(":", "")}`;
  const r2Key = `backups/ledger-${stamp}-${triggerType}-${id.slice(-6)}.json`;

  await env.BACKUPS.put(r2Key, bytes, {
    httpMetadata: {
      contentType: "application/json; charset=utf-8",
    },
    customMetadata: {
      triggerType,
      localDate: local.date,
      transactions: String(counts.transactions),
    },
  });

  await env.DB.prepare(
    `INSERT INTO backup_logs (id, r2_key, trigger_type, size_bytes, row_counts_json, created_at)
     VALUES (?, ?, ?, ?, ?, ?)`
  )
    .bind(id, r2Key, triggerType, bytes.byteLength, JSON.stringify(counts), now.toISOString())
    .run();

  // Retain latest N backups
  const retention = Math.max(5, Math.min(180, Number(env.BACKUP_RETENTION_COUNT) || 30));
  const oldRows = await env.DB.prepare(
    `SELECT id, r2_key FROM backup_logs ORDER BY created_at DESC LIMIT 200 OFFSET ?`
  )
    .bind(retention)
    .all();

  for (const row of oldRows.results || []) {
    await env.BACKUPS.delete(row.r2_key).catch(() => {});
    await env.DB.prepare("DELETE FROM backup_logs WHERE id = ?").bind(row.id).run();
  }

  logEvent("info", "d1_backup_completed", {
    id,
    r2Key,
    triggerType,
    sizeBytes: bytes.byteLength,
    counts,
  });

  return {
    id,
    r2_key: r2Key,
    trigger_type: triggerType,
    size_bytes: bytes.byteLength,
    counts,
    created_at: now.toISOString(),
  };
}

export async function buildCsvExport(env) {
  const rows = await env.DB.prepare(
    `SELECT
       t.occurred_at,
       t.occurred_time,
       t.tx_type,
       t.title,
       t.amount_cents,
       t.prepaid_deduct_cents,
       t.bonus_cents,
       c.name AS category_name,
       a.name AS account_name,
       ta.name AS to_account_name,
       pc.name AS prepaid_card_name,
       t.note
     FROM transactions t
     LEFT JOIN categories c ON c.id = t.category_id
     LEFT JOIN accounts a ON a.id = t.account_id
     LEFT JOIN accounts ta ON ta.id = t.to_account_id
     LEFT JOIN prepaid_cards pc ON pc.id = t.prepaid_card_id
     WHERE t.deleted_at IS NULL
     ORDER BY t.occurred_at DESC, t.created_at DESC`
  ).all();

  const typeLabel = {
    expense: "支出",
    income: "收入",
    transfer: "转账",
    prepaid_topup: "储值卡充值(计支出)",
    prepaid_spend: "储值卡减免消费",
    installment_payment: "分期还款(计支出)",
  };

  const header = [
    "日期",
    "时间",
    "类型",
    "标题/商户",
    "实付金额(元)",
    "储值卡减免(元)",
    "充值赠金(元)",
    "分类",
    "账户",
    "转入账户",
    "储值卡",
    "备注",
  ];

  const lines = [header.map(csvEscape).join(",")];
  for (const r of rows.results || []) {
    lines.push(
      [
        r.occurred_at,
        r.occurred_time || "",
        typeLabel[r.tx_type] || r.tx_type,
        r.title || "",
        (Number(r.amount_cents || 0) / 100).toFixed(2),
        (Number(r.prepaid_deduct_cents || 0) / 100).toFixed(2),
        (Number(r.bonus_cents || 0) / 100).toFixed(2),
        r.category_name || "",
        r.account_name || "",
        r.to_account_name || "",
        r.prepaid_card_name || "",
        r.note || "",
      ]
        .map(csvEscape)
        .join(",")
    );
  }

  return "\uFEFF" + lines.join("\r\n");
}
