import {uploadJson, mediaProgress} from '/pics/upload-progress.js?v=1';
// Frontend SPA for 日迹 (Riji) personal diary
import { escapeHtml, renderMarkdown } from "./markdown.js?v=paper14";

export function mount(ctx){
const {document,window,history,location,matchMedia}=ctx;


const DRAFT_KEY = "riji_draft_v1";
const DRAFT_LOC_KEY = "riji_draft_loc_v1";
const THEME_KEY = "irin_theme";
const WEEKDAYS = ["星期日", "星期一", "星期二", "星期三", "星期四", "星期五", "星期六"];
const MONTHS_CN = ["一月", "二月", "三月", "四月", "五月", "六月", "七月", "八月", "九月", "十月", "十一月", "十二月"];

const state = {
  view: "stream", // stream | recall | summary
  today: "",
  email: "",
  stats: null,

  // Calendar & Heatmap
  calYear: new Date().getFullYear(),
  calMonth: new Date().getMonth() + 1,
  calendarCounts: {},

  // Stream filters
  filterDate: null,
  filterMonth: null,
  filterTag: null,
  filterLocation: null,
  filterQuery: "",
  trashMode: false,

  // Entries
  entries: [],
  total: 0,
  hasMore: false,
  nextOffset: 0,
  loadingEntries: false,
  editingId: null,
  relatedCache: new Map(), // entryId -> { loading, items }

  // Tags & On This Day
  tags: [],
  onThisDay: [],
  otdDismissed: false,

  // Composer pending media & location
  pendingMedia: [], // [{ md5, url, mime_type, size, width, height, original_name, deduplicated }]
  uploadingCount: 0,
  pendingLocation: { location: "", latitude: null, longitude: null },
  locating: false,

  // AI Recall & Summaries
  recallHistory: [],
  recallBusy: false,
  summaries: [],
  summariesLoaded: false,
  summaryBusy: false,
};

const $ = (id) => document.getElementById(id);

// --- Helpers ---
function showToast(msg) {
  const el = $("toast");
  el.textContent = msg;
  el.hidden = false;
  clearTimeout(showToast._timer);
  showToast._timer = setTimeout(() => {
    el.hidden = true;
  }, 2400);
}

function formatBytes(bytes) {
  if (!bytes) return "0 B";
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
}

function parseLocalTime(isoStr) {
  const d = new Date(isoStr);
  if (Number.isNaN(d.getTime())) return "";
  return `${String(d.getHours()).padStart(2, "0")}:${String(d.getMinutes()).padStart(2, "0")}`;
}

function parseDateParts(dateStr) {
  const [y, m, d] = dateStr.split("-").map(Number);
  const dt = new Date(y, m - 1, d);
  return {
    year: y,
    month: m,
    day: d,
    monthName: MONTHS_CN[m - 1] || `${m}月`,
    weekday: WEEKDAYS[dt.getDay()] || "",
  };
}

function pad2(n) {
  return String(n).padStart(2, "0");
}

function dateStrFromParts(y, m, d) {
  return `${y}-${pad2(m)}-${pad2(d)}`;
}

async function api(path, opts = {}) {
  const res = await fetch(path, opts);
  const isJson = (res.headers.get("content-type") || "").includes("application/json");
  const data = isJson ? await res.json() : await res.text();
  if (!res.ok) {
    const msg = (data && data.error) || `请求失败 (${res.status})`;
    throw new Error(msg);
  }
  return data;
}

function autoResizeTextarea(el) {
  el.style.height = "auto";
  el.style.height = `${Math.max(76, Math.min(el.scrollHeight, 420))}px`;
}

const MAX_MEDIA_BYTES = 50 * 1024 * 1024;
const VIDEO_EXT_RE = /\.(mp4|mov|webm|mkv|ogv|avi|3gp)$/i;

function isVideoMedia(m) {
  if (!m) return false;
  if (typeof m.mime_type === "string" && m.mime_type.startsWith("video/")) return true;
  if (typeof m.type === "string" && m.type.startsWith("video/")) return true;
  return VIDEO_EXT_RE.test(m.url || m.r2_key || m.original_name || m.name || "");
}

function readMediaDimensions(file) {
  return new Promise((resolve) => {
    const url = URL.createObjectURL(file);
    if (isVideoMedia(file)) {
      const video = document.createElement("video");
      video.preload = "metadata";
      video.muted = true;
      const done = (dims) => {
        URL.revokeObjectURL(url);
        resolve(dims);
      };
      video.onloadedmetadata = () =>
        done({ width: video.videoWidth || null, height: video.videoHeight || null });
      video.onerror = () => done({ width: null, height: null });
      video.src = url;
      return;
    }
    const img = new Image();
    img.onload = () => {
      const dims = { width: img.naturalWidth || null, height: img.naturalHeight || null };
      URL.revokeObjectURL(url);
      resolve(dims);
    };
    img.onerror = () => {
      URL.revokeObjectURL(url);
      resolve({ width: null, height: null });
    };
    img.src = url;
  });
}

// --- Theme ---
function applyTheme(theme) {
  if (theme === "dark" || theme === "light") {
    document.documentElement.setAttribute("data-theme", theme);
  } else {
    document.documentElement.removeAttribute("data-theme");
  }
  const isDark =
    theme === "dark" ||
    (!theme && window.matchMedia && window.matchMedia("(prefers-color-scheme: dark)").matches);
  const icon = isDark
    ? `<svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><circle cx="12" cy="12" r="4"/><path d="M12 2v2m0 16v2M4.93 4.93l1.41 1.41m11.32 11.32l1.41 1.41M2 12h2m16 0h2M4.93 19.07l1.41-1.41m11.32-11.32l1.41-1.41"/></svg>`
    : `<svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><path d="M21 12.79A9 9 0 1 1 11.21 3 7 7 0 0 0 21 12.79z"/></svg>`;
  $("btn-theme").innerHTML = icon;
  $("btn-theme-mobile").innerHTML = icon;
}

function toggleTheme() {
  const current = localStorage.getItem(THEME_KEY);
  const prefersDark = window.matchMedia?.("(prefers-color-scheme: dark)").matches;
  const next = current ? (current === "dark" ? "light" : "dark") : prefersDark ? "light" : "dark";
  localStorage.setItem(THEME_KEY, next);
  applyTheme(next);
}

// --- Mobile Drawer ---
function setDrawerOpen(open) {
  $("sidebar").classList.toggle("is-open", open);
  $("drawer-backdrop").hidden = !open;
}

// --- Data Loaders ---
async function loadMe(signal) {
  const data = await api("/diary/api/me", { signal });
  state.today = data.today;
  state.email = data.email;
  state.stats = data.stats;

  if (!$("composer-date").value) {
    $("composer-date").value = state.today;
  }

  // Initialize calendar to current month on first load
  if (!loadMe._initialized) {
    loadMe._initialized = true;
    const [y, m] = state.today.split("-").map(Number);
    state.calYear = y;
    state.calMonth = m;

    // Populate year selector for AI Recall
    const sel = $("recall-year");
    for (let yr = y; yr >= y - 5; yr--) {
      const opt = document.createElement("option");
      opt.value = String(yr);
      opt.textContent = `${yr} 年`;
      sel.appendChild(opt);
    }

    // Default custom summary range: past 14 days
    const startDt = new Date(`${state.today}T00:00:00Z`);
    startDt.setUTCDate(startDt.getUTCDate() - 13);
    $("summary-start").value = startDt.toISOString().slice(0, 10);
    $("summary-end").value = state.today;
  }

  renderStats();
}

async function loadCalendar(signal) {
  // Fetch past 365 days plus current visible month if older
  const visibleStart = `${state.calYear}-${pad2(state.calMonth)}-01`;
  const oneYearAgo = (() => {
    const base = new Date(`${state.today || new Date().toISOString().slice(0, 10)}T00:00:00Z`);
    base.setUTCDate(base.getUTCDate() - 365);
    return base.toISOString().slice(0, 10);
  })();
  const start = visibleStart < oneYearAgo ? visibleStart : oneYearAgo;
  const end = state.today > `${state.calYear}-${pad2(state.calMonth)}-31`
    ? state.today
    : `${state.calYear}-${pad2(state.calMonth)}-31`;

  const data = await api(`/diary/api/calendar?start=${encodeURIComponent(start)}&end=${encodeURIComponent(end)}`, { signal });
  state.calendarCounts = data.counts || {};
  renderCalendar();
  renderHeatmap();
}

async function loadTags(signal) {
  const data = await api("/diary/api/tags", { signal });
  state.tags = data.tags || [];
  renderTags();
}

async function loadOnThisDay(signal, after = null) {
  const data = await api("/diary/api/on-this-day", { signal });
  if (after) await after;
  state.onThisDay = data.entries || [];
  renderOnThisDay();
}

async function loadEntries(append = false, { signal, after = null, throwOnError = false } = {}) {
  if (state.loadingEntries) return;
  state.loadingEntries = true;

  const params = new URLSearchParams();
  params.set("limit", "30");
  params.set("offset", String(append ? state.nextOffset : 0));
  if (state.trashMode) params.set("trash", "1");
  if (state.filterDate) params.set("date", state.filterDate);
  else if (state.filterMonth) params.set("month", state.filterMonth);
  if (state.filterTag) params.set("tag", state.filterTag);
  if (state.filterLocation) params.set("location", state.filterLocation);
  if (state.filterQuery) params.set("q", state.filterQuery);

  try {
    const data = await api(`/diary/api/entries?${params.toString()}`, { signal });
    if (after) await after;
    state.entries = append ? [...state.entries, ...data.entries] : data.entries;
    state.total = data.total;
    state.hasMore = data.has_more;
    state.nextOffset = data.next_offset || 0;
    renderFilterBar();
    renderStream();
  } catch (err) {
    if (throwOnError) throw err;
    showToast(err.message);
  } finally {
    state.loadingEntries = false;
  }
}

async function loadSummaries() {
  const data = await api("/diary/api/ai/summaries");
  state.summaries = data.summaries || [];
  state.summariesLoaded = true;
  renderSummaries();
}

// --- Renderers ---
function renderStats() {
  if (!state.stats) return;
  $("stat-entries").textContent = String(state.stats.total_entries);
  $("stat-days").textContent = String(state.stats.total_days);
  $("stat-streak").textContent = String(state.stats.streak_days);
  $("user-email").textContent = state.email || "";

  const syncBtn = $("btn-reindex");
  if (state.stats.pending_count > 0) {
    syncBtn.hidden = false;
    syncBtn.textContent = `同步索引 (${state.stats.pending_count})`;
  } else {
    syncBtn.hidden = true;
  }
}

function renderCalendar() {
  const y = state.calYear;
  const m = state.calMonth;
  const ym = `${y}-${pad2(m)}`;
  $("cal-month-label").textContent = `${y}年 ${m}月`;

  const firstDay = new Date(y, m - 1, 1);
  const startOffset = (firstDay.getDay() + 6) % 7; // Monday = 0
  const daysInMonth = new Date(y, m, 0).getDate();
  const prevMonthDays = new Date(y, m - 1, 0).getDate();

  const totalCells = Math.ceil((startOffset + daysInMonth) / 7) * 7;
  const frag = document.createDocumentFragment();

  for (let i = 0; i < totalCells; i++) {
    let cellY = y;
    let cellM = m;
    let cellD;
    let outside = false;

    if (i < startOffset) {
      outside = true;
      cellD = prevMonthDays - startOffset + 1 + i;
      cellM = m - 1;
      if (cellM === 0) {
        cellM = 12;
        cellY = y - 1;
      }
    } else if (i >= startOffset + daysInMonth) {
      outside = true;
      cellD = i - startOffset - daysInMonth + 1;
      cellM = m + 1;
      if (cellM === 13) {
        cellM = 1;
        cellY = y + 1;
      }
    } else {
      cellD = i - startOffset + 1;
    }

    const dStr = dateStrFromParts(cellY, cellM, cellD);
    const count = state.calendarCounts[dStr] || 0;

    const btn = document.createElement("button");
    btn.type = "button";
    btn.className = "cal-day";
    if (outside) btn.classList.add("is-outside");
    if (dStr === state.today) btn.classList.add("is-today");
    if (count > 0) btn.classList.add("has-entries");
    if (count >= 3) btn.classList.add("is-dense");
    if (state.filterDate === dStr) btn.classList.add("is-selected");
    btn.textContent = String(cellD);
    btn.dataset.date = dStr;
    btn.title = count > 0 ? `${dStr}：${count} 条记录` : dStr;
    frag.appendChild(btn);
  }

  const grid = $("cal-grid");
  grid.innerHTML = "";
  grid.appendChild(frag);
  $("cal-month-label").classList.toggle("is-active", state.filterMonth === ym);
}

function renderHeatmap() {
  const grid = $("heatmap-grid");
  if (!state.today) return;

  const endDt = new Date(`${state.today}T00:00:00Z`);
  // Align to 20 full weeks ending on current week's Sunday
  const dayOfWeek = (endDt.getUTCDay() + 6) % 7; // Mon=0..Sun=6
  const totalDays = 19 * 7 + dayOfWeek + 1;
  const startDt = new Date(endDt.getTime());
  startDt.setUTCDate(startDt.getUTCDate() - (totalDays - 1));

  let activeCount = 0;
  const frag = document.createDocumentFragment();
  for (let i = 0; i < totalDays; i++) {
    const dt = new Date(startDt.getTime());
    dt.setUTCDate(startDt.getUTCDate() + i);
    const dStr = dt.toISOString().slice(0, 10);
    const count = state.calendarCounts[dStr] || 0;
    if (count > 0) activeCount += count;

    const level = count === 0 ? 0 : count === 1 ? 1 : count <= 2 ? 2 : count <= 4 ? 3 : 4;
    const cell = document.createElement("button");
    cell.type = "button";
    cell.className = "heat-cell";
    cell.dataset.level = String(level);
    cell.dataset.date = dStr;
    if (state.filterDate === dStr) cell.classList.add("is-selected");
    cell.title = count > 0 ? `${dStr}：${count} 条` : dStr;
    frag.appendChild(cell);
  }

  grid.innerHTML = "";
  grid.appendChild(frag);
  $("heatmap-caption").textContent = `近 20 周 ${activeCount} 条`;
}

function renderTags() {
  const el = $("tag-list");
  $("btn-clear-tag").hidden = !state.filterTag;
  if (!state.tags.length) {
    el.innerHTML = `<span class="empty-muted">正文里写 #标签 即可自动归类</span>`;
    return;
  }
  el.innerHTML = state.tags
    .map(
      (t) =>
        `<button type="button" class="tag-chip${state.filterTag === t.name ? " is-active" : ""}" data-tag="${escapeHtml(t.name)}">#${escapeHtml(t.name)}<span class="tag-count">${t.count}</span></button>`
    )
    .join("");
}

function renderOnThisDay() {
  const box = $("on-this-day");
  const show =
    !state.otdDismissed &&
    !state.trashMode &&
    !state.filterDate &&
    !state.filterMonth &&
    !state.filterTag &&
    !state.filterLocation &&
    !state.filterQuery &&
    state.onThisDay.length > 0;

  box.hidden = !show;
  if (!show) return;

  $("otd-title").textContent = `那年今日（${state.today.slice(5)}）`;
  $("otd-list").innerHTML = state.onThisDay
    .map(
      (e) =>
        `<div class="otd-item"><span class="otd-year">${escapeHtml(e.entry_date.slice(0, 4))}年</span>${escapeHtml(
          e.content.length > 120 ? `${e.content.slice(0, 120)}…` : e.content
        )}</div>`
    )
    .join("");
}

function renderFilterBar() {
  const bar = $("filter-bar");
  const parts = [];
  if (state.trashMode) parts.push("回收站");
  if (state.filterDate) parts.push(`日期 ${state.filterDate}`);
  else if (state.filterMonth) parts.push(`月份 ${state.filterMonth}`);
  if (state.filterTag) parts.push(`#${state.filterTag}`);
  if (state.filterLocation) parts.push(`地点 ${state.filterLocation}`);
  if (state.filterQuery) parts.push(`搜索「${state.filterQuery}」`);

  $("mobile-active-filter").textContent = parts[0] || "";
  $("btn-trash-toggle").classList.toggle("is-active", state.trashMode);
  $("composer").hidden = state.trashMode;

  if (!parts.length) {
    bar.hidden = true;
    return;
  }
  bar.hidden = false;
  $("filter-label").textContent = `${parts.join(" / ")}（共 ${state.total} 条）`;
}

function renderComposerMedia() {
  const box = $("composer-media");
  if (!state.pendingMedia.length) {
    box.hidden = true;
    box.innerHTML = "";
    return;
  }
  box.hidden = false;
  box.innerHTML = state.pendingMedia
    .map((m, idx) => {
      const isVideo = isVideoMedia(m);
      const preview = isVideo
        ? `<video src="${escapeHtml(m.url)}#t=0.1" muted playsinline preload="metadata"></video><span class="thumb-video-mark">▶</span>`
        : `<img src="${escapeHtml(m.url)}" alt="" />`;
      return `
      <div class="thumb-wrap" title="${escapeHtml(m.original_name || m.md5)} (${formatBytes(m.size)})">
        ${preview}
        <button type="button" class="thumb-remove" data-remove-media="${idx}" aria-label="移除媒体">×</button>
        <span class="thumb-badge">${escapeHtml(m.md5.slice(0, 8))}</span>
      </div>`;
    })
    .join("");
}

function renderStream() {
  const container = $("stream-list");
  $("stream-footer").hidden = !state.hasMore;

  if (!state.entries.length) {
    const title = state.trashMode
      ? "回收站是空的"
      : state.filterDate || state.filterMonth || state.filterTag || state.filterLocation || state.filterQuery
        ? "这个条件下还没有记录"
        : "空白的一页";
    const desc = state.trashMode
      ? "删除的碎片会先暂存在这里，可以随时恢复。"
      : state.filterDate
        ? `可以直接在上方输入框为 ${state.filterDate} 补写一条。`
        : "";
    container.innerHTML = `<div class="empty-state"><h2>${escapeHtml(title)}</h2>${desc ? `<p>${escapeHtml(desc)}</p>` : ""}</div>`;
    return;
  }

  // Group consecutive entries sharing the same entry_date under one sculpted date anchor
  const groups = [];
  for (const entry of state.entries) {
    const last = groups[groups.length - 1];
    if (last && last.date === entry.entry_date) {
      last.items.push(entry);
    } else {
      groups.push({ date: entry.entry_date, items: [entry] });
    }
  }

  container.innerHTML = groups
    .map((g) => {
      const dp = parseDateParts(g.date);
      const showYear = state.today && String(dp.year) !== state.today.slice(0, 4);
      const dateTitle = `${showYear ? dp.year + "年" : ""}${dp.month}月${dp.day}日`;
      return `
        <section class="day-group">
          <button type="button" class="day-anchor" data-jump-date="${escapeHtml(g.date)}" title="只看 ${escapeHtml(g.date)}">
            <span class="day-num">${escapeHtml(dateTitle)}</span>
            <span class="day-meta">${escapeHtml(dp.weekday)}</span>
          </button>
          <div class="day-entries">
            ${g.items.map((e) => renderEntryHtml(e)).join("")}
          </div>
        </section>`;
    })
    .join("");
}

function renderEntryHtml(entry) {
  if (state.editingId === entry.id) {
    return `
      <article class="entry-item" data-entry-id="${escapeHtml(entry.id)}">
        <div class="inline-editor">
          <textarea id="edit-textarea-${escapeHtml(entry.id)}">${escapeHtml(entry.content)}</textarea>
          <div class="inline-editor-bar">
            <div class="inline-editor-meta">
              <label class="tool-date">
                <input id="edit-date-${escapeHtml(entry.id)}" type="date" value="${escapeHtml(entry.entry_date)}" />
              </label>
              <label class="inline-editor-location" title="编辑地点（留空则清除）">
                <svg width="13" height="13" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                  <path d="M21 10c0 7-9 13-9 13s-9-6-9-13a9 9 0 0 1 18 0z" />
                  <circle cx="12" cy="10" r="3" />
                </svg>
                <input id="edit-location-${escapeHtml(entry.id)}" type="text" maxlength="120" value="${escapeHtml(entry.location || "")}" placeholder="添加地点…" autocomplete="off" />
              </label>
            </div>
            <div class="inline-editor-actions">
              <button type="button" class="text-btn-xs" data-act="cancel-edit">取消</button>
              <button type="button" class="primary-btn" data-act="save-edit" data-id="${escapeHtml(entry.id)}">保存修改</button>
            </div>
          </div>
        </div>
      </article>`;
  }

  const galleryHtml = entry.media?.length
    ? `<div class="entry-gallery${entry.media.length === 1 ? " is-single" : ""}">
        ${entry.media
          .map((m) => {
            const width = Number(m.width), height = Number(m.height);
            const hasDimensions = Number.isSafeInteger(width) && width > 0 && Number.isSafeInteger(height) && height > 0;
            const dims = hasDimensions ? `${width}×${height}` : "";
            const sizeAttrs = hasDimensions ? ` width="${width}" height="${height}"` : "";
            const name = m.original_name || `${m.md5}`;
            if (isVideoMedia(m)) {
              return `
          <div class="gallery-video-wrap">
            <video src="${escapeHtml(m.url)}#t=0.1"${sizeAttrs} controls playsinline preload="metadata"></video>
            <button type="button" class="gallery-btn gallery-video-expand"
              title="放大查看或下载原视频"
              data-lightbox-type="video"
              data-lightbox-url="${escapeHtml(m.url)}"
              data-lightbox-md5="${escapeHtml(m.md5)}"
              data-lightbox-size="${m.size || 0}"
              data-lightbox-name="${escapeHtml(name)}"
              data-lightbox-dims="${dims}">⤢</button>
          </div>`;
            }
            return `
          <button type="button" class="gallery-btn"
            data-lightbox-type="image"
            data-lightbox-url="${escapeHtml(m.url)}"
            data-lightbox-md5="${escapeHtml(m.md5)}"
            data-lightbox-size="${m.size || 0}"
            data-lightbox-name="${escapeHtml(name)}"
            data-lightbox-dims="${dims}">
            <img src="${escapeHtml(m.url)}"${sizeAttrs} alt="${escapeHtml(m.original_name || "")}" loading="lazy" decoding="async" />
          </button>`;
          })
          .join("")}
      </div>`
    : "";

  const actionsHtml = state.trashMode
    ? `<button type="button" class="entry-act-btn" data-act="restore" data-id="${escapeHtml(entry.id)}">恢复</button>
       <button type="button" class="entry-act-btn is-danger" data-act="hard-delete" data-id="${escapeHtml(entry.id)}">彻底删除</button>`
    : `<button type="button" class="entry-act-btn" data-act="related" data-id="${escapeHtml(entry.id)}">相似记忆</button>
       <button type="button" class="entry-act-btn" data-act="pin" data-id="${escapeHtml(entry.id)}">${entry.pinned ? "取消置顶" : "置顶"}</button>
       <button type="button" class="entry-act-btn" data-act="edit" data-id="${escapeHtml(entry.id)}">编辑</button>
       <button type="button" class="entry-act-btn is-danger" data-act="delete" data-id="${escapeHtml(entry.id)}">删除</button>`;

  const rel = state.relatedCache.get(entry.id);
  let relatedHtml = "";
  if (rel) {
    relatedHtml = `<div class="related-box">
      <div class="related-head">
        <span>相似的历史碎片</span>
        <button type="button" class="text-btn-xs" data-act="close-related" data-id="${escapeHtml(entry.id)}">收起</button>
      </div>
      ${
        rel.loading
          ? `<div class="empty-muted">正在检索相似记忆…</div>`
          : rel.items.length
            ? rel.items
                .map(
                  (r) =>
                    `<button type="button" class="related-item" data-jump-date="${escapeHtml(r.entry_date)}" data-jump-id="${escapeHtml(r.id)}"><span class="related-date">${escapeHtml(r.entry_date)}</span>${escapeHtml(
                      r.content.length > 96 ? `${r.content.slice(0, 96)}…` : r.content
                    )}</button>`
                )
                .join("")
            : `<div class="empty-muted">暂未找到足够相近的历史记录</div>`
      }
    </div>`;
  }

  return `
    <article class="entry-item" data-entry-id="${escapeHtml(entry.id)}">
      <div class="entry-top">
        <div class="entry-time-group">
          <time class="entry-time" datetime="${escapeHtml(entry.created_at)}">${escapeHtml(parseLocalTime(entry.created_at))}</time>
          ${
            entry.location
              ? `<button type="button" class="entry-location" data-filter-location="${escapeHtml(entry.location)}" title="只看此地点的记录">
                   <svg width="11.5" height="11.5" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                     <path d="M21 10c0 7-9 13-9 13s-9-6-9-13a9 9 0 0 1 18 0z" />
                     <circle cx="12" cy="10" r="3" />
                   </svg>
                   <span>${escapeHtml(entry.location)}</span>
                 </button>`
              : ""
          }
          ${entry.pinned && !state.trashMode ? `<span class="entry-pin-badge">置顶</span>` : ""}
        </div>
        <button type="button" class="entry-menu-toggle" aria-label="日记操作" aria-expanded="false" aria-controls="entry-actions-${escapeHtml(entry.id)}"><svg aria-hidden="true" width="21" height="21" viewBox="0 0 24 24" fill="currentColor"><circle cx="5" cy="12" r="1.5"/><circle cx="12" cy="12" r="1.5"/><circle cx="19" cy="12" r="1.5"/></svg></button>
      </div>
      <div id="entry-actions-${escapeHtml(entry.id)}" class="entry-actions" hidden>${actionsHtml}</div>
      ${entry.content ? `<div class="entry-prose">${renderMarkdown(entry.content)}</div>` : ""}
      ${galleryHtml}
      ${relatedHtml}
    </article>`;
}

function renderRecall() {
  const el = $("recall-thread");
  if (!state.recallHistory.length) {
    el.innerHTML = `<div class="empty-state"><h2>暂无回忆</h2></div>`;
    return;
  }

  el.innerHTML = state.recallHistory
    .map(
      (turn) => `
      <article class="recall-turn">
        <div class="recall-question">${escapeHtml(turn.query)}</div>
        ${
          turn.loading
            ? `<div class="empty-muted">正在翻阅记忆并整理…</div>`
            : `<div class="recall-answer entry-prose">${renderMarkdown(turn.answer)}</div>
               ${
                 turn.sources?.length
                   ? `<div class="recall-sources">
                       <div class="recall-sources-title">参考碎片（点击跳转到当天）</div>
                       ${turn.sources
                         .map(
                           (s) =>
                             `<button type="button" class="source-btn" data-jump-date="${escapeHtml(s.entry_date)}" data-jump-id="${escapeHtml(s.id)}">
                               <span class="source-date">${escapeHtml(s.entry_date)}</span>
                               ${s.location ? `<span class="source-loc">${escapeHtml(s.location)}</span>` : ""}
                               <span class="source-excerpt">${escapeHtml(s.excerpt)}</span>
                             </button>`
                         )
                         .join("")}
                     </div>`
                   : ""
               }`
        }
      </article>`
    )
    .join("");
}

function renderSummaries() {
  const el = $("summary-list");
  if (!state.summaries.length) {
    el.innerHTML = `<div class="empty-state"><h2>暂无总结</h2></div>`;
    return;
  }

  el.innerHTML = state.summaries
    .map((s) => {
      const title =
        s.period_type === "week"
          ? `周报 ${s.period_key}`
          : s.period_type === "month"
            ? `月报 ${s.period_key}`
            : `阶段总结`;
      const kws = s.highlights?.keywords || [];
      return `
        <article class="summary-item">
          <div class="summary-head">
            <div class="summary-period">${escapeHtml(title)}</div>
            <div class="summary-meta">
              <span>${escapeHtml(s.start_date)}&nbsp;至&nbsp;${escapeHtml(s.end_date)}</span>
              <span>${s.entry_count} 条</span>
              <button type="button" class="text-btn-xs"
                data-regen-type="${escapeHtml(s.period_type)}"
                data-regen-start="${escapeHtml(s.start_date)}"
                data-regen-end="${escapeHtml(s.end_date)}"
                data-regen-key="${escapeHtml(s.period_key)}">重新生成</button>
            </div>
          </div>
          ${
            kws.length
              ? `<div class="summary-keywords">${kws.map((k) => `<span class="summary-kw">${escapeHtml(k)}</span>`).join("")}</div>`
              : ""
          }
          <div class="entry-prose">${renderMarkdown(s.summary_md)}</div>
        </article>`;
    })
    .join("");
}

// --- Actions ---
function switchView(view) {
  state.view = view;
  document.querySelectorAll(".mode-tab").forEach((btn) => {
    const active = btn.dataset.view === view;
    btn.classList.toggle("is-active", active);
    btn.setAttribute("aria-selected", String(active));
  });
  $("view-stream").hidden = view !== "stream";
  $("view-recall").hidden = view !== "recall";
  $("view-summary").hidden = view !== "summary";

  if (view === "recall") {
    renderRecall();
    // Opening AI recall must not summon the mobile software keyboard.
    // Focus stays on the tab until the user explicitly taps the input.
  } else if (view === "summary") {
    if (!state.summariesLoaded) loadSummaries();
    else renderSummaries();
  }
}

async function jumpToDate(dateStr, highlightId = null) {
  state.trashMode = false;
  state.filterDate = dateStr;
  state.filterMonth = null;
  state.filterTag = null;
  state.filterLocation = null;
  state.filterQuery = "";
  $("search-input").value = "";
  $("search-clear").hidden = true;
  $("composer-date").value = dateStr;

  const [y, m] = dateStr.split("-").map(Number);
  state.calYear = y;
  state.calMonth = m;

  switchView("stream");
  setDrawerOpen(false);
  renderCalendar();
  renderHeatmap();
  renderTags();
  await loadEntries(false);

  if (highlightId) {
    const target = document.querySelector(`[data-entry-id="${CSS.escape(highlightId)}"]`);
    if (target) {
      target.scrollIntoView({ behavior: "smooth", block: "center" });
      target.classList.add("is-highlighted");
    }
  }
}

async function uploadLosslessFiles(files) {
  const matched = Array.from(files || []).filter(
    (f) =>
      f.type.startsWith("image/") ||
      f.type.startsWith("video/") ||
      /\.(png|jpe?g|webp|gif|avif|heic|bmp|tiff?|mp4|mov|webm|mkv|ogv|avi|3gp)$/i.test(f.name)
  );
  if (!matched.length) return;

  const list = [];
  for (const f of matched) {
    if (f.size > MAX_MEDIA_BYTES) {
      showToast(`${f.name || "文件"} 超过 50 MB 限制`);
    } else {
      list.push(f);
    }
  }
  if (!list.length) return;

  state.uploadingCount += list.length;
  const progress = mediaProgress($("upload-progress-list"), {total:list.length});
  let done = 0, failed = 0;
  for (const [index, file] of list.entries()) {
    progress.prepare(file,index+1,"正在准备原文件…");
    try {
      const dims = await readMediaDimensions(file);
      const form = new FormData();
      form.append("file", file, file.name || "media");
      if (dims.width) form.append("width", String(dims.width));
      if (dims.height) form.append("height", String(dims.height));

      const data = await uploadJson("/diary/api/media/upload", { method: "POST", body: form },progress.update);
      const m = data.media;
      if (!state.pendingMedia.some((x) => x.md5 === m.md5)) {
        state.pendingMedia.push(m);
      }
      renderComposerMedia();
      done++;
      if (m.deduplicated) {
        showToast(`文件已存在（MD5 ${m.md5.slice(0, 8)}），已自动复用`);
      }
    } catch (err) {
      failed++; showToast(err.message);
    } finally {
      state.uploadingCount = Math.max(0, state.uploadingCount - 1);
    }
  }
  progress.finish(done,failed);
}

function persistLocationDraft() {
  const loc = (state.pendingLocation.location || "").trim();
  if (loc) {
    localStorage.setItem(DRAFT_LOC_KEY, JSON.stringify({ ...state.pendingLocation, location: loc }));
  } else {
    localStorage.removeItem(DRAFT_LOC_KEY);
  }
}

function syncLocationUi() {
  const hasLoc = Boolean((state.pendingLocation.location || "").trim());
  const barVisible = !$("composer-location-bar").hidden;
  $("btn-locate").classList.toggle("is-active", hasLoc || barVisible);
  $("btn-locate-label").textContent = state.locating ? "定位中…" : "定位";
  $("btn-locate-refresh").disabled = state.locating;
}

function clearComposerLocation() {
  state.pendingLocation = { location: "", latitude: null, longitude: null };
  $("composer-location-input").value = "";
  $("composer-location-bar").hidden = true;
  localStorage.removeItem(DRAFT_LOC_KEY);
  syncLocationUi();
}

async function detectCurrentLocation() {
  if (state.locating) return;
  state.locating = true;
  $("composer-location-bar").hidden = false;
  syncLocationUi();

  const getBrowserPosition = () =>
    new Promise((resolve, reject) => {
      if (!("geolocation" in navigator)) {
        reject(new Error("UNSUPPORTED"));
        return;
      }
      navigator.geolocation.getCurrentPosition(resolve, reject, {
        enableHighAccuracy: false,
        timeout: 8000,
        maximumAge: 60000,
      });
    });

  try {
    let coords = null;
    let usedFallback = false;
    try {
      const pos = await getBrowserPosition();
      coords = {
        lat: pos.coords.latitude,
        lng: pos.coords.longitude,
      };
    } catch {
      usedFallback = true;
    }

    const qs = coords
      ? `?lat=${encodeURIComponent(coords.lat.toFixed(6))}&lng=${encodeURIComponent(coords.lng.toFixed(6))}`
      : "";
    const data = await api(`/diary/api/geo/reverse${qs}`);
    const loc = (data.location || "").trim();

    state.pendingLocation = {
      location: loc,
      latitude: data.latitude ?? null,
      longitude: data.longitude ?? null,
    };
    $("composer-location-input").value = loc;
    persistLocationDraft();

    if (loc) {
      if (usedFallback || data.source === "edge") {
        showToast("未获精确定位，已填入大致城市，可手动微调");
      } else {
        showToast(`已定位：${loc}`);
      }
    } else {
      showToast("暂未获取到位置，可手动输入地点");
      $("composer-location-input").focus();
    }
  } catch (err) {
    showToast(`定位失败：${err.message}`);
    $("composer-location-input").focus();
  } finally {
    state.locating = false;
    syncLocationUi();
  }
}

async function submitEntry() {
  if (state.uploadingCount > 0) {
    showToast("请等待媒体文件上传完成");
    return;
  }
  const textarea = $("composer-input");
  const content = textarea.value.trim();
  const mediaMd5s = state.pendingMedia.map((m) => m.md5);
  if (!content && !mediaMd5s.length) {
    textarea.focus();
    return;
  }

  const btn = $("btn-submit-entry");
  btn.disabled = true;
  btn.textContent = "保存中…";

  try {
    const entryDate = $("composer-date").value || state.today;
    const location = $("composer-location-input").value.trim() || null;
    const payload = {
      content,
      entry_date: entryDate,
      media_md5s: mediaMd5s,
      location,
      latitude: location ? state.pendingLocation.latitude : null,
      longitude: location ? state.pendingLocation.longitude : null,
    };
    await api("/diary/api/entries", {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify(payload),
    });

    textarea.value = "";
    autoResizeTextarea(textarea);
    localStorage.removeItem(DRAFT_KEY);
    state.pendingMedia = [];
    renderComposerMedia();
    clearComposerLocation();
    showToast("已记下");

    await Promise.all([loadMe(), loadCalendar(), loadTags(), loadEntries(false)]);
  } catch (err) {
    showToast(err.message);
  } finally {
    btn.disabled = false;
    btn.textContent = "记下来";
  }
}

async function runRecall(query) {
  const q = String(query || "").trim();
  if (!q || state.recallBusy) return;
  state.recallBusy = true;
  $("btn-recall-submit").disabled = true;

  const turn = { query: q, loading: true, answer: "", sources: [] };
  state.recallHistory.unshift(turn);
  renderRecall();

  try {
    const year = $("recall-year").value || undefined;
    const data = await api("/diary/api/ai/recall", {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ query: q, year }),
    });
    turn.loading = false;
    turn.answer = data.answer;
    turn.sources = data.sources || [];
    renderRecall();
  } catch (err) {
    turn.loading = false;
    turn.answer = `回忆检索失败：${err.message}`;
    renderRecall();
  } finally {
    state.recallBusy = false;
    $("btn-recall-submit").disabled = false;
  }
}

