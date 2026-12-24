// Workers AI + Vectorize integration for semantic memory recall & periodic summaries
import { generateId } from "./utils.js";

const DEFAULT_EMBED_MODEL = "@cf/baai/bge-m3";
const DEFAULT_CHAT_MODEL = "@cf/zai-org/glm-4.7-flash";
const DEFAULT_FALLBACK_CHAT_MODEL = "@cf/meta/llama-3.3-70b-instruct-fp8-fast";

function extractChatText(res) {
  if (!res) return "";
  if (typeof res === "string") return res.trim();
  const choice = res.choices?.[0]?.message;
  if (choice) {
    if (typeof choice.content === "string" && choice.content.trim()) {
      return choice.content.trim();
    }
  }
  if (typeof res.response === "string" && res.response.trim()) {
    return res.response.trim();
  }
  return "";
}

export async function runChat(env, messages, options = {}) {
  const primaryModel = env.CHAT_MODEL || DEFAULT_CHAT_MODEL;
  const fallbackModel = env.FALLBACK_CHAT_MODEL || DEFAULT_FALLBACK_CHAT_MODEL;
  const maxTokens = options.maxTokens || 1000;
  const temperature = options.temperature ?? 0.45;

  const invoke = async (model) => {
    const payload = {
      messages,
      temperature,
      max_tokens: maxTokens,
      max_completion_tokens: maxTokens,
    };
    // Disable thinking tokens on GLM / Qwen thinking models so output goes directly into content fast
    if (/glm-4\.7|glm-5|qwen3/i.test(model)) {
      payload.chat_template_kwargs = { enable_thinking: false };
    }
    const res = await env.AI.run(model, payload);
    const text = extractChatText(res);
    if (!text) throw new Error(`Empty response from ${model}`);
    return { text, model };
  };

  try {
    return await invoke(primaryModel);
  } catch (err) {
    console.warn(JSON.stringify({ event: "ai_primary_failed", model: primaryModel, error: String(err) }));
    return await invoke(fallbackModel);
  }
}

export async function embedText(env, text) {
  const model = env.EMBEDDING_MODEL || DEFAULT_EMBED_MODEL;
  const clean = String(text || "").trim().slice(0, 6000);
  if (!clean) return null;

  const res = await env.AI.run(model, {
    text: [clean],
    truncate_inputs: true,
  });
  const vec = res?.data?.[0];
  if (!Array.isArray(vec) || vec.length === 0) {
    throw new Error("Embedding model returned empty vector");
  }
  return vec;
}

export async function upsertEntryVector(env, entry) {
  if (!env.AI || !env.VEC) return false;
  try {
    const header = entry.location ? `[${entry.entry_date} · ${entry.location}]` : `[${entry.entry_date}]`;
    const textToEmbed = `${header} ${entry.content || ""}`.trim();
    if (!textToEmbed) {
      await env.DB.prepare("UPDATE entries SET embedding_status = 'indexed' WHERE id = ?")
        .bind(entry.id)
        .run();
      return true;
    }
    const values = await embedText(env, textToEmbed);
    if (!values) return false;

    const year = Number(entry.entry_date.slice(0, 4)) || 2026;
    const month = entry.entry_date.slice(0, 7);

    await env.VEC.upsert([
      {
        id: entry.id,
        values,
        metadata: {
          entry_date: entry.entry_date,
          year,
          month,
          ...(entry.location ? { location: entry.location } : {}),
        },
      },
    ]);

    await env.DB.prepare("UPDATE entries SET embedding_status = 'indexed' WHERE id = ?")
      .bind(entry.id)
      .run();
    return true;
  } catch (err) {
    console.error(JSON.stringify({ event: "embed_upsert_failed", entryId: entry.id, error: String(err) }));
    await env.DB.prepare("UPDATE entries SET embedding_status = 'failed' WHERE id = ?")
      .bind(entry.id)
      .run()
      .catch(() => {});
    return false;
  }
}

export async function deleteEntryVector(env, entryId) {
  if (!env.VEC) return;
  try {
    await env.VEC.deleteByIds([entryId]);
  } catch (err) {
    console.warn(JSON.stringify({ event: "vec_delete_failed", entryId, error: String(err) }));
  }
}

