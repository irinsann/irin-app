import {uploadJson, mediaProgress} from '/pics/upload-progress.js?v=1';

// Pair only unambiguous companions from the same selection.
export function livePairs(files) {
  const groups=new Map(), pairs=new Map();
  for(const file of files){
    const match=/^(.+)\.(jpe?g|heic|heif|mov|mp4)$/i.exec(file.name);
    if(!match)continue;
    const stem=match[1].normalize('NFC').toLowerCase();
    if(!groups.has(stem))groups.set(stem,{images:[],videos:[]});
    groups.get(stem)[/^(mov|mp4)$/i.test(match[2])?'videos':'images'].push(file);
  }
  for(const {images,videos} of groups.values()){
    if(images.length===1 && videos.length===1)pairs.set(images[0],videos[0]);
  }
  return pairs;
}

export function mount(ctx){
const {document,window,history,location,matchMedia}=ctx;

const state = {
  items: [],
  page: 1,
  limit: 36,
  total: 0,
  hasMore: false,
  loading: false,
  q: "",
  tag: "",
  ext: "",
  tags: [],
  exts: [],
  selectMode: false,
  selected: new Set(),
  activeImage: null,
};

const $ = (id) => document.getElementById(id);

// --- Theme ---
function initTheme() {
  let saved = null;
  try {
    saved = localStorage.getItem("irin_theme");
  } catch {}
  const prefersDark = window.matchMedia("(prefers-color-scheme: dark)").matches;
  const theme = saved || (prefersDark ? "dark" : "light");
  applyTheme(theme);
  $("themeToggleBtn").addEventListener("click", () => {
    const next = document.documentElement.dataset.theme === "dark" ? "light" : "dark";
    try {
      localStorage.setItem("irin_theme", next);
    } catch {}
    applyTheme(next);
  });
}

function applyTheme(theme) {
  document.documentElement.dataset.theme = theme;
  $("themeIcon").textContent = theme === "dark" ? "☀" : "☾";
}

// --- Toast & Clipboard ---
function toast(msg, isError = false) {
  const el = document.createElement("div");
  el.className = `toast${isError ? " error" : ""}`;
  el.textContent = msg;
  $("toastStack").appendChild(el);
  setTimeout(() => el.remove(), 2600);
}

async function copyText(text, label = "链接") {
  try {
    await navigator.clipboard.writeText(text);
    toast(`已复制${label}`);
  } catch {
    const ta = document.createElement("textarea");
    ta.value = text;
    ta.style.position = "fixed";
    ta.style.opacity = "0";
    document.body.appendChild(ta);
    ta.select();
    document.execCommand("copy");
    ta.remove();
    toast(`已复制${label}`);
  }
}

// --- Formatting ---
function formatBytes(bytes) {
  if (!bytes) return "0 B";
  const units = ["B", "KB", "MB", "GB"];
  let idx = 0;
  let val = bytes;
  while (val >= 1024 && idx < units.length - 1) {
    val /= 1024;
    idx++;
  }
  return `${val >= 100 || idx === 0 ? val.toFixed(0) : val.toFixed(1)} ${units[idx]}`;
}

function formatDate(ts) {
  return new Date(ts).toLocaleString("zh-CN", {
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
  });
}

const MAX_FILE_SIZE = 50 * 1024 * 1024;
const VIDEO_EXTS = new Set(["mp4", "mov", "webm", "mkv", "ogv", "avi", "3gp"]);

function isVideoItem(item) {
  if (!item) return false;
  if (item.kind === "video") return true;
  if (typeof item.mime_type === "string" && item.mime_type.startsWith("video/")) return true;
  return VIDEO_EXTS.has(String(item.ext || "").toLowerCase());
}

function escapeHtml(str) {
  return String(str ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

// --- API ---
async function api(path, options = {}) {
  const res = await fetch(path, options);
  const contentType = res.headers.get("content-type") || "";
  if (!contentType.includes("application/json")) {
    if (res.status === 401 || res.status === 403 || res.redirected) {
      throw new Error("登录状态已过期，请刷新页面重新通过 Cloudflare Access 验证");
    }
    throw new Error(`请求失败 (${res.status})`);
  }
  const data = await res.json();
  if (!res.ok || data.ok === false) {
    throw new Error(data.error || `请求失败 (${res.status})`);
  }
  return data;
}

// --- Data Loading ---
async function loadFilters() {
  try {
    const data = await api("/pics/api/tags");
    state.tags = data.tags || [];
    state.exts = data.exts || [];
    renderFilters();
  } catch (err) {
    toast(err.message, true);
  }
}

async function loadImages(reset = true) {
  if (state.loading) return;
  state.loading = true;
  if (reset) {
    state.page = 1;
    state.items = [];
  }
  const params = new URLSearchParams({
    page: String(state.page),
    limit: String(state.limit),
  });
  if (state.q) params.set("q", state.q);
  if (state.tag) params.set("tag", state.tag);
  if (state.ext) params.set("ext", state.ext);

  try {
    const data = await api(`/pics/api/images?${params.toString()}`);
    state.items = reset ? data.items : [...state.items, ...data.items];
    state.total = data.total;
    state.hasMore = data.hasMore;
    if (data.stats) {
      $("statsBadge").textContent = `${data.stats.totalCount} 项 · ${formatBytes(data.stats.totalBytes)}`;
    }
    renderGallery();
  } catch (err) {
    toast(err.message, true);
  } finally {
    state.loading = false;
  }
}

// --- Rendering ---
function renderFilters() {
  const update = (id, allLabel, items, selected) => {
    const select = $(id);
    const options = [new Option(allLabel, ""), ...items.map(({ value, label }) => new Option(label, value))];
    // Keep an active filter visible even if the last matching item was removed.
    if (selected && !options.some(o => o.value === selected)) options.push(new Option(selected, selected));
    select.replaceChildren(...options);
    select.value = selected;
  };
  update("extFilters", "全部格式", state.exts.map(e => ({value:e.ext, label:e.ext.toUpperCase()+" · "+e.count})), state.ext);
  update("tagFilters", "全部标签", state.tags.map(t => ({value:t.name, label:"# "+t.name+" · "+t.count})), state.tag);
}

function renderGallery() {
  const grid = $("galleryGrid");
  const empty = $("emptyState");
  const loadMoreWrap = $("loadMoreWrap");

  if (state.items.length === 0) {
    grid.innerHTML = "";
    empty.classList.remove("hidden");
    loadMoreWrap.classList.add("hidden");
    updateBatchBar();
    return;
  }

  empty.classList.add("hidden");
  loadMoreWrap.classList.toggle("hidden", !state.hasMore);

  grid.innerHTML = state.items
    .map((img) => {
      const selected = state.selected.has(img.md5);
      const isVideo = isVideoItem(img);
      const dims = img.width && img.height ? `${img.width}×${img.height}` : img.ext.toUpperCase();
      const title = img.note || img.original_name || img.key;
      const tagsHtml = (img.tags || [])
        .slice(0, 3)
        .map((t) => `<span class="mini-tag">#${escapeHtml(t)}</span>`)
        .join("");
      const mediaEl = isVideo
        ? `<video src="${escapeHtml(img.url)}#t=0.1" muted playsinline preload="metadata"></video><span class="media-badge">▶ ${escapeHtml(img.ext.toUpperCase())}</span>`
        : `<img src="${escapeHtml(img.url)}" alt="${escapeHtml(title)}" loading="lazy" decoding="async" />`;
      return `
        <article class="card${selected ? " selected" : ""}" data-md5="${img.md5}">
          <div class="card-media" data-action="open">
            ${img.live && img.ext==="heic" && img.live.url
              ? `<video muted playsinline preload="metadata" src="${escapeHtml(img.live.url)}#t=0.1"></video>` : mediaEl}
            ${img.live ? '<span class="media-badge">◎ LIVE</span>' : ''}
            ${state.selectMode ? `<span class="card-check">${selected ? "✓" : ""}</span>` : ""}
            ${
              !state.selectMode
                ? `<div class="card-quick">
                    <button class="quick-btn" type="button" data-action="copy-url">URL</button>
                    <button class="quick-btn" type="button" data-action="copy-md">${isVideo ? "HTML" : "MD"}</button>
                  </div>`
                : ""
            }
          </div>
          <div class="card-body">
            <div class="card-title" title="${escapeHtml(title)}">${escapeHtml(title)}</div>
            <div class="card-meta">
              <span>${escapeHtml(dims)}</span>
              <span>${formatBytes(img.size)}</span>
            </div>
            ${tagsHtml ? `<div class="card-tags">${tagsHtml}</div>` : ""}
          </div>
        </article>`;
    })
    .join("");

  updateBatchBar();
}

function updateBatchBar() {
  $("selectModeBtn").classList.toggle("active", state.selectMode);
  $("batchBar").classList.toggle("hidden", !state.selectMode);
  $("batchCount").textContent = `已选 ${state.selected.size} 项`;
}

// --- Upload Flow ---
// Serialize uploads (including repeated selections). Each request contains one
// file, preventing bulk photo/video selections from exceeding Worker limits.
let uploadQueue = Promise.resolve();

function showUploadResult(item, progress) {
  const isVideo = isVideoItem(item);
  const thumbHtml = isVideo
    ? `<video class="upload-item-thumb" src="${escapeHtml(item.url)}#t=0.1" muted playsinline preload="metadata"></video>`
    : `<img class="upload-item-thumb" src="${escapeHtml(item.url)}" alt="" />`;
  const row = document.createElement("div");
  row.className = "upload-item";
  row.innerHTML = `
    ${thumbHtml}
    <div class="upload-item-info">
      <div class="upload-item-url">${escapeHtml(item.url)}</div>
      <div class="upload-item-sub">
        <span>${formatBytes(item.size)}</span>
        ${item.width && item.height ? `<span>${item.width}×${item.height}</span>` : ""}
        ${isVideo ? `<span class="badge-video">${escapeHtml(item.ext.toUpperCase())} 视频</span>` : ""}
        ${item.live ? '<span>◎ LIVE</span>' : ''}
        ${item.duplicated ? `<span class="badge-dup">MD5 去重秒传</span>` : ""}
      </div>
    </div>
    <div class="upload-item-actions">
      <button class="btn btn-primary btn-sm" type="button">URL</button>
      <button class="btn btn-ghost btn-sm" type="button">${isVideo ? "HTML" : "MD"}</button>
    </div>
  `;
  const [urlBtn, altBtn] = row.querySelectorAll("button");
  urlBtn.addEventListener("click", () => copyText(item.url, "直链"));
  altBtn.addEventListener("click", () =>
    copyText(isVideo ? item.formats.html : item.formats.markdown, isVideo ? "HTML" : "Markdown")
  );
  progress.element.insertAdjacentElement("afterend", row);
}

async function uploadFiles(fileList) {
  const all = Array.from(fileList || []).filter(f => f && f.size > 0);
  const files = all.filter(f => {
    if (f.size <= MAX_FILE_SIZE) return true;
    toast((f.name || "文件") + " 超过 50 MB 限制", true);
    return false;
  });
  if (!files.length) return;
  const pairs=livePairs(files);
  const companions=new Set(pairs.values());
  files.sort((a,b)=>Number(companions.has(b))-Number(companions.has(a)));
  const resultsBox = $("uploadResults");
  resultsBox.classList.remove("hidden");
  const progress = mediaProgress(resultsBox, {total: files.length, processing: "正在校验并保存原文件…"});
  progress.prepare(files[0], 1, "等待上传…");
  const tags = $("uploadTagsInput").value.trim();
  const note = $("uploadNoteInput").value.trim();
  const run = async () => {
    const items = [];
    let failed = 0;
    const saved=new Map();
    for (const [index, file] of files.entries()) {
      progress.prepare(file, index + 1);
      const fd = new FormData();
      fd.append("files", file, file.name || `paste-${Date.now()}.png`);
      const companion=saved.get(pairs.get(file));
      if(companion)fd.append("live_movie",companion.md5);
      if (tags) fd.append("tags", tags);
      if (note) fd.append("note", note);
      try {
        const data = await uploadJson("/pics/api/upload", {method:"POST", body:fd}, progress.update);
        const item = data.items?.[0];
        if (!item) throw new Error(data.errors?.[0]?.error || "服务器未确认保存");
        saved.set(file,item);
        if(item.live_error || (pairs.has(file) && !item.live))toast('照片已保存，动态部分未关联，请重试',true);
        else if(companion && item.live?.url && item.live.url!==companion.url)toast('该照片已关联其他动态视频，保留原关联',true);
        showUploadResult(item, progress);
        items.push(item);
      } catch (error) {
        failed++;
        toast(`${file.name || "文件"}：${error.message}`, true);
      }
    }
    progress.finish(items.length, failed);
    if (items.length === 1 && files.length === 1) {
      await copyText(items[0].url, items[0].duplicated ? "直链（已存在去重）" : "直链");
    } else if (items.length > 0) toast(`已上传 ${items.length} 项`);
    if (items.length) await Promise.all([loadImages(true), loadFilters()]);
  };
  uploadQueue = uploadQueue.then(run).catch(error => {
    progress.finish(0, files.length, "上传遇到错误");
    toast(error.message, true);
  });
  return uploadQueue;
}

// --- Detail Modal ---
let motionRequest, motionBlob;
function resetMotion(){
  motionRequest?.abort();
  motionRequest=null;
  if(motionBlob)URL.revokeObjectURL(motionBlob);
  motionBlob=null;
  $('liveLink').hidden=true;
  $('liveLink').removeAttribute('href');
  $('liveStatus').hidden=true;
  $('detailVideo').onerror=null;
  $('detailVideo').removeAttribute('poster');
}
async function previewMotion(img,video){
  const request=motionRequest=new AbortController();
  const link=$('liveLink'), status=$('liveStatus');
  const message=text=>{status.hidden=false;status.textContent=text;};
  let url=img.live.url;
  if(!url){
    message('读取动态部分…');
    const {start,count}=img.live;
    try{
      const res=await fetch(img.url,{headers:{Range:'bytes='+start+'-'+(start+count-1)},signal:request.signal});
      if(!res.ok)throw Error();
      const raw=await res.blob();
      if(request.signal.aborted)return;
      const clip=res.status===206?raw.slice(0,count,'video/mp4'):raw.slice(start,start+count,'video/mp4');
      if(clip.size!==count)throw Error();
      url=motionBlob=URL.createObjectURL(clip);
    }catch{
      if(!request.signal.aborted)message('动态部分读取失败，可打开原文件。');
      return;
    }
  }
  link.href=url;
  link.hidden=false;
  message(img.live.url?'Live · 照片和视频分别保存':'Live · 原文件包含动态视频');
  video.onerror=()=>{if(!request.signal.aborted)message('浏览器无法播放此编码，请打开动态文件。');};
  if(img.ext!=='heic')video.poster=img.url;
  video.src=url;
}
function openDetail(img) {
  state.activeImage = img;
  const isVideo = isVideoItem(img);
  $("detailTitle").textContent = img.original_name || img.key;
  const vidEl = $("detailVideo");
  const preview = vidEl.closest(".detail-preview");
  const body = preview.closest(".detail-body");
  resetMotion();
  const playable=isVideo || !!img.live;
  preview.hidden = !playable;
  body.classList.toggle("metadata-only", !playable);
  vidEl.pause();
  vidEl.removeAttribute("src");
  vidEl.load();
  vidEl.classList.toggle("hidden", !playable);
  if(isVideo)vidEl.src=img.url;
  else if(img.live)void previewMotion(img,vidEl);
  $("detailOpenLink").href = img.url;
  $("detailUrlInput").value = img.url;
  $("detailTagsInput").value = (img.tags || []).join(", ");
  $("detailNoteInput").value = img.note || "";

  $("detailMeta").innerHTML = `
    <dt>MD5</dt><dd>${img.md5}</dd>
    <dt>对象键</dt><dd>${escapeHtml(img.key)}</dd>
    <dt>格式 / 体积</dt><dd>${escapeHtml(img.ext.toUpperCase())} · ${formatBytes(img.size)}</dd>
    <dt>分辨率</dt><dd>${img.width && img.height ? `${img.width} × ${img.height}` : "—"}</dd>
    <dt>上传时间</dt><dd>${formatDate(img.created_at)}</dd>
  `;

  const modal = $("detailModal");
  modal.classList.remove("hidden");
  // Reset scrolling when switching from one media item to another.
  modal.querySelector(".detail-body").scrollTop = 0;
  modal.querySelector(".modal-header button").focus({preventScroll:true});
}

function closeModal(id) {
  $(id).classList.add("hidden");
  if (id === "detailModal") {
    resetMotion();
    const vidEl = $("detailVideo");
    if (vidEl) {
      vidEl.pause();
      vidEl.removeAttribute("src");
      vidEl.load();
    }
    $(id).querySelector(".detail-preview").hidden = true;
    state.activeImage = null;
  }
}

// --- Events ---
function bindEvents() {
  const dropZone = $("dropZone");
  const fileInput = $("fileInput");

  dropZone.addEventListener("click", (e) => {
    if (e.target.closest("#uploadMetaRow")) return;
    fileInput.click();
  });

  dropZone.addEventListener("keydown", (e) => {
    if ((e.key === "Enter" || e.key === " ") && !e.target.closest("#uploadMetaRow")) {
      e.preventDefault();
      fileInput.click();
    }
  });

  fileInput.addEventListener("change", () => {
    if (fileInput.files?.length) {
      uploadFiles(fileInput.files);
      fileInput.value = "";
    }
  });

  ["dragenter", "dragover"].forEach((ev) =>
    dropZone.addEventListener(ev, (e) => {
      e.preventDefault();
      dropZone.classList.add("dragging");
    })
  );
  ["dragleave", "drop"].forEach((ev) =>
    dropZone.addEventListener(ev, (e) => {
      e.preventDefault();
      dropZone.classList.remove("dragging");
    })
  );
  dropZone.addEventListener("drop", (e) => {
    if (e.dataTransfer?.files?.length) uploadFiles(e.dataTransfer.files);
  });

  // Global Cmd+V / Ctrl+V paste upload
  window.addEventListener("paste", (e) => {
    const active = document.activeElement;
    if (active && (active.tagName === "INPUT" || active.tagName === "TEXTAREA")) {
      const items = Array.from(e.clipboardData?.items || []);
      const hasMedia = items.some((i) => i.type.startsWith("image/") || i.type.startsWith("video/"));
      if (!hasMedia) return;
    }
    const mediaFiles = [];
    for (const item of e.clipboardData?.items || []) {
      if (item.kind === "file" && (item.type.startsWith("image/") || item.type.startsWith("video/"))) {
        const f = item.getAsFile();
        if (f) mediaFiles.push(f);
      }
    }
    if (mediaFiles.length > 0) {
      e.preventDefault();
      uploadFiles(mediaFiles);
    }
  });

  // Search debounce
  let searchTimer = null;
  $("searchInput").addEventListener("input", (e) => {
    clearTimeout(searchTimer);
    searchTimer = setTimeout(() => {
      state.q = e.target.value.trim();
      loadImages(true);
    }, 240);
  });

  // Filters
  $("extFilters").addEventListener("change", (e) => {
    state.ext = e.target.value;
    loadImages(true);
  });

  $("tagFilters").addEventListener("change", (e) => {
    state.tag = e.target.value;
    loadImages(true);
  });

  $("refreshBtn").addEventListener("click", () => Promise.all([loadImages(true), loadFilters()]));

  $("loadMoreBtn").addEventListener("click", () => {
    if (!state.hasMore || state.loading) return;
    state.page += 1;
    loadImages(false);
  });

  // Gallery click delegation
  $("galleryGrid").addEventListener("click", (e) => {
    const card = e.target.closest(".card");
    if (!card) return;
    const img = state.items.find((i) => i.md5 === card.dataset.md5);
    if (!img) return;

    const actionEl = e.target.closest("[data-action]");
    const action = actionEl?.dataset.action;

    if (action === "copy-url") {
      e.stopPropagation();
      copyText(img.url, "直链");
      return;
    }
    if (action === "copy-md") {
      e.stopPropagation();
      const isVideo = isVideoItem(img);
      copyText(isVideo ? img.formats.html : img.formats.markdown, isVideo ? "HTML" : "Markdown");
      return;
    }

    if (state.selectMode) {
      if (state.selected.has(img.md5)) state.selected.delete(img.md5);
      else state.selected.add(img.md5);
      renderGallery();
    } else {
      openDetail(img);
    }
  });

  // Batch controls
  $("selectModeBtn").addEventListener("click", () => {
    state.selectMode = !state.selectMode;
    if (!state.selectMode) state.selected.clear();
    renderGallery();
  });

  $("batchCancelBtn").addEventListener("click", () => {
    state.selectMode = false;
    state.selected.clear();
    renderGallery();
  });

  $("batchSelectAllBtn").addEventListener("click", () => {
    if (state.selected.size === state.items.length) {
      state.selected.clear();
    } else {
      state.items.forEach((i) => state.selected.add(i.md5));
    }
    renderGallery();
  });

  $("batchCopyUrlBtn").addEventListener("click", () => {
    const urls = state.items.filter((i) => state.selected.has(i.md5)).map((i) => i.url);
    if (!urls.length) return toast("请先选择图片", true);
    copyText(urls.join("\n"), ` ${urls.length} 条直链`);
  });

  $("batchCopyMdBtn").addEventListener("click", () => {
    const mds = state.items.filter((i) => state.selected.has(i.md5)).map((i) => i.formats.markdown);
    if (!mds.length) return toast("请先选择图片", true);
    copyText(mds.join("\n"), ` ${mds.length} 条 Markdown`);
  });

  $("batchDeleteBtn").addEventListener("click", async () => {
    const md5s = Array.from(state.selected);
    if (!md5s.length) return toast("请先选择图片", true);
    if (!confirm(`确定永久删除选中的 ${md5s.length} 张原图吗？删除后直链将失效。`)) return;
    try {
      await api("/pics/api/images/batch-delete", {
        method: "POST",
        headers: { "content-type": "application/json" },
        body: JSON.stringify({ md5s }),
      });
      state.selected.clear();
      toast(`已删除 ${md5s.length} 张图片`);
      await Promise.all([loadImages(true), loadFilters()]);
    } catch (err) {
      toast(err.message, true);
    }
  });

  // Detail modal actions
  $("detailModal").addEventListener("click", (e) => {
    const fmt = e.target.closest("[data-copy-format]")?.dataset.copyFormat;
    if (fmt && state.activeImage) {
      copyText(state.activeImage.formats[fmt], fmt.toUpperCase());
    }
  });

  $("detailForm").addEventListener("submit", async (e) => {
    e.preventDefault();
    if (!state.activeImage) return;
    const md5 = state.activeImage.md5;
    const btn = $("detailSaveBtn");
    btn.disabled = true;
    try {
      const data = await api(`/pics/api/images/${md5}`, {
        method: "PATCH",
        headers: { "content-type": "application/json" },
        body: JSON.stringify({
          tags: $("detailTagsInput").value,
          note: $("detailNoteInput").value,
        }),
      });
      state.activeImage = data.image;
      const idx = state.items.findIndex((i) => i.md5 === md5);
      if (idx >= 0) state.items[idx] = data.image;
      renderGallery();
      await loadFilters();
      toast("已保存修改");
    } catch (err) {
      toast(err.message, true);
    } finally {
      btn.disabled = false;
    }
  });

  $("detailDeleteBtn").addEventListener("click", async () => {
    if (!state.activeImage) return;
    const img = state.activeImage;
    if (!confirm(`确定永久删除 ${img.key} 吗？${img.live?.url?"关联视频将保留。":""}`)) return;
    try {
      await api(`/pics/api/images/${img.md5}`, { method: "DELETE" });
      closeModal("detailModal");
      toast("已删除图片");
      await Promise.all([loadImages(true), loadFilters()]);
    } catch (err) {
      toast(err.message, true);
    }
  });

  // Modals open / close
  $("copyClientToken").addEventListener("click", async () => {
    try { const r = await api("/pics/api/client-token"); if (!r.token) throw new Error("新 Token 未配置"); await copyText(r.token, "API Token"); } catch (e) { toast(e.message, true); }
  });
  $("clientGuideBtn").addEventListener("click", () => $("guideModal").classList.remove("hidden"));

  document.querySelectorAll("[data-close-modal]").forEach((el) => {
    el.addEventListener("click", () => closeModal(el.dataset.closeModal));
  });

  window.addEventListener("keydown", (e) => {
    if (e.key === "Escape") {
      closeModal("detailModal");
      closeModal("guideModal");
    }
  });
}

async function loadSiteInfo() {
  const host = window.location.host || "pics.example.com";
  const uploadUrl = "https://assets.example.invalid/api/upload";
  document.title = `${host} — 图床`;
  $("brandName").textContent = host;
  $("guideEndpoint").textContent = `POST ${uploadUrl}`;
  $("guidePicgo").textContent = [
    `API地址:     ${uploadUrl}`,
    `POST参数名:  file`,
    `JSON路径:    url`,
    `自定义请求头: {"Authorization": "Bearer YOUR_API_TOKEN"}`,
  ].join("\n");
  $("guideUpic").textContent = [
    `API URL:    ${uploadUrl}`,
    `Method:     POST`,
    `File Field: file`,
    `Header:     Authorization = Bearer YOUR_API_TOKEN`,
    `URL Path:   ["url"]`,
  ].join("\n");
  $("guideCurl").textContent = [
    `curl -X POST "${uploadUrl}" \\`,
    `  -H "Authorization: Bearer YOUR_API_TOKEN" \\`,
    `  -F "file=@./photo.png" \\`,
    `  -F "tags=博客,截图"`,
  ].join("\n");

  try {
    const me = await api("/pics/api/me");
    if (me.cdnBaseUrl) {
      const cdnHost = me.cdnBaseUrl.replace(/^https?:\/\//, "").replace(/\/+$/, "");
      const cdnLink = $("cdnLink");
      cdnLink.href = me.cdnBaseUrl;
      cdnLink.textContent = cdnHost;
      $("urlPatternHint").textContent = `${cdnHost}/md5.ext`;
      $("emptyPatternHint").textContent = `${cdnHost}/md5.ext`;
    }
  } catch {}
}

initTheme();
bindEvents();
Promise.all([loadSiteInfo(), loadImages(true), loadFilters()]);

}
// Direct-document fallback for a previously cached shell.
if(!globalThis.__irinSpa)mount({document:globalThis.document,window:globalThis,history:globalThis.history,location:globalThis.location,matchMedia:globalThis.matchMedia.bind(globalThis),setBodyOverflow:value=>{globalThis.document.body.style.overflow=value;}});
