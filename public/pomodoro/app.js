import {uploadJson, mediaProgress} from '/pics/upload-progress.js?v=1';
import {DEFAULT_SETTINGS,MODES,localDate,shiftDate,planSeconds,remainingMs,actualSeconds,pauseTimer,resumeTimer,timeString,durationString,nextMode,uuid7} from './timer-core.js?v=paper14';

export function mount(ctx){
const {document,window,history,location,matchMedia}=ctx;


const $=id=>document.getElementById(id);
const BASE='/pomodoro/api';
const STATE_KEY='irin_pomodoro_state_v1',QUEUE_KEY='irin_pomodoro_queue_v1',SETTINGS_KEY='irin_pomodoro_settings_v1';
const read=(key,fallback)=>{try{return JSON.parse(localStorage.getItem(key))??fallback;}catch{return fallback;}};
function write(key,data){try{localStorage.setItem(key,JSON.stringify(data));return true;}catch{return false;}}
function node(tag,cls,text){const n=document.createElement(tag);if(cls)n.className=cls;if(text!==undefined)n.textContent=text;return n;}
const initialState=()=>({active:null,review:null,mode:'focus',cycle:0,editor:'active',draft:{tag:'',note:''}});
let state={...initialState(),...read(STATE_KEY,{})};
let settings={...DEFAULT_SETTINGS,...read(SETTINGS_KEY,{})};
let view='timer',historyCursor=null,historySeq=0,historyRows=[],edited=null,summary=null,flushing=false,queueError='',uploading=0,heatDays=182,trendDays=7,tagRange='30d',heatData=[],statsSeq=0;
let audioContext=null,tickWorker=null,localTick=null,lastSummaryDate='',lastClock='',lastRevision=0,noteSaveTimer=null;
const saveState=()=>write(STATE_KEY,state);
const queue=()=>read(QUEUE_KEY,{});
const queueCount=()=>Object.keys(queue()).length;
const revision=()=>{lastRevision=Math.max(Date.now(),lastRevision+1);return lastRevision;};
const isCurrent=id=>state.active?.id===id||state.review?.id===id;

function toast(message,error=false){
  const n=node('div','pomo-toast'+(error?' error':''),message);$('toast-stack').append(n);setTimeout(()=>n.remove(),3800);
}
async function api(path,opts={}){
  const headers=new Headers(opts.headers||{});
  if(opts.body!==undefined&&typeof opts.body==='string')headers.set('content-type','application/json');
  const res=await fetch(BASE+path,{...opts,headers,cache:'no-store',credentials:'same-origin'});
  if(!res.headers.get('content-type')?.includes('application/json'))throw Error(res.status===401||res.status===403||res.redirected?'登录状态已过期，请重新打开工作台':'请求失败 ('+res.status+')');
  const data=await res.json();
  if(!res.ok||data.ok===false)throw Error(data.error||'请求失败 ('+res.status+')');
  return data;
}
function jsonOpts(method,body){return {method,body:JSON.stringify(body)}}
function snapshot(timer,now=Date.now(),status='in_progress'){
  return {id:timer.id,type:timer.type,status,planned_seconds:timer.planned_seconds,actual_seconds:status==='completed'?timer.planned_seconds:actualSeconds(timer,now),started_at:timer.started_at,ended_at:status==='in_progress'?null:Math.max(timer.started_at,now),local_date:timer.local_date,tag:timer.tag||'',note:timer.note||'',client_updated_at:revision()};
}
function enqueue(rec,immediate=true){
  const q=queue(),old=q[rec.id];
  if(old&&old.client_updated_at>=rec.client_updated_at)rec.client_updated_at=old.client_updated_at+1;
  q[rec.id]=rec;
  if(!write(QUEUE_KEY,q))toast('本地存储不可用，记录可能无法离线同步',true);
  renderSync();if(immediate)void flushQueue();
  return rec;
}
function renderSync(){
  const n=queueCount(),label=$('sync-label');
  label.dataset.state=!navigator.onLine?'offline':n||flushing||queueError?'pending':'online';
  label.textContent=!navigator.onLine?(n?'离线 · '+n+' 条待同步':'离线计时'):flushing?'同步中…':n?'待同步 '+n+' 条':queueError?'同步待恢复':'已同步';
  label.title=queueError||'计时与备注保存在本机，联网后自动同步';
}
function mergeServer(server){
  // Never replace an active local note while typing, but merge cloud attachments.
  for(const key of ['active','review'])if(state[key]?.id===server.id){
    state[key].images=server.images||[];
    state[key].saved=true;
  }
  saveState();
}
async function syncOne(rec){
  await api('/sessions',jsonOpts('POST',rec));
  const result=await api('/sessions/'+rec.id,jsonOpts('PATCH',rec));
  mergeServer(result.session);
  const q=queue();
  if(q[rec.id]?.client_updated_at===rec.client_updated_at){delete q[rec.id];write(QUEUE_KEY,q);}
  return result.session;
}
async function flushQueue(){
  if(flushing||!navigator.onLine){renderSync();return;}
  if(!queueCount()){renderSync();return;}
  flushing=true;queueError='';renderSync();
  try{
    while(navigator.onLine){
      const records=Object.values(queue()).sort((a,b)=>a.client_updated_at-b.client_updated_at);
      if(!records.length)break;
      for(const rec of records)await syncOne(rec);
    }
  }catch(e){queueError=e.message;}
  finally{flushing=false;renderSync();renderNoteImages();if(!queueCount())void loadSummary();if(view==='history')void loadHistory(true);if(view==='stats')void loadStats();}
}
function activeSnapshot(){return state.active?snapshot(state.active):null;}
function editorTarget(){
  if(state.editor==='review'&&state.review)return state.review;
  return state.active||state.review||null;
}
function editorDraft(){return editorTarget()||state.draft;}
function syncEditorFields(){
  const target=editorTarget();
  if(target){target.tag=$('note-tag').value;target.note=$('note-text').value;}
  else{state.draft={tag:$('note-tag').value,note:$('note-text').value};}
  saveState();
}
function recordForTarget(target){
  if(target.id===state.active?.id)return snapshot(target);
  return {...target,id:target.id,status:target.status,client_updated_at:revision()};
}
function saveEditor({immediate=true,show=true}={}){
  syncEditorFields();
  const t=editorTarget();
  if(!t){if(show)toast('备注已暂存在本机，开始计时后会关联本次记录');return null;}
  const rec=enqueue(recordForTarget(t),immediate);
  if(show)toast(navigator.onLine?'备注已保存，正在同步':'备注已保存在本机，联网后同步');
  return rec;
}
function renderEditor(){
  const t=editorTarget(),draft=editorDraft();
  $('note-title').textContent=t&&t.id===state.review?.id?'本次复盘':'本次备注';
  $('note-status').textContent=t?(t.status==='completed'?'已完成 · '+MODES[t.type]:t.status==='aborted'?'已结束 · '+MODES[t.type]:state.active?.runUntil?'计时中':'已暂停'):'开始后关联记录';
  $('note-tag').value=draft.tag||'';
  $('note-text').value=draft.note||'';
  $('note-drop').setAttribute('aria-disabled',String(!t||uploading>0));
  $('note-files').disabled=!t||uploading>0;
  $('editor-choice').hidden=!(state.active&&state.review);
  $('edit-active').classList.toggle('active',state.editor==='active');
  $('edit-review').classList.toggle('active',state.editor==='review');
  renderNoteImages();
}
function renderNoteImages(){const t=editorTarget();makeImages($('note-images'),t?.images||[],t?image=>unlinkImage(t.id,image,'note'):null);}
function formatClockDate(ms){return new Date(ms).toLocaleTimeString('zh-CN',{hour:'2-digit',minute:'2-digit',hour12:false});}
function renderClock(now=Date.now()){
  const a=state.active,mode=a?.type||state.mode||'focus';
  const planned=a?.planned_seconds||planSeconds(settings,mode),rem=a?remainingMs(a,now):planned*1000;
  const time=timeString(rem/1000);
  if(time!==lastClock){$('clock-time').textContent=time;lastClock=time;}
  $('clock-ring').style.setProperty('--progress',((1-rem/(planned*1000))*100).toFixed(3)+'%');
  $('clock-state').textContent=a?(a.runUntil?'计时中':'已暂停'):(state.review&&state.review.status==='completed'?'下一轮':'准备开始');
  $('clock-caption').textContent=(planned/60)+' 分钟'+MODES[mode];
  const btn=$('timer-action');const label=a?(a.runUntil?'暂停计时':'继续计时'):('开始'+MODES[mode]);
  if(btn.dataset.label!==label){btn.dataset.label=label;btn.replaceChildren(node('span','action-glyph',a?.runUntil?'Ⅱ':'▶'),document.createTextNode(label));}
  $('timer-end').disabled=!a||uploading>0;
  btn.disabled=uploading>0&&!a;
  document.querySelectorAll('[data-mode]').forEach(b=>{b.setAttribute('aria-pressed',String(b.dataset.mode===mode));b.disabled=!!a;});
  $('timer-hint').textContent=a&&a.runUntil?'预计 '+formatClockDate(a.runUntil)+' 结束':a?'已暂停':'';
  if(a)document.title=time+' · '+MODES[mode]+' · Irin';else document.title='番茄钟 · Irin';
}
function renderCycle(){
  const n=settings.long_break_interval,mode=state.active?.type||state.mode,completed=state.cycle%n;
  const shown=mode==='long_break'&&state.cycle>0&&completed===0?n:completed;
  const current=Math.min(n,completed+1);const dots=$('cycle-dots');dots.replaceChildren();
  for(let i=0;i<Math.min(n,12);i++){const d=node('i',i<shown?'done':i===shown?'current':'');dots.append(d);}
  $('cycle-label').textContent=mode==='long_break'?'本轮 '+n+' 个番茄已完成':mode==='short_break'?'已完成 '+completed+' / '+n+' 个番茄':'第 '+current+' / '+n+' 个番茄';
}
function renderTimer(){renderClock();renderCycle();renderEditor();}
function createActive(mode,now=Date.now(),keepReview=false){
  if(!keepReview&&state.review)enqueue({...state.review,client_updated_at:revision()});
  const duration=planSeconds(settings,mode);
  const draft=state.draft||{};
  state.active={id:uuid7(now),type:mode,status:'in_progress',planned_seconds:duration,remainingMs:duration*1000,runUntil:now+duration*1000,started_at:now,local_date:localDate(now),tag:mode==='focus'?draft.tag||'':'',note:mode==='focus'?draft.note||'':'',images:[],saved:false};
  state.mode=mode;state.draft={tag:'',note:''};
  if(!keepReview){state.review=null;state.editor='active';}
  saveState();renderTimer();tickStart();
}
function tickStart(){
  if(!tickWorker&&typeof Worker!=='undefined'){
    try{tickWorker=new Worker('/pomodoro/tick.js?v=paper14');tickWorker.onmessage=e=>tick(e.data);tickWorker.onerror=()=>{try{tickWorker.terminate();}catch{}tickWorker=null;};}catch{}
  }
  if(tickWorker)tickWorker.postMessage('start');
  if(!localTick)localTick=setInterval(()=>tick(Date.now()),500);
}
function tickStop(){
  if(tickWorker)tickWorker.postMessage('stop');
  if(localTick){clearInterval(localTick);localTick=null;}
}
function tick(now=Date.now()){
  const a=state.active;
  if(a?.runUntil&&remainingMs(a,now)<=0){finish('completed',a.runUntil);return;}
  if(view==='timer'&&a)renderClock(now);
  if(localDate()!==lastSummaryDate){lastSummaryDate=localDate();void loadSummary();}
}
function startOrPause(){
  syncEditorFields();unlockAudio();
  if(!state.active){createActive(state.mode);return;}
  if(state.active.runUntil){state.active=pauseTimer(state.active);saveState();if(state.active.saved)enqueue(snapshot(state.active));tickStop();}
  else{state.active=resumeTimer(state.active);saveState();tickStart();}
  renderTimer();
}
function finish(status,endedAt=Date.now()){
  const a=state.active;
  if(!a)return;
  // Only process a persisted run once when multiple open tabs wake together.
  const stored=read(STATE_KEY,null);
  if(stored&&stored.active?.id!==a.id){state={...initialState(),...stored};renderTimer();return;}
  if(status==='completed'&&(!a.runUntil||remainingMs(a,endedAt)>0))return;
  if(view==='timer')syncEditorFields();
  const rec=snapshot(a,endedAt,status);rec.images=a.images||[];rec.saved=a.saved;
  if(a.type==='focus'&&status==='completed')state.cycle=(state.cycle||0)+1;
  const next=status==='completed'?nextMode(a.type,state.cycle,settings.long_break_interval):a.type;
  // Preserve the last focus review during an automatically started rest.
  if(a.type==='focus'||!state.review){state.review=rec;state.editor='review';}
  state.active=null;state.mode=next;
  saveState();enqueue(rec);
  if(status==='completed'){
    announce(a.type);
    toast(MODES[a.type]+'完成'+(a.type==='focus'?'，可以写写本次复盘':''));
  }else toast('本次计时已结束，保留实际时长');
  if(status==='completed'&&a.type==='focus'&&settings.auto_start_break){createActive(next,Date.now(),true);}
  else{tickStop();renderTimer();}
}
async function confirmAction(title,message){
  $('confirm-title').textContent=title;$('confirm-message').textContent=message;
  const dialog=$('confirm-dialog');dialog.returnValue='cancel';dialog.showModal();
  return new Promise(resolve=>dialog.addEventListener('close',()=>resolve(dialog.returnValue==='confirm'),{once:true}));
}
function unlockAudio(){
  try{const Audio=window.AudioContext||window.webkitAudioContext;if(!Audio)return;audioContext||=new Audio();if(audioContext.state==='suspended')audioContext.resume().catch(()=>{});}catch{}
}
function playChime(){
  try{unlockAudio();if(!audioContext)return;const ctx=audioContext,t=ctx.currentTime;
    [523.25,659.25,783.99].forEach((freq,i)=>{const o=ctx.createOscillator(),g=ctx.createGain();o.type='sine';o.frequency.value=freq;g.gain.setValueAtTime(0,t+i*.17);g.gain.linearRampToValueAtTime(.09,t+i*.17+.025);g.gain.exponentialRampToValueAtTime(.001,t+i*.17+.45);o.connect(g);g.connect(ctx.destination);o.start(t+i*.17);o.stop(t+i*.17+.5);});
  }catch{}
}
function announce(mode){
  if(settings.sound_enabled)playChime();
  if('Notification'in window&&Notification.permission==='granted'){
    const title=MODES[mode]+'结束',options={body:mode==='focus'?'休息一下，准备下一轮专注。':'休息结束，准备继续专注。',tag:'irin-pomodoro',icon:'/pomodoro/icon.svg'};
    try{new Notification(title,options);}catch{if('serviceWorker'in navigator)navigator.serviceWorker.getRegistration('/').then(r=>r?.showNotification(title,options)).catch(()=>{});}
  }
}
function notificationState(){
  const state='Notification'in window?Notification.permission:'unsupported';
  $('notification-status').textContent=state==='granted'?'已开启':state==='denied'?'已拒绝；可在浏览器站点设置中开启':state==='unsupported'?'当前浏览器不支持通知':'尚未授权';
  $('notification-button').disabled=state==='granted'||state==='denied'||state==='unsupported';
  $('notification-button').textContent=state==='granted'?'已授权':'授权通知';
}

function safeImageURL(url){try{const u=new URL(url,location.origin);if(u.protocol==='https:'&&u.hostname==='media.example.invalid')u.hostname='assets.example.invalid';return u.protocol==='https:'&&u.hostname==='assets.example.invalid'&&/^\/[a-f0-9]{32}\.[a-z0-9]+$/i.test(u.pathname)?u.href:null;}catch{return null;}}
function makeImages(container,images,remove){
  container.replaceChildren();
  for(const img of images||[]){
    const url=safeImageURL(img.url);if(!url)continue;
    const item=node('div','image-thumb'),button=node('button','image-open');button.type='button';button.title=img.orig_filename||'查看原图';button.setAttribute('aria-label','查看 '+(img.orig_filename||'原图'));
    const photo=node('img');photo.src=url;photo.alt=img.orig_filename||'图片';photo.loading='lazy';photo.addEventListener('error',()=>{if(photo.isConnected)button.replaceChildren(node('span','image-fallback',img.orig_filename||'打开原图'));},{once:true});
    button.append(photo);button.addEventListener('click',()=>showLightbox(img));item.append(button);
    if(remove){const rm=node('button','image-remove','×');rm.type='button';rm.title='从这条记录移除（保留图床原图）';rm.setAttribute('aria-label','移除附件');rm.addEventListener('click',()=>remove(img));item.append(rm);}
    container.append(item);
  }
}
function showLightbox(img){
  const url=safeImageURL(img.url);if(!url)return;
  $('lightbox-name').textContent=img.orig_filename||'原图';$('lightbox-img').src=url;$('lightbox-img').alt=img.orig_filename||'原图';$('lightbox-link').href=url;$('lightbox-copy').dataset.url=url;$('lightbox').showModal();
}
async function copyText(text){
  try{await navigator.clipboard.writeText(text);toast('已复制直链');}catch{const t=node('textarea');t.value=text;t.style.position='fixed';t.style.opacity='0';document.body.append(t);t.select();const ok=document.execCommand('copy');t.remove();toast(ok?'已复制直链':'复制失败，请打开原图手动复制',!ok);}
}
function applyImageUpdate(id,image){
  for(const k of ['active','review'])if(state[k]?.id===id){const list=state[k].images||[];if(!list.some(x=>x.id===image.id))list.push(image);state[k].images=list;state[k].saved=true;}
  if(edited?.id===id){edited.images=edited.images||[];if(!edited.images.some(x=>x.id===image.id))edited.images.push(image);renderEditImages();}
  saveState();renderNoteImages();
}
async function ensureTargetSaved(id){
  const target=editorTarget();
  if(target?.id!==id)return;
  const rec=saveEditor({immediate:false,show:false});
  if(rec)await syncOne(rec);
}
async function uploadFiles(files,where){
  const target=where==='edit'?edited:editorTarget();
  if(!target){toast('请先开始计时或打开历史记录，再粘贴图片',true);return;}
  if(!navigator.onLine){toast('原图上传需要网络，备注和计时仍在本地保存',true);return;}
  const id=target.id,list=Array.from(files).slice(0,20);
  if(!list.length)return;
  uploading++;renderEditor();$('edit-drop').setAttribute('aria-disabled','true');$('edit-files').disabled=true;
  const progress=mediaProgress($(where==='edit'?'edit-drop':'note-drop'),{after:true,total:list.length,processing:'正在保存并校验原图…'});
  let done=0,failed=0;progress.prepare(list[0],1,'正在同步记录…');
  try{
    if(where==='note')await ensureTargetSaved(id);
    if(where==='edit')await saveEditedFields(false);
    for(const [index,file] of list.entries()){
      progress.prepare(file,index+1,'正在计算原图校验值…');
      if(!file.size||file.size>20*1024*1024){failed++;toast((file.name||'图片')+' 超过 20 MB 或为空',true);continue;}
      try{
        const sha=Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',await file.arrayBuffer())),b=>b.toString(16).padStart(2,'0')).join('');
        const result=await uploadJson(BASE+'/sessions/'+id+'/images?filename='+encodeURIComponent(file.name||'截图.png'),{method:'POST',headers:{'content-type':file.type||'application/octet-stream'},body:file},progress.update);
        applyImageUpdate(id,result.image);
        if(sha!==result.image.sha256){failed++;toast('上传校验异常，请检查图片',true);}else {done++;toast('原图已保存至图床');}
      }catch(e){failed++;toast(e.message,true);}
    }
  }catch(e){failed++;toast(e.message,true);}
  finally{progress.finish(done,failed);uploading--;renderEditor();$('edit-drop').setAttribute('aria-disabled','false');$('edit-files').disabled=false;if(view==='history')void loadHistory(true);}
}
async function unlinkImage(id,img,where){
  if(!await confirmAction('移除附件？','仅解除与这次番茄记录的关联，原图仍保留在统一图床。'))return;
  try{
    await api('/sessions/'+id+'/images/'+img.id,{method:'DELETE'});
    for(const k of ['active','review'])if(state[k]?.id===id)state[k].images=(state[k].images||[]).filter(x=>x.id!==img.id);
    if(edited?.id===id){edited.images=(edited.images||[]).filter(x=>x.id!==img.id);renderEditImages();}
    saveState();renderNoteImages();toast('附件关联已移除');if(view==='history')void loadHistory(true);
  }catch(e){toast(e.message,true);}
}
function bindDrop(zoneId,inputId,where){
  const zone=$(zoneId),input=$(inputId);
  zone.addEventListener('click',e=>{if(e.target!==input&&zone.getAttribute('aria-disabled')!=='true')input.click();});
  zone.addEventListener('keydown',e=>{if((e.key==='Enter'||e.key===' ')&&zone.getAttribute('aria-disabled')!=='true'){e.preventDefault();input.click();}});
  zone.addEventListener('dragover',e=>{e.preventDefault();if(zone.getAttribute('aria-disabled')!=='true')zone.classList.add('drag');});
  zone.addEventListener('dragleave',()=>zone.classList.remove('drag'));
  zone.addEventListener('drop',e=>{e.preventDefault();zone.classList.remove('drag');if(zone.getAttribute('aria-disabled')!=='true')void uploadFiles(e.dataTransfer.files,where);});
  input.addEventListener('change',()=>{const files=Array.from(input.files);input.value='';void uploadFiles(files,where);});
}
function renderSummary(){
  const s=summary||{today_count:0,today_seconds:0,week_seconds:0,month_seconds:0,all_seconds:0,streak:0};
  const goal=settings.daily_goal_count,percent=Math.min(100,Math.round(s.today_count/goal*100));
  $('today-count').textContent=s.today_count;$('today-goal').textContent=goal;$('today-percent').textContent=percent+'%';$('today-progress').setAttribute('aria-valuenow',percent);$('today-progress').firstElementChild.style.width=percent+'%';
  $('today-date').textContent=localDate();$('today-time').textContent=durationString(s.today_seconds);$('today-streak').textContent=s.streak+' 天';
  for(const [id,value] of [['stat-today',s.today_seconds],['stat-week',s.week_seconds],['stat-month',s.month_seconds],['stat-all',s.all_seconds]])$(id).textContent=durationString(value);
}
async function loadSummary(){
  try{const res=await api('/stats/summary?today='+localDate());summary=res.summary;write('irin_pomodoro_summary_v1',summary);}
  catch{summary=read('irin_pomodoro_summary_v1',null);if(summary&&summary.local_date!==localDate())summary={...summary,today_count:0,today_seconds:0};}
  lastSummaryDate=localDate();renderSummary();
}
function renderNoteMarkdown(container,value){
  // DOM nodes instead of raw HTML: basic Markdown emphasis/code/links, always safe for user text.
  const re=/(`[^`\n]+`|\*\*[^*\n]+\*\*|~~[^~\n]+~~|\*[^*\n]+\*|https?:\/\/[^\s<>]+)/g;
  let index=0;
  for(const m of String(value).matchAll(re)){
    if(m.index>index)container.append(document.createTextNode(value.slice(index,m.index)));
    const s=m[0];let el;
    if(s.startsWith('`'))el=node('code','',s.slice(1,-1));
    else if(s.startsWith('**'))el=node('strong','',s.slice(2,-2));
    else if(s.startsWith('~~'))el=node('del','',s.slice(2,-2));
    else if(s.startsWith('*'))el=node('em','',s.slice(1,-1));
    else {el=node('a','',s);el.href=s;el.target='_blank';el.rel='noopener noreferrer';}
    container.append(el);index=m.index+s.length;
  }
  if(index<value.length)container.append(document.createTextNode(value.slice(index)));
}
const STATUS_LABEL={in_progress:'未结算',completed:'已完成',aborted:'已结束'};
function renderHistory(){
  const list=$('history-list');list.replaceChildren();
  if(!historyRows.length){list.append(node('div','empty-state','暂无符合条件的番茄记录'));return;}
  let prior='';
  for(const r of historyRows){
    if(r.local_date!==prior){prior=r.local_date;list.append(node('div','history-day',r.local_date));}
    const card=node('article','pomo-card history-card'),icon=node('div','rec-icon',r.type==='focus'?'◷':'☕'),main=node('div','record-main'),top=node('div','rec-top');
    top.append(node('h3','',MODES[r.type]||r.type),node('span','rec-badge '+r.status,STATUS_LABEL[r.status]||r.status));
    if(r.tag)top.append(node('span','rec-badge','#'+r.tag));
    const duration=r.status==='in_progress'?'计划 '+durationString(r.planned_seconds):durationString(r.actual_seconds);
    const times=formatClockDate(r.started_at)+(r.ended_at?' – '+formatClockDate(r.ended_at):' · 未结算')+' · '+duration;
    main.append(top,node('div','rec-time',times));
    if(r.note){const note=node('div','rec-note');renderNoteMarkdown(note,r.note);main.append(note);}
    if(r.images?.length){const imgs=node('div','image-grid');makeImages(imgs,r.images,null);main.append(imgs);}
    const edit=node('button','pomo-btn secondary small','编辑');edit.type='button';edit.addEventListener('click',()=>openEditor(r.id));
    card.append(icon,main,edit);list.append(card);
  }
}
function historyParams(reset){
  const params=new URLSearchParams({limit:30});
  for(const [k,id]of [['from','filter-from'],['to','filter-to'],['tag','filter-tag'],['type','filter-type']])if($(id).value)params.set(k,$(id).value);
  if(!reset&&historyCursor)params.set('cursor',historyCursor);
  return params;
}
async function loadHistory(reset=true){
  const seq=++historySeq;
  if(reset){historyCursor=null;$('history-more').hidden=true;$('history-list').replaceChildren(node('div','empty-state','正在加载记录…'));}
  $('history-more').disabled=true;
  try{
    const res=await api('/sessions?'+historyParams(reset));
    if(seq!==historySeq)return;
    historyRows=reset?res.sessions:[...historyRows,...res.sessions];historyCursor=res.cursor;
    renderHistory();$('history-more').hidden=!historyCursor;
    addTags(historyRows.map(r=>r.tag));
  }catch(e){if(seq===historySeq){$('history-list').replaceChildren(node('div','empty-state',e.message+'，联网后可重新加载。'));}}
  finally{if(seq===historySeq)$('history-more').disabled=false;}
}
async function openEditor(id){
  if(state.active?.id===id){showView('timer');state.editor='active';renderEditor();toast('本次正在计时，请在专注页编辑');return;}
  try{
    const response=await api('/sessions/'+id);edited=response.session;
    $('edit-meta').textContent=edited.local_date+' · '+MODES[edited.type]+' · '+STATUS_LABEL[edited.status];
    $('edit-tag').value=edited.tag;$('edit-text').value=edited.note;
    renderEditImages();$('edit-dialog').showModal();
  }catch(e){toast(e.message,true);}
}
function renderEditImages(){makeImages($('edit-images'),edited?.images||[],img=>unlinkImage(edited.id,img,'edit'));}
async function saveEditedFields(show=true){
  if(!edited)return;
  const result=await api('/sessions/'+edited.id,jsonOpts('PATCH',{tag:$('edit-tag').value,note:$('edit-text').value,client_updated_at:revision()}));edited=result.session;
  if(state.review?.id===edited.id){state.review={...edited,saved:true};saveState();}
  if(show){$('edit-dialog').close();toast('记录已保存');void loadHistory(true);renderEditor();}
  return edited;
}
async function deleteEdited(){
  if(!edited||uploading>0)return;
  if(!await confirmAction('删除这条番茄记录？','记录及备注、图片关联将被删除；原图仍保存在图床中。'))return;
  const id=edited.id;
  try{
    if(queue()[id]){await flushQueue();if(queue()[id])throw Error('请先同步此条待提交记录');}
    await api('/sessions/'+id,{method:'DELETE'});
    if(state.review?.id===id){state.review=null;state.editor='active';saveState();renderEditor();}
    $('edit-dialog').close();edited=null;toast('已删除番茄记录');void loadHistory(true);void loadSummary();
  }catch(e){toast(e.message,true);}
}
function addTags(tags){
  const list=$('tag-suggestions'),set=new Set([...list.options].map(x=>x.value));
  for(const tag of tags)if(tag&&!set.has(tag)){const o=node('option');o.value=tag;list.append(o);set.add(tag);}
}
function selectSegment(container,key,value){container.querySelectorAll('button').forEach(b=>b.setAttribute('aria-pressed',String(b.dataset[key]===String(value))));}
function weekDay(date){return (new Date(date+'T00:00:00Z').getUTCDay()+6)%7;}
function renderHeatmap(days){
  const grid=$('heat-grid'),months=$('heat-months');grid.replaceChildren();months.replaceChildren();
  const selected=days.slice(-heatDays);
  if(!selected.length){$('heat-total').textContent='暂无统计数据';return;}
  const offset=weekDay(selected[0].date);
  for(let i=0;i<offset;i++)grid.append(node('span'));
  const max=Math.max(1,...selected.map(d=>d.seconds));
  let month='',columns=0;
  for(let i=0;i<selected.length;i++){
    const d=selected[i],column=Math.floor((offset+i)/7)+1;columns=Math.max(columns,column);
    if(d.date.slice(0,7)!==month){month=d.date.slice(0,7);const label=node('span','',Number(month.slice(5))+'月');label.style.gridColumn=String(column);months.append(label);}
    const button=node('button');button.type='button';button.dataset.level=String(d.seconds?Math.max(1,Math.min(4,Math.ceil(d.seconds/max*4))):0);
    button.title=d.date+' · '+d.count+' 个番茄 · '+durationString(d.seconds);button.setAttribute('aria-label',button.title);
    button.addEventListener('click',()=>{$('filter-from').value=d.date;$('filter-to').value=d.date;$('filter-tag').value='';$('filter-type').value='focus';showView('history');});
    grid.append(button);
  }
  months.style.gridTemplateColumns='repeat('+columns+',12px)';
  $('heat-total').textContent=selected.reduce((sum,d)=>sum+d.count,0)+' 个番茄 · '+selected.filter(d=>d.count>0).length+' 天有记录';
}
function renderTrend(days){
  const data=days.slice(-trendDays),bars=$('trend-bars');bars.replaceChildren();bars.classList.toggle('dense',trendDays===30);
  const max=Math.max(60,...data.map(d=>d.seconds));$('trend-caption').textContent='分钟 · 期间最高 '+Math.round(max/60)+' 分钟';
  for(const [idx,d]of data.entries()){
    const col=node('div','trend-column'),value=node('span','trend-value',d.seconds?Math.round(d.seconds/60):''),track=node('div','trend-track'),fill=node('div','trend-fill'),label=node('span','trend-label',trendDays===7||idx%5===0||idx===data.length-1?d.date.slice(5):'');
    fill.style.height=Math.max(1,d.seconds/max*100)+'%';if(!d.seconds)fill.style.opacity='.13';col.title=d.date+' · '+Math.round(d.seconds/60)+' 分钟';track.append(fill);col.append(value,track,label);bars.append(col);
  }
}
function renderTagStats(tags){
  const box=$('tag-bars');box.replaceChildren();if(!tags.length){box.append(node('div','empty-state','暂无已完成的专注记录'));return;}
  const total=tags.reduce((s,t)=>s+t.seconds,0);
  for(const tag of tags){
    const row=node('div','tag-row'),top=node('div','tag-top');top.append(node('strong','',tag.tag||'未分类'),node('span','',durationString(tag.seconds)+' · '+(total?Math.round(tag.seconds/total*100):0)+'%'));
    const track=node('div','tag-track'),fill=node('span');fill.style.width=(total?tag.seconds/total*100:0)+'%';track.append(fill);row.append(top,track);box.append(row);
  }
  addTags(tags.map(t=>t.tag));
}
async function loadStats(){
  const seq=++statsSeq,local=localDate();void loadSummary();
  try{
    const [heat,tags]=await Promise.all([api('/stats/heatmap?from='+shiftDate(local,-364)+'&to='+local),api('/stats/tags?range='+tagRange+'&today='+local)]);
    if(seq!==statsSeq)return;heatData=heat.days;renderHeatmap(heat.days);renderTrend(heat.days);renderTagStats(tags.tags);
  }catch(e){if(seq===statsSeq){$('heat-total').textContent='加载失败：'+e.message;$('tag-bars').replaceChildren(node('div','empty-state','联网后重试'));}}
}
function renderSettings(){
  const form=$('settings-form');
  for(const key in DEFAULT_SETTINGS){
    const field=form.elements.namedItem(key);if(!field)continue;
    if(field.type==='checkbox')field.checked=!!settings[key];else field.value=settings[key];
  }
  notificationState();
}
async function loadSettings(){
  try{const r=await api('/settings');settings={...DEFAULT_SETTINGS,...r.settings};write(SETTINGS_KEY,settings);renderSettings();renderTimer();renderSummary();}
  catch{renderSettings();}
}
async function saveSettings(e){
  e.preventDefault();const form=$('settings-form'),data={};
  for(const key in DEFAULT_SETTINGS){const f=form.elements.namedItem(key);data[key]=f.type==='checkbox'?(f.checked?1:0):Number(f.value);}
  $('settings-status').textContent='正在保存…';
  try{const r=await api('/settings',jsonOpts('PUT',data));settings={...DEFAULT_SETTINGS,...r.settings};write(SETTINGS_KEY,settings);renderSettings();renderTimer();renderSummary();$('settings-status').textContent='已保存';toast('计时偏好已保存');}
  catch(e){$('settings-status').textContent=e.message;toast(e.message,true);}
}
function showView(which){
  if(!['timer','history','stats','settings'].includes(which))return;
  view=which;
  for(const el of document.querySelectorAll('.pomo-view'))el.hidden=el.id!=='view-'+which;
  document.querySelectorAll('.pomo-tab').forEach(b=>b.setAttribute('aria-selected',String(b.dataset.view===which)));
  if(which==='timer'){renderTimer();void loadSummary();}
  if(which==='history')void loadHistory(true);
  if(which==='stats')void loadStats();
  if(which==='settings')renderSettings();
}
function attachEvents(){
  document.querySelectorAll('.pomo-tab').forEach(b=>b.addEventListener('click',()=>showView(b.dataset.view)));
  document.querySelectorAll('[data-mode]').forEach(b=>b.addEventListener('click',()=>{if(state.active)return;syncEditorFields();state.mode=b.dataset.mode;saveState();renderTimer();}));
  $('timer-action').addEventListener('click',startOrPause);
  $('timer-end').addEventListener('click',async()=>{if(state.active&&await confirmAction('结束本次计时？','将保留已进行的实际时长和备注，未完成记录不计入今日目标。'))finish('aborted');});
  for(const id of ['note-tag','note-text'])$(id).addEventListener('input',()=>{
    syncEditorFields(); clearTimeout(noteSaveTimer); const target=editorTarget();
    // Draft notes are local until saved; completed or already-synced records autosave.
    if(target&&(target.status!=='in_progress'||target.saved)){const tid=target.id;noteSaveTimer=setTimeout(()=>{if(editorTarget()?.id===tid)saveEditor({show:false});else{const other=state.review?.id===tid?state.review:state.active?.id===tid?state.active:null;if(other)enqueue(recordForTarget(other));}},650);}
  });
  $('edit-active').addEventListener('click',()=>{syncEditorFields();if(state.editor==='review'&&state.review)enqueue(recordForTarget(state.review));state.editor='active';saveState();renderEditor();});
  $('edit-review').addEventListener('click',()=>{syncEditorFields();if(state.active?.saved)enqueue(recordForTarget(state.active));state.editor='review';saveState();renderEditor();});
  $('save-note').addEventListener('click',()=>saveEditor());
  bindDrop('note-drop','note-files','note');bindDrop('edit-drop','edit-files','edit');
  document.addEventListener('paste',e=>{
    if($('lightbox').open||$('confirm-dialog').open)return;
    const files=[...(e.clipboardData?.items||[])].filter(x=>x.kind==='file'&&x.type.startsWith('image/')).map(x=>x.getAsFile()).filter(Boolean);
    if(files.length&&($('edit-dialog').open||(view==='timer'&&editorTarget()))){e.preventDefault();void uploadFiles(files,$('edit-dialog').open?'edit':'note');}
  });
  $('lightbox-copy').addEventListener('click',()=>copyText($('lightbox-copy').dataset.url||''));
  $('lightbox').addEventListener('close',()=>{$('lightbox-img').removeAttribute('src');});
  $('history-filters').addEventListener('submit',e=>{e.preventDefault();if($('filter-from').value&&$('filter-to').value&&$('filter-from').value>$('filter-to').value){toast('开始日期不能晚于结束日期',true);return;}void loadHistory(true);});
  $('history-reset').addEventListener('click',()=>{$('history-filters').reset();void loadHistory(true);});
  $('history-more').addEventListener('click',()=>loadHistory(false));
  $('save-record').addEventListener('click',async()=>{try{await saveEditedFields();}catch(e){toast(e.message,true);}});
  $('delete-record').addEventListener('click',deleteEdited);
  $('heat-range').addEventListener('click',e=>{const b=e.target.closest('button[data-days]');if(!b)return;heatDays=Number(b.dataset.days);selectSegment($('heat-range'),'days',heatDays);renderHeatmap(heatData);});
  $('trend-range').addEventListener('click',e=>{const b=e.target.closest('button[data-days]');if(!b)return;trendDays=Number(b.dataset.days);selectSegment($('trend-range'),'days',trendDays);renderTrend(heatData);});
  $('tag-range').addEventListener('click',e=>{const b=e.target.closest('button[data-range]');if(!b)return;tagRange=b.dataset.range;selectSegment($('tag-range'),'range',tagRange);void loadStats();});
  $('settings-form').addEventListener('submit',saveSettings);
  $('notification-button').addEventListener('click',async()=>{try{if('Notification'in window)await Notification.requestPermission();}catch{}notificationState();});
  $('sound-test').addEventListener('click',()=>{playChime();toast('正在播放提示音');});
  $('sync-now').addEventListener('click',async()=>{await flushQueue();await loadSummary();toast(queueCount()?'仍有 '+queueCount()+' 条待同步':'数据已同步',!!queueCount());});
  window.addEventListener('online',()=>{renderSync();void flushQueue();void loadSummary();});
  window.addEventListener('offline',renderSync);
  window.addEventListener('focus',()=>{tick();if(navigator.onLine)void flushQueue();});
  document.addEventListener('visibilitychange',()=>{if(!document.hidden){tick();if(navigator.onLine)void flushQueue();}});
  window.addEventListener('storage',e=>{
    if(e.key===STATE_KEY){state={...initialState(),...read(STATE_KEY,{})};renderTimer();if(state.active?.runUntil)tickStart();else tickStop();}
    if(e.key===QUEUE_KEY){renderSync();if(navigator.onLine&&!flushing)void flushQueue();}
    if(e.key===SETTINGS_KEY){settings={...DEFAULT_SETTINGS,...read(SETTINGS_KEY,{})};renderTimer();renderSummary();}
  });
  setInterval(()=>{if(navigator.onLine&&queueCount())void flushQueue();if(localDate()!==lastSummaryDate)void loadSummary();},15000);
}
async function initOffline(){
  if(!('serviceWorker'in navigator)){$('offline-status').textContent='支持当前页面离线计时；此浏览器不支持离线重开';return;}
  try{const registration=await window.irinPwaReady;if(!registration?.active)throw new Error('PWA 未就绪');$('offline-status').textContent='已启用工作台离线页面缓存（不缓存 API 私密数据）';}
  catch{$('offline-status').textContent='当前页面支持离线计时，离线重开不可用';}
}
renderTimer();renderSummary();renderSettings();renderSync();attachEvents();
if(state.active?.runUntil){tickStart();tick();}
void loadSettings();void loadSummary();void flushQueue();void initOffline();


return {activate(){tick();renderSync();}};
}
// Direct-document fallback for a previously cached shell.
if(!globalThis.__irinSpa)mount({document:globalThis.document,window:globalThis,history:globalThis.history,location:globalThis.location,matchMedia:globalThis.matchMedia.bind(globalThis),setBodyOverflow:value=>{globalThis.document.body.style.overflow=value;}});