export async function syncPendingEmbeddings(env, limit = 25) {
  if (!env.AI || !env.VEC) return { processed: 0, succeeded: 0 };
  const rows = await env.DB.prepare(
    `SELECT id, content, entry_date, location
     FROM entries
     WHERE deleted_at IS NULL AND embedding_status IN ('pending', 'failed')
     ORDER BY created_at DESC
     LIMIT ?`
  )
    .bind(limit)
    .all();

  let succeeded = 0;
  for (const row of rows.results || []) {
    const ok = await upsertEntryVector(env, row);
    if (ok) succeeded++;
  }
  return { processed: (rows.results || []).length, succeeded };
}

export async function findRelatedEntries(env, entryId, limit = 5) {
  if (!env.VEC || !env.AI) return [];

  const target = await env.DB.prepare(
    "SELECT id, content, entry_date, location FROM entries WHERE id = ? AND deleted_at IS NULL"
  )
    .bind(entryId)
    .first();
  if (!target) return [];

  let queryVector = null;
  try {
    const existing = await env.VEC.getByIds([entryId]);
    if (existing?.[0]?.values?.length) {
      queryVector = existing[0].values;
    }
  } catch {
    // Fallback to generating query vector directly
  }

  if (!queryVector) {
    const header = target.location ? `[${target.entry_date} · ${target.location}]` : `[${target.entry_date}]`;
    queryVector = await embedText(env, `${header} ${target.content}`);
  }
  if (!queryVector) return [];

  const result = await env.VEC.query(queryVector, {
    topK: limit + 4,
    returnMetadata: "all",
  });

  const matched = (result?.matches || [])
    .filter((m) => m.id !== entryId && (m.score ?? 0) >= 0.42)
    .slice(0, limit);

  if (!matched.length) return [];

  const scoreMap = new Map(matched.map((m) => [m.id, m.score]));
  const placeholders = matched.map(() => "?").join(",");
  const rows = await env.DB.prepare(
    `SELECT id, content, entry_date, created_at, location
     FROM entries
     WHERE id IN (${placeholders}) AND deleted_at IS NULL`
  )
    .bind(...matched.map((m) => m.id))
    .all();

  return (rows.results || [])
    .map((r) => ({
      ...r,
      score: Number((scoreMap.get(r.id) || 0).toFixed(3)),
    }))
    .sort((a, b) => b.score - a.score);
}