async function requestSummary(payload) {
  if (state.summaryBusy) return;
  state.summaryBusy = true;
  showToast("正在生成 AI 总结…");

  try {
    const data = await api("/diary/api/ai/summaries/generate", {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify(payload),
    });
    if (data.summary?.empty) {
      showToast(data.summary.message || "该时段内没有日记记录");
    } else {
      showToast(data.summary?.cached ? "已载入缓存的总结" : "总结已生成");
      await loadSummaries();
    }
  } catch (err) {
    showToast(err.message);
  } finally {
    state.summaryBusy = false;
  }
}

function openLightbox({ type, url, md5, size, name, dims }) {
  const imgEl = $("lightbox-img");
  const vidEl = $("lightbox-video");
  const isVideo = type === "video" || VIDEO_EXT_RE.test(url || "");
  if (isVideo) {
    imgEl.hidden = true;
    imgEl.src = "";
    vidEl.src = url;
    vidEl.hidden = false;
  } else {
    vidEl.pause();
    vidEl.hidden = true;
    vidEl.removeAttribute("src");
    vidEl.load();
    imgEl.src = url;
    imgEl.hidden = false;
  }
  const details = [name, dims, formatBytes(Number(size)), `MD5 ${md5}`].filter(Boolean).join("  ");
  $("lightbox-info").textContent = details;
  const dl = $("lightbox-download");
  dl.href = url;
  dl.download = name || `${md5}`;
  $("lightbox").hidden = false;
}

