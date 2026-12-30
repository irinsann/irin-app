(() => {
  let theme;
  try {
    theme=localStorage.getItem('irin_theme');
    if(theme!=='light'&&theme!=='dark')theme=matchMedia('(prefers-color-scheme: dark)').matches?'dark':'light';

  }catch{theme=matchMedia('(prefers-color-scheme: dark)').matches?'dark':'light'}
  document.documentElement.dataset.theme=theme;
  const updateThemeColor=()=>document.getElementById('irin-theme-color')?.setAttribute('content',document.documentElement.dataset.theme==='dark'?'#1a1917':'#eee9dd');
  updateThemeColor();
  const standalone=()=>matchMedia('(display-mode: standalone)').matches||navigator.standalone===true;
  document.documentElement.dataset.displayMode=standalone()?'standalone':'browser';
  let installPrompt=null;
  const updateInstallButton=()=>{const btn=document.getElementById('irin-install');if(btn)btn.hidden=!installPrompt||standalone();};
  window.addEventListener('beforeinstallprompt',event=>{
    // Keep the browser's own install UI on desktop. On mobile offer the same
    // native prompt in the existing More menu instead of adding a new banner.
    if(!matchMedia('(max-width: 820px)').matches||standalone())return;
    event.preventDefault();installPrompt=event;updateInstallButton();
  });
  window.addEventListener('appinstalled',()=>{installPrompt=null;document.documentElement.dataset.displayMode=standalone()?'standalone':'browser';updateInstallButton();});
  async function activateRoot(registration){
    if(registration.active?.state==='activated')return registration;
    const worker=registration.installing||registration.waiting||registration.active;
    if(!worker)throw new Error('No service worker');
    await new Promise((resolve,reject)=>{
      const cleanup=()=>{clearTimeout(timer);worker.removeEventListener('statechange',changed);};
      const changed=()=>{if(worker.state==='activated'){cleanup();resolve();}else if(worker.state==='redundant'){cleanup();reject(new Error('Service worker installation failed'));}};
      const timer=setTimeout(()=>{cleanup();reject(new Error('Service worker activation timeout'));},25000);
      worker.addEventListener('statechange',changed);changed();
    });
    return registration;
  }
  // A single tab checks the installation/cache at most once per short session.
  // Normal navigations no longer start a redundant update and cache fill.
  const due=(key,interval)=>{try{const now=Date.now(),last=Number(sessionStorage.getItem(key)||0);if(now-last<interval)return false;sessionStorage.setItem(key,String(now));return true;}catch{return true;}};
  window.irinPwaReady=(async()=>{
    // A speculative document must not register workers/cache or write session
    // bookkeeping until the user actually activates it.
    if(document.prerendering)await new Promise(resolve=>document.addEventListener('prerenderingchange',resolve,{once:true}));
    if(!('serviceWorker'in navigator)){document.documentElement.dataset.pwaState='unsupported';return null;}
    try{
      document.documentElement.dataset.pwaState='registering';
      let registration=await navigator.serviceWorker.getRegistration('/');
      if(!registration||new URL(registration.scope).pathname!=='/'||!registration.active){
        registration=await navigator.serviceWorker.register('/sw.js',{scope:'/',updateViaCache:'none'});
      }else if(navigator.onLine&&due('irin-sw-update-live25',300000)){registration.update().catch(()=>{});}
      await activateRoot(registration);
      // Only remove the old Irin module registrations, once the new root
      // worker has activated. Other origins/registrations are unaffected.
      if(due('irin-sw-cleanup-live25',300000)){
        const older=(await navigator.serviceWorker.getRegistrations()).filter(r=>['/notes','/pomodoro'].includes(new URL(r.scope).pathname.replace(/\/$/,'')));
        await Promise.allSettled(older.map(r=>r.unregister()));
      }
      document.documentElement.dataset.pwaState='ready';
      const release='live25',cacheName='irin-pwa-shell-20261231-live25';
      const offlineReady=async()=>{try{const cache=await caches.open(cacheName);const keys=['/','/notes','/pomodoro','/countdown','/pwa/offline.html','/router.js?v='+release,'/shared.js?v='+release,'/shared.css?v='+release,'/ui.css?v='+release,...['notes','pomodoro','countdown'].flatMap(m=>['fragment','app.js','styles.css'].map(p=>'/'+m+'/'+p+'?v='+release)),...['notes/markdown.js','notes/storage.js','pomodoro/timer-core.js','pomodoro/tick.js','countdown/dates.js'].map(p=>'/'+p+'?v='+release)];const hits=await Promise.all(keys.map(k=>cache.match(k)));document.documentElement.dataset.pwaOffline=hits.every(Boolean)?'available':'pending';}catch{document.documentElement.dataset.pwaOffline='unavailable';}};
      let fills=0;
      const fill=async(force=false)=>{
        await offlineReady();
        if(document.documentElement.dataset.pwaOffline==='available'||!navigator.onLine||navigator.connection?.saveData)return;
        if(!force&&!due('irin-sw-cache-live25',300000))return;
        if(fills>=4)return;fills++;
        const worker=registration.active||navigator.serviceWorker.controller;
        worker?.postMessage({type:'IRIN_ENSURE_CACHE',release});
      };
      navigator.serviceWorker.addEventListener('message',e=>{if(e.data?.type==='IRIN_CACHE_READY'&&e.data.release===release)void offlineReady();});
      // Let visible content finish first. A controller change must bypass the
      // session throttle: the old worker may have received the initial message.
      setTimeout(()=>{'requestIdleCallback'in window?requestIdleCallback(()=>void fill(),{timeout:5000}):void fill();},1800);
      navigator.serviceWorker.addEventListener('controllerchange',()=>{void offlineReady();setTimeout(()=>void fill(true),1200);});
      setTimeout(()=>void fill(true),9000);
      setTimeout(()=>void fill(true),24000);
      window.addEventListener('online',()=>{fills=0;void fill(true);});
      void offlineReady();
      return registration;
    }catch(error){document.documentElement.dataset.pwaState='unavailable';document.documentElement.dataset.pwaError=String(error?.name||'Error')+': '+String(error?.message||'').slice(0,250);console.warn('Irin PWA registration:',error?.name,error?.message);return null;}
  })();
  document.addEventListener('DOMContentLoaded',()=>{
    const calendar=new Intl.DateTimeFormat('zh-CN',{timeZone:'Asia/Shanghai',year:'numeric',month:'long',day:'numeric',weekday:'long'});
    function refreshDate(){
      const now=new Date();
      document.querySelectorAll('.ir-date').forEach(el=>{el.textContent=calendar.format(now);});
    }
    refreshDate();
    new MutationObserver(refreshDate).observe(document.body,{attributes:true,attributeFilter:['data-module']});
    document.addEventListener('visibilitychange',refreshDate);
    setInterval(refreshDate,60000);
    const button=document.getElementById('irin-theme');
    if(button){
      const update=()=>{button.textContent=document.documentElement.dataset.theme==='dark'?'☀':'☾';updateThemeColor();};
      update();
      button.addEventListener('click',()=>{
        const next=document.documentElement.dataset.theme==='dark'?'light':'dark';
        document.documentElement.dataset.theme=next;
        try{localStorage.setItem('irin_theme',next)}catch{}
        update();
      });
    }
    const more=document.getElementById('irin-more'),sheet=document.getElementById('irin-app-sheet'),close=document.getElementById('irin-sheet-close');
    const mobile=matchMedia('(max-width: 820px)');
    updateInstallButton();
    document.getElementById('irin-install')?.addEventListener('click',async()=>{
      const prompt=installPrompt;if(!prompt)return;
      try{await prompt.prompt();await prompt.userChoice;}catch{}
      finally{if(installPrompt===prompt)installPrompt=null;updateInstallButton();}
    });
    document.addEventListener('click',event=>{
      const logout=event.target.closest?.('a[href="/cdn-cgi/access/logout"]');
      if(logout){navigator.serviceWorker?.controller?.postMessage({type:'IRIN_LOGOUT'});try{for(const key of ['irin-sw-update-live25','irin-sw-cleanup-live25','irin-sw-cache-live25'])sessionStorage.removeItem(key)}catch{}return;}

    });
    window.addEventListener('pageshow',()=>document.querySelectorAll('.irin-pending').forEach(el=>el.classList.remove('irin-pending')));
    if(more&&sheet){
      more.addEventListener('click',()=>{if(!sheet.open){sheet.showModal();more.setAttribute('aria-expanded','true');}});
      close?.addEventListener('click',()=>sheet.close());
      sheet.addEventListener('click',e=>{if(e.target===sheet){const r=sheet.getBoundingClientRect();if(e.clientY<r.top||e.clientY>r.bottom||e.clientX<r.left||e.clientX>r.right)sheet.close();}});
      sheet.addEventListener('close',()=>{more.setAttribute('aria-expanded','false');if(mobile.matches)more.focus({preventScroll:true});});
      mobile.addEventListener?.('change',()=>{if(!mobile.matches&&sheet.open)sheet.close();});
    }
    if(!document.querySelector('.irin-route-view')){
    // Move only the existing controls (never duplicate their event handlers).
    const mainActions=document.querySelector('.irin-mainactions');
    const sync=document.getElementById('sync-label'),guide=document.getElementById('clientGuideBtn');
    const syncParent=sync?.parentElement,guideParent=guide?.parentElement;
    const calendar=document.getElementById('btn-mobile-drawer'),calendarParent=calendar?.parentElement,diaryMobile=window.matchMedia('(max-width:880px)');
    const folder=document.getElementById('new-folder'),folderParent=folder?.parentElement,driveActions=document.querySelector('.drive-main .top-actions');
    const moveControls=()=>{
      if(sync&&syncParent){if(mobile.matches)mainActions.insertBefore(sync,button);else syncParent.append(sync);}
      if(guide&&guideParent){if(mobile.matches)mainActions.insertBefore(guide,button);else guideParent.insertBefore(guide,document.getElementById('themeToggleBtn'));}
      if(calendar&&calendarParent){if(diaryMobile.matches)mainActions.insertBefore(calendar,button);else calendarParent.prepend(calendar);}
      if(folder&&folderParent&&driveActions){if(mobile.matches)driveActions.prepend(folder);else folderParent.append(folder);}
    };
    moveControls();mobile.addEventListener?.('change',moveControls);diaryMobile.addEventListener?.('change',moveControls);
    }
    // Hide the dock while a touch keyboard occupies the viewport, but never when merely tapping a button.
    const vv=window.visualViewport;
    const viewport=()=>{
      const active=document.activeElement;
      const focused=!!active&&((active.matches('textarea,input:not([type=button]):not([type=checkbox]):not([type=radio]):not([type=file]):not([type=range]):not([type=submit])')&&!active.readOnly)||active.isContentEditable);
      const h=vv?.height||window.innerHeight;
      const keyboard=mobile.matches&&focused&&!!vv&&window.innerHeight-h>120;
      document.body.classList.toggle('irin-keyboard-open',keyboard);
      document.body.style.setProperty('--irin-visible-height',Math.round(keyboard?h:window.innerHeight)+'px');
    };
    vv?.addEventListener('resize',viewport);window.addEventListener('resize',viewport);
    document.addEventListener('focusin',viewport);document.addEventListener('focusout',()=>requestAnimationFrame(viewport));
    document.addEventListener("irin:route",viewport);
    viewport();
  });
})();
(()=>{
  const byId=id=>document.getElementById('ir-'+id);
  const settings=byId('settings');
  if(!settings)return;
  const root=document.documentElement,system=matchMedia('(prefers-color-scheme: dark)');
  const mode=byId('mode'),tone=byId('tone'),size=byId('size');
  function read(key){try{return localStorage.getItem('irin_'+key);}catch{return null;}}
  function store(key,value){try{localStorage.setItem('irin_'+key,value);}catch{}}
  mode.value=read('theme')||'auto';
  tone.selectedIndex=Number(read('tone'))||0;
  size.selectedIndex=Number(read('size'))||0;
  function apply(){
    root.dataset.theme=mode.value==='auto'?(system.matches?'dark':'light'):mode.value;
    root.dataset.tone=tone.selectedIndex;
    root.dataset.size=size.selectedIndex;
    const dark=root.dataset.theme==='dark';
    document.getElementById('irin-theme').textContent=dark?'☀':'☾';
    document.getElementById('irin-theme-color')?.setAttribute('content',dark?'#1a1917':'#eee9dd');
  }
  settings.onclick=()=>{
    const options=byId('options');
    options.hidden=!options.hidden;
    settings.setAttribute('aria-expanded',String(!options.hidden));
    if(!options.hidden)mode.focus();
  };
  mode.onchange=()=>{store('theme',mode.value);apply();};
  tone.onchange=()=>{store('tone',tone.selectedIndex);apply();};
  size.onchange=()=>{store('size',size.selectedIndex);apply();};
  system.addEventListener('change',apply);
  document.getElementById('irin-theme').addEventListener('click',()=>queueMicrotask(()=>{mode.value=root.dataset.theme;apply();}));
  apply();
})();

