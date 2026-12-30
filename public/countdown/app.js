import {todayDate,eventDays,compareEvents} from './dates.js?v=grove22';
import {uploadJson,mediaProgress} from '/pics/upload-progress.js?v=1';

export function mount(ctx){
const {document,window,history,location,matchMedia}=ctx;

const $=id=>document.getElementById(id);
const list=$('cd-list'), state=$('cd-state'), dialog=$('cd-dialog'),form=$('cd-form');
let events=[],filter='all',today=todayDate(),loaded=false,editing=null,saving=false;
const fmt=date=>date.replace(/-/g,' / ');
function node(tag,cls,text){const el=document.createElement(tag);if(cls)el.className=cls;if(text!==undefined)el.textContent=text;return el;}
function updateToday(){
  today=todayDate();
  const weekday=new Intl.DateTimeFormat('zh-CN',{weekday:'long',timeZone:'Asia/Shanghai'}).format(new Date(today+'T12:00:00+08:00'));
  $('cd-today').textContent=fmt(today)+' · '+weekday;
}
function message(text){const el=$('cd-message');el.textContent=text;el.hidden=!text;}
function formError(text){const el=$('cd-form-error');el.textContent=text;el.hidden=!text;}
function showState(text,action,label){
  state.replaceChildren(node('span','',text));state.hidden=false;
  if(action){const btn=node('button','cd-secondary',label);btn.type='button';btn.addEventListener('click',action);state.append(btn);}
}
async function api(path='',method='GET',body){
  const response=await fetch('/countdown/api/events'+path,{method,credentials:'same-origin',cache:'no-store',headers:body?{'Content-Type':'application/json'}:{},body:body?JSON.stringify(body):undefined});
  let data;try{data=await response.json();}catch{throw new Error(response.redirected?'登录已过期，请重新打开站点':'无法连接服务，请稍后重试');}
  if(!response.ok||!data.ok)throw new Error(data.error||'请求失败');
  return data;
}
function render(){
  updateToday();
  if(!loaded)return;
  list.setAttribute('aria-busy','false');
  list.replaceChildren();
  const shown=events.filter(e=>{const delta=eventDays(e,today).delta;return filter==='all'||(filter==='upcoming'?delta>=0:delta<0);}).sort((a,b)=>compareEvents(a,b,today));
  if(!shown.length){
    showState(events.length?'没有符合条件的事件':'还没有倒数日',events.length?null:()=>openEditor(),'新建倒数日');
    return;
  }
  state.hidden=true;
  const fragment=document.createDocumentFragment();
  for(const event of shown){
    const {target,delta}=eventDays(event,today);
    const card=node('article','cd-card');
    const top=node('div','cd-card-top'),title=node('h2','cd-card-title',event.title);
    if(event.pinned)title.append(node('span','cd-pin','置顶'));
    const edit=node('button','cd-card-edit','编辑');edit.type='button';edit.setAttribute('aria-label','编辑 '+event.title);edit.addEventListener('click',()=>openEditor(event));
    top.append(title,edit);
    const count=node('div','cd-count');count.dataset.status=delta<0?'past':delta===0?'today':'upcoming';
    if(delta===0)count.append(node('span','cd-value','今天'));
    else count.append(node('span','cd-count-label',delta>0?'还剩':'已过'),node('span','cd-value',String(Math.abs(delta))),node('span','cd-count-label','天'));
    const date=node('p','cd-card-date');date.append(node('span','',fmt(target)));
    if(event.repeat==='yearly')date.append(node('span','','每年重复'));
    if(target!==event.target_date)date.append(node('span','','始于 '+fmt(event.target_date)));
    card.append(top,count,date);
    if(event.note)card.append(node('p','cd-note',event.note));
    const comments=node('button','cd-card-comments','评论');comments.type='button';comments.setAttribute('aria-label','评论 '+event.title);comments.addEventListener('click',()=>openComments(event));card.append(comments);
    fragment.append(card);
  }
  list.append(fragment);
}
async function load(){
  loaded=false;list.setAttribute('aria-busy','true');$('cd-add').disabled=true;showState('正在加载…');
  try{const data=await api();events=data.events;loaded=true;render();$('cd-add').disabled=false;message('');openPlan();}
  catch(e){list.setAttribute('aria-busy','false');showState(navigator.onLine?'加载失败，请重试。':'当前离线，联网后查看倒数日。',load,'重试');}
}
function openEditor(event=null){
  if(saving||!loaded)return;
  editing=event?.id||null;
  $('cd-dialog-title').textContent=editing?'编辑倒数日':'新建倒数日';
  $('cd-title').value=event?.title||'';
  $('cd-date').value=event?.target_date||todayDate();
  $('cd-note').value=event?.note||'';
  $('cd-repeat').value=event?.repeat||'none';
  $('cd-pinned').checked=!!event?.pinned;
  $('cd-delete').hidden=!editing;
  formError('');dialog.showModal();
}
function busy(value){
  saving=value;for(const el of form.elements)el.disabled=value;
  $('cd-save').textContent=value?'处理中…':'保存';
}
$('cd-add').addEventListener('click',()=>openEditor());
for(const button of document.querySelectorAll('[data-filter]'))button.addEventListener('click',()=>{filter=button.dataset.filter;for(const el of document.querySelectorAll('[data-filter]'))el.setAttribute('aria-pressed',String(el===button));render();});
$('cd-close').addEventListener('click',()=>{if(!saving)dialog.close();});
$('cd-cancel').addEventListener('click',()=>{if(!saving)dialog.close();});
dialog.addEventListener('cancel',e=>{if(saving)e.preventDefault();});
form.addEventListener('submit',async e=>{
  e.preventDefault();if(saving)return;
  const title=$('cd-title').value.trim();if(!title){formError('请输入事件名称');return;}
  const body={title,target_date:$('cd-date').value,repeat:$('cd-repeat').value,note:$('cd-note').value,pinned:$('cd-pinned').checked};
  const id=editing;busy(true);formError('');
  try{
    const {event}=await api(id?'/'+id:'',id?'PUT':'POST',body);
    events=events.filter(x=>x.id!==event.id);events.push(event);
    filter='all';for(const el of document.querySelectorAll('[data-filter]'))el.setAttribute('aria-pressed',String(el.dataset.filter==='all'));
    dialog.close();render();message(id?'已保存修改':'已新建倒数日');
  }catch(e){formError(e.message);}finally{busy(false);}
});
$('cd-delete').addEventListener('click',async()=>{
  if(saving||!editing||!confirm('确定删除这个倒数日及其全部评论？图床原图仍会保留。'))return;
  const id=editing;busy(true);formError('');
  try{await api('/'+id,'DELETE');events=events.filter(e=>e.id!==id);dialog.close();render();message('已删除倒数日');}
  catch(e){formError(e.message);}finally{busy(false);}
});
const commentDialog=$('cd-comments-dialog'),commentForm=$('cd-comment-form'),commentList=$('cd-comments-list');
let activeEvent=null,commentRows=[],nextOffset=null,commentBusy=false,commentLoading=false,commentEditing=null,draftId=null,photos=[],commentGeneration=0;
function commentError(text){const el=$('cd-comment-error');el.textContent=text;el.hidden=!text;}
function commentStatus(text){$('cd-comments-status').textContent=text;$('cd-comments-status').hidden=!text;}
function commentPath(extra=''){return '/'+activeEvent.id+'/comments'+extra;}
function clearPhotos(){for(const p of photos)if(p.preview)URL.revokeObjectURL(p.preview);photos=[];}
function resetDraft(){
  clearPhotos();commentEditing=null;draftId=crypto.randomUUID();$('cd-comment-text').value='';$('cd-comment-files').value='';
  $('cd-comment-label').textContent='写评论';$('cd-comment-send').textContent='发布';$('cd-comment-cancel').hidden=true;$('cd-comment-progress').replaceChildren();commentError('');renderPreviews();
}
function renderPreviews(){
  const host=$('cd-photo-previews');host.replaceChildren();
  $('cd-photo-hint').hidden=!photos.length;
  for(const [index,p] of photos.entries()){
    const wrap=node('div','cd-photo-preview'),img=node('img','',undefined);img.alt=p.name||'照片';img.src=p.preview||p.url;img.loading='lazy';
    img.addEventListener('error',()=>{img.hidden=true;wrap.prepend(node('span','cd-photo-fallback',p.name||'照片'));},{once:true});
    const remove=node('button','cd-photo-remove','×');remove.type='button';remove.disabled=commentBusy;remove.setAttribute('aria-label','移除照片 '+(index+1));remove.addEventListener('click',()=>{if(commentBusy)return;if(p.preview)URL.revokeObjectURL(p.preview);photos.splice(index,1);renderPreviews();});
    wrap.append(img,remove);host.append(wrap);
  }
  $('cd-photo-add').disabled=commentBusy||commentLoading||photos.length>=9;
}
function renderComments(){
  commentList.replaceChildren();
  for(const c of commentRows){
    const row=node('article','cd-comment-row'),head=node('header','cd-comment-meta');
    const time=node('time','',new Intl.DateTimeFormat('zh-CN',{timeZone:'Asia/Shanghai',year:'numeric',month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit',hour12:false}).format(new Date(c.created_at)));time.dateTime=new Date(c.created_at).toISOString();
    if(c.updated_at>c.created_at)time.append(document.createTextNode(' · 已编辑'));
    const actions=node('div','cd-comment-row-actions'),edit=node('button','cd-comment-link','编辑'),del=node('button','cd-comment-link cd-comment-danger','删除');
    edit.type=del.type='button';edit.disabled=del.disabled=commentBusy;
    edit.addEventListener('click',()=>editComment(c));del.addEventListener('click',()=>deleteComment(c));
    actions.append(edit,del);head.append(time,actions);row.append(head);
    if(c.content)row.append(node('p','cd-comment-content',c.content));
    if(c.images?.length){
      const grid=node('div','cd-photo-grid');
      for(const img of c.images){
        const link=node('a','cd-comment-photo');link.href=img.url;link.target='_blank';link.rel='noopener noreferrer';link.setAttribute('aria-label','查看原图 '+(img.name||'照片'));
        const el=node('img','');el.src=img.url;el.alt=img.name||'评论照片';el.loading='lazy';el.decoding='async';el.referrerPolicy='no-referrer';
        el.addEventListener('error',()=>{el.hidden=true;link.append(node('span','cd-photo-fallback','查看原图'));},{once:true});link.append(el);grid.append(link);
      }
      row.append(grid);
    }
    commentList.append(row);
  }
  $('cd-comments-more').hidden=nextOffset===null;
  if(!commentLoading)commentStatus(commentRows.length?'':'还没有评论');
}
function setCommentBusy(value){
  commentBusy=value;for(const e of commentForm.elements)e.disabled=value||commentLoading;
  $('cd-comments-close').disabled=value;$('cd-comments-more').disabled=value||commentLoading;
  $('cd-comment-send').textContent=value?'处理中…':commentEditing?'保存修改':'发布';
  renderPreviews();
  for(const e of commentList.querySelectorAll('button'))e.disabled=value||commentLoading;
}
async function loadComments(append=false){
  if(commentLoading||!activeEvent)return;
  const gen=commentGeneration;commentLoading=true;setCommentBusy(false);commentStatus('正在加载评论…');
  try{
    const res=await api(commentPath('?offset='+(append?nextOffset:0)));
    if(gen!==commentGeneration)return;
    const merged=append?[...commentRows,...res.comments]:res.comments;
    commentRows=[...new Map(merged.map(c=>[c.id,c])).values()];nextOffset=res.next_offset;
    commentLoading=false;renderComments();
  }catch(e){if(gen!==commentGeneration)return;commentStatus(e.message);$('cd-comments-more').hidden=false;$('cd-comments-more').textContent='重试';}
  finally{if(gen===commentGeneration){commentLoading=false;setCommentBusy(false);}}
}
function openComments(event){
  if(commentBusy)return;
  commentGeneration++;activeEvent=event;commentRows=[];nextOffset=null;commentLoading=false;
  $('cd-comments-event').textContent=event.title;commentList.replaceChildren();$('cd-comments-more').hidden=true;$('cd-comments-more').textContent='加载更多';
  resetDraft();commentDialog.showModal();loadComments();
}
function hasDraft(){return !!$('cd-comment-text').value.trim()||photos.length>0;}
function closeComments(){
  if(commentBusy)return;
  if(hasDraft()&&!confirm('放弃尚未发布的评论或修改？'))return;
  commentDialog.close();
}
commentDialog.addEventListener('close',()=>{commentGeneration++;activeEvent=null;commentLoading=false;clearPhotos();});
commentDialog.addEventListener('cancel',e=>{e.preventDefault();closeComments();});
$('cd-comments-close').addEventListener('click',closeComments);
$('cd-comments-more').addEventListener('click',()=>{$('cd-comments-more').textContent='加载更多';loadComments(nextOffset!==null);});
$('cd-photo-add').addEventListener('click',()=>$('cd-comment-files').click());
function addFiles(files){
  if(commentBusy||commentLoading)return;let rejected=false;
  for(const file of files){
    if(photos.length>=9||file.size>20*1024*1024||file.size===0||!(file.type.startsWith('image/')||/\.(heic|heif|jpg|jpeg|png|gif|webp|avif)$/i.test(file.name))){rejected=true;continue;}
    photos.push({file,name:file.name,preview:URL.createObjectURL(file)});
  }
  renderPreviews();commentError(rejected?'部分照片格式或大小不符合要求，或已达到 9 张上限':'');
}
$('cd-comment-files').addEventListener('change',e=>{addFiles([...e.target.files]);e.target.value='';});
$('cd-comment-text').addEventListener('paste',e=>{const files=[...e.clipboardData.files].filter(f=>f.type.startsWith('image/'));if(files.length){e.preventDefault();addFiles(files);}});
function editComment(c){
  if(commentBusy||commentLoading)return;
  if(hasDraft()&&!confirm('放弃当前未发布的内容？'))return;
  resetDraft();commentEditing=c.id;$('cd-comment-text').value=c.content;photos=(c.images||[]).map(i=>({...i}));
  $('cd-comment-label').textContent='编辑评论';$('cd-comment-send').textContent='保存修改';$('cd-comment-cancel').hidden=false;renderPreviews();$('cd-comment-text').focus();
}
$('cd-comment-cancel').addEventListener('click',()=>{if(!commentBusy)resetDraft();});
async function deleteComment(c){
  if(commentBusy||commentLoading||!confirm('删除此评论？照片原图仍保留在图床。'))return;
  setCommentBusy(true);commentError('');
  try{
    await api(commentPath('/'+c.id),'DELETE');if(commentEditing===c.id)resetDraft();
    commentRows=commentRows.filter(x=>x.id!==c.id);if(nextOffset!==null)nextOffset=Math.max(0,nextOffset-1);renderComments();
  }catch(e){commentError(e.message);}finally{setCommentBusy(false);}
}
commentForm.addEventListener('submit',async e=>{
  e.preventDefault();if(commentBusy||commentLoading||!activeEvent)return;
  const content=$('cd-comment-text').value.trim();if(!content&&!photos.length){commentError('请输入评论或选择照片');return;}
  const pending=photos.filter(p=>p.file&&!p.md5);
  setCommentBusy(true);commentError('');$('cd-comment-progress').replaceChildren();
  let progress=null,done=0;
  try{
    if(pending.length)progress=mediaProgress($('cd-comment-progress'),{total:pending.length,processing:'正在保存到图床…'});
    for(const [index,p] of pending.entries()){
      progress.prepare(p.file,index+1);
      const result=await uploadJson('/countdown/api/events/'+activeEvent.id+'/comment-images?filename='+encodeURIComponent(p.name),{method:'POST',headers:{'content-type':p.file.type||'application/octet-stream'},body:p.file},progress.update);
      Object.assign(p,result.image);done++;
    }
    if(progress)progress.finish(done,0);
    const res=await api(commentPath(commentEditing?'/'+commentEditing:''),commentEditing?'PUT':'POST',{id:draftId,content,images:[...new Set(photos.map(p=>p.md5))]});
    const isNew=!commentEditing,previous=commentRows.findIndex(c=>c.id===res.comment.id);
    if(previous>=0)commentRows[previous]=res.comment;else commentRows.unshift(res.comment);
    if(isNew&&previous<0&&nextOffset!==null)nextOffset++;
    resetDraft();renderComments();
  }catch(e){if(progress&&done<pending.length)progress.finish(done,1,'部分照片未上传，请重试');commentError(e.message+(done?'（已上传的照片保留，下次无需重新上传）':''));}
  finally{setCommentBusy(false);}
});
function refreshDay(){if(today!==todayDate())render();}
setInterval(refreshDay,30000);
document.addEventListener('visibilitychange',()=>{if(!document.hidden)refreshDay();});
window.addEventListener('online',()=>{if(!loaded)load();});
updateToday();load();


function openPlan(){
  if(!loaded||dialog.open)return;
  const params=new URLSearchParams(location.search),date=params.get("day"),id=params.get("edit");
  if(date&&/^[0-9]{4}-[0-9]{2}-[0-9]{2}$/.test(date))openEditor({target_date:date});
  else if(id){const item=events.find(e=>String(e.id)===id);if(item)openEditor(item);else message("未找到安排，请刷新");}
}
return {activate(){refreshDay();openPlan();}};
}
// Direct-document fallback for a previously cached shell.
if(!globalThis.__irinSpa)mount({document:globalThis.document,window:globalThis,history:globalThis.history,location:globalThis.location,matchMedia:globalThis.matchMedia.bind(globalThis),setBodyOverflow:value=>{globalThis.document.body.style.overflow=value;}});
