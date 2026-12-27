// Irin's same-document router. Module DOM and JS state stay in memory for
// this tab only; API data is never added to the service worker cache.
const REV='paper17';
const titles={home:'主页',diary:'日迹',ledger:'记账本',pomodoro:'番茄钟',countdown:'倒数日',notes:'记事本',drive:'云盘',pics:'图床',subscriptions:'订阅管理'};
const primary=new Set(['home','diary','ledger','pomodoro']);
const navSelector='a.irin-dock-item,a.irin-sheet-link,.irin-mainnav a,a.irin-brand,a.irin-launch-item';
const initial=document.querySelector('.irin-route-view');
const template=document.getElementById('irin-home-template');
const records=new Map(),preparing=new Map();
const pageLocation=window.location;
const routeName=path=>{
  if(path==='/')return 'home';
  const m=path.match(/^\/([^/]+)(?:\/|\/view\/?|\/app\.html)?$/);
  return m&&Object.hasOwn(titles,m[1])&&m[1]!=='home'?m[1]:null;
};
const canonical=name=>name==='home'?'/':'/'+name;
const relative=url=>url.pathname+url.search+url.hash;
const sameOrigin=url=>url.origin===pageLocation.origin;
const pathURL=(value,base=pageLocation.href)=>new URL(value,base);
const makeRecord=(name,root,style=null,url=pathURL(canonical(name)))=>({name,root,style,url,title:titles[name]+' · Irin',moved:[],pendingDialogs:new Set(),mounted:false,api:null,overflow:'',scroll:0});
let active=makeRecord(initial.dataset.route,initial,document.getElementById('irin-module-style'),pathURL(pageLocation.href)),serial=0;
records.set(active.name,active);
globalThis.__irinSpa=true;
document.documentElement.dataset.irinSpa='ready';
history.scrollRestoration='manual';
const mobile=matchMedia('(max-width:820px)'),diaryMobile=matchMedia('(max-width:880px)');
const status=document.createElement('div');
status.className='irin-route-error';status.hidden=true;status.setAttribute('role','status');
document.body.append(status);
let statusTimer;
function notify(message){clearTimeout(statusTimer);status.textContent=message;status.hidden=false;statusTimer=setTimeout(()=>{status.hidden=true;},5000);}
function switchControls(record,restore=false){
  const actions=document.querySelector('.irin-mainactions'),theme=document.getElementById('irin-theme');
  const spec=[['sync-label',mobile],['clientGuideBtn',mobile],['btn-mobile-drawer',diaryMobile]];
  for(const [id,mq] of spec){
    let moved=record.moved.find(x=>x.el.id===id);
    const el=moved?.el||record.root.querySelector('#'+id);if(!el)continue;
    if(!restore&&mq.matches&&actions&&theme){
      if(!moved){moved={el,parent:el.parentNode,next:el.nextSibling};record.moved.push(moved);}
      actions.insertBefore(el,theme);
    }else if(moved){
      moved.parent.insertBefore(el,moved.next?.parentNode===moved.parent?moved.next:null);
      record.moved=record.moved.filter(x=>x!==moved);
    }
  }
}
function controls(){switchControls(active);}
mobile.addEventListener?.('change',controls);diaryMobile.addEventListener?.('change',controls);