function closeLightbox() {
  $("lightbox").hidden = true;
  $("lightbox-img").src = "";
  const vidEl = $("lightbox-video");
  if (vidEl) {
    vidEl.pause();
    vidEl.removeAttribute("src");
    vidEl.load();
  }
}

// --- Event Wiring ---
function bindEvents() {
  // Theme
  $("btn-theme").addEventListener("click", toggleTheme);
  $("btn-theme-mobile").addEventListener("click", toggleTheme);

  // Mobile drawer
  $("btn-mobile-drawer").addEventListener("click", () => setDrawerOpen(true));
  $("btn-close-drawer").addEventListener("click", () => setDrawerOpen(false));
  $("drawer-backdrop").addEventListener("click", () => setDrawerOpen(false));

  // Brand reset
  $("btn-reset-home").addEventListener("click", () => {
    state.filterDate = null;
    state.filterMonth = null;
    state.filterTag = null;
    state.filterLocation = null;
    state.filterQuery = "";
    state.trashMode = false;
    $("search-input").value = "";
    $("search-clear").hidden = true;
    $("composer-date").value = state.today;
    switchView("stream");
    setDrawerOpen(false);
    renderCalendar();
    renderHeatmap();
    renderTags();
    renderOnThisDay();
    loadEntries(false);
  });

  // View tabs
  document.querySelectorAll(".mode-tab").forEach((btn) => {
    btn.addEventListener("click", () => switchView(btn.dataset.view));
  });

  // Search
  $("search-form").addEventListener("submit", (e) => {
    e.preventDefault();
    state.filterQuery = $("search-input").value.trim();
    $("search-clear").hidden = !state.filterQuery;
    switchView("stream");
    loadEntries(false);
  });
  $("search-input").addEventListener("input", () => {
    const val = $("search-input").value.trim();
    $("search-clear").hidden = !val;
    if (!val && state.filterQuery) {
      state.filterQuery = "";
      loadEntries(false);
    }
  });
  $("search-clear").addEventListener("click", () => {
    $("search-input").value = "";
    $("search-clear").hidden = true;
    state.filterQuery = "";
    loadEntries(false);
  });

  // Clear filters
  $("btn-clear-filters").addEventListener("click", () => $("btn-reset-home").click());
  $("btn-clear-tag").addEventListener("click", () => {
    state.filterTag = null;
    renderTags();
    loadEntries(false);
  });

  // Calendar navigation & day selection
  $("cal-prev").addEventListener("click", async () => {
    state.calMonth -= 1;
    if (state.calMonth === 0) {
      state.calMonth = 12;
      state.calYear -= 1;
    }
    await loadCalendar();
  });
  $("cal-next").addEventListener("click", async () => {
    state.calMonth += 1;
    if (state.calMonth === 13) {
      state.calMonth = 1;
      state.calYear += 1;
    }
    await loadCalendar();
  });
  $("cal-today").addEventListener("click", async () => {
    if (!state.today) return;
    const [y, m] = state.today.split("-").map(Number);
    state.calYear = y;
    state.calMonth = m;
    await loadCalendar();
    await jumpToDate(state.today);
  });
  $("cal-month-label").addEventListener("click", () => {
    const ym = `${state.calYear}-${pad2(state.calMonth)}`;
    state.filterDate = null;
    state.filterMonth = state.filterMonth === ym ? null : ym;
    state.trashMode = false;
    switchView("stream");
    setDrawerOpen(false);
    renderCalendar();
    loadEntries(false);
  });

  $("cal-grid").addEventListener("click", (e) => {
    const btn = e.target.closest(".cal-day");
    if (!btn?.dataset.date) return;
    if (state.filterDate === btn.dataset.date) {
      state.filterDate = null;
      $("composer-date").value = state.today;
      renderCalendar();
      renderHeatmap();
      loadEntries(false);
    } else {
      jumpToDate(btn.dataset.date);
    }
  });

  $("heatmap-grid").addEventListener("click", (e) => {
    const cell = e.target.closest(".heat-cell");
    if (cell?.dataset.date) jumpToDate(cell.dataset.date);
  });

  // Tags click
  $("tag-list").addEventListener("click", (e) => {
    const chip = e.target.closest(".tag-chip");
    if (!chip?.dataset.tag) return;
    state.filterTag = state.filterTag === chip.dataset.tag ? null : chip.dataset.tag;
    state.trashMode = false;
    switchView("stream");
    setDrawerOpen(false);
    renderTags();
    loadEntries(false);
  });

  // Footer tools
  $("btn-trash-toggle").addEventListener("click", () => {
    state.trashMode = !state.trashMode;
    state.filterDate = null;
    state.filterMonth = null;
    state.filterTag = null;
    state.filterLocation = null;
    switchView("stream");
    setDrawerOpen(false);
    loadEntries(false);
  });
  $("btn-export-md").addEventListener("click", () => {
    window.location.href = "/diary/api/export?format=md";
  });
  $("btn-export-json").addEventListener("click", () => {
    window.location.href = "/diary/api/export?format=json";
  });
  $("btn-reindex").addEventListener("click", async () => {
    showToast("正在同步 AI 记忆索引…");
    try {
      const r = await api("/diary/api/ai/reindex", { method: "POST" });
      showToast(`已同步 ${r.succeeded} 条记忆索引`);
      await loadMe();
    } catch (err) {
      showToast(err.message);
    }
  });

  // Composer
  const composerInput = $("composer-input");
  const savedDraft = localStorage.getItem(DRAFT_KEY);
  if (savedDraft) {
    composerInput.value = savedDraft;
    autoResizeTextarea(composerInput);
  }
  composerInput.addEventListener("input", () => {
    autoResizeTextarea(composerInput);
    localStorage.setItem(DRAFT_KEY, composerInput.value);
  });
  composerInput.addEventListener("keydown", (e) => {
    if ((e.metaKey || e.ctrlKey) && e.key === "Enter") {
      e.preventDefault();
      submitEntry();
    }
  });
  composerInput.addEventListener("paste", (e) => {
    const items = Array.from(e.clipboardData?.items || []);
    const files = items
      .filter((it) => it.kind === "file" && (it.type.startsWith("image/") || it.type.startsWith("video/")))
      .map((it) => it.getAsFile())
      .filter(Boolean);
    if (files.length) {
      e.preventDefault();
      uploadLosslessFiles(files);
    }
  });

  const composerEl = $("composer");
  composerEl.addEventListener("dragover", (e) => {
    e.preventDefault();
    composerEl.classList.add("is-dragover");
  });
  composerEl.addEventListener("dragleave", () => composerEl.classList.remove("is-dragover"));
  composerEl.addEventListener("drop", (e) => {
    e.preventDefault();
    composerEl.classList.remove("is-dragover");
    if (e.dataTransfer?.files?.length) uploadLosslessFiles(e.dataTransfer.files);
  });

  $("btn-upload-image").addEventListener("click", () => $("file-input").click());
  $("file-input").addEventListener("change", (e) => {
    if (e.target.files?.length) uploadLosslessFiles(e.target.files);
    e.target.value = "";
  });
  $("btn-insert-tag").addEventListener("click", () => {
    const pos = composerInput.selectionStart ?? composerInput.value.length;
    const before = composerInput.value.slice(0, pos);
    const after = composerInput.value.slice(pos);
    const pad = before && !/\s$/.test(before) ? " " : "";
    composerInput.value = `${before}${pad}#${after}`;
    const nextPos = pos + pad.length + 1;
    composerInput.focus();
    composerInput.setSelectionRange(nextPos, nextPos);
  });

  // Composer location
  try {
    const savedLocRaw = localStorage.getItem(DRAFT_LOC_KEY);
    if (savedLocRaw) {
      const parsed = JSON.parse(savedLocRaw);
      if (parsed && typeof parsed.location === "string" && parsed.location.trim()) {
        state.pendingLocation = {
          location: parsed.location.trim(),
          latitude: typeof parsed.latitude === "number" ? parsed.latitude : null,
          longitude: typeof parsed.longitude === "number" ? parsed.longitude : null,
        };
        $("composer-location-input").value = state.pendingLocation.location;
        $("composer-location-bar").hidden = false;
        syncLocationUi();
      }
    }
  } catch {
    localStorage.removeItem(DRAFT_LOC_KEY);
  }

  $("btn-locate").addEventListener("click", () => {
    const bar = $("composer-location-bar");
    const input = $("composer-location-input");
    if (bar.hidden) {
      bar.hidden = false;
      syncLocationUi();
      if (!input.value.trim()) {
        detectCurrentLocation();
      } else {
        input.focus();
      }
      return;
    }
    if (!input.value.trim()) {
      detectCurrentLocation();
    } else {
      input.focus();
      input.select();
    }
  });

  $("btn-locate-refresh").addEventListener("click", () => detectCurrentLocation());
  $("btn-locate-clear").addEventListener("click", () => clearComposerLocation());

  $("composer-location-input").addEventListener("input", (e) => {
    const val = e.target.value;
    if (val !== state.pendingLocation.location) {
      state.pendingLocation = {
        location: val,
        latitude: null,
        longitude: null,
      };
      persistLocationDraft();
      syncLocationUi();
    }
  });

  $("composer-location-input").addEventListener("keydown", (e) => {
    if ((e.metaKey || e.ctrlKey) && e.key === "Enter") {
      e.preventDefault();
      submitEntry();
    }
  });
  $("composer-media").addEventListener("click", (e) => {
    const rm = e.target.closest("[data-remove-media]");
    if (!rm) return;
    state.pendingMedia.splice(Number(rm.dataset.removeMedia), 1);
    renderComposerMedia();
  });
  $("btn-submit-entry").addEventListener("click", submitEntry);

  // On This Day dismiss
  $("btn-otd-dismiss").addEventListener("click", () => {
    state.otdDismissed = true;
    renderOnThisDay();
  });

  // Stream delegated actions
  $("stream-list").addEventListener("click", async (e) => {
    // Keep at most one action row open, without covering diary content.
    const menuToggle = e.target.closest(".entry-menu-toggle");
    if (menuToggle) {
      const wasOpen = menuToggle.getAttribute("aria-expanded") === "true";
      document.querySelectorAll(".entry-menu-toggle[aria-expanded=true]").forEach((button) => {
        button.setAttribute("aria-expanded", "false");
        const menu = document.getElementById(button.getAttribute("aria-controls"));
        if (menu) menu.hidden = true;
      });
      if (!wasOpen) {
        menuToggle.setAttribute("aria-expanded", "true");
        const menu = document.getElementById(menuToggle.getAttribute("aria-controls"));
        if (menu) menu.hidden = false;
      }
      return;
    }
    // Inline tag click
    const inlineTag = e.target.closest(".inline-tag");
    if (inlineTag?.dataset.tag) {
      state.filterTag = inlineTag.dataset.tag;
      renderTags();
      loadEntries(false);
      return;
    }

    // Location chip click
    const locBtn = e.target.closest("[data-filter-location]");
    if (locBtn?.dataset.filterLocation) {
      const loc = locBtn.dataset.filterLocation;
      state.filterLocation = state.filterLocation === loc ? null : loc;
      state.trashMode = false;
      loadEntries(false);
      return;
    }

    // Lightbox trigger
    const galBtn = e.target.closest(".gallery-btn");
    if (galBtn) {
      openLightbox({
        type: galBtn.dataset.lightboxType || "image",
        url: galBtn.dataset.lightboxUrl,
        md5: galBtn.dataset.lightboxMd5,
        size: galBtn.dataset.lightboxSize,
        name: galBtn.dataset.lightboxName,
        dims: galBtn.dataset.lightboxDims,
      });
      return;
    }

    // Jump to date / related entry
    const jump = e.target.closest("[data-jump-date]");
    if (jump) {
      jumpToDate(jump.dataset.jumpDate, jump.dataset.jumpId || null);
      return;
    }

    // Entry actions
    const actBtn = e.target.closest("[data-act]");
    if (!actBtn) return;
    const act = actBtn.dataset.act;
    const id = actBtn.dataset.id;
    const actionRow = actBtn.closest(".entry-actions");
    if (actionRow) {
      actionRow.hidden = true;
      actionRow.closest(".entry-item")?.querySelector(".entry-menu-toggle")?.setAttribute("aria-expanded", "false");
    }

    if (act === "edit") {
      state.editingId = id;
      renderStream();
      const ta = $(`edit-textarea-${id}`);
      if (ta) {
        ta.focus();
        ta.setSelectionRange(ta.value.length, ta.value.length);
      }
    } else if (act === "cancel-edit") {
      state.editingId = null;
      renderStream();
    } else if (act === "save-edit") {
      const content = $(`edit-textarea-${id}`)?.value.trim() || "";
      const entryDate = $(`edit-date-${id}`)?.value;
      const location = $(`edit-location-${id}`)?.value.trim() || "";
      try {
        await api(`/diary/api/entries/${encodeURIComponent(id)}`, {
          method: "PATCH",
          headers: { "content-type": "application/json" },
          body: JSON.stringify({ content, entry_date: entryDate, location }),
        });
        state.editingId = null;
        showToast("已保存");
        await Promise.all([loadCalendar(), loadTags(), loadEntries(false)]);
      } catch (err) {
        showToast(err.message);
      }
    } else if (act === "pin") {
      const target = state.entries.find((x) => x.id === id);
      if (!target) return;
      try {
        await api(`/diary/api/entries/${encodeURIComponent(id)}`, {
          method: "PATCH",
          headers: { "content-type": "application/json" },
          body: JSON.stringify({ pinned: !target.pinned }),
        });
        showToast(target.pinned ? "已取消置顶" : "已置顶");
        await loadEntries(false);
      } catch (err) {
        showToast(err.message);
      }
    } else if (act === "delete") {
      try {
        await api(`/diary/api/entries/${encodeURIComponent(id)}`, { method: "DELETE" });
        showToast("已移入回收站");
        await Promise.all([loadMe(), loadCalendar(), loadTags(), loadEntries(false)]);
      } catch (err) {
        showToast(err.message);
      }
    } else if (act === "restore") {
      try {
        await api(`/diary/api/entries/${encodeURIComponent(id)}/restore`, { method: "POST" });
        showToast("已恢复");
        await Promise.all([loadMe(), loadCalendar(), loadTags(), loadEntries(false)]);
      } catch (err) {
        showToast(err.message);
      }
    } else if (act === "hard-delete") {
      if (!window.confirm("彻底删除后无法恢复，关联的孤立原图也会从 R2 清理。确定删除吗？")) return;
      try {
        await api(`/diary/api/entries/${encodeURIComponent(id)}?permanent=1`, { method: "DELETE" });
        showToast("已彻底删除");
        await Promise.all([loadMe(), loadEntries(false)]);
      } catch (err) {
        showToast(err.message);
      }
    } else if (act === "related") {
      state.relatedCache.set(id, { loading: true, items: [] });
      renderStream();
      try {
        const data = await api(`/diary/api/entries/${encodeURIComponent(id)}/related`);
        state.relatedCache.set(id, { loading: false, items: data.related || [] });
      } catch (err) {
        state.relatedCache.delete(id);
        showToast(err.message);
      }
      renderStream();
    } else if (act === "close-related") {
      state.relatedCache.delete(id);
      renderStream();
    }
  });

  $("btn-load-more").addEventListener("click", () => loadEntries(true));

  // AI Recall
  $("recall-form").addEventListener("submit", (e) => {
    e.preventDefault();
    const q = $("recall-input").value.trim();
    if (!q) return;
    $("recall-input").value = "";
    runRecall(q);
  });
  $("recall-thread").addEventListener("click", (e) => {
    const src = e.target.closest("[data-jump-date]");
    if (src) jumpToDate(src.dataset.jumpDate, src.dataset.jumpId || null);
  });

  // AI Summaries
  $("btn-gen-this-week").addEventListener("click", () =>
    requestSummary({ period_type: "week", date: state.today, force: false })
  );
  $("btn-gen-this-month").addEventListener("click", () =>
    requestSummary({ period_type: "month", month: state.today.slice(0, 7), force: false })
  );
  $("custom-summary-form").addEventListener("submit", (e) => {
    e.preventDefault();
    requestSummary({
      period_type: "custom",
      start_date: $("summary-start").value,
      end_date: $("summary-end").value,
      force: true,
    });
  });
  $("summary-list").addEventListener("click", (e) => {
    const btn = e.target.closest("[data-regen-type]");
    if (!btn) return;
    const type = btn.dataset.regenType;
    if (type === "week") {
      requestSummary({ period_type: "week", date: btn.dataset.regenStart, force: true });
    } else if (type === "month") {
      requestSummary({ period_type: "month", month: btn.dataset.regenKey, force: true });
    } else {
      requestSummary({
        period_type: "custom",
        start_date: btn.dataset.regenStart,
        end_date: btn.dataset.regenEnd,
        force: true,
      });
    }
  });

  // Lightbox close
  $("lightbox-close").addEventListener("click", closeLightbox);
  $("lightbox").addEventListener("click", (e) => {
    if (e.target === $("lightbox")) closeLightbox();
  });
  window.addEventListener("keydown", (e) => {
    if (e.key === "Escape" && !$("lightbox").hidden) closeLightbox();
  });
}

