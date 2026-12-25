import {todayDate,eventDays,compareEvents} from './dates.js';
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
    fragment.append(card);
  }
  list.append(fragment);
}
async function load(){
  loaded=false;list.setAttribute('aria-busy','true');$('cd-add').disabled=true;showState('正在加载…');
  try{const data=await api();events=data.events;loaded=true;render();$('cd-add').disabled=false;message('');}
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
  if(saving||!editing||!confirm('确定删除这个倒数日？'))return;
  const id=editing;busy(true);formError('');
  try{await api('/'+id,'DELETE');events=events.filter(e=>e.id!==id);dialog.close();render();message('已删除倒数日');}
  catch(e){formError(e.message);}finally{busy(false);}
});
function refreshDay(){if(today!==todayDate())render();}
setInterval(refreshDay,30000);
document.addEventListener('visibilitychange',()=>{if(!document.hidden)refreshDay();});
window.addEventListener('online',()=>{if(!loaded)load();});
updateToday();load();