export async function recallMemories(env, { query, year, limit = 8 }) {
  const q = String(query || "").trim();
  if (!q) {
    return { answer: "请输入想回忆的问题或线索。", sources: [], model: null };
  }

  // 1. Vector semantic retrieval
  const candidateScores = new Map();
  if (env.AI && env.VEC) {
    try {
      const vec = await embedText(env, q);
      if (vec) {
        const vecOpts = { topK: 14, returnMetadata: "all" };
        if (year && Number.isFinite(Number(year))) {
          vecOpts.filter = { year: Number(year) };
        }
        const vecRes = await env.VEC.query(vec, vecOpts);
        for (const m of vecRes?.matches || []) {
          if ((m.score ?? 0) >= 0.32) {
            candidateScores.set(m.id, Math.max(candidateScores.get(m.id) || 0, m.score));
          }
        }
      }
    } catch (err) {
      console.warn(JSON.stringify({ event: "vec_query_failed", error: String(err) }));
    }
  }

  // 2. Hybrid keyword fallback from D1 (covers brand-new notes before Vectorize index settles)
  const keywords = q
    .replace(/[？?！!。，,、\s]+/g, " ")
    .trim()
    .split(" ")
    .filter((w) => w.length >= 2)
    .slice(0, 4);

  if (keywords.length > 0) {
    const likeConds = keywords.map(() => "(content LIKE ? OR location LIKE ?)").join(" OR ");
    const params = keywords.flatMap((k) => [`%${k}%`, `%${k}%`]);
    let yearClause = "";
    if (year && Number.isFinite(Number(year))) {
      yearClause = " AND entry_date LIKE ?";
      params.push(`${Number(year)}-%`);
    }
    const kwRows = await env.DB.prepare(
      `SELECT id FROM entries WHERE deleted_at IS NULL AND (${likeConds})${yearClause} ORDER BY entry_date DESC, created_at DESC LIMIT 8`
    )
      .bind(...params)
      .all();

    for (const r of kwRows.results || []) {
      if (!candidateScores.has(r.id)) {
        candidateScores.set(r.id, 0.55);
      } else {
        candidateScores.set(r.id, Math.min(0.99, candidateScores.get(r.id) + 0.08));
      }
    }
  }

  // If still empty, check if diary has any entries at all
  if (candidateScores.size === 0) {
    const countRow = await env.DB.prepare(
      "SELECT COUNT(*) AS cnt FROM entries WHERE deleted_at IS NULL"
    ).first();
    if (!countRow?.cnt) {
      return {
        answer: "日记本里还没有任何碎片记录。写下几条日常后，再来问我吧。",
        sources: [],
        model: null,
      };
    }
    // Pull most recent 6 entries as fallback context when user asks broad questions like "最近怎么样"
    const recent = await env.DB.prepare(
      "SELECT id FROM entries WHERE deleted_at IS NULL ORDER BY entry_date DESC, created_at DESC LIMIT 6"
    ).all();
    for (const r of recent.results || []) {
      candidateScores.set(r.id, 0.4);
    }
  }

  const rankedIds = Array.from(candidateScores.entries())
    .sort((a, b) => b[1] - a[1])
    .slice(0, limit)
    .map(([id]) => id);

  const placeholders = rankedIds.map(() => "?").join(",");
  const rows = await env.DB.prepare(
    `SELECT id, content, entry_date, created_at, location
     FROM entries
     WHERE id IN (${placeholders}) AND deleted_at IS NULL`
  )
    .bind(...rankedIds)
    .all();

  const rowMap = new Map((rows.results || []).map((r) => [r.id, r]));
  const sources = rankedIds
    .map((id) => {
      const r = rowMap.get(id);
      if (!r) return null;
      return {
        id: r.id,
        entry_date: r.entry_date,
        created_at: r.created_at,
        content: r.content,
        location: r.location || null,
        score: Number((candidateScores.get(id) || 0).toFixed(3)),
      };
    })
    .filter(Boolean);

  if (!sources.length) {
    return {
      answer: "在现有日记中没有找到直接相关的记忆片段。",
      sources: [],
      model: null,
    };
  }

  const contextBlock = sources
    .map(
      (s, idx) =>
        `【片段${idx + 1} | 日期 ${s.entry_date}${s.location ? ` | 地点 ${s.location}` : ""}】\n${s.content.slice(0, 700)}`
    )
    .join("\n\n");

  const messages = [
    {
      role: "system",
      content:
        "你是用户的私人日记回忆助手。请严格根据提供的日记片段回答用户的问题：\n" +
        "1. 用温和、清晰、克制的中文直接回答，不要空洞寒暄。\n" +
        "2. 提及具体事件时，用 [YYYY-MM-DD] 标注日期来源。\n" +
        "3. 如果片段里没有相关信息，请诚实说明“现有记录中未找到确切内容”，绝不编造。\n" +
        "4. 回答尽量精炼（150-350字为宜），层次清楚。",
    },
    {
      role: "user",
      content: `我的问题：${q}\n\n以下是检索到的相关日记片段：\n${contextBlock}`,
    },
  ];

  const { text, model } = await runChat(env, messages, { maxTokens: 900, temperature: 0.35 });

  return {
    answer: text,
    sources: sources.map((s) => ({
      id: s.id,
      entry_date: s.entry_date,
      location: s.location || null,
      excerpt: s.content.length > 140 ? `${s.content.slice(0, 140)}…` : s.content,
      score: s.score,
    })),
    model,
  };
}