// --- Boot ---
async function init() {
  if (location.host) {
    document.title = `日迹 — ${location.host}`;
    const domainEl = $("brand-domain");
    if (domainEl) domainEl.textContent = location.host;
  }
  const shell = $("app");
  const boot = $("diary-boot");
  const retry = $("diary-boot-retry");
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), 18000);
  retry.addEventListener("click", () => window.location.reload());
  try {
    applyTheme(localStorage.getItem(THEME_KEY));
    bindEvents();
    // Fetch independently where possible; render date-dependent views after /me.
    // The full page is revealed once, never with an empty date or an empty stream.
    const me = loadMe(controller.signal);
    // Sidebar extras are not critical to showing the timeline. They still
    // load immediately, but the calendar/tag/anniversary calls cannot hold
    // the whole page behind the loading screen.
    const accessories = Promise.allSettled([
      me.then(() => loadCalendar(controller.signal)),
      loadTags(controller.signal),
      loadOnThisDay(controller.signal, me),
    ]);
    await Promise.all([
      me,
      loadEntries(false, { signal: controller.signal, after: me, throwOnError: true }),
    ]);
    boot.hidden = true;
    delete shell.dataset.boot;
    if ($("composer-input").value) autoResizeTextarea($("composer-input"));
    const extras = await accessories;
    if (extras.some(result => result.status === "rejected") && !document.prerendering) {
      showToast("部分日历或标签信息暂未载入，记录仍可正常使用。");
    }
  } catch (err) {
    controller.abort();
    shell.dataset.boot = "error";
    $("diary-boot-spinner").hidden = true;
    $("diary-boot-message").textContent = controller.signal.aborted && err?.name === "AbortError"
      ? "载入超时，请检查网络后重试。"
      : "暂时无法载入日迹，请重试。";
    retry.hidden = false;
  } finally {
    clearTimeout(timeout);
  }
}

init();

}
// Direct-document fallback for a previously cached shell.
if(!globalThis.__irinSpa)mount({document:globalThis.document,window:globalThis,history:globalThis.history,location:globalThis.location,matchMedia:globalThis.matchMedia.bind(globalThis),setBodyOverflow:value=>{globalThis.document.body.style.overflow=value;}});