// Scope DOM lookups and user-input listeners to the mounted module. Timers,
// uploads and save queues can finish against detached nodes without targeting
// another module with the same element ID. Online/storage events still reach
// background sync engines; keyboard and paste events go only to the active one.
function context(record){
  const visible=()=>record===active&&record.root.isConnected;
  const roots=()=>[record.root,...record.moved.map(x=>x.el)];
  function all(selector){
    const results=[];
    for(const root of roots()){
      if(root!==record.root&&root.matches(selector))results.push(root);
      results.push(...root.querySelectorAll(selector));
    }
    return results;
  }
  const listeners=new Map();
  function add(target,type,callback,options){
    if(!callback)return;
    const background=['online','offline','storage','visibilitychange'].includes(type);
    const capture=typeof options==='boolean'?options:!!options?.capture;
    if([...listeners.values()].some(x=>x.target===target&&x.type===type&&x.callback===callback&&x.capture===capture))return;
    const token={};
    const wrapped=event=>{
      if(!visible()&&!background)return;
      if(options?.once)listeners.delete(token);
      if(typeof callback==='function')callback.call(target,event);else callback.handleEvent(event);
    };
    listeners.set(token,{target,type,callback,wrapped,capture});
    target.addEventListener(type,wrapped,options);
  }
  function remove(target,type,callback,options){
    const capture=typeof options==='boolean'?options:!!options?.capture;
    for(const [key,x] of listeners)if(x.target===target&&x.type===type&&x.callback===callback&&x.capture===capture){target.removeEventListener(type,x.wrapped,options);listeners.delete(key);}
  }
  const setBodyOverflow=value=>{record.overflow=value;if(visible())document.body.style.overflow=value;};
  const scopedDocument=new Proxy({},{
    get(_,key){
      if(key==='getElementById')return id=>all('#'+CSS.escape(String(id)))[0]||null;
      if(key==='querySelector')return selector=>all(selector)[0]||null;
      if(key==='querySelectorAll')return all;
      if(key==='addEventListener')return (...args)=>add(document,...args);
      if(key==='removeEventListener')return (...args)=>remove(document,...args);
      if(key==='body')return visible()?document.body:record.root;
      if(key==='activeElement')return visible()?document.activeElement:null;
      if(key==='visibilityState')return visible()?document.visibilityState:'hidden';
      if(key==='hidden')return !visible()||document.hidden;
      if(key==='title')return record.title;
      const value=document[key];return typeof value==='function'?value.bind(document):value;
    },
    set(_,key,value){if(key==='title'){record.title=String(value);if(visible())document.title=record.title;return true;}if(visible())document[key]=value;return true;}
  });
  const scopedLocation=new Proxy({},{
    get(_,key){if(key==='reload')return ()=>{if(visible())pageLocation.reload();};const value=record.url[key];return typeof value==='function'?value.bind(record.url):value;},
    set(_,key,value){if(visible())pageLocation[key]=value;return true;}
  });
  const scopedHistory={
    replaceState(state,unused,value){
      const url=value==null?record.url:pathURL(value,record.url);
      if(!sameOrigin(url)||routeName(url.pathname)!==record.name)return;
      record.url=url;
      if(visible())history.replaceState({irinRoute:record.name},'',relative(url));
    },
  };
  const scopedWindow=new Proxy({},{
    get(_,key){
      if(key==='document')return scopedDocument;
      if(key==='location')return scopedLocation;
      if(key==='history')return scopedHistory;
      if(key==='addEventListener')return (...args)=>add(window,...args);
      if(key==='removeEventListener')return (...args)=>remove(window,...args);
      const value=window[key];
      return typeof value==='function'&&!Object.prototype.hasOwnProperty.call(value,'prototype')?value.bind(window):value;
    },
  });
  return {document:scopedDocument,window:scopedWindow,location:scopedLocation,history:scopedHistory,matchMedia:window.matchMedia.bind(window),setBodyOverflow};
}
function loadStyle(name){
  const link=document.createElement('link');
  link.rel='stylesheet';link.media='not all';link.dataset.routeStyle=name;link.href='/'+name+'/styles.css?v='+REV;
  return new Promise((resolve,reject)=>{
    const timeout=setTimeout(()=>fail(new Error('Stylesheet timeout')),15000);
    function fail(error){clearTimeout(timeout);link.remove();reject(error);}
    link.onload=()=>{clearTimeout(timeout);resolve(link);};link.onerror=()=>fail(new Error('Stylesheet unavailable'));
    document.head.insertBefore(link,document.querySelector('link[href^="/pics/upload-progress.css"]'));
  });
}
async function fragment(name,priority){
  const response=await fetch('/'+name+'/fragment?v='+REV,{credentials:'same-origin',redirect:'error',priority});
  if(response.status===409)throw new Error('Release changed');
  if(!response.ok||response.headers.get('X-Irin-Fragment')!==name||!response.headers.get('Content-Type')?.includes('text/html'))throw new Error('Module unavailable');
  const root=document.createElement('div');root.className='irin-route-view';root.dataset.route=name;
  root.innerHTML=await response.text();
  if(root.querySelector('script'))throw new Error('Unexpected module script');
  return root;
}
async function prepare(name,priority='high'){
  if(records.has(name))return records.get(name);
  if(preparing.has(name))return preparing.get(name);
  const job=(async()=>{
    if(name==='home'){
      const root=document.createElement('div');root.className='irin-route-view';root.dataset.route='home';root.append(template.content.cloneNode(true));
      const r=makeRecord(name,root);records.set(name,r);return r;
    }
    // Code download does not execute any module's business logic.
    const results=await Promise.allSettled([fragment(name,priority),loadStyle(name),import('/'+name+'/app.js?v='+REV)]);
    if(results.some(x=>x.status==='rejected')){
      if(results[1].status==='fulfilled')results[1].value.remove();
      throw results[0].status==='rejected'?results[0].reason:new Error('Module unavailable');
    }
    const [root,style,code]=results.map(x=>x.value);
    const r=makeRecord(name,root,style);r.code=code;records.set(name,r);return r;
  })().finally(()=>preparing.delete(name));
  preparing.set(name,job);return job;
}
// An async save or fetch can request a modal while its view is detached.
 // Queue it for that module instead of throwing or interrupting another view.