export async function generatePeriodSummary(
  env,
  { periodType, periodKey, startDate, endDate, force = false }
) {
  if (!force) {
    const cached = await env.DB.prepare(
      "SELECT * FROM ai_summaries WHERE period_type = ? AND period_key = ?"
    )
      .bind(periodType, periodKey)
      .first();
    if (cached) {
      return {
        ...cached,
        highlights: cached.highlights_json ? JSON.parse(cached.highlights_json) : null,
        cached: true,
      };
    }
  }

  const rows = await env.DB.prepare(
    `SELECT id, content, entry_date, created_at, location
     FROM entries
     WHERE deleted_at IS NULL AND entry_date >= ? AND entry_date <= ?
     ORDER BY entry_date ASC, created_at ASC
     LIMIT 120`
  )
    .bind(startDate, endDate)
    .all();

  const entries = rows.results || [];
  if (entries.length === 0) {
    return {
      empty: true,
      period_type: periodType,
      period_key: periodKey,
      start_date: startDate,
      end_date: endDate,
      entry_count: 0,
      summary_md: "",
      message: `${startDate} 至 ${endDate} 期间没有日记记录。`,
    };
  }

  const label =
    periodType === "week"
      ? `周度回顾（${periodKey}，${startDate} 至 ${endDate}）`
      : periodType === "month"
        ? `月度回顾（${periodKey}，${startDate} 至 ${endDate}）`
        : `阶段回顾（${startDate} 至 ${endDate}）`;

  const diaryText = entries
    .map(
      (e) =>
        `[${e.entry_date}${e.location ? ` · ${e.location}` : ""}] ${e.content.slice(0, 500)}`
    )
    .join("\n---\n")
    .slice(0, 24000);

  const messages = [
    {
      role: "system",
      content:
        "你是一位细腻、克制、有洞察力的中文私人日记整理者。请根据用户给定时间段内的碎片日记，生成一份干净的结构化回顾。\n" +
        "严格要求：\n" +
        "1. 仅基于真实记录提炼，绝不虚构未发生的事件。\n" +
        "2. 语气温和、平实、像给自己的私密备忘录，不要鸡汤、不要说教、不要夸张感叹号。\n" +
        "3. 请按以下 Markdown 结构输出：\n" +
        "### 一句话定格\n（20-40字凝练这段时间的底色）\n\n" +
        "### 关键片段\n（3-5条要点，重要事件附带 [MM-DD] 日期）\n\n" +
        "### 状态与情绪脉络\n（简述情绪起伏、关注焦点或生活节奏变化）\n\n" +
        "### 关键词\n（用顿号分隔 3-6 个核心词，例如：阅读、通勤、咖啡、项目收尾）",
    },
    {
      role: "user",
      content: `请为我生成「${label}」，共 ${entries.length} 条记录：\n\n${diaryText}`,
    },
  ];

  const { text, model } = await runChat(env, messages, { maxTokens: 1200, temperature: 0.45 });

  // Parse keywords line for lightweight tag chips
  const kwMatch = text.match(/###\s*关键词\s*\n+([^\n#]+)/);
  const keywords = kwMatch
    ? kwMatch[1]
        .replace(/^[-*•\s]+/, "")
        .split(/[、,，/｜|]+/)
        .map((k) => k.trim())
        .filter(Boolean)
        .slice(0, 6)
    : [];

  const oneLinerMatch = text.match(/###\s*一句话定格\s*\n+([^\n#]+)/);
  const oneLiner = oneLinerMatch ? oneLinerMatch[1].trim() : "";

  const highlights = { keywords, one_liner: oneLiner };
  const id = generateId();
  const now = new Date().toISOString();

  await env.DB.prepare(
    `INSERT INTO ai_summaries (id, period_type, period_key, start_date, end_date, summary_md, highlights_json, entry_count, model, created_at)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
     ON CONFLICT(period_type, period_key) DO UPDATE SET
       start_date = excluded.start_date,
       end_date = excluded.end_date,
       summary_md = excluded.summary_md,
       highlights_json = excluded.highlights_json,
       entry_count = excluded.entry_count,
       model = excluded.model,
       created_at = excluded.created_at`
  )
    .bind(
      id,
      periodType,
      periodKey,
      startDate,
      endDate,
      text,
      JSON.stringify(highlights),
      entries.length,
      model,
      now
    )
    .run();

  return {
    id,
    period_type: periodType,
    period_key: periodKey,
    start_date: startDate,
    end_date: endDate,
    summary_md: text,
    highlights,
    entry_count: entries.length,
    model,
    created_at: now,
    cached: false,
  };
}
