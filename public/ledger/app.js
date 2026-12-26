import {uploadJson, mediaProgress} from '/pics/upload-progress.js?v=1';

export function mount(ctx){
const {document,window,history,location,matchMedia}=ctx;

// Ledger (app.example.invalid) Zero-Build SPA Frontend

const state = {
  tab: "ledger",
  month: "",
  today: "",
  currentTime: "",
  user: null,
  accounts: [],
  categories: [],
  prepaidCards: [],
  summary: null,
  transactions: [],
  debt: null,
  selectedDebtMonth: null,
  expandedPlans: new Set(),
  stats: null,
  backups: [],
  aiBusy: false,
  aiImage: null,
  aiImageUrl: "",
  aiResult: null,
  filters: { q: "", tx_type: "", account_id: "", prepaid_card_id: "" },
};

const KIND_LABELS = { bill: "账单", product: "商品", card: "实体卡" };
const ACCOUNT_TYPE_LABELS = {
  ewallet: "电子钱包",
  debit: "储蓄卡",
  credit: "信用卡",
  cash: "现金",
  other: "其他",
};

// ---------------- Utilities ----------------

const $ = (sel, root = document) => root.querySelector(sel);
const $$ = (sel, root = document) => Array.from(root.querySelectorAll(sel));

function esc(str) {
  return String(str ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#39;");
}

function fmtMoney(cents, showSign = false) {
  const n = Number(cents || 0) / 100;
  const abs = Math.abs(n).toLocaleString("zh-CN", {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  });
  if (n < 0) return `-¥${abs}`;
  if (showSign && n > 0) return `+¥${abs}`;
  return `¥${abs}`;
}

function fmtCompact(cents) {
  const n = Number(cents || 0) / 100;
  if (Math.abs(n) >= 10000) return `¥${(n / 10000).toFixed(2)}万`;
  return `¥${n.toLocaleString("zh-CN", { minimumFractionDigits: n % 1 === 0 ? 0 : 2, maximumFractionDigits: 2 })}`;
}

function fmtBytes(bytes) {
  const b = Number(bytes || 0);
  if (b < 1024) return `${b} B`;
  if (b < 1024 * 1024) return `${(b / 1024).toFixed(1)} KB`;
  return `${(b / (1024 * 1024)).toFixed(2)} MB`;
}

function addMonths(ym, delta) {
  const [y, m] = ym.split("-").map(Number);
  const total = y * 12 + (m - 1) + delta;
  const ny = Math.floor(total / 12);
  const nm = (total % 12) + 1;
  return `${String(ny).padStart(4, "0")}-${String(nm).padStart(2, "0")}`;
}

function formatDayHeader(dateStr) {
  const d = new Date(`${dateStr}T00:00:00`);
  const days = ["周日", "周一", "周二", "周三", "周四", "周五", "周六"];
  const wd = Number.isNaN(d.getTime()) ? "" : days[d.getDay()];
  const tag = dateStr === state.today ? " · 今天" : "";
  return `${dateStr} ${wd}${tag}`;
}

function toast(msg, type = "info") {
  const stack = $("#toast-stack");
  const el = document.createElement("div");
  el.className = `toast ${type}`;
  el.textContent = msg;
  stack.appendChild(el);
  setTimeout(() => el.remove(), 3400);
}

async function api(path, options = {}) {
  const opts = { ...options };
  if (opts.body && !(opts.body instanceof FormData) && typeof opts.body === "object") {
    opts.headers = { "content-type": "application/json", ...(opts.headers || {}) };
    opts.body = JSON.stringify(opts.body);
  }
  const res = await fetch(path, opts);
  const ct = res.headers.get("content-type") || "";
  const data = ct.includes("application/json") ? await res.json() : await res.text();
  if (!res.ok) {
    const msg = (data && typeof data === "object" && data.error) || `请求失败 (${res.status})`;
    throw new Error(msg);
  }
  return data;
}

// Create a small temporary JPEG copy in memory ONLY for AI Vision inference (original untouched file goes to 图床)
async function buildAiPreviewBlob(file, maxEdge = 1280) {
  if (!file || file.size <= 1.2 * 1024 * 1024) return null;
  try {
    const bitmap = await createImageBitmap(file);
    const scale = Math.min(1, maxEdge / Math.max(bitmap.width, bitmap.height));
    const w = Math.max(1, Math.round(bitmap.width * scale));
    const h = Math.max(1, Math.round(bitmap.height * scale));
    const canvas = document.createElement("canvas");
    canvas.width = w;
    canvas.height = h;
    const ctx = canvas.getContext("2d");
    ctx.drawImage(bitmap, 0, 0, w, h);
    bitmap.close();
    return await new Promise((resolve) => canvas.toBlob((blob) => resolve(blob), "image/jpeg", 0.85));
  } catch {
    return null;
  }
}

// ---------------- Theme & Modal & Lightbox ----------------

const THEME_KEY = "irin_theme";

function applyTheme(theme) {
  if (theme === "dark" || theme === "light") {
    document.documentElement.setAttribute("data-theme", theme);
  } else {
    document.documentElement.removeAttribute("data-theme");
  }
  const isDark =
    theme === "dark" ||
    (!theme && window.matchMedia && window.matchMedia("(prefers-color-scheme: dark)").matches);
  const btn = $("#btn-theme");
  if (btn) {
    btn.innerHTML = isDark
      ? '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><circle cx="12" cy="12" r="4"/><path d="M12 2v2m0 16v2M4.93 4.93l1.41 1.41m11.32 11.32l1.41 1.41M2 12h2m16 0h2M4.93 19.07l1.41-1.41m11.32-11.32l1.41-1.41"/></svg>'
      : '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><path d="M21 12.79A9 9 0 1 1 11.21 3 7 7 0 0 0 21 12.79z"/></svg>';
  }
}

function initTheme() {
  applyTheme(localStorage.getItem(THEME_KEY));
}

function toggleTheme() {
  const cur = localStorage.getItem(THEME_KEY);
  const prefersDark = window.matchMedia && window.matchMedia("(prefers-color-scheme: dark)").matches;
  const next = cur ? (cur === "dark" ? "light" : "dark") : prefersDark ? "light" : "dark";
  localStorage.setItem(THEME_KEY, next);
  applyTheme(next);
}

function openModal(title, html) {
  $("#modal-title").textContent = title;
  $("#modal-body").innerHTML = html;
  $("#modal-backdrop").hidden = false;
}

function closeModal() {
  $("#modal-backdrop").hidden = true;
  $("#modal-body").innerHTML = "";
}

function openLightbox(url, caption = "") {
  $("#lightbox-img").src = url;
  $("#lightbox-caption").textContent = caption || "原图预览";
  $("#lightbox-link").href = url;
  $("#lightbox").hidden = false;
}

function closeLightbox() {
  $("#lightbox").hidden = true;
  $("#lightbox-img").src = "";
}

// ---------------- Image Uploader Widget (图床) ----------------

function mountUploader(container, initialAttachments = [], defaultKind = "bill") {
  let list = [...initialAttachments];

  function render() {
    container.innerHTML = `
      <div class="uploader-box">
        <div class="uploader-bar">
          <select class="select" data-up-kind style="width:auto;padding:5px 10px;font-size:12px;">
            <option value="bill" ${defaultKind === "bill" ? "selected" : ""}>账单图片</option>
            <option value="product" ${defaultKind === "product" ? "selected" : ""}>商品图片</option>
            <option value="card" ${defaultKind === "card" ? "selected" : ""}>实体卡图片</option>
          </select>
          <label class="btn btn-secondary btn-xs">
            <input type="file" data-up-file accept="image/*" multiple hidden />
            + 上传原图到 图床
          </label>
          <span class="muted small" data-up-status>支持多图，原图直传不压缩</span>
        </div>
        <div data-up-progress></div>
        <div class="uploader-preview-list" data-up-list>
          ${list
            .map(
              (a, idx) => `
            <div class="up-item">
              <img src="${esc(a.url)}" alt="${esc(a.original_name || "")}" data-preview-url="${esc(a.url)}" data-preview-cap="${esc(KIND_LABELS[a.image_kind] || "图片")}" />
              <span class="thumb-badge">${esc(KIND_LABELS[a.image_kind] || "图")}</span>
              <button type="button" class="up-remove" data-remove-idx="${idx}" title="移除">×</button>
            </div>`
            )
            .join("")}
        </div>
      </div>
    `;

    const fileInput = $("[data-up-file]", container);
    const kindSelect = $("[data-up-kind]", container);

    fileInput.addEventListener("change", async () => {
      const files = Array.from(fileInput.files || []);
      if (!files.length) return;
      const kind = kindSelect.value;
      defaultKind = kind;
      fileInput.disabled = true; kindSelect.disabled = true;
      container.querySelectorAll("[data-remove-idx]").forEach(b=>b.disabled=true);
      const progress = mediaProgress($("[data-up-progress]",container), {total:files.length});
      let done = 0, failed = 0;
      for (const [index, f] of files.entries()) {
        progress.prepare(f,index+1);
        try {
          const fd = new FormData();
          fd.append("file", f);
          fd.append("image_kind", kind);
          const res = await uploadJson("/ledger/api/uploads", { method: "POST", body: fd }, progress.update);
          list.push(res.attachment);
          done++;

        } catch (err) {
          failed++; toast(`上传失败：${err.message}`, "error");
        }
      }
      render();
      const resultHost = $("[data-up-progress]",container);
      if(resultHost){ resultHost.append(progress.element); progress.finish(done,failed); }
      if(done) toast(`已上传 ${done} 张原图到 图床`, "success");
    });

    $$("[data-remove-idx]", container).forEach((btn) => {
      btn.addEventListener("click", () => {
        const idx = Number(btn.dataset.removeIdx);
        list.splice(idx, 1);
        render();
      });
    });

    $$("[data-preview-url]", container).forEach((img) => {
      img.addEventListener("click", () => openLightbox(img.dataset.previewUrl, img.dataset.previewCap));
    });
  }

  render();
  return {
    getAttachments: () => list,
  };
}

// ---------------- Data Loading ----------------

async function loadBootstrap(month = state.month) {
  const qs = month ? `?month=${encodeURIComponent(month)}` : "";
  const data = await api(`/ledger/api/bootstrap${qs}`);
  state.user = data.user;
  state.today = data.today;
  state.currentTime = data.current_time;
  if (!state.month) state.month = data.current_month;
  state.accounts = data.accounts || [];
  state.categories = data.categories || [];
  state.prepaidCards = data.prepaid_cards || [];
  state.summary = data.summary;

  $("#month-input").value = state.month;
  $("#user-badge").textContent = `${data.user?.email || "app.example.invalid"}`;
  populateFilterDropdowns();
  renderLedgerSummary();
}

function populateFilterDropdowns() {
  const accSel = $("#filter-account");
  const curAcc = accSel.value;
  accSel.innerHTML =
    `<option value="">全部账户</option>` +
    state.accounts.map((a) => `<option value="${esc(a.id)}">${esc(a.icon)} ${esc(a.name)}</option>`).join("");
  accSel.value = curAcc;

  const cardSel = $("#filter-card");
  const curCard = cardSel.value;
  cardSel.innerHTML =
    `<option value="">全部储值卡</option>` +
    state.prepaidCards.map((c) => `<option value="${esc(c.id)}">🎫 ${esc(c.name)}</option>`).join("");
  cardSel.value = curCard;
}

let ledgerLoadSerial = 0;
function syncLedgerFilters() {
  const count = [state.filters.tx_type, state.filters.account_id, state.filters.prepaid_card_id].filter(Boolean).length;
  const badge = $("#ledger-filter-count");
  badge.hidden = !count;
  badge.textContent = String(count);
  $("#btn-toggle-filters").toggleAttribute("data-active", count > 0);
  $("#btn-clear-filters").hidden = !Object.values(state.filters).some(Boolean);
}
function setLedgerFilterPanel(open) {
  $("#ledger-filter-panel").hidden = !open;
  $("#btn-toggle-filters").setAttribute("aria-expanded", String(open));
}
async function loadLedger() {
  const serial = ++ledgerLoadSerial;
  const params = new URLSearchParams();
  if (state.month) params.set("month", state.month);
  if (state.filters.q) params.set("q", state.filters.q);
  if (state.filters.tx_type) params.set("tx_type", state.filters.tx_type);
  if (state.filters.account_id) params.set("account_id", state.filters.account_id);
  if (state.filters.prepaid_card_id) params.set("prepaid_card_id", state.filters.prepaid_card_id);

  syncLedgerFilters();

  const data = await api(`/ledger/api/transactions?${params.toString()}`);
  if (serial !== ledgerLoadSerial) return;
  state.transactions = data.transactions || [];
  if (data.summary) state.summary = data.summary;
  renderLedgerSummary();
  renderLedgerTimeline();
}

async function loadCards() {
  const data = await api("/ledger/api/prepaid-cards");
  state.prepaidCards = data.prepaid_cards || [];
  populateFilterDropdowns();
  renderCardsView();
}

async function loadDebt() {
  const data = await api("/ledger/api/debt/overview");
  state.debt = data;
  if (!state.selectedDebtMonth || !data.monthly_schedule.some((m) => m.month === state.selectedDebtMonth)) {
    const firstPending = data.monthly_schedule.find((m) => m.pending_cents > 0);
    state.selectedDebtMonth = firstPending?.month || data.monthly_schedule[0]?.month || null;
  }
  renderDebtView();
}

async function loadStats() {
  const data = await api(`/ledger/api/stats?month=${encodeURIComponent(state.month)}`);
  state.stats = data;
  renderStatsView();
}

async function loadSettings() {
  const [bakData, accData] = await Promise.all([api("/ledger/api/backups"), api("/ledger/api/accounts")]);
  state.backups = bakData.backups || [];
  state.accounts = (accData.accounts || []).filter((a) => !a.archived);
  renderSettingsView(accData.accounts || []);
}

async function refreshActiveTab() {
  await loadBootstrap(state.month);
  if (state.tab === "ledger") await loadLedger();
  else if (state.tab === "cards") await loadCards();
  else if (state.tab === "debt") await loadDebt();
  else if (state.tab === "stats") await loadStats();
  else if (state.tab === "settings") await loadSettings();
}

// ---------------- Render: Ledger ----------------

function renderLedgerSummary() {
  const s = state.summary;
  if (!s) return;
  $("#sum-expense").textContent = fmtMoney(s.expense_cents);
  const parts = [];
  if (s.ordinary_expense_cents > 0) parts.push(`普通 ${fmtCompact(s.ordinary_expense_cents)}`);
  if (s.prepaid_topup_cents > 0) parts.push(`充值 ${fmtCompact(s.prepaid_topup_cents)}`);
  if (s.installment_paid_cents > 0) parts.push(`已还分期 ${fmtCompact(s.installment_paid_cents)}`);
  $("#sum-expense-meta").textContent = parts.join(" · ");

  $("#sum-pending-inst").textContent = fmtMoney(s.pending_installment_cents);
  $("#sum-projected-meta").textContent =
    s.pending_installment_cents > 0
      ? `预计总支出 ${fmtMoney(s.projected_expense_cents)}`
      : `总欠款 ${fmtMoney(s.total_debt_cents)}`;

  $("#sum-income").textContent = fmtMoney(s.income_cents);
  $("#sum-net-meta").textContent = fmtMoney(s.net_cents, true);

  $("#sum-prepaid-deduct").textContent = fmtMoney(s.prepaid_deduct_cents);
  $("#sum-prepaid-bal-meta").textContent = `卡内余额 ${fmtMoney(s.total_prepaid_balance_cents)}`;
}

function renderLedgerTimeline() {
  const wrap = $("#tx-timeline");
  if (!state.transactions.length) {
    const filtered = Object.values(state.filters).some(Boolean);
    wrap.innerHTML = `<div class="card empty-state ledger-empty"><span class="ledger-empty-symbol" aria-hidden="true"><svg width="26" height="26" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linejoin="round" stroke-linecap="round"><rect x="5" y="3" width="14" height="18" rx="2"/><path d="M9 8h6M9 12h6M9 16h3"/></svg></span><span>${filtered ? "暂无符合条件的流水" : "本月暂无流水"}</span></div>`;
    return;
  }

  const groups = new Map();
  for (const tx of state.transactions) {
    if (!groups.has(tx.occurred_at)) groups.set(tx.occurred_at, []);
    groups.get(tx.occurred_at).push(tx);
  }

  wrap.innerHTML = Array.from(groups.entries())
    .map(([dateStr, list]) => {
      let dayExp = 0;
      let dayInc = 0;
      let dayDeduct = 0;
      for (const t of list) {
        if (["expense", "prepaid_topup", "installment_payment"].includes(t.tx_type)) dayExp += t.amount_cents;
        else if (t.tx_type === "income") dayInc += t.amount_cents;
        else if (t.tx_type === "prepaid_spend") dayDeduct += t.prepaid_deduct_cents;
      }

      const totals = [];
      if (dayExp > 0) totals.push(`支出 ${fmtMoney(dayExp)}`);
      if (dayInc > 0) totals.push(`收入 ${fmtMoney(dayInc)}`);
      if (dayDeduct > 0) totals.push(`储值卡减免 ${fmtMoney(dayDeduct)}`);

      return `
        <div class="day-group">
          <div class="day-header">
            <span class="day-date">${esc(formatDayHeader(dateStr))}</span>
            <span class="day-totals">${esc(totals.join(" · "))}</span>
          </div>
          ${list.map(renderTxRow).join("")}
        </div>
      `;
    })
    .join("");

  $$(".tx-row", wrap).forEach((row) => {
    row.addEventListener("click", (e) => {
      if (e.target.closest(".thumb-wrap")) return;
      const tx = state.transactions.find((t) => t.id === row.dataset.txId);
      if (tx) openTxModal(tx);
    });
  });

  $$(".thumb-wrap", wrap).forEach((el) => {
    el.addEventListener("click", (e) => {
      e.stopPropagation();
      openLightbox(el.dataset.url, el.dataset.caption);
    });
  });
}

function renderTxRow(tx) {
  const icon = tx.category_icon || (tx.tx_type === "transfer" ? "🔄" : tx.tx_type === "prepaid_spend" ? "🎫" : "🧾");
  const title = tx.title || tx.category_name || "未命名记录";

  let badges = "";
  let amountHtml = "";
  if (tx.tx_type === "prepaid_spend") {
    badges += `<span class="badge badge-prepaid">储值卡减免</span>`;
    amountHtml = `
      <div class="tx-amount prepaid">减免 ${fmtMoney(tx.prepaid_deduct_cents)}</div>
      <div class="tx-amount-sub">实付 ¥0.00</div>
    `;
  } else if (tx.tx_type === "prepaid_topup") {
    badges += `<span class="badge badge-topup">储值卡充值</span>`;
    if (tx.bonus_cents > 0) badges += `<span class="badge badge-prepaid">赠 ${fmtMoney(tx.bonus_cents)}</span>`;
    amountHtml = `
      <div class="tx-amount expense">-${fmtMoney(tx.amount_cents)}</div>
      <div class="tx-amount-sub">到账 ${fmtMoney(tx.amount_cents + tx.bonus_cents)}</div>
    `;
  } else if (tx.tx_type === "installment_payment") {
    const pText =
      tx.installment_period_no && tx.installment_total_periods
        ? `分期 ${tx.installment_period_no}/${tx.installment_total_periods}`
        : "分期还款";
    badges += `<span class="badge badge-inst">${esc(pText)}</span>`;
    amountHtml = `<div class="tx-amount expense">-${fmtMoney(tx.amount_cents)}</div>`;
  } else if (tx.tx_type === "income") {
    amountHtml = `<div class="tx-amount income">+${fmtMoney(tx.amount_cents)}</div>`;
  } else if (tx.tx_type === "transfer") {
    badges += `<span class="badge badge-muted">转账</span>`;
    amountHtml = `<div class="tx-amount transfer">${fmtMoney(tx.amount_cents)}</div>`;
  } else {
    amountHtml = `<div class="tx-amount expense">-${fmtMoney(tx.amount_cents)}</div>`;
  }

  const metaParts = [];
  if (tx.category_name && tx.tx_type !== "transfer") metaParts.push(tx.category_name);
  if (tx.tx_type === "transfer") {
    metaParts.push(`${tx.account_name || "账户"} → ${tx.to_account_name || "账户"}`);
  } else if (tx.account_name) {
    metaParts.push(`${tx.account_icon || ""}${tx.account_name}`);
  }
  if (tx.prepaid_card_name) metaParts.push(`🎫 ${tx.prepaid_card_name}`);
  if (tx.occurred_time) metaParts.push(tx.occurred_time);
  if (tx.note) metaParts.push(tx.note);

  const thumbs = (tx.attachments || []).length
    ? `<div class="tx-thumbs">
        ${tx.attachments
          .map(
            (a) => `
          <div class="thumb-wrap" data-url="${esc(a.url)}" data-caption="${esc(`${title} · ${KIND_LABELS[a.image_kind] || "原图"}`)}">
            <img src="${esc(a.url)}" loading="lazy" alt="" />
            <span class="thumb-badge">${esc(KIND_LABELS[a.image_kind] || "图")}</span>
          </div>`
          )
          .join("")}
      </div>`
    : "";

  return `
    <div class="tx-row" data-tx-id="${esc(tx.id)}">
      <div class="tx-icon">${esc(icon)}</div>
      <div class="tx-main">
        <div class="tx-title-line">
          <span class="tx-title">${esc(title)}</span>
          ${badges}
        </div>
        <div class="tx-sub">${metaParts.map((m) => `<span>${esc(m)}</span>`).join("")}</div>
        ${thumbs}
      </div>
      <div class="tx-right">${amountHtml}</div>
    </div>
  `;
}

// ---------------- Render: Prepaid Cards ----------------

function renderCardsView() {
  const active = state.prepaidCards.filter((c) => !c.archived);
  const totalBal = active.reduce((s, c) => s + Number(c.balance_cents || 0), 0);
  const totalPaid = state.prepaidCards.reduce((s, c) => s + Number(c.total_paid_cents || 0), 0);
  const totalBonus = state.prepaidCards.reduce((s, c) => s + Number(c.total_bonus_cents || 0), 0);
  const totalSpent = state.prepaidCards.reduce((s, c) => s + Number(c.total_spent_cents || 0), 0);

  $("#cards-summary").innerHTML = `
    <div class="stat-card"><div class="stat-label">活跃储值卡余额</div><div class="stat-value prepaid">${fmtMoney(totalBal)}</div><div class="stat-meta">${active.length} 张活跃卡片</div></div>
    <div class="stat-card"><div class="stat-label">累计实付充值</div><div class="stat-value expense">${fmtMoney(totalPaid)}</div><div class="stat-meta">均已计入充值当月支出</div></div>
    <div class="stat-card"><div class="stat-label">累计获赠金额</div><div class="stat-value income">${fmtMoney(totalBonus)}</div><div class="stat-meta">充送优惠汇总</div></div>
    <div class="stat-card"><div class="stat-label">累计储值卡减免</div><div class="stat-value">${fmtMoney(totalSpent)}</div><div class="stat-meta">历史卡内消费总额</div></div>
  `;

  const grid = $("#cards-grid");
  if (!state.prepaidCards.length) {
    grid.innerHTML = `<div class="card empty-state" style="grid-column:1/-1;">暂无储值卡</div>`;
    return;
  }

  grid.innerHTML = state.prepaidCards
    .map((c) => {
      const thumbs = (c.attachments || []).length
        ? `<div class="tx-thumbs">
            ${c.attachments
              .map(
                (a) => `
              <div class="thumb-wrap" data-url="${esc(a.url)}" data-caption="${esc(`${c.name} · 实体卡`)}">
                <img src="${esc(a.url)}" loading="lazy" alt="实体卡" />
                <span class="thumb-badge">${esc(KIND_LABELS[a.image_kind] || "实体卡")}</span>
              </div>`
              )
              .join("")}
          </div>`
        : "";

      return `
        <div class="prepaid-card-item ${c.archived ? "archived" : ""}">
          <div class="prepaid-banner" style="background:linear-gradient(135deg, ${esc(c.color || "#0f766e")}, color-mix(in srgb, ${esc(c.color || "#0f766e")} 70%, #000));">
            <div>
              <div class="prepaid-name">${esc(c.name)} ${c.archived ? '<span class="badge badge-muted">已归档</span>' : ""}</div>
              <div class="prepaid-merchant">${esc([c.merchant, c.card_number].filter(Boolean).join(" · ") || "储值卡")}</div>
            </div>
            <div>
              <div class="card-balance">${fmtMoney(c.balance_cents)}</div>
              <div class="card-balance-label">当前余额</div>
            </div>
          </div>
          <div class="prepaid-body">
            <div class="prepaid-metrics">
              <div><span class="muted small">实付充值</span><strong class="num">${fmtCompact(c.total_paid_cents)}</strong></div>
              <div><span class="muted small">赠金</span><strong class="num">${fmtCompact(c.total_bonus_cents)}</strong></div>
              <div><span class="muted small">已减免消费</span><strong class="num">${fmtCompact(c.total_spent_cents)}</strong></div>
            </div>
            ${c.note ? `<div class="muted small">${esc(c.note)}</div>` : ""}
            ${thumbs}
            <div class="prepaid-actions">
              <button class="btn btn-primary btn-xs" data-card-spend="${esc(c.id)}">刷卡减免</button>
              <button class="btn btn-secondary btn-xs" data-card-topup="${esc(c.id)}">充值</button>
              <button class="btn btn-ghost btn-xs" data-card-tx="${esc(c.id)}">明细</button>
              <button class="btn btn-ghost btn-xs" data-card-edit="${esc(c.id)}">编辑</button>
            </div>
          </div>
        </div>
      `;
    })
    .join("");

  $$("[data-card-spend]", grid).forEach((b) =>
    b.addEventListener("click", () => {
      const card = state.prepaidCards.find((c) => c.id === b.dataset.cardSpend);
      if (card) openCardSpendModal(card);
    })
  );
  $$("[data-card-topup]", grid).forEach((b) =>
    b.addEventListener("click", () => {
      const card = state.prepaidCards.find((c) => c.id === b.dataset.cardTopup);
      if (card) openCardTopupModal(card);
    })
  );
  $$("[data-card-edit]", grid).forEach((b) =>
    b.addEventListener("click", () => {
      const card = state.prepaidCards.find((c) => c.id === b.dataset.cardEdit);
      if (card) openCardModal(card);
    })
  );
  $$("[data-card-tx]", grid).forEach((b) =>
    b.addEventListener("click", () => {
      state.filters = { q: "", tx_type: "", account_id: "", prepaid_card_id: b.dataset.cardTx };
      $("#filter-search").value = "";
      $("#filter-type").value = "";
      $("#filter-account").value = "";
      $("#filter-card").value = b.dataset.cardTx;
      setLedgerFilterPanel(true);
      switchTab("ledger");
    })
  );
  $$(".thumb-wrap", grid).forEach((el) =>
    el.addEventListener("click", () => openLightbox(el.dataset.url, el.dataset.caption))
  );
}

// ---------------- Render: Debt & Installments ----------------

function renderDebtView() {
  const d = state.debt;
  if (!d) return;

  $("#debt-kpis").innerHTML = `
    <div class="stat-card">
      <div class="stat-label">当前总欠款</div>
      <div class="stat-value debt">${fmtMoney(d.total_debt_cents)}</div>
      <div class="stat-meta">全部未还分期合计（本金+手续费）</div>
    </div>
    <div class="stat-card">
      <div class="stat-label">本月待还 (${esc(d.current_month)})</div>
      <div class="stat-value expense">${fmtMoney(d.current_month_pending_cents)}</div>
      <div class="stat-meta">本月已还 ${fmtMoney(d.current_month_paid_cents)}</div>
    </div>
    <div class="stat-card">
      <div class="stat-label">下月待还 (${esc(d.next_month)})</div>
      <div class="stat-value">${fmtMoney(d.next_month_pending_cents)}</div>
      <div class="stat-meta">提前规划下月现金流</div>
    </div>
    <div class="stat-card">
      <div class="stat-label">进行中分期</div>
      <div class="stat-value">${d.active_count} 笔</div>
      <div class="stat-meta">已还清 ${d.completed_count} 笔</div>
    </div>
  `;

  const chartWrap = $("#debt-monthly-chart");
  const detailWrap = $("#debt-selected-month-detail");
  const months = d.monthly_schedule || [];

  if (!months.length) {
    chartWrap.innerHTML = `<div class="empty-state" style="width:100%;">当前没有任何待还分期，无债一身轻！</div>`;
    detailWrap.innerHTML = "";
  } else {
    const maxTotal = Math.max(1, ...months.map((m) => m.total_cents));
    chartWrap.innerHTML = months
      .map((m) => {
        const pendingH = Math.round((m.pending_cents / maxTotal) * 100);
        const paidH = Math.round((m.paid_cents / maxTotal) * 100);
        const isSel = m.month === state.selectedDebtMonth;
        const isCur = m.month === d.current_month;
        return `
          <button type="button" class="month-bar-col ${isSel ? "selected" : ""}" data-debt-month="${esc(m.month)}">
            <span class="bar-val">${fmtCompact(m.pending_cents > 0 ? m.pending_cents : m.total_cents)}</span>
            <div class="bar-track" title="${esc(m.month)}: 待还 ${fmtMoney(m.pending_cents)} / 已还 ${fmtMoney(m.paid_cents)}">
              <div class="bar-seg-pending" style="height:${pendingH}%;"></div>
              <div class="bar-seg-paid" style="height:${paidH}%;"></div>
            </div>
            <span class="bar-month">${esc(m.month.slice(2))}${isCur ? "·本月" : ""}</span>
            <span class="bar-sub">${m.pending_count > 0 ? `待还${m.pending_count}笔` : "已还清"}</span>
          </button>
        `;
      })
      .join("");

    $$("[data-debt-month]", chartWrap).forEach((btn) => {
      btn.addEventListener("click", () => {
        state.selectedDebtMonth = btn.dataset.debtMonth;
        renderDebtView();
      });
    });

    const selected = months.find((m) => m.month === state.selectedDebtMonth) || months[0];
    detailWrap.innerHTML = `
      <div class="card-head" style="margin-bottom:8px;">
        <div>
          <strong>${esc(selected.month)} 还款明细</strong>
          <span class="muted small" style="margin-left:8px;">总计 ${fmtMoney(selected.total_cents)} · 待还 ${fmtMoney(selected.pending_cents)} · 已还 ${fmtMoney(selected.paid_cents)}</span>
        </div>
      </div>
      <div class="month-detail-list">
        ${selected.items
          .map(
            (item) => `
          <div class="schedule-row ${item.status === "paid" ? "is-paid" : ""}">
            ${
              item.product_image_url
                ? `<img src="${esc(item.product_image_url)}" class="schedule-thumb" data-lightbox-url="${esc(item.product_image_url)}" data-lightbox-cap="${esc(item.title)}" alt="" />`
                : `<div class="tx-icon">📅</div>`
            }
            <div class="schedule-info">
              <div class="tx-title-line">
                <span class="tx-title">${esc(item.title)}</span>
                <span class="badge ${item.status === "paid" ? "badge-topup" : "badge-inst"}">第 ${item.period_no}/${item.total_periods} 期</span>
                ${item.fee_cents > 0 ? `<span class="badge badge-muted">含息 ${fmtMoney(item.fee_cents)}</span>` : ""}
              </div>
              <div class="tx-sub">
                <span>还款日 ${esc(item.due_date)}</span>
                ${item.merchant ? `<span>${esc(item.merchant)}</span>` : ""}
                ${item.status === "paid" && item.paid_at ? `<span>已于 ${esc(item.paid_at)} 计入支出</span>` : ""}
              </div>
            </div>
            <div class="schedule-actions">
              <strong class="num ${item.status === "paid" ? "" : "expense"}">${fmtMoney(item.amount_cents)}</strong>
              ${
                item.status === "paid"
                  ? `<button class="btn btn-ghost btn-xs" data-unpay-inst="${esc(item.installment_id)}" data-unpay-sch="${esc(item.schedule_id)}">撤销已还</button>`
                  : `<button class="btn btn-primary btn-xs" data-pay-inst="${esc(item.installment_id)}" data-pay-sch="${esc(item.schedule_id)}">标记已还</button>`
              }
            </div>
          </div>`
          )
          .join("")}
      </div>
    `;

    $$("[data-pay-sch]", detailWrap).forEach((btn) =>
      btn.addEventListener("click", () => handlePaySchedule(btn.dataset.payInst, btn.dataset.paySch))
    );
    $$("[data-unpay-sch]", detailWrap).forEach((btn) =>
      btn.addEventListener("click", () => handleUnpaySchedule(btn.dataset.unpayInst, btn.dataset.unpaySch))
    );
    $$("[data-lightbox-url]", detailWrap).forEach((img) =>
      img.addEventListener("click", () => openLightbox(img.dataset.lightboxUrl, img.dataset.lightboxCap))
    );
  }

  // Plans List
  const plans = d.installments || [];
  $("#debt-plans-count").textContent = `共 ${plans.length} 笔分期`;
  const plansWrap = $("#debt-plans-list");
  if (!plans.length) {
    plansWrap.innerHTML = `<div class="empty-state">暂无分期记录，点击右上角「+ 新增分期」录入分期账单与商品图片。</div>`;
    return;
  }

  plansWrap.innerHTML = plans
    .map((p) => {
      const pct = Math.round((p.paid_periods / Math.max(1, p.total_periods)) * 100);
      const isExpanded = state.expandedPlans.has(p.id);
      const firstImg = p.attachments?.[0]?.url;
      return `
        <div class="plan-card">
          <div class="plan-top">
            <div class="plan-title-wrap">
              ${
                firstImg
                  ? `<img src="${esc(firstImg)}" class="schedule-thumb" data-lightbox-url="${esc(firstImg)}" data-lightbox-cap="${esc(p.title)}" alt="" />`
                  : `<div class="tx-icon">${esc(p.category_icon || "📦")}</div>`
              }
              <div>
                <div class="tx-title-line">
                  <strong style="font-size:15px;">${esc(p.title)}</strong>
                  <span class="badge ${p.status === "completed" ? "badge-topup" : "badge-inst"}">${p.status === "completed" ? "已还清" : `剩余 ${p.remaining_periods} 期`}</span>
                  ${p.fee_total_cents > 0 ? `<span class="badge badge-muted">总手续费 ${fmtMoney(p.fee_total_cents)}</span>` : `<span class="badge badge-prepaid">免息</span>`}
                </div>
                <div class="tx-sub">
                  <span>总额 ${fmtMoney(p.total_cents)}</span>
                  <span>已还 ${p.paid_periods}/${p.total_periods} 期 (${fmtMoney(p.paid_cents)})</span>
                  ${p.remaining_cents > 0 ? `<span style="color:var(--debt);font-weight:600;">待还 ${fmtMoney(p.remaining_cents)}</span>` : ""}
                  ${p.next_due_date ? `<span>下期 ${esc(p.next_due_date)} (${fmtMoney(p.next_due_cents)})</span>` : ""}
                </div>
              </div>
            </div>
            <div class="btn-group">
              <button class="btn btn-secondary btn-xs" data-toggle-plan="${esc(p.id)}">${isExpanded ? "收起各期" : "查看各期"}</button>
              ${p.remaining_periods > 0 ? `<button class="btn btn-secondary btn-xs" data-settle-plan="${esc(p.id)}">提前结清</button>` : ""}
              <button class="btn btn-ghost btn-xs" data-edit-plan="${esc(p.id)}">编辑/商品图</button>
              <button class="btn btn-ghost btn-xs" data-del-plan="${esc(p.id)}">删除</button>
            </div>
          </div>

          <div class="progress-track"><div class="progress-fill" style="width:${pct}%;"></div></div>

          ${
            p.attachments?.length > 1
              ? `<div class="tx-thumbs">
                  ${p.attachments
                    .map(
                      (a) => `
                    <div class="thumb-wrap" data-url="${esc(a.url)}" data-caption="${esc(p.title)}">
                      <img src="${esc(a.url)}" loading="lazy" alt="" />
                      <span class="thumb-badge">${esc(KIND_LABELS[a.image_kind] || "商品")}</span>
                    </div>`
                    )
                    .join("")}
                </div>`
              : ""
          }

          ${
            isExpanded
              ? `<div class="plan-schedule-grid">
                  ${p.schedules
                    .map(
                      (s) => `
                    <div class="mini-sch ${s.status === "paid" ? "paid" : ""}">
                      <div>
                        <div><strong>第${s.period_no}期</strong> · ${esc(s.due_month)}</div>
                        <div class="muted small">${esc(s.due_date)} · ${fmtMoney(s.amount_cents)}</div>
                      </div>
                      ${
                        s.status === "paid"
                          ? `<button class="btn btn-ghost btn-xs" data-unpay-inst="${esc(p.id)}" data-unpay-sch="${esc(s.id)}">已还</button>`
                          : `<button class="btn btn-primary btn-xs" data-pay-inst="${esc(p.id)}" data-pay-sch="${esc(s.id)}">还款</button>`
                      }
                    </div>`
                    )
                    .join("")}
                </div>`
              : ""
          }
        </div>
      `;
    })
    .join("");

  $$("[data-toggle-plan]", plansWrap).forEach((b) =>
    b.addEventListener("click", () => {
      const id = b.dataset.togglePlan;
      if (state.expandedPlans.has(id)) state.expandedPlans.delete(id);
      else state.expandedPlans.add(id);
      renderDebtView();
    })
  );
  $$("[data-settle-plan]", plansWrap).forEach((b) =>
    b.addEventListener("click", async () => {
      const plan = plans.find((x) => x.id === b.dataset.settlePlan);
      if (!plan) return;
      if (!confirm(`确定提前结清「${plan.title}」剩余 ${plan.remaining_periods} 期（共 ${fmtMoney(plan.remaining_cents)}）？该笔金额将计入本月支出。`)) return;
      try {
        await api(`/ledger/api/installments/${encodeURIComponent(plan.id)}/settle`, { method: "POST", body: {} });
        toast("已提前结清并计入当月支出", "success");
        await refreshActiveTab();
      } catch (err) {
        toast(err.message, "error");
      }
    })
  );
  $$("[data-edit-plan]", plansWrap).forEach((b) =>
    b.addEventListener("click", () => {
      const plan = plans.find((x) => x.id === b.dataset.editPlan);
      if (plan) openInstallmentModal(plan);
    })
  );
  $$("[data-del-plan]", plansWrap).forEach((b) =>
    b.addEventListener("click", async () => {
      const plan = plans.find((x) => x.id === b.dataset.delPlan);
      if (!plan || !confirm(`确定删除分期「${plan.title}」？（已生成的历史还款流水会保留）`)) return;
      try {
        await api(`/ledger/api/installments/${encodeURIComponent(plan.id)}`, { method: "DELETE" });
        toast("分期项目已删除", "success");
        await refreshActiveTab();
      } catch (err) {
        toast(err.message, "error");
      }
    })
  );
  $$("[data-pay-sch]", plansWrap).forEach((b) =>
    b.addEventListener("click", () => handlePaySchedule(b.dataset.payInst, b.dataset.paySch))
  );
  $$("[data-unpay-sch]", plansWrap).forEach((b) =>
    b.addEventListener("click", () => handleUnpaySchedule(b.dataset.unpayInst, b.dataset.unpaySch))
  );
  $$("[data-lightbox-url], .thumb-wrap", plansWrap).forEach((el) =>
    el.addEventListener("click", () =>
      openLightbox(el.dataset.lightboxUrl || el.dataset.url, el.dataset.lightboxCap || el.dataset.caption)
    )
  );
}

async function handlePaySchedule(instId, schId) {
  try {
    await api(`/ledger/api/installments/${encodeURIComponent(instId)}/schedules/${encodeURIComponent(schId)}/pay`, {
      method: "POST",
      body: {},
    });
    toast("已标记为已还，并计入对应月份支出", "success");
    await refreshActiveTab();
  } catch (err) {
    toast(err.message, "error");
  }
}

async function handleUnpaySchedule(instId, schId) {
  if (!confirm("撤销此期已还状态，并同步移除对应的分期还款支出流水？")) return;
  try {
    await api(`/ledger/api/installments/${encodeURIComponent(instId)}/schedules/${encodeURIComponent(schId)}/unpay`, {
      method: "POST",
      body: {},
    });
    toast("已撤销为待还状态", "info");
    await refreshActiveTab();
  } catch (err) {
    toast(err.message, "error");
  }
}

// ---------------- Render: Stats & Assets ----------------

function renderStatsView() {
  const st = state.stats;
  if (!st) return;

  $("#assets-kpis").innerHTML = `
    <div class="stat-card"><div class="stat-label">净资产估值</div><div class="stat-value">${fmtMoney(st.assets.net_worth_cents)}</div><div class="stat-meta">可用资金 + 储值卡 - 总欠款</div></div>
    <div class="stat-card"><div class="stat-label">资金账户合计</div><div class="stat-value income">${fmtMoney(st.assets.liquid_assets_cents)}</div><div class="stat-meta">${st.assets.accounts.length} 个活跃账户</div></div>
    <div class="stat-card"><div class="stat-label">储值卡沉淀余额</div><div class="stat-value prepaid">${fmtMoney(st.assets.prepaid_balance_cents)}</div><div class="stat-meta">未消费的预付卡余额</div></div>
    <div class="stat-card"><div class="stat-label">当前分期总欠款</div><div class="stat-value debt">${fmtMoney(st.assets.total_debt_cents)}</div><div class="stat-meta">债务板块实时同步</div></div>
  `;

  // Expense Donut
  const expList = st.expense_by_category || [];
  const expTotal = expList.reduce((s, x) => s + Number(x.total_cents || 0), 0);
  $("#stats-exp-total").textContent = `${st.month} 共 ${fmtMoney(expTotal)}`;
  const donutWrap = $("#stats-exp-donut");

  if (!expList.length || expTotal <= 0) {
    donutWrap.innerHTML = `<div class="empty-state" style="width:100%;">本月暂无支出数据</div>`;
  } else {
    const r = 64;
    const circ = 2 * Math.PI * r;
    let offset = 0;
    const circles = expList
      .map((item) => {
        const frac = item.total_cents / expTotal;
        const dash = frac * circ;
        const seg = `<circle cx="84" cy="84" r="${r}" fill="none" stroke="${esc(item.color)}" stroke-width="24" stroke-dasharray="${dash.toFixed(2)} ${(circ - dash).toFixed(2)}" stroke-dashoffset="${(-offset).toFixed(2)}" transform="rotate(-90 84 84)"/>`;
        offset += dash;
        return seg;
      })
      .join("");

    donutWrap.innerHTML = `
      <svg class="donut-svg" viewBox="0 0 168 168">
        <circle cx="84" cy="84" r="${r}" fill="none" stroke="var(--surface-2)" stroke-width="24"/>
        ${circles}
        <text x="84" y="80" text-anchor="middle" font-size="11" fill="var(--text-muted)">本月支出</text>
        <text x="84" y="98" text-anchor="middle" font-size="14" font-weight="700" fill="var(--text)">${esc(fmtCompact(expTotal))}</text>
      </svg>
      <div class="cat-bars">
        ${expList
          .slice(0, 8)
          .map((item) => {
            const pct = ((item.total_cents / expTotal) * 100).toFixed(1);
            return `
              <div class="cat-bar-row">
                <div class="cat-bar-top">
                  <span>${esc(item.icon)} ${esc(item.name)} <span class="muted small">(${item.count}笔)</span></span>
                  <strong class="num">${fmtMoney(item.total_cents)} <span class="muted small">${pct}%</span></strong>
                </div>
                <div class="cat-bar-track"><div class="cat-bar-fill" style="width:${pct}%;background:${esc(item.color)};"></div></div>
              </div>
            `;
          })
          .join("")}
      </div>
    `;
  }

  // Prepaid Spend Breakdown
  const pList = st.prepaid_spend_by_category || [];
  const pTotal = pList.reduce((s, x) => s + Number(x.total_cents || 0), 0);
  $("#stats-prepaid-total").textContent = `本月减免 ${fmtMoney(pTotal)}`;
  const pWrap = $("#stats-prepaid-list");
  if (!pList.length || pTotal <= 0) {
    pWrap.innerHTML = `<div class="empty-state">本月暂无储值卡减免消费</div>`;
  } else {
    pWrap.innerHTML = pList
      .map((item) => {
        const pct = ((item.total_cents / pTotal) * 100).toFixed(1);
        return `
          <div class="cat-bar-row">
            <div class="cat-bar-top">
              <span>${esc(item.icon)} ${esc(item.name)} <span class="muted small">(${item.count}次)</span></span>
              <strong class="num" style="color:var(--prepaid);">${fmtMoney(item.total_cents)} (${pct}%)</strong>
            </div>
            <div class="cat-bar-track"><div class="cat-bar-fill" style="width:${pct}%;background:var(--prepaid);"></div></div>
          </div>
        `;
      })
      .join("");
  }

  // 12-Month Trend
  $("#stats-year-label").textContent = `${st.year} 年（红支出 / 绿收入）`;
  const yMap = new Map((st.yearly_series || []).map((r) => [r.month, r]));
  const all12 = Array.from({ length: 12 }, (_, i) => {
    const m = `${st.year}-${String(i + 1).padStart(2, "0")}`;
    return yMap.get(m) || { month: m, expense_cents: 0, income_cents: 0 };
  });
  const maxVal = Math.max(1, ...all12.flatMap((r) => [r.expense_cents, r.income_cents]));
  $("#stats-year-chart").innerHTML = all12
    .map((r) => {
      const eh = Math.round((r.expense_cents / maxVal) * 100);
      const ih = Math.round((r.income_cents / maxVal) * 100);
      return `
        <div class="year-col" title="${esc(r.month)}: 支出 ${fmtMoney(r.expense_cents)} / 收入 ${fmtMoney(r.income_cents)}">
          <div class="year-bars">
            <div class="year-bar-exp" style="height:${eh}%;"></div>
            <div class="year-bar-inc" style="height:${ih}%;"></div>
          </div>
          <span class="year-label">${Number(r.month.slice(5))}月</span>
        </div>
      `;
    })
    .join("");

  // Accounts List
  $("#stats-accounts-list").innerHTML = (st.assets.accounts || [])
    .map(
      (a) => `
      <div class="list-row">
        <div><strong>${esc(a.icon)} ${esc(a.name)}</strong> <span class="muted small">${esc(ACCOUNT_TYPE_LABELS[a.type] || a.type)}</span></div>
        <div style="display:flex;align-items:center;gap:10px;">
          <strong class="num">${fmtMoney(a.balance_cents)}</strong>
          <button class="btn btn-ghost btn-xs" data-edit-acc="${esc(a.id)}">期初调整</button>
        </div>
      </div>`
    )
    .join("");

  $$("[data-edit-acc]", $("#stats-accounts-list")).forEach((b) =>
    b.addEventListener("click", () => {
      const acc = st.assets.accounts.find((x) => x.id === b.dataset.editAcc);
      if (acc) openAccountModal(acc);
    })
  );
}

// ---------------- Render: Settings & Backups ----------------

function renderSettingsView(allAccounts) {
  const bWrap = $("#backups-list");
  if (!state.backups.length) {
    bWrap.innerHTML = `<div class="empty-state">暂无 R2 备份记录。点击右上角「立即备份到 R2」测试一次快照，之后每天北京时间 04:00 将自动执行。</div>`;
  } else {
    bWrap.innerHTML = state.backups
      .map(
        (b) => `
        <div class="list-row">
          <div>
            <div>
              <strong>${esc(b.r2_key.split("/").pop())}</strong>
              <span class="badge ${b.trigger_type === "cron" ? "badge-prepaid" : "badge-muted"}">${b.trigger_type === "cron" ? "定时自动" : "手动备份"}</span>
            </div>
            <div class="muted small">${esc(new Date(b.created_at).toLocaleString("zh-CN"))} · ${fmtBytes(b.size_bytes)} · 流水 ${b.counts?.transactions ?? 0} 条 · 分期 ${b.counts?.installments ?? 0} 笔</div>
          </div>
          <a class="btn btn-secondary btn-xs" href="/ledger/api/backups/${encodeURIComponent(b.id)}/download" download>下载 JSON</a>
        </div>`
      )
      .join("");
  }

  $("#settings-accounts-list").innerHTML = allAccounts
    .map(
      (a) => `
      <div class="list-row">
        <div>${esc(a.icon)} <strong>${esc(a.name)}</strong> ${a.archived ? '<span class="badge badge-muted">已停用</span>' : ""} <span class="muted small">当前 ${fmtMoney(a.balance_cents)}</span></div>
        <button class="btn btn-ghost btn-xs" data-settings-acc="${esc(a.id)}">编辑</button>
      </div>`
    )
    .join("");

  $$("[data-settings-acc]").forEach((b) =>
    b.addEventListener("click", () => {
      const acc = allAccounts.find((x) => x.id === b.dataset.settingsAcc);
      if (acc) openAccountModal(acc);
    })
  );

  $("#settings-categories-list").innerHTML = state.categories
    .map(
      (c) =>
        `<span class="cat-chip">${esc(c.icon)} ${esc(c.name)} <em class="muted small">${c.kind === "income" ? "收入" : "支出"}</em></span>`
    )
    .join("");
}

// ---------------- Modals: Transaction (Manual & AI Confirm) ----------------

function openTxModal(existingOrDraft = null, opts = {}) {
  const isEdit = Boolean(existingOrDraft?.id);
  const initType = existingOrDraft?.tx_type || "expense";
  const initAmount =
    existingOrDraft?.tx_type === "prepaid_spend"
      ? ((existingOrDraft.prepaid_deduct_cents ?? Math.round((existingOrDraft.amount || 0) * 100)) / 100) || ""
      : existingOrDraft?.amount_cents !== undefined
        ? (existingOrDraft.amount_cents / 100).toFixed(2)
        : existingOrDraft?.amount || "";
  const initBonus =
    existingOrDraft?.bonus_cents !== undefined
      ? existingOrDraft.bonus_cents > 0
        ? (existingOrDraft.bonus_cents / 100).toFixed(2)
        : ""
      : existingOrDraft?.bonus || "";

  const modalTitle = isEdit
    ? "编辑流水"
    : opts.fromAi
      ? "确认 AI 记账"
      : "记一笔";

  openModal(
    modalTitle,
    `
    <form id="tx-form" class="form-stack">
      ${opts.fromAi ? `<section class="ai-review ${existingOrDraft?.warnings?.length || opts.warning || existingOrDraft?.confidence === "low" ? "is-warning" : ""}">
        <strong>${existingOrDraft?.confidence === "low" ? "请重点核对以下内容" : "核对并确认后才会记账"}</strong>
        <p>AI 生成的草稿可修改，不会自动保存。</p>
        ${opts.warning ? `<p>${esc(opts.warning)}</p>` : ""}
        ${existingOrDraft?.warnings?.length ? `<ul>${existingOrDraft.warnings.map(w => `<li>${esc(w)}</li>`).join("")}</ul>` : ""}
      </section>` : ""}
      ${
        !isEdit
          ? `<div class="seg-tabs" id="tx-type-tabs">
              <button type="button" class="seg-tab ${initType === "expense" ? "active" : ""}" data-type="expense">支出</button>
              <button type="button" class="seg-tab ${initType === "income" ? "active" : ""}" data-type="income">收入</button>
              <button type="button" class="seg-tab ${initType === "prepaid_spend" ? "active" : ""}" data-type="prepaid_spend">储值卡减免</button>
              <button type="button" class="seg-tab ${initType === "prepaid_topup" ? "active" : ""}" data-type="prepaid_topup">储值卡充值</button>
              <button type="button" class="seg-tab ${initType === "transfer" ? "active" : ""}" data-type="transfer">转账</button>
            </div>`
          : `<div class="badge badge-muted" style="align-self:flex-start;">类型不可切换：${esc(initType)}</div>`
      }
      <input type="hidden" name="tx_type" value="${esc(initType)}" />
      <input type="hidden" name="ai_raw" value="${esc(existingOrDraft?.ai_raw || opts.aiRaw || "")}" />

      <div class="form-grid-2 ledger-primary-fields">
        <div class="field ledger-amount-field">
          <label id="lbl-amount">金额（元）</label>
          <input class="input" type="number" inputmode="decimal" step="0.01" min="0" name="amount" required value="${esc(initAmount)}" placeholder="0.00" />
        </div>
        <div class="field" id="wrap-bonus" hidden>
          <label>充值赠金（元，可选）</label>
          <input class="input" type="number" step="0.01" min="0" name="bonus" value="${esc(initBonus)}" placeholder="例如充500送100填100" />
        </div>
        <div class="field" id="wrap-title">
          <label>标题 / 商户 / 商品</label>
          <input class="input" type="text" name="title" value="${esc(existingOrDraft?.title || "")}" placeholder="例如：晚餐拉面" />
        </div>
      </div>

      <div class="form-grid-2">
        <div class="field" id="wrap-category">
          <label>分类</label>
          <select class="select" name="category_id" id="tx-category-select"></select>
        </div>
        <div class="field" id="wrap-account">
          <label id="lbl-account">支付账户</label>
          <select class="select" name="account_id">
            <option value="">不指定账户</option>
            ${state.accounts
              .map(
                (a) =>
                  `<option value="${esc(a.id)}" ${existingOrDraft?.account_id === a.id ? "selected" : ""}>${esc(a.icon)} ${esc(a.name)}</option>`
              )
              .join("")}
          </select>
        </div>
        <div class="field" id="wrap-to-account" hidden>
          <label>转入账户</label>
          <select class="select" name="to_account_id">
            <option value="">选择转入账户</option>
            ${state.accounts
              .map(
                (a) =>
                  `<option value="${esc(a.id)}" ${existingOrDraft?.to_account_id === a.id ? "selected" : ""}>${esc(a.icon)} ${esc(a.name)}</option>`
              )
              .join("")}
          </select>
        </div>
        <div class="field" id="wrap-prepaid-card" hidden>
          <label>关联储值卡</label>
          <select class="select" name="prepaid_card_id">
            <option value="">选择储值卡</option>
            ${state.prepaidCards
              .filter((c) => !c.archived || c.id === existingOrDraft?.prepaid_card_id)
              .map(
                (c) =>
                  `<option value="${esc(c.id)}" ${existingOrDraft?.prepaid_card_id === c.id ? "selected" : ""}>🎫 ${esc(c.name)} (余 ${fmtMoney(c.balance_cents)})</option>`
              )
              .join("")}
          </select>
        </div>
      </div>

      <div class="form-grid-2">
        <div class="field">
          <label>日期</label>
          <input class="input" type="date" name="occurred_at" required value="${esc(existingOrDraft?.occurred_at || state.today)}" />
        </div>
        <div class="field">
          <label>时间（可选）</label>
          <input class="input" type="time" name="occurred_time" value="${esc(opts.fromAi ? (existingOrDraft?.occurred_time || "") : (existingOrDraft?.occurred_time || state.currentTime))}" />
        </div>
      </div>

      <div class="field">
        <label>备注</label>
        <input class="input" type="text" name="note" value="${esc(existingOrDraft?.note || "")}" placeholder="可选补充说明" />
      </div>

      <div class="field">
        <label>图片附件（账单 / 商品 / 实体卡，原图直传 图床）</label>
        <div id="tx-uploader"></div>
      </div>

      <div class="modal-footer">
        ${isEdit ? `<button type="button" class="btn btn-danger btn-sm" id="btn-del-tx">删除流水</button>` : `<span></span>`}
        <div class="btn-group">
          <button type="button" class="btn btn-secondary btn-sm" id="btn-cancel-modal">取消</button>
          <button type="submit" class="btn btn-primary btn-sm">${isEdit ? "保存修改" : "确认记账"}</button>
        </div>
      </div>
    </form>
  `
  );

  const form = $("#tx-form");
  const uploader = mountUploader(
    $("#tx-uploader"),
    existingOrDraft?.attachments || (opts.attachment ? [opts.attachment] : []),
    "bill"
  );

  function syncTypeFields(type) {
    form.tx_type.value = type;
    const isInc = type === "income";
    const isTr = type === "transfer";
    const isSpend = type === "prepaid_spend";
    const isTopup = type === "prepaid_topup";

    $("#lbl-amount").textContent = isSpend
      ? "储值卡减免金额（元，不计当月支出）"
      : isTopup
        ? "实付充值金额（元，计入当月支出）"
        : "金额（元）";
    $("#wrap-bonus").hidden = !isTopup;
    $("#wrap-category").hidden = isTr;
    $("#wrap-account").hidden = isSpend;
    $("#lbl-account").textContent = isTr ? "转出账户" : isInc ? "收款账户" : "支付账户";
    $("#wrap-to-account").hidden = !isTr;
    $("#wrap-prepaid-card").hidden = !(isSpend || isTopup);
    form.to_account_id.required = isTr;
    form.account_id.required = isTr;
    form.prepaid_card_id.required = isSpend || isTopup;
    form.amount.min = isTopup ? "0" : "0.01";

    const catSel = $("#tx-category-select");
    const wantKind = isInc ? "income" : "expense";
    const list = state.categories.filter((c) => c.kind === wantKind);
    const prev = catSel.value || existingOrDraft?.category_id || (isTopup ? "cat_prepaid_topup" : "");
    catSel.innerHTML = (opts.fromAi ? '<option value="">请选择分类</option>' : '') + list
      .map((c) => `<option value="${esc(c.id)}">${esc(c.icon)} ${esc(c.name)}</option>`)
      .join("");
    if (prev && list.some((c) => c.id === prev)) catSel.value = prev;
  }

  syncTypeFields(initType);

  $$("#tx-type-tabs .seg-tab").forEach((btn) => {
    btn.addEventListener("click", () => {
      $$("#tx-type-tabs .seg-tab").forEach((b) => b.classList.remove("active"));
      btn.classList.add("active");
      syncTypeFields(btn.dataset.type);
    });
  });

  $("#btn-cancel-modal").addEventListener("click", closeModal);

  if (isEdit) {
    $("#btn-del-tx").addEventListener("click", async () => {
      if (!confirm("确定删除这笔流水？关联的储值卡余额或分期状态将自动回退。")) return;
      try {
        await api(`/ledger/api/transactions/${encodeURIComponent(existingOrDraft.id)}`, { method: "DELETE" });
        closeModal();
        toast("流水已删除", "success");
        await refreshActiveTab();
      } catch (err) {
        toast(err.message, "error");
      }
    });
  }

  form.addEventListener("submit", async (e) => {
    e.preventDefault();
    const type = form.tx_type.value;
    const payload = {
      tx_type: type,
      amount: form.amount.value,
      bonus: form.bonus?.value || 0,
      title: form.title.value.trim(),
      category_id: form.category_id.value || null,
      account_id: form.account_id.value || null,
      to_account_id: form.to_account_id.value || null,
      prepaid_card_id: form.prepaid_card_id.value || null,
      occurred_at: form.occurred_at.value,
      occurred_time: form.occurred_time.value,
      note: form.note.value.trim(),
      ai_raw: form.ai_raw.value || null,
      attachments: uploader.getAttachments(),
    };
    if (type === "prepaid_spend") {
      payload.prepaid_deduct = form.amount.value;
    }

    if (type === "transfer" && payload.account_id === payload.to_account_id) {
      toast("转出与转入账户不能相同", "error"); return;
    }
    const saveButton = form.querySelector('button[type="submit"]');
    if (saveButton.disabled) return;
    saveButton.disabled = true;
    const saveLabel = saveButton.textContent;
    saveButton.textContent = "正在保存…";
    try {
      if (isEdit) {
        await api(`/ledger/api/transactions/${encodeURIComponent(existingOrDraft.id)}`, { method: "PATCH", body: payload });
        toast("流水已更新", "success");
      } else {
        await api("/ledger/api/transactions", { method: "POST", body: payload });
        toast("已记账", "success");
      }
      opts.onSaved?.();
      closeModal();
      const txMonth = (payload.occurred_at || "").slice(0, 7);
      if (txMonth && txMonth !== state.month && state.tab === "ledger") {
        state.month = txMonth;
        $("#month-input").value = txMonth;
      }
      await refreshActiveTab();
    } catch (err) {
      toast(err.message, "error");
    } finally { saveButton.disabled = false; saveButton.textContent = saveLabel; }
  });
}

// ---------------- Modals: Prepaid Cards ----------------

function openCardModal(existing = null) {
  const isEdit = Boolean(existing?.id);
  openModal(
    isEdit ? `编辑储值卡 · ${existing.name}` : "新增储值卡",
    `
    <form id="card-form" class="form-stack">
      <div class="form-grid-2">
        <div class="field">
          <label>储值卡名称 *</label>
          <input class="input" name="name" required value="${esc(existing?.name || "")}" placeholder="例如：理发店储值卡、瑞幸咖啡卡" />
        </div>
        <div class="field">
          <label>商户 / 品牌</label>
          <input class="input" name="merchant" value="${esc(existing?.merchant || "")}" placeholder="例如：星巴克 / 永辉超市" />
        </div>
      </div>

      <div class="form-grid-2">
        <div class="field">
          <label>卡号 / 手机号尾号（可选）</label>
          <input class="input" name="card_number" value="${esc(existing?.card_number || "")}" placeholder="方便查卡" />
        </div>
        <div class="field">
          <label>卡片主题色</label>
          <input class="input" type="color" name="color" value="${esc(existing?.color || "#0f766e")}" style="height:40px;padding:4px;" />
        </div>
      </div>

      ${
        !isEdit
          ? `
        <div class="form-grid-2">
          <div class="field">
            <label>办卡首次实付充值（元，计入当月支出）</label>
            <input class="input" type="number" step="0.01" min="0" name="initial_paid" placeholder="0.00（新办卡填此处）" />
          </div>
          <div class="field">
            <label>首次充值赠金（元）</label>
            <input class="input" type="number" step="0.01" min="0" name="initial_bonus" placeholder="例如充500送100填100" />
          </div>
        </div>
        <div class="form-grid-2">
          <div class="field">
            <label>扣款账户（有首次充值时）</label>
            <select class="select" name="account_id">
              <option value="">不指定</option>
              ${state.accounts.map((a) => `<option value="${esc(a.id)}">${esc(a.icon)} ${esc(a.name)}</option>`).join("")}
            </select>
          </div>
          <div class="field">
            <label>旧卡已有余额（元，不计当月支出）</label>
            <input class="input" type="number" step="0.01" min="0" name="opening_balance" placeholder="补录旧卡余额时填此处" />
          </div>
        </div>`
          : `
        <div class="form-grid-2">
          <div class="field">
            <label>旧卡期初余额（元）</label>
            <input class="input" type="number" step="0.01" min="0" name="opening_balance" value="${((existing.opening_balance_cents || 0) / 100).toFixed(2)}" />
          </div>
          <div class="field">
            <label>状态</label>
            <select class="select" name="archived">
              <option value="0" ${!existing.archived ? "selected" : ""}>活跃使用中</option>
              <option value="1" ${existing.archived ? "selected" : ""}>已用完归档</option>
            </select>
          </div>
        </div>`
      }

      <div class="field">
        <label>备注</label>
        <input class="input" name="note" value="${esc(existing?.note || "")}" placeholder="有效期、门店地址等" />
      </div>

      <div class="field">
        <label>实体卡图片 / 二维码截图（原图直传 图床）</label>
        <div id="card-uploader"></div>
      </div>

      <div class="modal-footer">
        ${isEdit ? `<button type="button" class="btn btn-danger btn-sm" id="btn-del-card">删除/归档</button>` : `<span></span>`}
        <div class="btn-group">
          <button type="button" class="btn btn-secondary btn-sm" id="btn-cancel-card">取消</button>
          <button type="submit" class="btn btn-primary btn-sm">${isEdit ? "保存" : "创建储值卡"}</button>
        </div>
      </div>
    </form>
  `
  );

  const form = $("#card-form");
  const uploader = mountUploader($("#card-uploader"), existing?.attachments || [], "card");
  $("#btn-cancel-card").addEventListener("click", closeModal);

  if (isEdit) {
    $("#btn-del-card").addEventListener("click", async () => {
      if (!confirm(`确定删除或归档储值卡「${existing.name}」？（有流水的卡片将自动归档保留记录）`)) return;
      try {
        await api(`/ledger/api/prepaid-cards/${encodeURIComponent(existing.id)}`, { method: "DELETE" });
        closeModal();
        toast("操作成功", "success");
        await refreshActiveTab();
      } catch (err) {
        toast(err.message, "error");
      }
    });
  }

  form.addEventListener("submit", async (e) => {
    e.preventDefault();
    const payload = {
      name: form.name.value.trim(),
      merchant: form.merchant.value.trim(),
      card_number: form.card_number.value.trim(),
      color: form.color.value,
      note: form.note.value.trim(),
      opening_balance: form.opening_balance?.value || 0,
      attachments: uploader.getAttachments(),
    };
    if (!isEdit) {
      payload.initial_paid = form.initial_paid.value || 0;
      payload.initial_bonus = form.initial_bonus.value || 0;
      payload.account_id = form.account_id.value || null;
    } else {
      payload.archived = form.archived.value === "1";
    }
    try {
      if (isEdit) {
        await api(`/ledger/api/prepaid-cards/${encodeURIComponent(existing.id)}`, { method: "PATCH", body: payload });
        toast("储值卡已更新", "success");
      } else {
        await api("/ledger/api/prepaid-cards", { method: "POST", body: payload });
        toast("储值卡已创建", "success");
      }
      closeModal();
      await refreshActiveTab();
    } catch (err) {
      toast(err.message, "error");
    }
  });
}

function openCardTopupModal(card) {
  openModal(
    `储值卡充值 · ${card.name}`,
    `
    <form id="topup-form" class="form-stack">
      <div class="preview-calc">口径提示：实付充值金额将计入当月支出；卡内余额增加（实付 + 赠金）。</div>
      <div class="form-grid-2">
        <div class="field">
          <label>实付金额（元，计入当月支出）*</label>
          <input class="input" type="number" step="0.01" min="0" name="amount" required placeholder="例如 500" />
        </div>
        <div class="field">
          <label>赠金（元，可选）</label>
          <input class="input" type="number" step="0.01" min="0" name="bonus" placeholder="例如 100" />
        </div>
      </div>
      <div class="form-grid-2">
        <div class="field">
          <label>扣款账户</label>
          <select class="select" name="account_id">
            <option value="">不指定</option>
            ${state.accounts.map((a) => `<option value="${esc(a.id)}">${esc(a.icon)} ${esc(a.name)}</option>`).join("")}
          </select>
        </div>
        <div class="field">
          <label>充值日期</label>
          <input class="input" type="date" name="occurred_at" value="${esc(state.today)}" required />
        </div>
      </div>
      <div class="field">
        <label>备注</label>
        <input class="input" name="note" placeholder="可选" />
      </div>
      <div class="field">
        <label>充值凭证 / 账单图片（可选）</label>
        <div id="topup-uploader"></div>
      </div>
      <div class="modal-footer">
        <span></span>
        <div class="btn-group">
          <button type="button" class="btn btn-secondary btn-sm" id="btn-cancel-topup">取消</button>
          <button type="submit" class="btn btn-primary btn-sm">确认充值</button>
        </div>
      </div>
    </form>
  `
  );
  const uploader = mountUploader($("#topup-uploader"), [], "bill");
  $("#btn-cancel-topup").addEventListener("click", closeModal);
  $("#topup-form").addEventListener("submit", async (e) => {
    e.preventDefault();
    const f = e.target;
    try {
      await api(`/ledger/api/prepaid-cards/${encodeURIComponent(card.id)}/topup`, {
        method: "POST",
        body: {
          amount: f.amount.value,
          bonus: f.bonus.value || 0,
          account_id: f.account_id.value || null,
          occurred_at: f.occurred_at.value,
          note: f.note.value.trim(),
          attachments: uploader.getAttachments(),
        },
      });
      closeModal();
      toast("充值成功，实付金额已计入当月支出", "success");
      await refreshActiveTab();
    } catch (err) {
      toast(err.message, "error");
    }
  });
}

function openCardSpendModal(card) {
  const expCats = state.categories.filter((c) => c.kind === "expense" && !c.is_system);
  openModal(
    `储值卡消费 · ${card.name}（余 ${fmtMoney(card.balance_cents)}）`,
    `
    <form id="spend-form" class="form-stack">
      <div class="preview-calc">口径提示：本次消费将扣减卡内余额，并在流水中显示为「储值卡减免」，不重复计入当月支出。</div>
      <div class="form-grid-2">
        <div class="field">
          <label>本次扣卡减免金额（元）*</label>
          <input class="input" type="number" step="0.01" min="0.01" name="amount" required placeholder="0.00" />
        </div>
        <div class="field">
          <label>消费内容</label>
          <input class="input" name="title" value="${esc(card.name)} 消费" placeholder="例如：剪发、拿铁" />
        </div>
      </div>
      <div class="form-grid-2">
        <div class="field">
          <label>消费分类</label>
          <select class="select" name="category_id">
            ${expCats.map((c) => `<option value="${esc(c.id)}">${esc(c.icon)} ${esc(c.name)}</option>`).join("")}
          </select>
        </div>
        <div class="field">
          <label>日期</label>
          <input class="input" type="date" name="occurred_at" value="${esc(state.today)}" required />
        </div>
      </div>
      <div class="field">
        <label>备注</label>
        <input class="input" name="note" placeholder="可选" />
      </div>
      <div class="field">
        <label>小票 / 商品图片（可选）</label>
        <div id="spend-uploader"></div>
      </div>
      <div class="modal-footer">
        <span></span>
        <div class="btn-group">
          <button type="button" class="btn btn-secondary btn-sm" id="btn-cancel-spend">取消</button>
          <button type="submit" class="btn btn-primary btn-sm">确认储值卡减免</button>
        </div>
      </div>
    </form>
  `
  );
  const uploader = mountUploader($("#spend-uploader"), [], "bill");
  $("#btn-cancel-spend").addEventListener("click", closeModal);
  $("#spend-form").addEventListener("submit", async (e) => {
    e.preventDefault();
    const f = e.target;
    try {
      await api(`/ledger/api/prepaid-cards/${encodeURIComponent(card.id)}/spend`, {
        method: "POST",
        body: {
          amount: f.amount.value,
          title: f.title.value.trim(),
          category_id: f.category_id.value,
          occurred_at: f.occurred_at.value,
          note: f.note.value.trim(),
          attachments: uploader.getAttachments(),
        },
      });
      closeModal();
      toast("已记录储值卡减免消费", "success");
      await refreshActiveTab();
    } catch (err) {
      toast(err.message, "error");
    }
  });
}

// ---------------- Modals: Installments (Debt) ----------------

function openInstallmentModal(existing = null) {
  const isEdit = Boolean(existing?.id);
  const expCats = state.categories.filter((c) => c.kind === "expense");
  openModal(
    isEdit ? `编辑分期 · ${existing.title}` : "新增分期账单",
    `
    <form id="inst-form" class="form-stack">
      <div class="form-grid-2">
        <div class="field">
          <label>商品 / 分期项目名称 *</label>
          <input class="input" name="title" required value="${esc(existing?.title || "")}" placeholder="例如：iPhone 17 Pro 12期免息" />
        </div>
        <div class="field">
          <label>商户 / 平台</label>
          <input class="input" name="merchant" value="${esc(existing?.merchant || "")}" placeholder="例如：Apple 官网 / 京东白条 / 招行" />
        </div>
      </div>

      ${
        !isEdit
          ? `
        <div class="form-grid-2">
          <div class="field">
            <label>商品总本金（元）*</label>
            <input class="input" type="number" step="0.01" min="0.01" name="principal" required placeholder="例如 6000" />
          </div>
          <div class="field">
            <label>总手续费 / 利息（元，免息填 0）</label>
            <input class="input" type="number" step="0.01" min="0" name="fee_total" value="0" />
          </div>
        </div>
        <div class="form-grid-2">
          <div class="field">
            <label>分期期数（2 - 120 期）*</label>
            <input class="input" type="number" min="2" max="120" name="total_periods" required value="12" />
          </div>
          <div class="field">
            <label>已还期数（补录进行中分期时填）</label>
            <input class="input" type="number" min="0" max="119" name="already_paid_periods" value="0" />
          </div>
        </div>
        <div class="form-grid-2">
          <div class="field">
            <label>首期还款月份 *</label>
            <input class="input" type="month" name="start_month" required value="${esc(state.month)}" />
          </div>
          <div class="field">
            <label>每月还款日（1 - 28 日）</label>
            <input class="input" type="number" min="1" max="28" name="due_day" value="10" />
          </div>
        </div>
        <div class="preview-calc" id="inst-preview">输入总本金与期数后自动预览每期金额</div>`
          : ""
      }

      <div class="form-grid-2">
        <div class="field">
          <label>归属分类</label>
          <select class="select" name="category_id">
            ${expCats
              .map(
                (c) =>
                  `<option value="${esc(c.id)}" ${(existing?.category_id || "cat_installment") === c.id ? "selected" : ""}>${esc(c.icon)} ${esc(c.name)}</option>`
              )
              .join("")}
          </select>
        </div>
        <div class="field">
          <label>默认还款账户</label>
          <select class="select" name="account_id">
            <option value="">不指定</option>
            ${state.accounts
              .map(
                (a) =>
                  `<option value="${esc(a.id)}" ${existing?.account_id === a.id ? "selected" : ""}>${esc(a.icon)} ${esc(a.name)}</option>`
              )
              .join("")}
          </select>
        </div>
      </div>

      <div class="field">
        <label>备注</label>
        <input class="input" name="note" value="${esc(existing?.note || "")}" placeholder="可选" />
      </div>

      <div class="field">
        <label>商品图片 / 订单截图（原图直传 图床）</label>
        <div id="inst-uploader"></div>
      </div>

      <div class="modal-footer">
        <span></span>
        <div class="btn-group">
          <button type="button" class="btn btn-secondary btn-sm" id="btn-cancel-inst">取消</button>
          <button type="submit" class="btn btn-primary btn-sm">${isEdit ? "保存修改" : "创建分期计划"}</button>
        </div>
      </div>
    </form>
  `
  );

  const form = $("#inst-form");
  const uploader = mountUploader($("#inst-uploader"), existing?.attachments || [], "product");
  $("#btn-cancel-inst").addEventListener("click", closeModal);

  if (!isEdit) {
    const updatePreview = () => {
      const p = Number(form.principal.value) || 0;
      const f = Number(form.fee_total.value) || 0;
      const n = Math.max(2, Number(form.total_periods.value) || 12);
      const paid = Math.max(0, Math.min(n - 1, Number(form.already_paid_periods.value) || 0));
      if (p <= 0) {
        $("#inst-preview").textContent = "输入总本金与期数后自动预览每期金额";
        return;
      }
      const per = (p + f) / n;
      const rem = per * (n - paid);
      const endM = addMonths(form.start_month.value || state.month, n - 1);
      $("#inst-preview").textContent = `每期约 ¥${per.toFixed(2)} · 共 ${n} 期（至 ${endM}）· 当前待还约 ¥${rem.toFixed(2)}`;
    };
    ["principal", "fee_total", "total_periods", "already_paid_periods", "start_month"].forEach((name) =>
      form[name].addEventListener("input", updatePreview)
    );
  }

  form.addEventListener("submit", async (e) => {
    e.preventDefault();
    const payload = {
      title: form.title.value.trim(),
      merchant: form.merchant.value.trim(),
      category_id: form.category_id.value || null,
      account_id: form.account_id.value || null,
      note: form.note.value.trim(),
      attachments: uploader.getAttachments(),
    };
    if (!isEdit) {
      payload.principal = form.principal.value;
      payload.fee_total = form.fee_total.value || 0;
      payload.total_periods = Number(form.total_periods.value);
      payload.already_paid_periods = Number(form.already_paid_periods.value || 0);
      payload.start_month = form.start_month.value;
      payload.due_day = Number(form.due_day.value || 10);
    }
    try {
      if (isEdit) {
        await api(`/ledger/api/installments/${encodeURIComponent(existing.id)}`, { method: "PATCH", body: payload });
        toast("分期信息已更新", "success");
      } else {
        await api("/ledger/api/installments", { method: "POST", body: payload });
        toast("分期计划已生成", "success");
      }
      closeModal();
      await refreshActiveTab();
    } catch (err) {
      toast(err.message, "error");
    }
  });
}

// ---------------- Modals: Accounts & Categories ----------------

function openAccountModal(existing = null) {
  const isEdit = Boolean(existing?.id);
  openModal(
    isEdit ? `编辑账户 · ${existing.name}` : "新增资金账户",
    `
    <form id="acc-form" class="form-stack">
      <div class="form-grid-2">
        <div class="field">
          <label>账户名称 *</label>
          <input class="input" name="name" required value="${esc(existing?.name || "")}" placeholder="例如：招商银行储蓄卡" />
        </div>
        <div class="field">
          <label>图标 Emoji</label>
          <input class="input" name="icon" value="${esc(existing?.icon || "💳")}" />
        </div>
      </div>
      <div class="form-grid-2">
        <div class="field">
          <label>账户类型</label>
          <select class="select" name="type" ${isEdit ? "disabled" : ""}>
            ${Object.entries(ACCOUNT_TYPE_LABELS)
              .map(([k, v]) => `<option value="${k}" ${existing?.type === k ? "selected" : ""}>${v}</option>`)
              .join("")}
          </select>
        </div>
        <div class="field">
          <label>期初余额（元）</label>
          <input class="input" type="number" step="0.01" name="initial_balance" value="${((existing?.initial_balance_cents || 0) / 100).toFixed(2)}" />
        </div>
      </div>
      ${
        isEdit
          ? `<div class="field">
              <label>状态</label>
              <select class="select" name="archived">
                <option value="0" ${!existing.archived ? "selected" : ""}>启用</option>
                <option value="1" ${existing.archived ? "selected" : ""}>停用隐藏</option>
              </select>
            </div>`
          : ""
      }
      <div class="modal-footer">
        <span></span>
        <div class="btn-group">
          <button type="button" class="btn btn-secondary btn-sm" id="btn-cancel-acc">取消</button>
          <button type="submit" class="btn btn-primary btn-sm">保存</button>
        </div>
      </div>
    </form>
  `
  );
  $("#btn-cancel-acc").addEventListener("click", closeModal);
  $("#acc-form").addEventListener("submit", async (e) => {
    e.preventDefault();
    const f = e.target;
    const payload = {
      name: f.name.value.trim(),
      icon: f.icon.value.trim() || "💳",
      type: f.type.value,
      initial_balance: f.initial_balance.value || 0,
    };
    if (isEdit) payload.archived = f.archived.value === "1";
    try {
      if (isEdit) await api(`/ledger/api/accounts/${encodeURIComponent(existing.id)}`, { method: "PATCH", body: payload });
      else await api("/ledger/api/accounts", { method: "POST", body: payload });
      closeModal();
      toast("账户已保存", "success");
      await refreshActiveTab();
    } catch (err) {
      toast(err.message, "error");
    }
  });
}

function openCategoryModal() {
  openModal(
    "新增分类",
    `
    <form id="cat-form" class="form-stack">
      <div class="form-grid-2">
        <div class="field">
          <label>分类名称 *</label>
          <input class="input" name="name" required placeholder="例如：宠物、运动健身" />
        </div>
        <div class="field">
          <label>类型</label>
          <select class="select" name="kind">
            <option value="expense">支出分类</option>
            <option value="income">收入分类</option>
          </select>
        </div>
      </div>
      <div class="form-grid-2">
        <div class="field">
          <label>图标 Emoji</label>
          <input class="input" name="icon" value="🏷️" />
        </div>
        <div class="field">
          <label>颜色</label>
          <input class="input" type="color" name="color" value="#0f766e" style="height:40px;padding:4px;" />
        </div>
      </div>
      <div class="modal-footer">
        <span></span>
        <div class="btn-group">
          <button type="button" class="btn btn-secondary btn-sm" id="btn-cancel-cat">取消</button>
          <button type="submit" class="btn btn-primary btn-sm">新增分类</button>
        </div>
      </div>
    </form>
  `
  );
  $("#btn-cancel-cat").addEventListener("click", closeModal);
  $("#cat-form").addEventListener("submit", async (e) => {
    e.preventDefault();
    const f = e.target;
    try {
      await api("/ledger/api/categories", {
        method: "POST",
        body: { name: f.name.value.trim(), kind: f.kind.value, icon: f.icon.value.trim() || "🏷️", color: f.color.value },
      });
      closeModal();
      toast("分类已新增", "success");
      await refreshActiveTab();
    } catch (err) {
      toast(err.message, "error");
    }
  });
}

// ---------------- AI Actions (Text & Bill Screenshot OCR) ----------------

function syncAiEntry() {
  const input = $("#ai-text-input");
  $("#ai-char-count").textContent = `${input.value.length}/500`;
  $("#ai-char-count").hidden = !input.value.length;
  $("#btn-ai-parse").disabled = state.aiBusy;
  $("#btn-ai-image").disabled = state.aiBusy;
  $("#ai-image-remove").disabled = state.aiBusy;
  input.readOnly = state.aiBusy;
  $("#ai-card").setAttribute("aria-busy", String(state.aiBusy));
  $("#ai-image-preview").hidden = !state.aiImage;
  if (state.aiImage) {
    $("#ai-image-name").textContent = state.aiImage.name || "账单截图";
    $("#ai-image-meta").textContent = `${fmtBytes(state.aiImage.size)} · 解析时保存原图`;
    $("#ai-image-thumb").src = state.aiImageUrl;
  } else {
    $("#ai-image-thumb").removeAttribute("src");
  }
}

function selectAiImage(file) {
  if (!file || state.aiBusy) return;
  if (!file.type.startsWith("image/") || file.size === 0 || file.size > 50 * 1024 * 1024) {
    toast("请选择有效的 50 MB 以内图片", "error");
    return;
  }
  if (state.aiImageUrl) URL.revokeObjectURL(state.aiImageUrl);
  state.aiImage = file;
  state.aiImageUrl = URL.createObjectURL(file);
  state.aiResult = null;
  $("#ai-status").textContent = "已选截图，点击 AI 解析开始识图";
  syncAiEntry();
}

function clearAiImage() {
  if (state.aiImageUrl) URL.revokeObjectURL(state.aiImageUrl);
  state.aiImageUrl = "";
  state.aiImage = null;
  state.aiResult = null;
  $("#ai-status").textContent = "";
  syncAiEntry();
}

async function handleAiParseText() {
  if (state.aiBusy || !$("#modal-backdrop").hidden) return;
  const input = $("#ai-text-input");
  const text = input.value.trim(), image = state.aiImage;
  if (!text && !image) {
    $("#ai-status").textContent = "请输入消费描述，或选择账单截图";
    input.focus(); return;
  }
  const statusEl = $("#ai-status");
  const button = $("#btn-ai-parse");
  state.aiBusy = true; syncAiEntry();
  button.textContent = image ? "识图中…" : "解析中…";
  statusEl.textContent = image ? "正在准备截图，原图将无损存入图床" : "正在提取金额、日期、类型与账户…";
  let imageProgress = null;
  try {
    let res;
    if (state.aiResult?.text === text && state.aiResult?.image === image) {
      res = state.aiResult.result;
    } else if (image) {
      const fd = new FormData();
      fd.append("file", image);
      fd.append("image_kind", "bill");
      if (text) fd.append("hint", text);
      const aiPreview = await buildAiPreviewBlob(image);
      if (aiPreview) fd.append("ai_image", aiPreview, "ai-preview.jpg");
      statusEl.textContent = "";
      imageProgress = mediaProgress($("#ai-upload-progress"), {processing:"正在识别账单…"});
      imageProgress.prepare(image,1);
      res = await uploadJson("/ledger/api/ai/parse-image", { method: "POST", body: fd }, imageProgress.update);
      imageProgress.finish(1,0,"截图已上传并解析");
    } else {
      res = await api("/ledger/api/ai/parse-text", { method: "POST", body: { text } });
    }
    state.aiResult = { text, image, result: res };
    statusEl.textContent = res.warning ? "识别不完整，可手动核对" : "解析完成，请核对草稿";
    // A user may navigate while AI runs; never open a modal over another module or active form.
    if (state.tab !== "ledger" || !$("#modal-backdrop").hidden) {
      statusEl.textContent = "草稿已生成，返回流水后可查看";
      return;
    }
    openTxModal(res.draft || { tx_type: "expense", title: text, amount: null, confidence: "low", warnings: ["未能识别金额，请手动填写"] }, {
      fromAi: true,
      warning: res.warning,
      modelUsed: res.model_used,
      aiRaw: res.ai_raw || text,
      attachment: res.attachment,
      onSaved: () => { input.value = ""; clearAiImage(); syncAiEntry(); }
    });
  } catch (err) {
    imageProgress?.finish(0,1,"识图请求失败，请重试");
    statusEl.textContent = `解析失败：${err.message}，可直接重试`;
    toast("解析失败，输入和截图已保留", "error");
  } finally {
    state.aiBusy = false;
    button.textContent = "AI 解析";
    syncAiEntry();
  }
}

// ---------------- Navigation & Event Binding ----------------

function switchTab(tab) {
  state.tab = tab;
  $$(".view").forEach((v) => v.classList.toggle("active", v.id === `view-${tab}`));
  $$(".nav-pill, .mnav-btn").forEach((b) => {
    const active = b.dataset.tab === tab;
    b.classList.toggle("active", active);
    b.setAttribute("aria-pressed", String(active));
  });
  const monthly = tab === "ledger" || tab === "stats";
  $(".ledger-period-actions").hidden = !monthly;
  $("#month-picker-wrap").hidden = !monthly;
  $("#btn-open-tx-modal").hidden = tab !== "ledger";

  if (tab === "ledger") loadLedger().catch((e) => toast(e.message, "error"));
  else if (tab === "cards") loadCards().catch((e) => toast(e.message, "error"));
  else if (tab === "debt") loadDebt().catch((e) => toast(e.message, "error"));
  else if (tab === "stats") loadStats().catch((e) => toast(e.message, "error"));
  else if (tab === "settings") loadSettings().catch((e) => toast(e.message, "error"));
}

function bindEvents() {
  $$(".nav-pill, .mnav-btn").forEach((btn) =>
    btn.addEventListener("click", () => switchTab(btn.dataset.tab))
  );
  $$("[data-jump-tab]").forEach((el) =>
    el.addEventListener("click", () => switchTab(el.dataset.jumpTab))
  );

  $("#btn-theme").addEventListener("click", toggleTheme);
  $("#btn-open-tx-modal").addEventListener("click", () => openTxModal());
  $("#btn-mobile-add").addEventListener("click", () => openTxModal());
  $("#btn-new-card").addEventListener("click", () => openCardModal());
  $("#btn-new-installment").addEventListener("click", () => openInstallmentModal());
  $("#btn-new-account").addEventListener("click", () => openAccountModal());
  $("#btn-settings-add-account").addEventListener("click", () => openAccountModal());
  $("#btn-settings-add-category").addEventListener("click", () => openCategoryModal());

  // Month controls
  $("#month-input").addEventListener("change", (e) => {
    if (e.target.value) {
      state.month = e.target.value;
      refreshActiveTab();
    }
  });
  $("#btn-prev-month").addEventListener("click", () => {
    state.month = addMonths(state.month, -1);
    $("#month-input").value = state.month;
    refreshActiveTab();
  });
  $("#btn-next-month").addEventListener("click", () => {
    state.month = addMonths(state.month, 1);
    $("#month-input").value = state.month;
    refreshActiveTab();
  });

  // AI quick entry: examples populate the input, and pasted images are only uploaded on explicit parse.
  $("#btn-ai-parse").addEventListener("click", handleAiParseText);
  $("#btn-ai-image").addEventListener("click", () => $("#ai-image-input").click());
  $("#ai-image-remove").addEventListener("click", clearAiImage);
  $("#ai-text-input").addEventListener("input", () => {
    state.aiResult = null; $("#ai-status").textContent = ""; syncAiEntry();
  });
  $("#ai-text-input").addEventListener("keydown", (e) => {
    if (e.key === "Enter" && (e.ctrlKey || e.metaKey) && !e.isComposing && e.keyCode !== 229) {
      e.preventDefault(); handleAiParseText();
    }
  });
  $("#ai-image-input").addEventListener("change", (e) => {
    const file = e.target.files?.[0]; e.target.value = "";
    if (file) selectAiImage(file);
  });
  document.addEventListener("paste", (e) => {
    if (!$("#modal-backdrop").hidden || state.tab !== "ledger" || state.aiBusy) return;
    const image = Array.from(e.clipboardData?.items || []).find(i => i.type.startsWith("image/"))?.getAsFile();
    if(image) { e.preventDefault(); selectAiImage(image); }
  });
  syncAiEntry();

  // Filters: search remains visible; secondary filters use one compact panel.
  $("#btn-toggle-filters").addEventListener("click", () => setLedgerFilterPanel($("#ledger-filter-panel").hidden));
  syncLedgerFilters();
  let searchTimer = null;
  $("#filter-search").addEventListener("input", (e) => {
    state.filters.q = e.target.value.trim();
    syncLedgerFilters();
    clearTimeout(searchTimer);
    searchTimer = setTimeout(() => loadLedger().catch(e => toast(e.message, "error")), 220);
  });
  $("#filter-type").addEventListener("change", (e) => {
    state.filters.tx_type = e.target.value;
    clearTimeout(searchTimer);
    loadLedger().catch(e => toast(e.message, "error"));
  });
  $("#filter-account").addEventListener("change", (e) => {
    state.filters.account_id = e.target.value;
    clearTimeout(searchTimer);
    loadLedger().catch(e => toast(e.message, "error"));
  });
  $("#filter-card").addEventListener("change", (e) => {
    state.filters.prepaid_card_id = e.target.value;
    clearTimeout(searchTimer);
    loadLedger().catch(e => toast(e.message, "error"));
  });
  $("#btn-clear-filters").addEventListener("click", () => {
    state.filters = { q: "", tx_type: "", account_id: "", prepaid_card_id: "" };
    $("#filter-search").value = "";
    $("#filter-type").value = "";
    $("#filter-account").value = "";
    $("#filter-card").value = "";
    clearTimeout(searchTimer);
    loadLedger().catch(e => toast(e.message, "error"));
  });

  // Manual backup trigger
  $("#btn-run-backup").addEventListener("click", async () => {
    const btn = $("#btn-run-backup");
    btn.disabled = true;
    btn.textContent = "备份中...";
    try {
      await api("/ledger/api/backups/run", { method: "POST" });
      toast("D1 全量快照已备份至私有 R2", "success");
      await loadSettings();
    } catch (err) {
      toast(err.message, "error");
    } finally {
      btn.disabled = false;
      btn.textContent = "立即备份到 R2";
    }
  });

  // Modal & Lightbox close
  $("#modal-close").addEventListener("click", closeModal);
  $("#modal-backdrop").addEventListener("click", (e) => {
    if (e.target.id === "modal-backdrop") closeModal();
  });
  $("#lightbox-close").addEventListener("click", closeLightbox);
  $("#lightbox").addEventListener("click", (e) => {
    if (e.target.id === "lightbox") closeLightbox();
  });
  document.addEventListener("keydown", (e) => {
    if (e.key === "Escape") {
      if (!$("#lightbox").hidden) closeLightbox();
      else if (!$("#modal-backdrop").hidden) closeModal();
    }
  });
}

// ---------------- Boot ----------------

async function boot() {
  initTheme();
  bindEvents();
  try {
    // Current month is resolved by the server, not the device timezone.
    // Fetch the list and account/summary data together; the list request
    // skips the duplicate monthly summary query during initial load.
    const [, initial] = await Promise.all([
      loadBootstrap(),
      api("/ledger/api/transactions?month=current&summary=0"),
    ]);
    if (state.tab === "ledger") {
      if (state.month === initial.month && !Object.values(state.filters).some(Boolean)) {
        state.transactions = initial.transactions || [];
        renderLedgerSummary();
        renderLedgerTimeline();
      } else {
        await loadLedger(); // e.g. a midnight rollover or an early filter change
      }
    }
  } catch (err) {
    toast(`初始化失败：${err.message}`, "error");
    $("#tx-timeline").innerHTML = `<div class="card empty-state">加载失败：${esc(err.message)}</div>`;
  }
}

boot();

}
// Direct-document fallback for a previously cached shell.
if(!globalThis.__irinSpa)mount({document:globalThis.document,window:globalThis,history:globalThis.history,location:globalThis.location,matchMedia:globalThis.matchMedia.bind(globalThis),setBodyOverflow:value=>{globalThis.document.body.style.overflow=value;}});
