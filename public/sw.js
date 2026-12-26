// Irin's only app-wide service worker. Never cache API responses, downloads,
// user images or private files. Only static resources and verified empty shells.
const CACHE = 'irin-pwa-shell-20261226-paper14';
const RELEASE = 'paper14';
const SHELLS = new Set(['/', '/notes', '/pomodoro', '/countdown']);
const MODULES = new Set(['diary','ledger','subscriptions','pics','pomodoro','notes','drive','countdown']);
const OFFLINE = '/pwa/offline.html';
const STATIC = new Map([
  [OFFLINE, /text\/html/i], ['/manifest.webmanifest?v=ink1', /(?:application\/manifest\+json|application\/json)/i],
  ['/favicon.svg?v=ink1', /image\/svg\+xml/i], ['/pwa/icon-192.png?v=ink1', /image\/png/i], ['/pwa/icon-512.png?v=ink1', /image\/png/i], ['/pwa/maskable-512.png?v=ink1', /image\/png/i], ['/pwa/apple-touch-icon.png?v=ink1', /image\/png/i],
  ['/pics/upload-progress.js?v=1', /javascript|ecmascript/i], ['/pics/upload-progress.css?v=1', /text\/css/i],
  ['/router.js?v=paper14', /javascript|ecmascript/i], ['/shared.css?v=paper14', /text\/css/i], ['/ui.css?v=paper14', /text\/css/i], ['/shared.js?v=paper14', /javascript|ecmascript/i],
  ['/notes/styles.css?v=paper14', /text\/css/i], ['/notes/app.js?v=paper14', /javascript|ecmascript/i], ['/notes/markdown.js?v=paper14', /javascript|ecmascript/i], ['/notes/storage.js?v=paper14', /javascript|ecmascript/i], ['/notes/icon.svg', /image\/svg\+xml/i],
  ['/countdown/styles.css?v=paper14', /text\/css/i], ['/countdown/app.js?v=paper14', /javascript|ecmascript/i], ['/countdown/dates.js?v=paper14', /javascript|ecmascript/i],
  ['/pomodoro/styles.css?v=paper14', /text\/css/i], ['/pomodoro/app.js?v=paper14', /javascript|ecmascript/i], ['/pomodoro/timer-core.js?v=paper14', /javascript|ecmascript/i], ['/pomodoro/tick.js?v=paper14', /javascript|ecmascript/i], ['/pomodoro/icon.svg', /image\/svg\+xml/i],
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
  if(key.includes('/fragment?'))return ct.includes('text/html')&&response.headers.get('X-Irin-Fragment')===key.split('/')[1];
  return SHELLS.has(key)?ct.includes('text/html')&&response.headers.get('X-Irin-PWA-Shell')==='1':!!STATIC.get(key)?.test(ct);
}
async function deleteCaches(all=false){await Promise.all((await caches.keys()).filter(k=>isIrinCache(k)&&(all||k!==CACHE)).map(k=>caches.delete(k)));}
async function precache(missingOnly=false){
  const cache=await caches.open(CACHE);
  const keys=[...SHELLS,...PRECACHE];
  const results=await Promise.allSettled(keys.map(async key=>{
    if(missingOnly&&await cache.match(key))return;
    const r=await fetch(key,{credentials:'same-origin',cache:'reload',redirect:'error'});
    if(!isValid(r,key))throw new Error('Invalid shell/asset: '+key);
    await cache.put(key,r);
  }));
  // Installation itself remains available even if a resource is temporarily
  // unavailable. Missing static assets are retried on the next online launch.
  return results.flatMap((r,i)=>r.status==='rejected'?[keys[i]]:[]);
}
self.addEventListener('install',event=>event.waitUntil((async()=>{try{await precache();}catch{}await self.skipWaiting();})()));
self.addEventListener('activate',event=>event.waitUntil((async()=>{try{await deleteCaches();}catch{}try{await self.registration.navigationPreload?.enable();}catch{}await self.clients.claim();})()));
self.addEventListener('message',event=>{
  if(event.data?.type==='IRIN_LOGOUT')event.waitUntil(deleteCaches(true));
  if(event.data?.type==='IRIN_WARM_ROUTE'&&event.data.release===RELEASE)event.waitUntil(warmRoute(event.data.module));
  if(event.data?.type==='IRIN_ENSURE_CACHE')event.waitUntil((async()=>{
    const cache=await caches.open(CACHE);
    await precache(true).catch(()=>{});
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
    event.respondWith((async()=>{await deleteCaches(true);return fetch(request);})());return;
  }
  if(request.mode==='navigate'){
    const key=pathForNavigation(u.pathname);
    if(key)event.respondWith(respond(request,key,true,event.preloadResponse));
    return;
  }
  const key=u.pathname+u.search;
  if(STATIC.has(key))event.respondWith(respond(request,key,false));
});