function scopeDialogs(record){
  for(const dialog of record.root.querySelectorAll('dialog')){
    const show=dialog.showModal.bind(dialog),close=dialog.close.bind(dialog);
    dialog.showModal=()=>{
      if(record!==active||!dialog.isConnected){record.pendingDialogs.add(dialog);return;}
      if(!dialog.open)show();
    };
    dialog.close=(value)=>{
      const deferred=record.pendingDialogs.delete(dialog);
      if(dialog.open){if(value===undefined)close();else close(value);}
      else if(deferred){if(value!==undefined)dialog.returnValue=value;dialog.dispatchEvent(new Event('close'));}
    };
  }
}
function presentDialogs(record){
  for(const dialog of record.pendingDialogs){
    record.pendingDialogs.delete(dialog);
    if(dialog.isConnected&&!dialog.open)dialog.showModal();
  }
}
async function mount(record){
  if(record.name==='home'||record.mounted||record.mounting)return;
  record.mounting=true;
  try{
    const code=record.code||await import('/'+record.name+'/app.js?v='+REV);
    record.code=code;
    if(record!==active)return;
    scopeDialogs(record);
    record.api=code.mount(context(record))||null;
    record.mounted=true;record.root.dataset.mounted='true';
    switchControls(record);
  }catch(error){console.error('Irin module mount:',record.name,error);notify('页面初始化失败，请刷新重试。');}
  finally{record.mounting=false;}
}
function navigation(name){
  for(const a of document.querySelectorAll(navSelector)){
    const selected=routeName(new URL(a.href,pageLocation.href).pathname)===name;
    if(a.matches('.irin-mainnav a,.irin-dock-item,.irin-sheet-link'))selected?a.setAttribute('aria-current','page'):a.removeAttribute('aria-current');
    a.classList.remove('irin-pending');
  }
  const more=document.getElementById('irin-more');
  if(more){more.classList.remove('irin-pending');if(primary.has(name))delete more.dataset.active;else more.dataset.active='true';}
  document.querySelector('.irin-brandname').textContent=name==='home'?'主页':'Irin工作台';
  document.querySelector('.irin-mobile-title').textContent=titles[name];
}
function pending(name){
  document.querySelectorAll('.irin-pending').forEach(el=>el.classList.remove('irin-pending'));
  document.querySelectorAll(navSelector).forEach(a=>{if(routeName(new URL(a.href,pageLocation.href).pathname)===name)a.classList.add('irin-pending');});
  if(!primary.has(name))document.getElementById('irin-more')?.classList.add('irin-pending');
}
async function go(url,{pop=false}={}){
  const name=routeName(url.pathname);if(!name||!sameOrigin(url))return;
  const request=++serial,started=performance.now();
  // Preserve a selected note when opening the canonical module link again.
  if(!pop&&name==='notes'&&!url.search&&records.has(name))url=pathURL(records.get(name).url.href);
  if(name===active.name){
    const changed=active.url.search!==url.search;
    if(!pop&&relative(pathURL(pageLocation.href))!==relative(url))history.pushState({irinRoute:name},'',relative(url));
    active.url=url;
    if(changed)active.api?.activate?.({deepChanged:true});
    document.documentElement.dataset.irinRouteState='idle';navigation(name);return;
  }
  pending(name);
  document.documentElement.dataset.irinRouteState='loading';
  const loading=setTimeout(()=>{if(request===serial)document.documentElement.dataset.irinRouteState='waiting';},180);
  let next;
  try{next=records.get(name)||await prepare(name);}catch(error){
    if(request!==serial)return;
    navigation(active.name);
    if(pop)history.replaceState({irinRoute:active.name},'',relative(active.url));
    document.documentElement.dataset.irinRouteState='idle';
    notify(error?.message==='Release changed'?'应用已更新，请刷新页面。':navigator.onLine?'暂时无法打开页面，请重试。':'当前离线，此页面尚不可用。');return;
  }finally{clearTimeout(loading);}
  if(request!==serial)return;
  document.documentElement.dataset.irinRouteState='idle';
  const previous=active,deepChanged=next.url.search!==url.search;
  previous.scroll=window.scrollY;
  previous.positions=Array.from(previous.root.querySelectorAll('main,section,aside,nav,div,ul,textarea,pre,[contenteditable]')).filter(el=>el.scrollTop||el.scrollLeft).map(el=>[el,el.scrollLeft,el.scrollTop]);
  if(previous.root.contains(document.activeElement)||previous.moved.some(x=>x.el.contains(document.activeElement)))document.activeElement.blur();
  for(const dialog of previous.root.querySelectorAll('dialog[open]'))dialog.close();
  switchControls(previous,true);
  if(previous.style)previous.style.media='not all';
  previous.root.replaceWith(next.root);
  active=next;next.url=url;
  document.body.dataset.module=name;
  document.body.style.overflow=next.overflow;
  if(next.style)next.style.media='all';
  document.title=next.title;
  if(!pop)history.pushState({irinRoute:name},'',relative(url));
  navigation(name);switchControls(next);
  document.documentElement.dataset.irinRouteMs=String(Math.round(performance.now()-started));
  window.scrollTo({top:next.scroll,behavior:'instant'});
  for(const [el,x,y] of next.positions||[])if(next.root.contains(el))el.scrollTo({left:x,top:y,behavior:'instant'});
  next.positions=null;
  try{if(name!=='home')sessionStorage.setItem('irin-last-active-module',canonical(name));}catch{}
  document.dispatchEvent(new CustomEvent('irin:route',{detail:{name}}));
  if(next.mounted){if(deepChanged&&next.name==='notes')next.pendingDialogs.clear();next.api?.activate?.({deepChanged});presentDialogs(next);}else void mount(next);
}
document.addEventListener('click',event=>{
  const link=event.target.closest?.(navSelector);
  if(!link||event.defaultPrevented||event.button!==0||event.metaKey||event.ctrlKey||event.shiftKey||event.altKey||link.target==='_blank'||link.hasAttribute('download'))return;
  const url=pathURL(link.href);if(!sameOrigin(url)||!routeName(url.pathname))return;
  event.preventDefault();
  const sheet=document.getElementById('irin-app-sheet');if(sheet?.open)sheet.close();
  void go(url);
});
window.addEventListener('popstate',()=>{const url=pathURL(pageLocation.href);if(routeName(url.pathname))void go(url,{pop:true});else pageLocation.reload();});
const economical=()=>navigator.onLine!==false&&!navigator.connection?.saveData&&!['2g','slow-2g'].includes(navigator.connection?.effectiveType);
function warm(name){
  if(!name||name==='home'||records.has(name)||preparing.has(name)||!economical()||document.hidden)return;
  // Limit speculative work to one module. A real navigation always has priority.
  if(preparing.size>0)return;
  void prepare(name,'low').catch(()=>{});
}
let intentTimer;
document.addEventListener('pointerover',event=>{const link=event.target.closest?.(navSelector);if(link){clearTimeout(intentTimer);intentTimer=setTimeout(()=>warm(routeName(new URL(link.href).pathname)),150);}}, {passive:true});
document.addEventListener('pointerdown',event=>{const link=event.target.closest?.(navSelector);if(link)warm(routeName(new URL(link.href).pathname));},{passive:true});
document.addEventListener('focusin',event=>{const link=event.target.closest?.(navSelector);if(link)warm(routeName(new URL(link.href).pathname));});
function idleWarm(){if(document.hidden||navigator.deviceMemory&&navigator.deviceMemory<=2)return;let likely='ledger';try{likely=routeName(sessionStorage.getItem('irin-last-active-module')||'/ledger')||'ledger';}catch{}if(likely===active.name)likely=active.name==='diary'?'ledger':'diary';warm(likely);}
if('requestIdleCallback'in window)requestIdleCallback(idleWarm,{timeout:2500});else setTimeout(idleWarm,1800);
navigation(active.name);void mount(active);

