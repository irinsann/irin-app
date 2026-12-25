import diary from './diary/worker.js';
import ledger from './ledger/worker.js';
import subscriptions from './subscriptions/index.js';
import pics from './pics/worker.mjs';
import pomodoro from './pomodoro/worker.js';
import notes from './notes/worker.js';
import drive from './drive/worker.js';
import countdown from './countdown/worker.js';
import { authenticateRequest } from './diary/auth.js';

const MODULES = {
  diary: { title: '日迹', desc: '记录生活，回顾记忆', key: 'D', worker: diary, icon: '日' },
  ledger: { title: '记账本', desc: '账户、流水与账单', key: 'L', worker: ledger, icon: '账' },
  pomodoro: { title: '番茄钟', desc: '专注计时、复盘与习惯统计', key: 'T', worker: pomodoro, icon: '专' },
  countdown: { title: '倒数日', desc: '记录重要日期', key: 'C', worker: countdown, icon: '日' },
  notes: { title: '记事本', desc: 'Markdown 笔记、搜索与灵感记录', key: 'N', worker: notes, icon: '记' },
  drive: { title: '云盘', desc: '私有文件、目录和安全分享', key: 'G', worker: drive, icon: '盘' },
  pics: { title: '图床', desc: '图片与视频无损存储', key: 'P', worker: pics, icon: '图' },
  subscriptions: { title: '订阅管理', desc: '会员、续费与到期时间', key: 'S', worker: subscriptions, icon: '订' },
};
const NAMES = {
  D: ['ACCESS_TEAM_DOMAIN', 'CHAT_MODEL', 'EMBEDDING_MODEL', 'FALLBACK_CHAT_MODEL', 'PICS_CDN_BASE_URL', 'PICS_DEFAULT_TAG', 'TIMEZONE_OFFSET_MINUTES'],
  L: ['ACCESS_TEAM_DOMAIN', 'BACKUP_RETENTION_COUNT', 'FALLBACK_VISION_MODEL', 'PICS_CDN_BASE_URL', 'PICS_DEFAULT_TAG', 'TEXT_AI_MODEL', 'TIMEZONE_OFFSET_MINUTES', 'VISION_AI_MODEL'],
  S: ['ACCESS_TEAM_DOMAIN'],
  P: ['ACCESS_TEAM_DOMAIN', 'CDN_BASE_URL'],
  T: [],
  N: [],
  G: [],
  C: [],
};
function scopedBucket(bucket, prefix) {
  const key = k => prefix + '/' + k;
  return {
    head: k => bucket.head(key(k)),
    get: (k, opts) => bucket.get(key(k), opts),
    put: (k, value, opts) => bucket.put(key(k), value, opts),
    delete: k => bucket.delete(Array.isArray(k) ? k.map(key) : key(k)),
  };
}
function moduleEnv(env, name) {
  const { key } = MODULES[name];
  const scoped = { DB: env.DB, ACCESS_AUD: env.ACCESS_AUD, OWNER_EMAIL: env.OWNER_EMAIL, AI: env.AI };
  for (const k of NAMES[key]) scoped[k] = env[key+'_'+k];
  if (name === 'diary' || name === 'ledger') {
    scoped.PICS_DB = env.DB;
    scoped.PICS_BUCKET = scopedBucket(env.STORAGE, 'pics');
  }
  if (name === 'diary') {
    scoped.MEDIA = scopedBucket(env.STORAGE, 'diary');
    scoped.VEC = env.VEC;
  }
  if (name === 'ledger') scoped.BACKUPS = scopedBucket(env.STORAGE, 'ledger');
  if (name === 'pomodoro' || name === 'notes' || name === 'countdown') scoped.PICS = { DB: env.DB, BUCKET: scopedBucket(env.STORAGE, 'pics'), CDN_BASE_URL: env.P_CDN_BASE_URL };
  if (name === 'pics') {
    scoped.BUCKET = scopedBucket(env.STORAGE, 'pics');
    scoped.API_TOKEN = env.PICS_API_TOKEN;
  }
  if (name === 'drive') scoped.STORAGE = env.STORAGE;
  scoped.ASSETS = { fetch(request) {
    const url = new URL(request.url);
    if (url.pathname === '/index.html' || url.pathname === '/app.html') url.pathname = '/app.html';
    url.pathname = '/' + name + url.pathname;
    return env.ASSETS.fetch(new Request(url, request));
  } };
  return scoped;
}
const headers = {
  'Content-Type': 'text/html; charset=utf-8', 'Cache-Control': 'private, no-store',
  'X-Content-Type-Options': 'nosniff', 'Referrer-Policy': 'same-origin', 'X-Frame-Options':'DENY',
  'Content-Security-Policy': "frame-ancestors 'none';base-uri 'self';object-src 'none'",
};
// A single suite navigation: desktop top bar, mobile thumb-friendly dock.
const navPaths = {
  home:'<path d="M3 10.5 12 3l9 7.5V21h-6v-6H9v6H3z"/>',
  diary:'<rect x="4" y="3" width="16" height="18" rx="2"/><path d="M8 3v18M12 8h4M12 12h4"/>',
  ledger:'<rect x="3" y="5" width="18" height="15" rx="3"/><path d="M3 10h18M15 15h2M6 5V3h11"/>',
  subscriptions:'<rect x="3" y="4" width="18" height="16" rx="3"/><path d="M3 9h18M8 14h4M8 17h2"/>',
  pics:'<rect x="3" y="3" width="18" height="18" rx="3"/><circle cx="8.5" cy="8.5" r="1.5"/><path d="m3 17 5-5 4 4 3-3 6 6"/>',
  pomodoro:'<circle cx="12" cy="13" r="8"/><path d="M12 9v4l3 2M9 2h6M12 2v3M18 5l2 2"/>',
  notes:'<path d="M6 3h8l5 5v13H6a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2Z"/><path d="M14 3v6h5M8 13h7M8 17h5"/>',
  drive:'<path d="M3 6a2 2 0 0 1 2-2h5l2 2h7a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2Z"/><path d="M3 10h18"/>',
  countdown:'<rect x="3" y="5" width="18" height="16" rx="3"/><path d="M7 3v4m10-4v4M3 10h18M8 15h2m4 0h2M8 18h2"/>',
  more:'<circle cx="5" cy="12" r="1"/><circle cx="12" cy="12" r="1"/><circle cx="19" cy="12" r="1"/>',
  install:'<path d="M12 3v12m-5-5 5 5 5-5M4 17v4h16v-4"/>',
  exit:'<path d="M10 3H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h5M15 8l4 4-4 4M19 12H8"/>',
};
function navIcon(name){return `<svg aria-hidden="true" width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">${navPaths[name]||navPaths.home}</svg>`;}
function navigation(active = '') {
  const links = [{key:'home',title:'首页',href:'/'},...Object.entries(MODULES).map(([key,m])=>({key,title:m.title,href:'/'+key}))];
  const current=active||'home',primary=['home','diary','ledger','pomodoro'],overflow=links.filter(l=>!primary.includes(l.key));
  const dock=primary.map(key=>{const l=links.find(x=>x.key===key);return `<a class="irin-dock-item" href="${l.href}" ${current===key?'aria-current="page"':''}>${navIcon(key)}<span>${l.title}</span></a>`;}).join('');
  return `<header class="irin-mainbar"><div class="irin-mainbar-inner"><a class="irin-brand" href="/" aria-label="Irin 首页"><span class="irin-brandmark">i</span><span class="irin-brandname">Irin</span></a><span class="irin-mobile-title">${active?MODULES[active]?.title||'Irin':'Irin'}</span><nav class="irin-mainnav" aria-label="应用导航">${links.map(l=>`<a href="${l.href}" ${current===l.key?'aria-current="page"':''}>${l.title}</a>`).join('')}</nav><div class="irin-mainactions"><button type="button" class="irin-action" id="irin-theme" aria-label="切换主题" title="切换主题">◐</button><a class="irin-action irin-signout" href="/cdn-cgi/access/logout" title="退出登录" aria-label="退出登录">${navIcon('exit')}</a></div></div></header>
  <nav class="irin-mobile-dock" aria-label="应用导航">${dock}<button type="button" class="irin-dock-item" id="irin-more" aria-haspopup="dialog" aria-controls="irin-app-sheet" aria-expanded="false" ${overflow.some(l=>l.key===current)?'data-active="true"':''}>${navIcon('more')}<span>更多</span></button></nav>
  <dialog class="irin-app-sheet" id="irin-app-sheet" aria-labelledby="irin-sheet-title"><div class="irin-sheet-grip" aria-hidden="true"></div><header class="irin-sheet-head"><h2 id="irin-sheet-title">更多应用</h2><button class="irin-action" type="button" id="irin-sheet-close" aria-label="关闭">×</button></header><div class="irin-sheet-list">${overflow.map(l=>`<a href="${l.href}" class="irin-sheet-link" ${current===l.key?'aria-current="page"':''}><span class="irin-sheet-icon">${navIcon(l.key)}</span><span>${l.title}</span><span aria-hidden="true" class="irin-sheet-chevron">›</span></a>`).join('')}</div><button type="button" class="irin-sheet-link irin-install" id="irin-install" hidden><span class="irin-sheet-icon" aria-hidden="true">${navIcon('install')}</span><span>安装 Irin</span></button><a class="irin-sheet-exit" href="/cdn-cgi/access/logout">${navIcon('exit')}<span>退出登录</span></a></dialog>`;
}
const PWA_SHELL_HEADER = { ...headers, 'X-Irin-PWA-Shell': '1' };
const PWA_ASSETS = new Set(['/sw.js','/manifest.webmanifest','/pwa/offline.html','/pwa/icon-192.png','/pwa/icon-512.png','/pwa/maskable-512.png','/pwa/apple-touch-icon.png']);
function pwaHead() {
  return '<meta name="theme-color" id="irin-theme-color" content="#ffffff"><meta name="mobile-web-app-capable" content="yes"><meta name="apple-mobile-web-app-capable" content="yes"><meta name="apple-mobile-web-app-title" content="Irin"><meta name="apple-mobile-web-app-status-bar-style" content="default"><link rel="manifest" href="/manifest.webmanifest" crossorigin="use-credentials"><link rel="apple-touch-icon" sizes="180x180" href="/pwa/apple-touch-icon.png"><link rel="stylesheet" href="https://assets.example.invalid/fonts/song.css" crossorigin="anonymous"><link rel="stylesheet" href="/shared.css?v=compact1"><script src="/shared.js?v=pwa7"></script>';
}
async function pwaAsset(request,env) {
  const url = new URL(request.url);
  const response = await env.ASSETS.fetch(request);
  if(!response.ok)return response;
  const h=new Headers(response.headers);
  if(url.pathname==='/sw.js'){h.set('Service-Worker-Allowed','/');h.set('Cache-Control','no-cache');h.set('Content-Type','application/javascript; charset=utf-8');}
  else if(url.pathname==='/manifest.webmanifest'){h.set('Content-Type','application/manifest+json; charset=utf-8');h.set('Cache-Control','no-cache');}
  h.set('X-Content-Type-Options','nosniff');
  return new Response(request.method==='HEAD'?null:response.body,{status:response.status,headers:h});
}
// Home is intentionally a launcher rather than a dashboard of private statistics.
// Keep the styles scoped to the cached, data-free home shell.
const HOME_STYLE = `
/* The launcher fills the visual viewport, not a document plus a spacer.
   Let the inner launcher scroll only when its content actually overflows. */
body[data-module=home]{height:100vh;height:100dvh;min-height:0;display:flex;flex-direction:column;overflow:hidden;overscroll-behavior:none}
html:has(body[data-module=home]){height:100%;overflow:hidden;overscroll-behavior:none}
body[data-module=home]>.irin-mainbar{flex:none}
body[data-module=home]>.irin-launcher{flex:1;min-height:0;overflow-y:auto;overflow-x:hidden;overscroll-behavior-y:contain}
.irin-home.irin-launcher {max-width:800px;width:100%;margin:0 auto;padding:clamp(40px,7vw,76px) 28px 48px;}
.irin-launcher .irin-launch-heading{display:flex;align-items:center;justify-content:space-between;margin:0 0 24px;min-width:0}
.irin-launcher .irin-launch-heading h1{font-size:clamp(26px,3vw,34px);line-height:1.35;font-weight:650;letter-spacing:-.7px;margin:0}
.irin-launch-panel{border:1px solid var(--irin-line);border-radius:26px;background:var(--irin-surface);padding:36px 26px 34px;box-shadow:0 8px 26px rgba(24,24,27,.035)}
.irin-launch-grid{display:grid;grid-template-columns:repeat(8,minmax(0,1fr));column-gap:8px;row-gap:32px;align-items:start;min-width:0}
.irin-launch-item{grid-column:span 2;min-width:0;min-height:108px;display:flex;align-items:center;flex-direction:column;justify-content:flex-start;gap:12px;padding:4px 0;color:var(--irin-text);text-decoration:none;text-align:center;border-radius:20px;outline-offset:4px;touch-action:manipulation;-webkit-tap-highlight-color:transparent}
.irin-launch-icon{width:78px;height:78px;display:grid;place-items:center;flex:none;border-radius:23px;background:var(--launch-bg);color:var(--launch-ink);border:1px solid var(--launch-border);box-shadow:inset 0 1px 0 rgba(255,255,255,.55),0 3px 8px rgba(24,24,27,.045);transition:transform .18s ease,box-shadow .18s ease}
.irin-launch-icon svg{width:35px;height:35px;stroke-width:1.65;overflow:visible}
.irin-launch-label{font-size:16px;line-height:1.35;font-weight:550;min-width:0;max-width:100%;overflow-wrap:anywhere;letter-spacing:0}
.irin-launch-item[data-app=diary]{--launch-bg:#e9eee8;--launch-border:#dce4da;--launch-ink:#3b5c42}
.irin-launch-item[data-app=ledger]{--launch-bg:#eee9dd;--launch-border:#e4ddcd;--launch-ink:#69572d}
.irin-launch-item[data-app=subscriptions]{--launch-bg:#ebe9f1;--launch-border:#e0dce9;--launch-ink:#5b4c78}
.irin-launch-item[data-app=pics]{--launch-bg:#e5e9ef;--launch-border:#dbe1e9;--launch-ink:#405570}
.irin-launch-item[data-app=pomodoro]{--launch-bg:#f2e5e2;--launch-border:#ead9d5;--launch-ink:#854b42}
.irin-launch-item[data-app=notes]{--launch-bg:#efebe5;--launch-border:#e4ded5;--launch-ink:#6a5542}
.irin-launch-item[data-app=drive]{--launch-bg:#e5ecee;--launch-border:#dbe4e6;--launch-ink:#395d65}
.irin-launch-item[data-app=countdown]{--launch-bg:#f0e7e9;--launch-border:#e5dce0;--launch-ink:#79505e}
:root[data-theme=dark] .irin-launch-panel{box-shadow:0 8px 26px rgba(0,0,0,.18)}
:root[data-theme=dark] .irin-launch-icon{box-shadow:inset 0 1px 0 rgba(255,255,255,.06),0 3px 10px rgba(0,0,0,.14)}
:root[data-theme=dark] .irin-launch-item[data-app=diary]{--launch-bg:#29362d;--launch-border:#35463a;--launch-ink:#b8d5be}
:root[data-theme=dark] .irin-launch-item[data-app=ledger]{--launch-bg:#3b3426;--launch-border:#4c4230;--launch-ink:#e0cba0}
:root[data-theme=dark] .irin-launch-item[data-app=subscriptions]{--launch-bg:#352c44;--launch-border:#443951;--launch-ink:#d1bee8}
:root[data-theme=dark] .irin-launch-item[data-app=pics]{--launch-bg:#283342;--launch-border:#364356;--launch-ink:#b9cee8}
:root[data-theme=dark] .irin-launch-item[data-app=pomodoro]{--launch-bg:#3f2a28;--launch-border:#513632;--launch-ink:#e9b5ad}
:root[data-theme=dark] .irin-launch-item[data-app=notes]{--launch-bg:#3c3128;--launch-border:#4b3e31;--launch-ink:#ddc8b3}
:root[data-theme=dark] .irin-launch-item[data-app=drive]{--launch-bg:#27383c;--launch-border:#34494f;--launch-ink:#b5d6dd}
:root[data-theme=dark] .irin-launch-item[data-app=countdown]{--launch-bg:#3c2c33;--launch-border:#503b44;--launch-ink:#dfbbc9}
.irin-launch-item:focus-visible{outline:2px solid var(--irin-text)}
@media (hover:hover) and (pointer:fine){.irin-launch-item:hover .irin-launch-icon{transform:translateY(-3px);box-shadow:0 9px 18px rgba(24,24,27,.10)}.irin-launch-item:hover .irin-launch-label{color:var(--launch-ink)}}
.irin-launch-item:active .irin-launch-icon{transform:scale(.94)}
@media(max-width:820px){
 .irin-home.irin-launcher{max-width:480px;padding:28px max(16px,env(safe-area-inset-right,0px)) 30px max(16px,env(safe-area-inset-left,0px));}
 .irin-launcher .irin-launch-heading{margin-bottom:20px}.irin-launcher .irin-launch-heading h1{font-size:26px}
 .irin-launch-panel{border-radius:24px;padding:22px 10px 24px;box-shadow:var(--irin-shadow)}
 .irin-launch-grid{column-gap:4px;row-gap:25px}
 .irin-launch-item{min-height:91px;gap:9px;padding:3px 0;border-radius:12px}
 .irin-launch-icon{width:clamp(50px,15.4vw,70px);height:clamp(50px,15.4vw,70px);border-radius:clamp(15px,4.7vw,21px)}
 .irin-launch-icon svg{width:clamp(25px,7.6vw,32px);height:clamp(25px,7.6vw,32px)}
 .irin-launch-label{font-size:14px;line-height:1.4;font-weight:550}
}
@media(max-width:350px){.irin-home.irin-launcher{padding-inline:10px}.irin-launch-panel{padding-inline:5px}.irin-launch-grid{column-gap:3px}.irin-launch-label{font-size:13px}}
@media(prefers-reduced-motion:reduce){.irin-launch-icon{transition:none}.irin-launch-item:hover .irin-launch-icon,.irin-launch-item:active .irin-launch-icon{transform:none}}
`;
function dashboard() {
  const apps=Object.entries(MODULES).map(([name,m])=>`<a class="irin-launch-item" data-app="${name}" href="/${name}"><span class="irin-launch-icon" aria-hidden="true">${navIcon(name)}</span><span class="irin-launch-label">${m.title}</span></a>`).join('');
  return new Response(`<!doctype html><html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover"><title>Irin</title><link rel="icon" href="/favicon.svg">${pwaHead()}<style>${HOME_STYLE}</style></head><body data-module="home">${navigation()}<main class="irin-home irin-launcher"><header class="irin-launch-heading"><h1 id="irin-workspace-title">工作台</h1></header><nav class="irin-launch-panel" aria-labelledby="irin-workspace-title"><div class="irin-launch-grid">${apps}</div></nav></main></body></html>`, {headers:PWA_SHELL_HEADER});
}
async function modulePage(request, env, name) {
  const url = new URL(request.url);
  url.pathname = '/' + name + '/app.html';
  const asset = await env.ASSETS.fetch(new Request(url, {method:'GET'}));
  if (!asset.ok) return asset;
  const html = (await asset.text())
    .replace(/<link\b[^>]*\brel=["']manifest["'][^>]*>/gi, '')
    .replace(/<meta\b[^>]*\bname=["'](?:theme-color|mobile-web-app-capable|apple-mobile-web-app-capable|apple-mobile-web-app-status-bar-style|apple-mobile-web-app-title)["'][^>]*>/gi, '')
    .replace('</head>', pwaHead()+'</head>')
    .replace(/<body([^>]*)>/i, '<body$1 data-module="'+name+'">'+navigation(name));
  return new Response(request.method==='HEAD'?null:html, {headers:(['notes','pomodoro','countdown'].includes(name))?PWA_SHELL_HEADER:headers});
}
// Noto Serif SC is OFL-licensed. Fetch only the fixed font family via this origin;
// no browser cookies, user data or arbitrary upstream URL can be forwarded.
async function songFont(request, ctx) {
  const url = new URL(request.url);
  if (!["GET", "HEAD"].includes(request.method)) return new Response("Method not allowed", {status:405});
  const isCss = url.pathname === "/fonts/song.css";
  const file = url.pathname.match(/^\/fonts\/noto-serif-sc\/(v[0-9]+\/[A-Za-z0-9_.-]+\.woff2)$/);
  if (!isCss && !file) return new Response("Not found", {status:404});
  const key = new Request(url.origin + url.pathname);
  const cache = caches.default;
  const cached = await cache.match(key);
  if (cached) return request.method === "HEAD" ? new Response(null, {status:cached.status,headers:cached.headers}) : cached;
  const h = new Headers({"Access-Control-Allow-Origin":"*","X-Content-Type-Options":"nosniff","Cache-Control":isCss?"public, max-age=86400":"public, max-age=31536000, immutable","Content-Type":isCss?"text/css; charset=utf-8":"font/woff2"});
  try {
    const source = isCss ? "https://fonts.googleapis.com/css2?family=Noto+Serif+SC:wght@400..700&display=swap" : "https://fonts.gstatic.com/s/notoserifsc/"+file[1];
    const upstream = await fetch(source, {headers:{"User-Agent":"Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36"},signal:AbortSignal.timeout(8000),cf:{cacheEverything:true,cacheTtl:isCss?86400:31536000}});
    if (!upstream.ok) throw new Error("font upstream unavailable");
    let body;
    if (isCss) {
      body = (await upstream.text()).replace(/url\(\s*["']?https:\/\/fonts\.gstatic\.com\/s\/notoserifsc\/(v[0-9]+\/[A-Za-z0-9_.-]+\.woff2)["']?\s*\)/g,"url(/fonts/noto-serif-sc/$1)");
      if (!body.includes("url(/fonts/noto-serif-sc/") || /url\(\s*["']?https?:/i.test(body)) throw new Error("unexpected font stylesheet");
      body = "/* Noto Serif SC, SIL Open Font License 1.1: https://github.com/google/fonts/tree/main/ofl/notoserifsc */\n" + body;
    } else { body = upstream.body; }
    const response = new Response(body,{status:200,headers:h});
    ctx?.waitUntil(cache.put(key,response.clone()).catch(()=>{}));
    return request.method==="HEAD"?new Response(null,{status:200,headers:h}):response;
  } catch {
    h.set("Cache-Control","no-store");
    return new Response(isCss?"/* System Songti fallback */":"Font temporarily unavailable",{status:isCss?200:503,headers:h});
  }
}
// Only existing, intentionally public image-host objects can be served on this separate hostname.
// Diary/private backup prefixes are never reachable here.
async function publicMedia(request, env) {
  const url = new URL(request.url);
  if (url.pathname === '/api/upload' && request.method === 'POST' && env.PICS_API_TOKEN) {
    const token = request.headers.get('Authorization') || request.headers.get('X-API-Key');
    if (!token) return new Response('Unauthorized',{status:401});
    // The image worker requires the token to match before accepting an upload.
    const clean = new Headers(request.headers);
    clean.delete('Cookie'); clean.delete('Cf-Access-Jwt-Assertion');
    return pics.fetch(new Request(request,{headers:clean}), moduleEnv(env,'pics'));
  }
  if (!['GET','HEAD'].includes(request.method)) return new Response('Not found',{status:404});
  const match = url.pathname.match(/^\/([a-f0-9]{32}\.(?:png|jpg|jpeg|gif|webp|avif|heic|mov|3gp|mp4|webm|mkv|ogv|avi|bmp|ico|svg))$/);
  if (!match) return new Response('Not found',{status:404});
  const key = match[1];
  if (!await env.DB.prepare('SELECT 1 FROM images WHERE r2_key = ?').bind(key).first()) return new Response('Not found',{status:404});
  const range = request.headers.get('range');
  const obj = request.method === 'HEAD' ? await env.STORAGE.head('pics/'+key) : await env.STORAGE.get('pics/'+key,range?{range:request.headers}:undefined);
  if (!obj) return new Response('Not found',{status:404});
  const h = new Headers();
  obj.writeHttpMetadata(h);
  h.set('etag',obj.httpEtag);
  h.set('cache-control','public, max-age=31536000, immutable');
  h.set('accept-ranges','bytes');
  h.set('x-content-type-options','nosniff');
  h.set('content-security-policy',"default-src 'none'; style-src 'unsafe-inline'; sandbox");
  h.set('access-control-allow-origin','*');
  if (request.headers.get('if-none-match') === obj.httpEtag && !range) return new Response(null,{status:304,headers:h});
  if(range && obj.range && typeof obj.range.offset==='number'){
    const start=obj.range.offset,len=obj.range.length??obj.size-start;
    h.set('content-range',`bytes ${start}-${start+len-1}/${obj.size}`);
    h.set('content-length',String(len));
    return new Response(request.method==='HEAD'?null:obj.body,{status:206,headers:h});
  }
  h.set('content-length',String(obj.size));
  return new Response(request.method==='HEAD'?null:obj.body,{headers:h});
}
export default {
  async fetch(request, env, ctx) {
    const url = new URL(request.url);
    if (url.hostname === 's.example.invalid') return drive.publicFetch(request,env);
    if (url.hostname === 'assets.example.invalid') return url.pathname.startsWith('/fonts/') ? songFont(request,ctx) : publicMedia(request,env);
    if (url.hostname !== 'app.example.invalid') return new Response('Not found', {status:404});
    const auth = await authenticateRequest(request, env);
    if (!auth.ok) return new Response('Authentication required', {status:auth.status||401,headers:{'Cache-Control':'no-store'}});
    if (!['GET','HEAD','OPTIONS'].includes(request.method)) {
      const origin=request.headers.get('Origin');
      if ((origin&&origin!==url.origin)||request.headers.get('Sec-Fetch-Site')==='cross-site') return new Response('Forbidden',{status:403});
    }
    if (url.pathname === '/') return dashboard();
    if(PWA_ASSETS.has(url.pathname)&&['GET','HEAD'].includes(request.method))return pwaAsset(request,env);
    if (url.pathname === '/favicon.svg') return new Response('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64"><rect width="64" height="64" rx="14" fill="#18181b"/><path fill="#fafafa" d="M28 25h8v24h-8zm0-11h8v7h-8z"/></svg>',{headers:{'content-type':'image/svg+xml'}});
    if (url.pathname === '/shared.css'||url.pathname === '/shared.js') return env.ASSETS.fetch(request);
    const match=url.pathname.match(/^\/([^/]+)(\/.*)?$/);
    const name=match?.[1];
    if(!name||!Object.hasOwn(MODULES,name))return new Response('Not found',{status:404});
    const rest=match[2]||'';
    if(name==='pics' && rest==='/api/client-token' && request.method==='GET') {
      return Response.json({token:env.PICS_API_TOKEN||null},{headers:{'Cache-Control':'private, no-store'}});
    }
    if(rest.startsWith('/api/')){
      const target=new URL(url);target.pathname=rest;
      return MODULES[name].worker.fetch(new Request(target,request),moduleEnv(env,name),ctx);
    }
    if(!['GET','HEAD'].includes(request.method))return new Response('Method not allowed',{status:405});
    if(rest==='/manifest.json'){const target=new URL('/manifest.webmanifest',url);return pwaAsset(new Request(target,{method:request.method}),env);}
    if(!rest||rest==='/'||rest==='/view/'||rest==='/view'||rest==='/app.html')return modulePage(request,env,name);
    if((name==='pomodoro'||name==='notes')&&rest==='/sw.js'){
      const response=await env.ASSETS.fetch(request);
      const h=new Headers(response.headers);h.set('Service-Worker-Allowed','/'+name);h.set('Cache-Control','no-cache');
      return new Response(response.body,{status:response.status,headers:h});
    }
    return env.ASSETS.fetch(request);
  },
  async scheduled(controller,env,ctx){
    if(controller.cron==='0 20 * * *'){ctx.waitUntil(drive.maintenance(moduleEnv(env,'drive')).catch(e=>console.error('drive maintenance failed',e.message)));return ledger.scheduled(controller,moduleEnv(env,'ledger'),ctx);}
    return diary.scheduled(controller,moduleEnv(env,'diary'),ctx);
  },
};
