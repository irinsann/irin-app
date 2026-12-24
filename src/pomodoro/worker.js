import { detectMedia, handleUpload } from '../pics/worker.mjs';

const TYPES = new Set(['focus','short_break','long_break']);
const STATUSES = new Set(['in_progress','completed','aborted']);
const ALLOWED_EXTS = new Set(['png','jpg','webp','gif','avif','heic']);
const MAX_IMAGE = 20 * 1024 * 1024;
const ID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const REC_FIELDS = 'id,type,status,planned_seconds,actual_seconds,started_at,ended_at,local_date,tag,note,created_at,updated_at,client_updated_at';
const IMAGE_FIELDS = 'p.id,p.session_id,p.image_md5,p.orig_filename,p.sha256,p.sort_order,p.created_at,i.r2_key,i.mime_type,i.ext,i.size AS size_bytes,i.width,i.height';
const SETTINGS = {
  focus_minutes:[1,180],short_break_minutes:[1,180],long_break_minutes:[1,180],
  long_break_interval:[1,20],daily_goal_count:[1,100],auto_start_break:[0,1],sound_enabled:[0,1]
};
class ApiError extends Error { constructor(message,status=400){super(message);this.status=status;} }
const fail=(msg,code=400)=>{throw new ApiError(msg,code);};
function json(value,status=200){return Response.json(value,{status,headers:{'Cache-Control':'private, no-store','X-Content-Type-Options':'nosniff'}});}
function ok(value={},status=200){return json({ok:true,...value},status);}
function integer(x,min,max,field){if(!Number.isSafeInteger(x)||x<min||x>max)fail(field+' 超出允许范围');return x;}
function dateStr(s){if(typeof s!=='string'||!/^\d{4}-\d{2}-\d{2}$/.test(s)||Number.isNaN(Date.parse(s+'T00:00:00Z'))||new Date(s+'T00:00:00Z').toISOString().slice(0,10)!==s)fail('日期格式无效');return s;}
function dateAdd(s,n){const d=new Date(s+'T00:00:00Z');d.setUTCDate(d.getUTCDate()+n);return d.toISOString().slice(0,10);}
function today(){return new Date().toISOString().slice(0,10);}
function str(x,max,field){if(typeof x!=='string'||x.length>max)fail(field+' 长度超出限制');return x;}
function idStr(x){if(typeof x!=='string'||!ID.test(x))fail('记录 ID 无效');return x;}
async function body(request){const size=Number(request.headers.get('content-length'));if(size>160000)fail('请求内容过长',413);let b;try{b=await request.json();}catch{fail('JSON 格式无效');}if(!b||typeof b!=='object'||Array.isArray(b))fail('请求格式无效');return b;}
function imageDTO(env,row){return {...row,url:(env.PICS.CDN_BASE_URL||'https://assets.example.invalid').replace(/\/+$/,'')+'/'+row.r2_key};}
async function loadSetting(db){const r=await db.prepare('SELECT * FROM pomodoro_settings WHERE id=1').first();if(!r)fail('番茄钟设置未初始化',503);return r;}
async function getSession(db,id){return db.prepare('SELECT '+REC_FIELDS+' FROM pomodoro_sessions WHERE id=?').bind(id).first();}
async function getImages(env,id){const {results}=await env.DB.prepare('SELECT '+IMAGE_FIELDS+' FROM pomodoro_session_images p JOIN images i ON i.md5=p.image_md5 WHERE p.session_id=? ORDER BY p.sort_order,p.created_at,p.id').bind(id).all();return (results||[]).map(r=>imageDTO(env,r));}
async function requireSession(db,id){const r=await getSession(db,id);if(!r)fail('番茄记录不存在',404);return r;}
function recordInput(b){
  const id=idStr(b.id);
  if(!TYPES.has(b.type))fail('计时类型无效');
  if(!STATUSES.has(b.status))fail('计时状态无效');
  const planned=integer(b.planned_seconds,1,10800,'计划秒数');
  const actual=integer(b.actual_seconds??0,0,planned,'专注秒数');
  const start=integer(b.started_at,0,8640000000000000,'开始时间');
  const end=b.status==='in_progress'?null:integer(b.ended_at,start,8640000000000000,'结束时间');
  return {id,type:b.type,status:b.status,planned_seconds:planned,actual_seconds:b.status==='completed'?planned:actual,started_at:start,ended_at:end,local_date:dateStr(b.local_date),tag:str(b.tag??'',80,'标签').trim(),note:str(b.note??'',20000,'备注'),client_updated_at:integer(b.client_updated_at??Date.now(),0,8640000000000000,'更新时间')};
}
async function createSession(env,b){
  const v=recordInput(b), now=Date.now();
  await env.DB.prepare('INSERT OR IGNORE INTO pomodoro_sessions ('+REC_FIELDS+') VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)')
   .bind(v.id,v.type,v.status,v.planned_seconds,v.actual_seconds,v.started_at,v.ended_at,v.local_date,v.tag,v.note,now,now,v.client_updated_at).run();
  const r=await requireSession(env.DB,v.id);
  return {...r,images:await getImages(env,r.id)};
}
async function patchSession(env,id,b){
  const old=await requireSession(env.DB,id);
  const updated=integer(b.client_updated_at??Date.now(),0,8640000000000000,'更新时间');
  if(updated<old.client_updated_at)return {...old,images:await getImages(env,id)};
  let status=b.status??old.status;
  if(!STATUSES.has(status))fail('计时状态无效');
  if(old.status!=='in_progress')status=old.status; // terminal records never reopen
  let actual=b.actual_seconds===undefined?old.actual_seconds:integer(b.actual_seconds,0,old.planned_seconds,'实际秒数');
  actual=status==='completed'?old.planned_seconds:Math.max(actual,old.actual_seconds);
  const end=status==='in_progress'?null:old.ended_at??integer(b.ended_at,old.started_at,8640000000000000,'结束时间');
  const tag=b.tag===undefined?old.tag:str(b.tag,80,'标签').trim(),note=b.note===undefined?old.note:str(b.note,20000,'备注');
  await env.DB.prepare('UPDATE pomodoro_sessions SET status=?,actual_seconds=?,ended_at=?,tag=?,note=?,updated_at=?,client_updated_at=? WHERE id=? AND client_updated_at<=?')
    .bind(status,actual,end,tag,note,Date.now(),updated,id,updated).run();
  return {...await requireSession(env.DB,id),images:await getImages(env,id)};
}
async function listSessions(env,params){
  const where=[],args=[];
  if(params.has('date')){where.push('local_date=?');args.push(dateStr(params.get('date')));}
  if(params.has('from')){where.push('local_date>=?');args.push(dateStr(params.get('from')));}
  if(params.has('to')){where.push('local_date<=?');args.push(dateStr(params.get('to')));}
  if(params.has('tag')&&params.get('tag')){where.push('tag=?');args.push(str(params.get('tag'),80,'标签'));}
  if(params.has('type')){const t=params.get('type');if(!TYPES.has(t))fail('类型无效');where.push('type=?');args.push(t);}
  if(params.has('cursor')){const c=params.get('cursor').match(/^(\d+):(.+)$/);if(!c)fail('分页游标无效');const t=integer(Number(c[1]),0,8640000000000000,'游标时间'),id=idStr(c[2]);where.push('(started_at<? OR (started_at=? AND id<?))');args.push(t,t,id);}
  const limit=integer(Number(params.get('limit')||30),1,50,'分页大小');
  const {results}=await env.DB.prepare('SELECT '+REC_FIELDS+' FROM pomodoro_sessions'+(where.length?' WHERE '+where.join(' AND '):'')+' ORDER BY started_at DESC,id DESC LIMIT ?').bind(...args,limit+1).all();
  const rows=(results||[]).slice(0,limit), group=new Map();
  if(rows.length){
    const records=await env.DB.prepare('SELECT '+IMAGE_FIELDS+' FROM pomodoro_session_images p JOIN images i ON i.md5=p.image_md5 WHERE p.session_id IN ('+rows.map(()=>'?').join(',')+') ORDER BY p.sort_order,p.created_at,p.id').bind(...rows.map(x=>x.id)).all();
    for(const r of records.results||[]){if(!group.has(r.session_id))group.set(r.session_id,[]);group.get(r.session_id).push(imageDTO(env,r));}
  }
  const last=rows.at(-1);
  return {sessions:rows.map(r=>({...r,images:group.get(r.id)||[]})),cursor:results.length>limit&&last?last.started_at+':'+last.id:null};
}
async function uploadImage(request,env,id){
  await requireSession(env.DB,id);
  if(Number(request.headers.get('content-length')||0)>MAX_IMAGE+262144)fail('图片不能超过 20 MB',413);
  const u=new URL(request.url);
  let name=u.searchParams.get('filename')||request.headers.get('x-filename')||'截图',mime=request.headers.get('content-type')||'application/octet-stream',bytes;
  if(mime.includes('multipart/form-data')){
    let fd;try{fd=await request.formData();}catch{fail('图片表单无效');}
    const file=fd.get('file');
    if(!file||typeof file==='string'||typeof file.arrayBuffer!=='function')fail('请选择图片');
    if(file.size>MAX_IMAGE)fail('图片不能超过 20 MB',413);
    name=file.name;mime=file.type;bytes=await file.arrayBuffer();
  } else {
    if(!request.body)fail('请选择图片');
    const reader=request.body.getReader(),chunks=[];let total=0;
    while(true){const {done,value}=await reader.read();if(done)break;total+=value.byteLength;if(total>MAX_IMAGE){await reader.cancel();fail('图片不能超过 20 MB',413);}chunks.push(value);}
    const joined=new Uint8Array(total);let at=0;for(const c of chunks){joined.set(c,at);at+=c.length;}bytes=joined.buffer;
  }
  name=String(name).slice(0,200);
  if(!bytes.byteLength||bytes.byteLength>MAX_IMAGE)fail('图片为空或超过 20 MB',413);
  const detected=detectMedia(new Uint8Array(bytes),mime,name);
  if(!detected||!ALLOWED_EXTS.has(detected.ext)||detected.kind!=='image')fail('仅支持 PNG、JPEG、WebP、GIF、AVIF、HEIC/HEIF 原图');
  const sha256=Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',bytes)),b=>b.toString(16).padStart(2,'0')).join('');
  const endpoint=new URL('https://app.example.invalid/api/upload');endpoint.searchParams.set('filename',name);endpoint.searchParams.set('tags','番茄钟');
  const response=await handleUpload(new Request(endpoint,{method:'POST',headers:{'content-type':detected.mime},body:bytes}),env.PICS);
  const data=await response.json();
  if(!response.ok||!data.ok||!data.image)fail(data.error||'图床上传失败，请重试',response.status>=500?502:400);
  const pic=data.image;
  const imageId=crypto.randomUUID();
  await env.DB.prepare('INSERT OR IGNORE INTO pomodoro_session_images (id,session_id,image_md5,orig_filename,sha256,sort_order,created_at) VALUES (?,?,?,?,?,(SELECT COALESCE(MAX(sort_order)+1,0) FROM pomodoro_session_images WHERE session_id=?),?)')
    .bind(imageId,id,pic.md5,name,sha256,id,Date.now()).run();
  const linked=await env.DB.prepare('SELECT '+IMAGE_FIELDS+' FROM pomodoro_session_images p JOIN images i ON i.md5=p.image_md5 WHERE p.session_id=? AND p.image_md5=?').bind(id,pic.md5).first();
  if(!linked)fail('已上传至图床，但关联失败，请重试',409);
  return imageDTO(env,linked);
}
async function summary(db,p){
  const local=dateStr(p.get('today')||today());const weekday=new Date(local+'T00:00:00Z').getUTCDay();const week=dateAdd(local,-((weekday+6)%7)),month=local.slice(0,7)+'-01';
  const base="type='focus' AND status='completed'";
  const totals=await db.prepare(`SELECT COUNT(*) AS all_count,COALESCE(SUM(actual_seconds),0) AS all_seconds,
    COALESCE(SUM(CASE WHEN local_date=? THEN 1 ELSE 0 END),0) AS today_count,
    COALESCE(SUM(CASE WHEN local_date=? THEN actual_seconds ELSE 0 END),0) AS today_seconds,
    COALESCE(SUM(CASE WHEN local_date>=? AND local_date<=? THEN actual_seconds ELSE 0 END),0) AS week_seconds,
    COALESCE(SUM(CASE WHEN local_date>=? AND local_date<=? THEN actual_seconds ELSE 0 END),0) AS month_seconds
    FROM pomodoro_sessions WHERE ${base}`).bind(local,local,week,local,month,local).first();
  const counts=await db.prepare(`SELECT DISTINCT local_date FROM pomodoro_sessions WHERE ${base} AND local_date<=? ORDER BY local_date DESC LIMIT 4000`).bind(local).all();
  const dates=new Set((counts.results||[]).map(r=>r.local_date)); let d=dates.has(local)?local:dateAdd(local,-1),streak=0;
  while(dates.has(d)){streak++;d=dateAdd(d,-1);}
  const settings=await loadSetting(db);
  return {...totals,streak,daily_goal_count:settings.daily_goal_count,local_date:local};
}
async function heatmap(db,p){
  const end=dateStr(p.get('to')||today()),start=dateStr(p.get('from')||dateAdd(end,-364));
  if(start>end||Date.parse(end)-Date.parse(start)>367*864e5)fail('热力图日期范围不能超过一年');
  const {results}=await db.prepare("SELECT local_date AS date,COUNT(*) AS count,SUM(actual_seconds) AS seconds FROM pomodoro_sessions WHERE type='focus' AND status='completed' AND local_date BETWEEN ? AND ? GROUP BY local_date ORDER BY local_date").bind(start,end).all();
  const data=new Map((results||[]).map(r=>[r.date,r])),days=[];
  for(let d=start;d<=end;d=dateAdd(d,1))days.push(data.get(d)||{date:d,count:0,seconds:0});
  return {days,from:start,to:end};
}
async function tagStats(db,p){
  const range=p.get('range')||'30d',end=dateStr(p.get('today')||today());
  if(!['7d','30d','all'].includes(range))fail('统计时间范围无效');
  const clause=range==='all'?'':' AND local_date BETWEEN ? AND ?';
  const args=range==='all'?[]:[dateAdd(end,range==='7d'?-6:-29),end];
  const {results}=await db.prepare("SELECT tag,COUNT(*) AS count,SUM(actual_seconds) AS seconds FROM pomodoro_sessions WHERE type='focus' AND status='completed'"+clause+' GROUP BY tag ORDER BY seconds DESC,tag').bind(...args).all();
  return {tags:results||[],range};
}
async function exportData(env){
  const [settings,sessions,images]=await Promise.all([loadSetting(env.DB),env.DB.prepare('SELECT '+REC_FIELDS+' FROM pomodoro_sessions ORDER BY started_at DESC,id DESC').all(),env.DB.prepare('SELECT '+IMAGE_FIELDS+' FROM pomodoro_session_images p JOIN images i ON i.md5=p.image_md5 ORDER BY p.session_id,p.sort_order').all()]);
  const groups=new Map();
  for(const r of images.results||[]){if(!groups.has(r.session_id))groups.set(r.session_id,[]);groups.get(r.session_id).push(imageDTO(env,r));}
  return new Response(JSON.stringify({version:1,exported_at:new Date().toISOString(),settings,sessions:(sessions.results||[]).map(r=>({...r,images:groups.get(r.id)||[]}))},null,2),{headers:{'content-type':'application/json; charset=utf-8','content-disposition':'attachment; filename="irin-pomodoro-'+today()+'.json"','cache-control':'private, no-store'}});
}
export default {async fetch(request,env){
  const u=new URL(request.url),path=u.pathname,method=request.method;
  try{
    if(path==='/api/settings'){
      if(method==='GET')return ok({settings:await loadSetting(env.DB)});
      if(method==='PUT'){const old=await loadSetting(env.DB),b=await body(request);const keys=Object.keys(SETTINGS);
        const vals=keys.map(k=>integer(b[k]??old[k],...SETTINGS[k],k));
        await env.DB.prepare('UPDATE pomodoro_settings SET '+keys.map(k=>k+'=?').join(',')+',updated_at=? WHERE id=1').bind(...vals,Date.now()).run();
        return ok({settings:await loadSetting(env.DB)});
      }
    }
    if(path==='/api/sessions'){
      if(method==='GET')return ok(await listSessions(env,u.searchParams));
      if(method==='POST')return ok({session:await createSession(env,await body(request))});
    }
    let m=path.match(/^\/api\/sessions\/([^/]+)(?:\/images(?:\/([^/]+))?)?$/);
    if(m){
      const id=idStr(m[1]);
      if(path.endsWith('/images')&&method==='POST')return ok({image:await uploadImage(request,env,id)},201);
      if(m[2]&&method==='DELETE'){const imageId=idStr(m[2]);await requireSession(env.DB,id);await env.DB.prepare('DELETE FROM pomodoro_session_images WHERE id=? AND session_id=?').bind(imageId,id).run();return ok();}
      if(!path.includes('/images')){
        if(method==='GET')return ok({session:{...await requireSession(env.DB,id),images:await getImages(env,id)}});
        if(method==='PATCH')return ok({session:await patchSession(env,id,await body(request))});
        if(method==='DELETE'){await env.DB.prepare('DELETE FROM pomodoro_sessions WHERE id=?').bind(id).run();return ok();}
      }
    }
    if(method==='GET'&&path==='/api/stats/summary')return ok({summary:await summary(env.DB,u.searchParams)});
    if(method==='GET'&&path==='/api/stats/heatmap')return ok(await heatmap(env.DB,u.searchParams));
    if(method==='GET'&&path==='/api/stats/tags')return ok(await tagStats(env.DB,u.searchParams));
    if(method==='GET'&&path==='/api/export')return exportData(env);
    return json({ok:false,error:'接口不存在'},404);
  }catch(e){if(e instanceof ApiError)return json({ok:false,error:e.message},e.status);console.error('pomodoro API error',method,path,e?.message);return json({ok:false,error:'服务器处理失败，请稍后重试'},500);}
}};