// Keep agenda data in this tab, never in the offline shell.
const todayCN=()=>new Date(Date.now()+28800000).toISOString().slice(0,10);
let selected=todayCN(),agenda=null,failed=false,requestId=0;
function drawMonth(){
  const plan=document.querySelector('#ir-plan');
  if(!plan)return;
  const [year,month,day]=selected.split('-').map(Number);
  const iso=date=>date.toISOString().slice(0,10);
  const last=m=>new Date(Date.UTC(year,m,0)).getUTCDate();
  const shift=m=>{selected=iso(new Date(Date.UTC(year,m-1,Math.min(day,last(m)))));drawMonth();};
  const [prev,now,next]=plan.querySelectorAll('header button');
  prev.onclick=()=>shift(month-1);
  next.onclick=()=>shift(month+1);
  now.textContent=year+'年 '+month+'月';
  now.onclick=()=>{selected=todayCN();drawMonth();};
  const dates=new Map();
  for(const item of agenda||[]){
    let date=item.target_date;
    if(item.repeat==='yearly'){
      const [,m,d]=date.split('-').map(Number);
      date=iso(new Date(Date.UTC(year,m-1,Math.min(d,last(m)))));
    }
    if(!dates.has(date))dates.set(date,[]);
    dates.get(date).push(item);
  }
  const grid=plan.querySelector('#ir-days');
  grid.replaceChildren();
  for(const w of '一二三四五六日'){
    const label=document.createElement('span');label.textContent=w;grid.append(label);
  }
  const today=todayCN();
  for(let i=1;i<=last(month);i++){
    const date=new Date(Date.UTC(year,month-1,i)),key=iso(date);
    const cell=document.createElement('button');
    if(i===1)cell.style.gridColumnStart=(date.getUTCDay()||7);
    cell.textContent=i;
    cell.setAttribute('aria-label',key+(dates.has(key)?' 有安排':''));
    cell.setAttribute('aria-pressed',String(selected===key));
    if(key===today)cell.setAttribute('aria-current','date');
    if(dates.has(key))cell.className='marked';
    cell.onclick=()=>{selected=key;drawMonth();grid.querySelector('[aria-pressed=true]').focus({preventScroll:true});};
    grid.append(cell);
  }
  plan.querySelector('strong').textContent=month+'月'+day+'日';
  const list=plan.querySelector('aside div');
  list.textContent=failed?'安排加载失败':!agenda?'正在读取安排…':dates.has(selected)?'':'当天暂无安排';
  function action(title,callback){
    const button=document.createElement('button');
    button.textContent=title;button.onclick=callback;list.append(button);
  }
  if(failed)action('重试',refreshAgenda);
  const edit=id=>go(pathURL('/countdown?'+new URLSearchParams(id?{edit:id}:{day:selected})));
  for(const item of dates.get(selected)||[])action([item.title,item.note].filter(Boolean).join(' · '),()=>edit(item.id));
  plan.querySelector('#ir-add').onclick=()=>edit();
}
async function refreshAgenda(){
  if(active.name!=='home')return;
  const id=++requestId;
  failed=false;drawMonth();
  try{
    const response=await fetch('/countdown/api/events',{cache:'no-store'});
    const data=await response.json();
    if(!response.ok||!data.ok||!Array.isArray(data.events))throw Error();
    if(id!==requestId)return;
    agenda=data.events;
  }catch{if(id!==requestId)return;failed=true;}
  drawMonth();
}
document.addEventListener('irin:route',refreshAgenda);
document.addEventListener('visibilitychange',()=>{if(!document.hidden)refreshAgenda();});
refreshAgenda();
