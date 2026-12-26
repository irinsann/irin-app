(() => {
  let theme;
  try {
    theme=localStorage.getItem('irin_theme');
    if(theme!=='light'&&theme!=='dark')theme=matchMedia('(prefers-color-scheme: dark)').matches?'dark':'light';
    localStorage.setItem('irin_theme',theme);
  }catch{theme=matchMedia('(prefers-color-scheme: dark)').matches?'dark':'light'}
  document.documentElement.dataset.theme=theme;
  const updateThemeColor=()=>document.getElementById('irin-theme-color')?.setAttribute('content',document.documentElement.dataset.theme==='dark'?'#141815':'#f5f4ef');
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
      }else if(navigator.onLine&&due('irin-sw-update-paper11',300000)){registration.update().catch(()=>{});}
      await activateRoot(registration);
      // Only remove the old Irin module registrations, once the new root
      // worker has activated. Other origins/registrations are unaffected.
      if(due('irin-sw-cleanup-paper11',300000)){
        const older=(await navigator.serviceWorker.getRegistrations()).filter(r=>['/notes','/pomodoro'].includes(new URL(r.scope).pathname.replace(/\/$/,'')));
        await Promise.allSettled(older.map(r=>r.unregister()));
      }
      document.documentElement.dataset.pwaState='ready';
      if(navigator.onLine&&due('irin-sw-cache-paper11',300000))registration.active?.postMessage({type:'IRIN_ENSURE_CACHE'});
      try{const cache=await caches.open('irin-pwa-shell-20261226-paper11');document.documentElement.dataset.pwaOffline=(await cache.match('/pwa/offline.html'))?'available':'pending';}catch{document.documentElement.dataset.pwaOffline='unavailable';}
      return registration;
    }catch(error){document.documentElement.dataset.pwaState='unavailable';document.documentElement.dataset.pwaError=String(error?.name||'Error')+': '+String(error?.message||'').slice(0,250);console.warn('Irin PWA registration:',error?.name,error?.message);return null;}
  })();
  // Navigation stays native (history, deep links, PWA, Access and keyboard
  // behavior all continue to work). Use document PREFETCH only: never execute
  // another private module or its API requests before the user visits it.
  const routes=new Set(['/','/diary','/ledger','/pomodoro','/countdown','/notes','/drive','/pics','/subscriptions']);
  const navSelector='a.irin-dock-item,a.irin-sheet-link,.irin-mainnav a,a.irin-brand,a.irin-launch-item';
  const routeOf=link=>{
    if(!link)return null;
    const u=new URL(link.href,location.href);
    return u.origin===location.origin&&routes.has(u.pathname)&&!u.search&&!u.hash?u.pathname:null;
  };
  let speculation=null,immediateSpeculation=null,warmSent=new Set(),warmTimer,prefetchTimer,epoch=0;
  const economical=()=>{
    const connection=navigator.connection;
    return navigator.onLine!==false&&!connection?.saveData&&!['slow-2g','2g'].includes(connection?.effectiveType);
  };
  function warm(path){
    if(path==='/'||!routes.has(path)||warmSent.has(path)||!economical()||document.prerendering)return;
    const module=path.slice(1);
    warmSent.add(path);
    window.irinPwaReady?.then(registration=>{
      if(!economical()||document.prerendering)return;
      const worker=navigator.serviceWorker?.controller||registration?.active;
      worker?.postMessage({type:'IRIN_WARM_ROUTE',module,release:'paper11'});
    }).catch(()=>{});
  }
  function stopSpeculation(){
    epoch++;clearTimeout(warmTimer);clearTimeout(prefetchTimer);
    speculation?.remove();speculation=null;
    immediateSpeculation?.remove();immediateSpeculation=null;
  }
  function addRules(rules){
    const script=document.createElement('script');
    script.type='speculationrules';
    script.textContent=JSON.stringify(rules);
    document.head.append(script);
    return script;
  }
  function startWarmup(){
    if(document.prerendering||document.hidden||!economical())return;
    const current=location.pathname;
    if(!routes.has(current))return;
    stopSpeculation();const run=epoch;
    let previous=null;
    try{
      previous=sessionStorage.getItem('irin-last-active-module');
      if(current!=='/')sessionStorage.setItem('irin-last-active-module',current);
    }catch{}
    const likely=current==='/'&&(previous&&routes.has(previous)&&previous!=='/')?previous:current==='/'?'/ledger':'/';
    const warmCandidates=current==='/'?[likely,'/diary','/pomodoro']:[previous, current==='/ledger'?'/diary':'/ledger'];
    const schedule=()=>{if(run===epoch&&!document.hidden&&economical())for(const path of new Set(warmCandidates.filter(p=>p&&p!==current)))warm(path);};
    if('requestIdleCallback'in window)requestIdleCallback(schedule,{timeout:1500});
    else warmTimer=setTimeout(schedule,900);
    const supportsRules=HTMLScriptElement.supports?.('speculationrules');
    const paths=[...routes].filter(p=>p!==current);
    if(supportsRules){
      // Intent-based document prefetch. Only canonical suite navigation, never
      // external links, logout, shares, file downloads, queries or API calls.
      const docRule={source:'document',where:{and:[{selector_matches:navSelector},{or:paths.map(path=>({href_matches:path}))}]},eagerness:'moderate'};
      speculation=addRules({prefetch:[docRule]});
    }
    const prepare=()=>{
      if(run!==epoch||document.hidden||!economical()||document.prerendering)return;
      if(supportsRules){
        immediateSpeculation=addRules({prefetch:[{source:'list',urls:[likely],eagerness:'immediate'}]});
      }else{
        const link=document.createElement('link');
        if(!link.relList.supports?.('prefetch'))return;
        link.rel='prefetch';link.href=likely;document.head.append(link);immediateSpeculation=link;
      }
    };
    if('requestIdleCallback'in window)requestIdleCallback(prepare,{timeout:1200});
    else prefetchTimer=setTimeout(prepare,600);
  }
  function installWarmup(){
    if(document.prerendering){document.addEventListener('prerenderingchange',installWarmup,{once:true});return;}
    startWarmup();
    const onIntent=event=>{const path=routeOf(event.target.closest?.(navSelector));if(path&&path!==location.pathname)warm(path);};
    document.addEventListener('pointerover',onIntent,{passive:true});
    document.addEventListener('pointerdown',onIntent,{passive:true});
    document.addEventListener('focusin',onIntent);
    window.addEventListener('pagehide',stopSpeculation);
    window.addEventListener('pageshow',event=>{if(event.persisted){warmSent.clear();startWarmup();}});
    navigator.connection?.addEventListener?.('change',()=>{if(!economical())stopSpeculation();});
  }
  // Suppress the older entry fade when the browser is already doing a native
  // cross-document transition; the global navigation surfaces stay stationary.
  window.addEventListener('pagereveal',event=>{
    if(!event.viewTransition)return;
    document.documentElement.dataset.irinRouteTransition='1';
    event.viewTransition.ready.catch(()=>{});
    event.viewTransition.finished.catch(()=>{});
    if(matchMedia('(prefers-reduced-motion: reduce)').matches)event.viewTransition.skipTransition();
  });
  document.addEventListener('DOMContentLoaded',()=>{
    installWarmup();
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
      if(logout){stopSpeculation();clearTimeout(warmTimer);navigator.serviceWorker?.controller?.postMessage({type:'IRIN_LOGOUT'});try{for(const key of ['irin-sw-update-paper11','irin-sw-cleanup-paper11','irin-sw-cache-paper11'])sessionStorage.removeItem(key)}catch{}return;}
      const link=event.target.closest?.('a.irin-dock-item,a.irin-sheet-link,.irin-mainnav a,a.irin-brand,a.irin-launch-item');
      if(!link||event.defaultPrevented||event.button!==0||event.metaKey||event.ctrlKey||event.shiftKey||event.altKey||link.target==='_blank')return;
      const target=new URL(link.href,location.href);
      if(target.origin!==location.origin||!/^\/(?:diary|ledger|subscriptions|pics|pomodoro|notes|drive|countdown)?$/.test(target.pathname))return;
      if(target.pathname===location.pathname&&!location.hash&&!location.search){event.preventDefault();if(sheet?.open)sheet.close();return;}
      // Immediate feedback; keep normal browser navigation and history intact.
      document.querySelectorAll('.irin-pending').forEach(el=>el.classList.remove('irin-pending'));
      document.querySelectorAll('a[href="'+target.pathname+'"]').forEach(el=>{if(el.matches('.irin-dock-item,.irin-sheet-link,.irin-mainnav a,.irin-brand,.irin-launch-item'))el.classList.add('irin-pending')});
      if(sheet?.open){document.getElementById('irin-more')?.classList.add('irin-pending');sheet.close();}
    });
    window.addEventListener('pageshow',()=>document.querySelectorAll('.irin-pending').forEach(el=>el.classList.remove('irin-pending')));
    if(more&&sheet){
      more.addEventListener('click',()=>{if(!sheet.open){sheet.showModal();more.setAttribute('aria-expanded','true');}});
      close?.addEventListener('click',()=>sheet.close());
      sheet.addEventListener('click',e=>{if(e.target===sheet){const r=sheet.getBoundingClientRect();if(e.clientY<r.top||e.clientY>r.bottom||e.clientX<r.left||e.clientX>r.right)sheet.close();}});
      sheet.addEventListener('close',()=>{more.setAttribute('aria-expanded','false');if(mobile.matches)more.focus({preventScroll:true});});
      mobile.addEventListener?.('change',()=>{if(!mobile.matches&&sheet.open)sheet.close();});
    }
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
    viewport();
  });
})();
