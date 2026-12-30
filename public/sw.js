// Irin's only app-wide service worker. Never cache API responses, downloads,
// user images or private files. Only static resources and verified empty shells.
const CACHE = 'irin-pwa-shell-20261231-paper23';
const RELEASE = 'paper23';
const SHELLS = new Set(['/', '/notes', '/pomodoro', '/countdown']);
const MODULES = new Set(['diary','ledger','subscriptions','pics','pomodoro','notes','drive','countdown']);
const OFFLINE = '/pwa/offline.html';
const STATIC = new Map([
  [OFFLINE, /text\/html/i], ['/manifest.webmanifest?v=ink1', /(?:application\/manifest\+json|application\/json)/i],
  ['/favicon.svg?v=ink1', /image\/svg\+xml/i], ['/pwa/icon-192.png?v=ink1', /image\/png/i], ['/pwa/icon-512.png?v=ink1', /image\/png/i], ['/pwa/maskable-512.png?v=ink1', /image\/png/i], ['/pwa/apple-touch-icon.png?v=ink1', /image\/png/i],
  ['/pics/upload-progress.js?v=1', /javascript|ecmascript/i], ['/pics/upload-progress.css?v=1', /text\/css/i],
  ['/router.js?v=paper23', /javascript|ecmascript/i], ['/shared.css?v=paper23', /text\/css/i], ['/ui.css?v=paper23', /text\/css/i], ['/shared.js?v=paper23', /javascript|ecmascript/i],
  ['/notes/styles.css?v=paper23', /text\/css/i], ['/notes/app.js?v=paper23', /javascript|ecmascript/i], ['/notes/markdown.js?v=paper23', /javascript|ecmascript/i], ['/notes/storage.js?v=paper23', /javascript|ecmascript/i], ['/notes/icon.svg', /image\/svg\+xml/i],
  ['/countdown/styles.css?v=paper23', /text\/css/i], ['/countdown/app.js?v=paper23', /javascript|ecmascript/i], ['/countdown/dates.js?v=paper23', /javascript|ecmascript/i],
  ['/pomodoro/styles.css?v=paper23', /text\/css/i], ['/pomodoro/app.js?v=paper23', /javascript|ecmascript/i], ['/pomodoro/timer-core.js?v=paper23', /javascript|ecmascript/i], ['/pomodoro/tick.js?v=paper23', /javascript|ecmascript/i], ['/pomodoro/icon.svg', /image\/svg\+xml/i],
]);
 // Only tagged, immutable source files are cache-first. Keep the existing
 // offline shells network-first and do not cache any additional HTML.
 for(const module of MODULES)STATIC.set('/'+module+'/fragment?v='+RELEASE,/text\/html/i);
 const PRECACHE = [...STATIC.keys()].filter(k=>!k.includes('/fragment?')||['notes','countdown','pomodoro'].some(m=>k.startsWith('/'+m+'/')));
 for (const module of MODULES) {
   STATIC.set('/'+module+'/styles.css?v='+RELEASE,/text\/css/i);
   STATIC.set('/'+module+'/app.js?v='+RELEASE,/javascript|ecmascript/i);
 }
 const HELPERS = {
   diary:['markdown.js'],
   notes:['markdown.js','storage.js'],
   countdown:['dates.js'],
   pomodoro:['timer-core.js','tick.js'],
   subscriptions:['lib/dates.js'],
 };
 for(const [module,paths] of Object.entries(HELPERS)){
   for(const path of paths) STATIC.set('/'+module+'/'+path+'?v='+RELEASE,/javascript|ecmascript/i);
 }
 const CACHE_FIRST = new Set([...STATIC.keys()].filter(k=>k.endsWith('?v='+RELEASE)));
 // Warm only immutable, explicitly allowed program files. No API responses,
 // authenticated documents beyond the existing offline shells, or user media.
 const warming = new Map();
 async function warmAsset(cache,key){
   if(!CACHE_FIRST.has(key)||isValid(await cache.match(key),key))return;
   if(warming.has(key))return warming.get(key);
   const job=(async()=>{
     const r=await fetch(key,{credentials:'same-origin',redirect:'error',priority:'low'});
     if(isValid(r,key))await cache.put(key,r);
   })().catch(()=>{}).finally(()=>warming.delete(key));
   warming.set(key,job);
   return job;
 }
 async function warmRoute(module){
   if(!MODULES.has(module))return;
   const cache=await caches.open(CACHE);
   const paths=['fragment','styles.css','app.js',...(HELPERS[module]||[])];
   // Two at a time: do not flood the network or Workers account on tap.
   for(let i=0;i<paths.length;i+=2){
     await Promise.all(paths.slice(i,i+2).map(p=>warmAsset(cache,'/'+module+'/'+p+'?v='+RELEASE)));
   }
 }
 function isIrinCache(name) {return name.startsWith('irin-pwa-shell-')||name.startsWith('irin-notes-shell-')||name.startsWith('irin-pomodoro-shell-');}