;
// Keep both parts in one original on image-only endpoints.
(()=>{
function livePairs(files) {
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

 const readAscii=(bytes,i,n)=>String.fromCharCode(...bytes.subarray(i,i+n));
function motionRange(bytes) {
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  let attempts = 0;
  for (let i=bytes.indexOf(102, 8); i>=0 && i+12<=bytes.length; i=bytes.indexOf(102,i+1)) {
    if (bytes[i+1]!==116 || bytes[i+2]!==121 || bytes[i+3]!==112) continue;
    const start=i-4;
    if (view.getUint32(start)<16 || ++attempts>32) continue;
    let pos=start, moov=false, data=false;
    for(let n=0;n<256 && pos+8<=bytes.length;n++) {
      let size=view.getUint32(pos), header=8;
      const type=readAscii(bytes,pos+4,4);
      if(size===1 && pos+16<=bytes.length && !view.getUint32(pos+8)){
        header=16;size=view.getUint32(pos+12);
      } else if(size===0 && type==='mdat')size=bytes.length-pos;
      if(size<header || size>bytes.length-pos)break;
      if(type==='moov' && size>header)moov=true;
      if(type==='mdat' && size>header)data=true;
      pos+=size;
      if(moov && data)return {start,count:pos-start};
    }
  }
  return null;
}

 const supported=()=>['diary','ledger','notes','countdown','pomodoro'].includes(document.body?.dataset.module);
 const eligible=t=>supported()&&t instanceof HTMLInputElement&&t.type==='file'&&t.accept.includes('image/');
 document.addEventListener('click',e=>{
  if(!eligible(e.target))return;
  const t=e.target;
  if(!t.multiple)t.dataset.singlePhoto='1';
  t.multiple=true;
  if(!t.accept.includes('.mov'))t.accept+=',.mov,.mp4,video/quicktime,video/mp4';
 },true);
 document.addEventListener('change',e=>{
  const t=e.target;if(!eligible(t))return;
  const files=[...t.files],pairs=livePairs(files),movies=new Set(pairs.values());
  const originals=files.filter(f=>!movies.has(f));
  const stop=()=>{t.value='';e.stopImmediatePropagation()};
  if(t.dataset.singlePhoto&&originals.length>1){stop();alert('请选择一张照片或一组同名的照片和动态视频');return;}
  if(document.body.dataset.module!=='diary'&&originals.some(f=>/\.(mov|mp4)$/i.test(f.name))){
   stop();alert('请同时选择同名的照片和 MOV / MP4');return;
  }
  if(!pairs.size)return;
  if(!confirm('将同名视频（含声音）与照片一起上传？分享原件时也会分享动态部分。')){stop();return;}
  const transfer=new DataTransfer();
  for(const file of originals){
   const clip=pairs.get(file);
   transfer.items.add(clip?new File([file,clip],file.name,{type:file.type||(/\.hei[cf]$/i.test(file.name)?'image/heic':'image/jpeg'),lastModified:file.lastModified}):file);
  }
  t.files=transfer.files;
 },true);
 // Detect the embedded movie only while a full-size photo is being viewed.
 const pending=new WeakMap();
 async function motion(img,paired){
  const src=img.src;
  if(!src||pending.get(img)?.src===src)return;
  const url=new URL(src,location.href);
  if(!['blob:', 'https:','http:'].includes(url.protocol)||!(url.origin===location.origin||url.hostname==='assets.irin.im'))return;
  const parent=img.closest('dialog')||img.parentElement;
  if(!parent)return;
  pending.get(img)?.clean();
  const controller=new AbortController(),signal=controller.signal;
  const button=document.createElement('button');button.type='button';button.textContent='◎ LIVE  播放';
  button.style.cssText='position:fixed;top:max(62px,env(safe-area-inset-top));left:50%;transform:translateX(-50%);z-index:2147483646;background:#173028ef;color:white;border:1px solid #fff5;border-radius:20px;padding:9px 16px;cursor:pointer;font-size:14px';
  let blobUrl,player;
  const clean=()=>{
   controller.abort();observer.disconnect();button.remove();player?.close();
   if(blobUrl)URL.revokeObjectURL(blobUrl);
   if(pending.get(img)?.clean===clean)pending.delete(img);
  };
  const observer=new MutationObserver(()=>{if(!img.isConnected||img.src!==src)clean()});
  observer.observe(document.body,{childList:true,subtree:true});observer.observe(img,{attributes:true,attributeFilter:['src']});
  pending.set(img,{src,clean});
  if(parent.tagName==='DIALOG')parent.addEventListener('close',clean,{once:true,signal});
  try{
   let movie=paired;
   if(!movie&&url.hostname==='assets.irin.im'&&/^\/[a-f0-9]{32}\./.test(url.pathname)){
    try{
     const r=await fetch('/pics/api/images?limit=1&q='+url.pathname.slice(1,33),{signal});
     const item=(await r.json()).items?.find(i=>i.url===src);
     if(item?.live?.url)movie=item.live.url;
    }catch{}
   }
   if(!movie){
    const res=await fetch(src,{signal});
    if(!res.ok||Number(res.headers.get('content-length'))>64*1024*1024){await res.body?.cancel();throw Error();}
    const bytes=new Uint8Array(await res.arrayBuffer()),clip=motionRange(bytes);
    if(!clip)throw Error();
    movie=blobUrl=URL.createObjectURL(new Blob([bytes.subarray(clip.start,clip.start+clip.count)],{type:'video/mp4'}));
   }
   if(signal.aborted||!img.isConnected||src!==img.src){clean();return;}
   button.onclick=e=>{
    e.stopPropagation();
    player=document.createElement('dialog');player.style.cssText='max-width:95vw;background:#181818;color:white;padding:10px;border:none;border-radius:12px';
    const video=document.createElement('video');video.controls=true;video.playsInline=true;video.src=movie;
    video.style.cssText='display:block;width:min(760px,88vw);height:70dvh;object-fit:contain';
    const close=document.createElement('button');close.textContent='返回照片';close.onclick=()=>player.close();
    const save=document.createElement('a');save.href=movie;save.download='Live.mp4';save.textContent='打开动态视频';save.style.cssText='margin-left:20px;color:white';
    player.append(video,close,save);document.body.append(player);
    player.onclose=()=>{video.pause();video.removeAttribute('src');player.remove()};
    player.showModal();video.play().catch(()=>{});
   };
   parent.append(button);
  }catch{clean()}
 }
 window.irinMotion=motion;
 document.addEventListener('click',e=>{
  if(!['notes','countdown'].includes(document.body?.dataset.module))return;
  const link=e.target.closest('a[href]');if(!link?.querySelector('img')||!/^https:\/\/assets\.irin\.im\/[a-f0-9]{32}\.(jpg|heic|avif|webp|png|gif)$/.test(link.href))return;
  e.preventDefault();e.stopPropagation();
  const d=document.createElement('dialog'),img=document.createElement('img'),back=document.createElement('button'),original=document.createElement('a');
  d.style.cssText='background:#181818;color:white;border:none;padding:12px;border-radius:12px';
  img.src=link.href;img.style.cssText='display:block;width:min(820px,88vw);height:74dvh;object-fit:contain';
  original.href=link.href;original.target='_blank';original.rel='noopener';original.textContent='打开原件';original.style.cssText='color:white;margin-left:20px';
  back.textContent='关闭';back.onclick=()=>d.close();d.onclose=()=>d.remove();
  d.append(img,back,original);document.body.append(d);d.showModal();motion(img);
 },true);
 const observe=new MutationObserver(changes=>{
  for(const c of changes)if(c.target.id==='lightbox-img'&&c.target.getAttribute('src')&&supported())motion(c.target);
 });
 observe.observe(document.documentElement,{subtree:true,attributes:true,attributeFilter:['src']});
})();
