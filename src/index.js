import {pair} from './api/pair.js';
import {belongings} from './api/belongings.js';
import {voice} from './api/voice.js';
import {planDraft} from './ledger/ai.js';
import diary from './diary/worker.js';
import ledger from './ledger/worker.js';
import subscriptions from './subscriptions/index.js';
import pics from './pics/worker.mjs';
import pomodoro from './pomodoro/worker.js';
import notes from './notes/worker.js';
import drive from './drive/worker.js';
import countdown from './countdown/worker.js';
import { nativeAPI, failure as apiFailure } from './api/v1.js';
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
function brandLogo(){return `<svg aria-hidden="true" focusable="false" xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64"><rect width="64" height="64" rx="15" fill="#293a30"/><circle cx="20.5" cy="17.5" r="4.3" fill="#bdd1b7"/><g fill="none" stroke="#fffdf4" stroke-width="5.6" stroke-linecap="round" stroke-linejoin="round"><path d="M20.5 29V47"/><path d="M35 47V34C35 26 40 22.5 48 22.5"/></g></svg>`;}
function navIcon(name){return `<svg aria-hidden="true" width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">${navPaths[name]||navPaths.home}</svg>`;}
function navigation(active = '') {
  const links = [{key:'home',title:'首页',href:'/'},...Object.entries(MODULES).map(([key,m])=>({key,title:m.title,href:'/'+key}))];
  const current=active||'home',overflow=links;
  return `<span hidden inert><span class="irin-brandname"></span><span class="irin-mobile-title"></span></span>
  <div class="irin-mainactions"><button type="button" id="irin-theme" aria-label="切换明暗主题"></button></div>
  <button id="irin-more" type="button" aria-label="切换应用" aria-haspopup="dialog" aria-controls="irin-app-sheet" aria-expanded="false">ir</button>
  <dialog class="irin-app-sheet" id="irin-app-sheet" aria-labelledby="irin-sheet-title"><div class="irin-sheet-grip" aria-hidden="true"></div><header class="irin-sheet-head"><h2 id="irin-sheet-title">更多应用</h2><button class="irin-action" type="button" id="irin-sheet-close" aria-label="关闭">×</button></header><div class="irin-sheet-list">${overflow.map(l=>`<a href="${l.href}" class="irin-sheet-link" ${current===l.key?'aria-current="page"':''}><span class="irin-sheet-icon">${navIcon(l.key)}</span><span>${l.title}</span><span aria-hidden="true" class="irin-sheet-chevron">›</span></a>`).join('')}<button class="irin-sheet-link" id="ir-settings" aria-expanded="false">⚙　设置</button></div>
  <div id="ir-options" hidden><label>外观<select id="ir-mode"><option value="auto">跟随系统</option><option value="light">浅色</option><option value="dark">深色</option></select></label>
  <label>主题色<select id="ir-tone"><option>松绿</option><option>靛蓝</option><option>赤陶</option><option>紫藤</option></select></label>
  <label>字号<select id="ir-size"><option>标准</option><option>大</option><option>特大</option></select></label></div><a class="irin-sheet-link" href="/localsend"><span class="irin-sheet-icon">⇄</span>局域网互传</a><button type="button" class="irin-sheet-link irin-install" id="irin-install" hidden><span class="irin-sheet-icon" aria-hidden="true">${navIcon('install')}</span><span>安装 Irin</span></button><a class="irin-sheet-exit" href="/cdn-cgi/access/logout">${navIcon('exit')}<span>退出登录</span></a></dialog>`;
}
const PWA_SHELL_HEADER = { ...headers, 'X-Irin-PWA-Shell': '1' };
const PWA_ASSETS = new Set(['/sw.js','/manifest.webmanifest','/favicon.svg','/pwa/offline.html','/pwa/icon-192.png','/pwa/icon-512.png','/pwa/maskable-512.png','/pwa/apple-touch-icon.png']);
const THEME_INIT = '<script>try{var t=localStorage.getItem("irin_theme");document.documentElement.dataset.theme=t==="dark"||t==="light"?t:matchMedia("(prefers-color-scheme: dark)").matches?"dark":"light"}catch{}</script>';
function pwaHead() {
  return '<meta name="theme-color" id="irin-theme-color" content="#f2f5f7"><meta name="mobile-web-app-capable" content="yes"><meta name="apple-mobile-web-app-capable" content="yes"><meta name="apple-mobile-web-app-title" content="Irin"><meta name="apple-mobile-web-app-status-bar-style" content="default"><link rel="icon" type="image/svg+xml" href="/favicon.svg?v=ink1"><link rel="manifest" href="/manifest.webmanifest?v=ink1" crossorigin="use-credentials"><link rel="apple-touch-icon" sizes="180x180" href="/pwa/apple-touch-icon.png?v=ink1"><link rel="preconnect" href="https://assets.irin.im" crossorigin="anonymous"><link rel="preload" as="style" href="https://assets.irin.im/fonts/song.css" crossorigin="anonymous" onload="this.onload=null;this.rel=\'stylesheet\'"><noscript><link rel="stylesheet" href="https://assets.irin.im/fonts/song.css" crossorigin="anonymous"></noscript><link rel="stylesheet" href="/shared.css?v=mist18"><link rel="stylesheet" href="/ui.css?v=mist18"><script defer src="/shared.js?v=mist18"></script><style>html:root body[data-module]{--ir-top:calc(8px + env(safe-area-inset-top,0px));--irin-bar-height:calc(var(--ir-top) + 48px)!important;--irin-dock-space:env(safe-area-inset-bottom,0px)!important}html body[data-module]>#irin-more{position:fixed!important;top:var(--ir-top)!important;bottom:auto!important;left:calc(12px + env(safe-area-inset-left,0px))!important;right:auto!important;transform:none!important;display:grid!important;place-items:center;width:42px!important;height:42px!important;margin:0!important;padding:0!important;border:0;border-radius:14px;background:var(--irin-accent);color:var(--irin-accent-fg);font:bold 23px Georgia,serif;z-index:90;cursor:pointer}body[data-module]>.irin-mainactions{position:fixed;top:var(--ir-top);right:calc(12px + env(safe-area-inset-right,0px));z-index:89;display:flex;align-items:center;gap:8px;max-width:calc(100vw - 80px)}body[data-module]>.irin-mainactions>#irin-theme{display:none!important}body[data-module]:not([data-module=home])>.irin-mainactions{position:relative;top:auto;right:auto;margin-left:auto;padding-right:14px;min-height:var(--irin-bar-height);flex:none}body[data-module=home]>.irin-mainactions{display:flex}body[data-module=home]>.irin-mainactions>#irin-theme{display:grid!important}body[data-module=home] .irin-launcher{padding-top:max(12px,env(safe-area-inset-top,0px))}@media(max-width:820px){body[data-module=home] .irin-launcher{padding-top:var(--irin-bar-height)!important}}</style>';
}
const PROGRAM_REV = 'mist18';
async function staticProgram(request,env) {
  const url = new URL(request.url);
  // Release-tagged, allowlisted public source files can be cached privately
  // on the device. HTML, API responses, downloads and user media never enter here.
  const allowed = /^(?:\/(?:shared\.(?:css|js)|ui\.css|router\.js)|\/(?:diary|ledger|subscriptions|pics|pomodoro|notes|drive|countdown)\/(?:app\.js|styles\.css)|\/(?:diary\/markdown|notes\/(?:markdown|storage)|countdown\/dates|pomodoro\/(?:timer-core|tick)|subscriptions\/lib\/dates)\.js)$/.test(url.pathname);
  if(allowed && url.searchParams.has('v') && url.searchParams.get('v')!==PROGRAM_REV)return new Response('Release changed',{status:409,headers:{'Cache-Control':'no-store','X-Irin-Release':PROGRAM_REV}});
  const response = await env.ASSETS.fetch(request);
  if (!response.ok || !allowed || url.search !== '?v='+PROGRAM_REV) return response;
  const h=new Headers(response.headers);
  h.set('Cache-Control','private, max-age=604800, immutable');
  h.set('X-Irin-Release',PROGRAM_REV);
  return new Response(request.method==='HEAD'?null:response.body,{status:response.status,headers:h});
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
body[data-module=home]{height:100vh;height:100dvh;min-height:0;display:flex;flex-direction:column;overflow:hidden;overscroll-behavior:none}
html:has(body[data-module=home]){height:100%;overflow:hidden;overscroll-behavior:none}
body[data-module=home]>.irin-mainbar{flex:none}
body[data-module=home] .irin-mainbar :is(.irin-brandname,.irin-mobile-title){font-size:22px}
body[data-module=home]>.irin-launcher,body[data-module=home]>.irin-route-view>.irin-launcher{flex:1;min-height:0;overflow-y:auto;overflow-x:hidden;overscroll-behavior-y:contain}
.irin-home.irin-launcher{max-width:980px;width:100%;margin:0 auto;padding:clamp(24px,4vw,48px) 24px 24px}
.irin-launch-heading{margin:0 0 20px}
.irin-launch-heading h1{font-size:clamp(24px,3vw,32px);line-height:1.4;font-weight:650;letter-spacing:-.04em;margin:0}
@media(max-width:820px){
  .irin-home.irin-launcher{max-width:520px;padding:12px var(--ui-gutter) 10px}
  .irin-launch-heading{margin-bottom:14px}
  .irin-launch-heading h1{font-size:25px}
}
`;
function homeMarkup() {
  const apps=Object.entries(MODULES).map(([name,m])=>`<a class="irin-launch-item" data-app="${name}" href="/${name}"><span class="irin-launch-icon" aria-hidden="true">${navIcon(name)}</span><span class="irin-launch-foot"><span class="irin-launch-label">${m.title}</span></span></a>`).join('');
  return `<main class="irin-home irin-launcher"><header class="mist-landscape">
    <div><h1>Irin 工作台</h1><time class="mist-date"></time></div><a class="mist-send" href="/localsend">⇄ 互传</a>
    <svg viewBox="0 0 640 200" preserveAspectRatio="none" aria-hidden="true">
      <path opacity=".18" d="M0 195 Q80 178 122 149 T206 126 Q241 122 275 97 T340 84 Q383 99 430 84 T503 62 Q534 57 562 41 T640 30V200H0Z"/>
      <path opacity=".36" d="M45 200 Q144 182 192 155 T296 135 Q345 132 401 102 T485 91 Q524 107 578 79 T640 66V200Z"/>
      <path opacity=".65" d="M187 200 Q247 185 292 162 T392 150 Q428 161 492 132 T564 106 Q606 100 640 74V200Z"/>
      <path d="M344 200 Q410 170 480 168 T590 139 L640 118V200Z"/>
    </svg>
  </header><details class="ir-agenda"><summary>日历与安排</summary><section id="ir-plan" aria-label="日历"><div><header><button aria-label="上个月">‹</button><button aria-label="回到今天"></button><button aria-label="下个月">›</button></header><div id="ir-days"></div></div><aside><strong></strong><div aria-live="polite"></div><button id="ir-add">添加安排</button></aside></section></details><nav class="irin-launch-panel" aria-label="工作台应用"><div class="irin-launch-grid">${apps}</div></nav></main>`;
}
// All routes share one stable document. Fragments contain only bundled static
// markup; no database, media, token, or API response is embedded in the shell.
const markupCache = new Map();
async function moduleMarkup(request, env, name) {
  if(markupCache.has(name))return markupCache.get(name);
  const url = new URL(request.url);
  url.pathname = '/' + name + '/app.html'; url.search = '';
  const asset = await env.ASSETS.fetch(new Request(url, {method:'GET'}));
  if (!asset.ok) return null;
  const raw = await asset.text();
  const match = raw.match(/<body\b[^>]*>([\s\S]*?)<\/body>/i);
  if (!match) return null;
  const markup=match[1].replace(/<script\b[^>]*>[\s\S]*?<\/script>/gi, '');
  markupCache.set(name,markup);return markup;
}
async function spaShell(request, env, name='home') {
  const home=homeMarkup();
  const markup=name==='home'?home:await moduleMarkup(request,env,name);
  if(markup===null)return new Response('Module unavailable',{status:503,headers});
  const title=name==='home'?'主页':MODULES[name].title;
  const style=name==='home'?'':`<link id="irin-module-style" data-route-style="${name}" rel="stylesheet" href="/${name}/styles.css?v=${PROGRAM_REV}"><link rel="modulepreload" href="/${name}/app.js?v=${PROGRAM_REV}">`;
  const html=`<!doctype html><html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover"><title>${title} · Irin</title>${THEME_INIT}${style}<link rel="stylesheet" href="/pics/upload-progress.css?v=1">${pwaHead()}<style>${HOME_STYLE}.irin-route-view{display:contents}</style><script type="module" src="/router.js?v=${PROGRAM_REV}"></script></head><body data-module="${name}">${navigation(name==='home'?'':name)}<div class="irin-route-view" data-route="${name}">${markup}</div><template id="irin-home-template">${home}</template><noscript>请启用 JavaScript。</noscript></body></html>`;
  return new Response(request.method==='HEAD'?null:html,{headers:{...(['home','notes','pomodoro','countdown'].includes(name)?PWA_SHELL_HEADER:headers),'X-Irin-Release':PROGRAM_REV}});
}
async function spaFragment(request,env,name){
  const revision=new URL(request.url).searchParams.get('v');
  if(revision&&revision!==PROGRAM_REV)return new Response('Release changed',{status:409,headers:{'Cache-Control':'no-store','X-Irin-Release':PROGRAM_REV}});
  const markup=await moduleMarkup(request,env,name);
  if(markup===null)return new Response('Module unavailable',{status:503,headers});
  return new Response(request.method==='HEAD'?null:markup,{headers:{...headers,'Content-Type':'text/html; charset=utf-8','X-Irin-Fragment':name,'X-Irin-Release':PROGRAM_REV,'Cache-Control':new URL(request.url).search==='?v='+PROGRAM_REV?'private, max-age=604800, immutable':'private, no-store'}});
}
async function modulePage(request, env, name) {
  const url = new URL(request.url);
  url.pathname = '/' + name + '/app.html';
  const asset = await env.ASSETS.fetch(new Request(url, {method:'GET'}));
  if (!asset.ok) return asset;
  const html = (await asset.text())
    .replace(/<head([^>]*)>/i, '<head$1>'+THEME_INIT)
    .replace(/<link\b[^>]*\brel=["'](?:manifest|icon|shortcut icon)["'][^>]*>/gi, '')
    .replace(/<meta\b[^>]*\bname=["'](?:theme-color|mobile-web-app-capable|apple-mobile-web-app-capable|apple-mobile-web-app-status-bar-style|apple-mobile-web-app-title)["'][^>]*>/gi, '')
    // A release URL pins only public static program files, never API data.
    .replace(/((?:href|src)=["']\/[^"'?]+\.(?:css|js))(?:\?v=[^"']*)?(["'])/g, (all,path,quote)=>path.includes('/pics/upload-progress.')?all:path+'?v=mist18'+quote)
    .replace('</head>', (name==='diary'?'':`<link rel="modulepreload" href="/${name}/app.js?v=mist18">`)+pwaHead()+'</head>')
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
// The public resource hostname has a static landing page and the same logo as
// the authenticated app. Serve only these exact paths; never list R2/D1.
async function assetsLanding(request, env) {
  const url = new URL(request.url);
  if (!['GET','HEAD'].includes(request.method)) return new Response('Method not allowed',{status:405,headers:{Allow:'GET, HEAD'}});
  const isLogo = url.pathname === '/favicon.svg';
  const target = new URL(isLogo ? '/favicon.svg' : '/assets/intro.html',url.origin);
  const a = await env.ASSETS.fetch(new Request(target,{method:request.method}));
  if (!a.ok) return a;
  const h = new Headers(a.headers);
  h.set('content-type',isLogo?'image/svg+xml; charset=utf-8':'text/html; charset=utf-8');
  h.set('cache-control',isLogo?(url.search==='?v=ink1'?'public, max-age=31536000, immutable':'public, max-age=3600'):'public, max-age=300');
  h.set('x-robots-tag','noindex, nofollow');
  h.set('referrer-policy','no-referrer');
  h.set('x-content-type-options','nosniff');
  h.set('x-frame-options','DENY');
  h.set('content-security-policy',"default-src 'none'; style-src 'self' 'unsafe-inline'; img-src 'self'; font-src 'self'; object-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'");
  return new Response(request.method==='HEAD'?null:a.body,{status:a.status,headers:h});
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
    if (url.hostname === 's.irin.im') return drive.publicFetch(request,env);
    if (url.hostname === 'assets.irin.im') {
      if (url.pathname === '/' || url.pathname === '/favicon.svg') return assetsLanding(request,env);
      return url.pathname.startsWith('/fonts/') ? songFont(request,ctx) : publicMedia(request,env);
    }
    if (url.hostname !== 'app.irin.im') return new Response('Not found', {status:404});
    // The only unauthenticated route on the private app origin. Digital Asset
    // Links contains public Android signing metadata, never app/account data.
    if(url.pathname==='/.well-known/assetlinks.json'){
      if(!['GET','HEAD'].includes(request.method))return new Response('Method not allowed',{status:405,headers:{Allow:'GET, HEAD','Cache-Control':'no-store'}});
      const target=new URL('/.well-known/assetlinks.json',url.origin);
      const asset=await env.ASSETS.fetch(new Request(target,{method:'GET'}));
      if(!asset.ok)return new Response('Not found',{status:404,headers:{'Cache-Control':'no-store'}});
      return new Response(request.method==='HEAD'?null:asset.body,{headers:{'Content-Type':'application/json; charset=utf-8','Cache-Control':'public, max-age=300','X-Content-Type-Options':'nosniff'}});
    }
    const versioned=url.pathname==='/api/v1'||url.pathname.startsWith('/api/v1/');
    const auth = await authenticateRequest(request, env);
    if (!auth.ok&&versioned)return apiFailure(auth.status||401);
    if (!auth.ok) return new Response('Authentication required', {status:auth.status||401,headers:{'Cache-Control':'no-store'}});
    if (!['GET','HEAD','OPTIONS'].includes(request.method)) {
      const origin=request.headers.get('Origin');
      if ((origin&&origin!==url.origin)||request.headers.get('Sec-Fetch-Site')==='cross-site') return versioned?apiFailure(403):new Response('Forbidden',{status:403});
    }
    if(url.pathname==='/localsend/pair')return pair(request,env.DB,auth.email);
    if(['/localsend','/localsend/','/localsend/app.js'].includes(url.pathname)){
      const path=url.pathname.endsWith('.js')?url.pathname:'/localsend/page.txt';
      const asset=await env.ASSETS.fetch(new URL(path,url.origin).href);
      const h=new Headers(asset.headers);
      if(path.endsWith('.txt'))h.set('Content-Type','text/html; charset=utf-8');
      h.set('Cache-Control','private, no-store');
      h.set('Referrer-Policy','no-referrer');
      return new Response(request.method==='HEAD'?null:asset.body,{status:asset.status,headers:h});
    }
    if(url.pathname==='/api/v1/voice') return voice(request,env.AI);
    if(url.pathname==='/api/v1/belongings') return belongings(request,env.DB,auth.email);
    if(versioned)return nativeAPI(request,auth,(name,forward)=>MODULES[name].worker.fetch(forward,moduleEnv(env,name),ctx),input=>planDraft(moduleEnv(env,'ledger'),input));
    if (url.pathname === '/') return spaShell(request,env);
    if(PWA_ASSETS.has(url.pathname)&&['GET','HEAD'].includes(request.method))return pwaAsset(request,env);
    if (url.pathname === '/shared.css'||url.pathname === '/shared.js'||url.pathname === '/ui.css'||url.pathname === '/router.js') return staticProgram(request,env);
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
    if(rest==='/fragment')return spaFragment(request,env,name);
    if(!rest||rest==='/'||rest==='/view/'||rest==='/view'||rest==='/app.html')return url.searchParams.has('legacy')?modulePage(request,env,name):spaShell(request,env,name);
    if((name==='pomodoro'||name==='notes')&&rest==='/sw.js'){
      const response=await env.ASSETS.fetch(request);
      const h=new Headers(response.headers);h.set('Service-Worker-Allowed','/'+name);h.set('Cache-Control','no-cache');
      return new Response(response.body,{status:response.status,headers:h});
    }
    return staticProgram(request,env);
  },
  async scheduled(controller,env,ctx){
    ctx.waitUntil(env.DB.prepare('DELETE FROM irin_pair WHERE expires<=?').bind(Date.now()).run().catch(()=>console.warn('pair cleanup unavailable')));
    if(controller.cron==='0 20 * * *'){ctx.waitUntil(drive.maintenance(moduleEnv(env,'drive')).catch(e=>console.error('drive maintenance failed',e.message)));return ledger.scheduled(controller,moduleEnv(env,'ledger'),ctx);}
    return diary.scheduled(controller,moduleEnv(env,'diary'),ctx);
  },
};