function pathForNavigation(path){
  if(path==='/')return '/';
  const match=path.match(/^\/([^/]+)(?:\/|\/view\/?|\/app\.html)?$/);
  return match&&MODULES.has(match[1])?'/'+match[1]:null;
}
function isValid(response,key){
  if(!response||!response.ok||response.redirected||response.type==='opaque'||response.type==='opaqueredirect')return false;
  const ct=response.headers.get('content-type')||'';
  if(key.includes('/fragment?'))return ct.includes('text/html')&&response.headers.get('X-Irin-Fragment')===key.split('/')[1]&&response.headers.get('X-Irin-Release')===RELEASE;
  if(key.endsWith('?v='+RELEASE)&&response.headers.get('X-Irin-Release')!==RELEASE)return false;
  return SHELLS.has(key)?ct.includes('text/html')&&response.headers.get('X-Irin-PWA-Shell')==='1'&&response.headers.get('X-Irin-Release')===RELEASE:!!STATIC.get(key)?.test(ct);
}
const CORE=[ '/',OFFLINE,'/manifest.webmanifest?v=ink1','/favicon.svg?v=ink1','/shared.css?v='+RELEASE,'/ui.css?v='+RELEASE,'/shared.js?v='+RELEASE,'/router.js?v='+RELEASE,'/pics/upload-progress.css?v=1'];
async function deleteCaches(all=false){
  const names=(await caches.keys()).filter(isIrinCache);
  const old=names.filter(name=>name.startsWith('irin-pwa-shell-')&&name!==CACHE).sort().reverse();
  const keep=all?[]:[CACHE,...old.slice(0,1)];
  await Promise.all(names.filter(k=>!keep.includes(k)).map(k=>caches.delete(k)));
}
let filling=null,loggedOut=false;
async function precache(keys){
  if(loggedOut)return keys;
  const cache=await caches.open(CACHE),failed=[];
  // Bounded network concurrency; reuse fetched immutable resources.
  for(let i=0;i<keys.length;i+=3)await Promise.all(keys.slice(i,i+3).map(async key=>{
    try{if(loggedOut)throw new Error('Logged out');if(isValid(await cache.match(key),key))return;
      const r=await fetch(key,{credentials:'same-origin',redirect:'error',priority:'low'});
      if(!isValid(r,key))throw new Error('Unavailable');
      if(loggedOut)throw new Error('Logged out');await cache.put(key,r);
    }catch{failed.push(key);}
  }));
  return failed;
}
self.addEventListener('install',event=>event.waitUntil((async()=>{try{await precache(CORE);}catch{}await self.skipWaiting();})()));
self.addEventListener('activate',event=>event.waitUntil((async()=>{try{await deleteCaches();}catch{}try{await self.registration.navigationPreload?.enable();}catch{}await self.clients.claim();})()));
self.addEventListener('message',event=>{
  if(event.data?.type==='IRIN_LOGOUT'){loggedOut=true;event.waitUntil(deleteCaches(true));}
  if(event.data?.type==='IRIN_WARM_ROUTE'&&event.data.release===RELEASE)event.waitUntil(warmRoute(event.data.module));
  if(event.data?.type==='IRIN_ENSURE_CACHE'&&event.data.release===RELEASE)event.waitUntil((async()=>{
    loggedOut=false;
    if(!filling)filling=precache([...new Set([...CORE,...SHELLS,...PRECACHE])]).finally(()=>{filling=null;});
    const missing=await filling;
    event.source?.postMessage({type:'IRIN_CACHE_READY',release:RELEASE,ready:missing.length===0});
  })());
});
self.addEventListener('notificationclick',event=>{
  if(event.notification.tag!=='irin-pomodoro')return;
  event.notification.close();
  event.waitUntil((async()=>{const tabs=await self.clients.matchAll({type:'window',includeUncontrolled:true});const tab=tabs.find(c=>new URL(c.url).pathname.startsWith('/pomodoro'));if(tab)return tab.focus();return self.clients.openWindow('/pomodoro');})());
});
function offlineUnavailable(){return new Response('当前离线，请联网后重试。',{status:503,headers:{'Content-Type':'text/plain; charset=utf-8','Cache-Control':'no-store'}});}
async function respond(request,key,navigation,preload){
  try{
    if(!navigation&&CACHE_FIRST.has(key)){
      const cached=await (await caches.open(CACHE)).match(key);
      if(isValid(cached,key))return cached;
    }
    const response=(navigation&&preload?await preload.catch(()=>undefined):undefined)||await fetch(request);
    if(isValid(response,key)){try{await (await caches.open(CACHE)).put(key,response.clone());}catch{}}
    // Never serve a cached authenticated shell on an HTTP error or login redirect.
    return response;
  }catch{
    let cache;try{cache=await caches.open(CACHE);}catch{return offlineUnavailable();}
    if((!navigation||SHELLS.has(key))){const cached=await cache.match(key);if(isValid(cached,key))return cached;}
    return navigation?(await cache.match(OFFLINE)||offlineUnavailable()):offlineUnavailable();
  }
}
self.addEventListener('fetch',event=>{
  const request=event.request,u=new URL(request.url);
  if(request.method!=='GET'||u.origin!==self.location.origin)return;
  if(u.pathname==='/cdn-cgi/access/logout'&&request.mode==='navigate'){
    event.respondWith((async()=>{loggedOut=true;await deleteCaches(true);return fetch(request);})());return;
  }
  if(request.mode==='navigate'){
    const key=pathForNavigation(u.pathname);
    if(key)event.respondWith(respond(request,key,true,event.preloadResponse));
    return;
  }
  const key=u.pathname+u.search;
  if(STATIC.has(key)){event.respondWith(respond(request,key,false));return;}
  const oldVersion=u.searchParams.get('v');
  if(oldVersion&&/^paper[0-9]+$/.test(oldVersion)&&oldVersion!==RELEASE&&CACHE_FIRST.has(u.pathname+'?v='+RELEASE)&&u.search==='?v='+oldVersion){
    event.respondWith((async()=>{for(const name of (await caches.keys()).filter(n=>n.startsWith('irin-pwa-shell-')&&n.endsWith('-'+oldVersion))){const hit=await (await caches.open(name)).match(key);if(hit&&!hit.redirected&&hit.ok)return hit;}return fetch(request);})());
  }
});
