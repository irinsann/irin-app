import {detectMedia,handleUpload} from '../pics/worker.mjs';
import {titleFor,tokens,ftsQuery,excerpt,editSize} from './search.js';
const ID=/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const MAX_IMAGE=20*1024*1024,MAX_CONTENT=250000;
const NOTE_COLUMNS='id,title,content,tags,is_pinned,version,last_mutation,deleted_at,created_at,updated_at';
const IMAGE_COLS='n.id,n.note_id,n.image_md5,n.orig_filename,n.sha256,n.created_at,i.r2_key,i.mime_type,i.size AS size_bytes,i.width,i.height';
const ACCEPT=new Set(['png','jpg','webp','gif','avif','heic']);
class ApiError extends Error{constructor(message,status=400){super(message);this.status=status;}}
function fail(msg,status=400){throw new ApiError(msg,status);}
const json=(data,status=200)=>Response.json(data,{status,headers:{'Cache-Control':'private, no-store','X-Content-Type-Options':'nosniff'}});
const ok=(data={},status=200)=>json({ok:true,...data},status);
function uid(x){if(typeof x!=='string'||!ID.test(x))fail('笔记或版本 ID 无效');return x;}
function str(x,max,label){if(typeof x!=='string'||x.length>max)fail(label+' 长度超出限制');return x;}
function integer(x,min,max,label){if(!Number.isSafeInteger(x)||x<min||x>max)fail(label+' 无效');return x;}
function tags(v){if(!Array.isArray(v)||v.length>20)fail('最多 20 个标签');return [...new Set(v.map(x=>str(x,40,'标签').trim()).filter(Boolean))];}
function parseTags(raw){try{return JSON.parse(raw)||[];}catch{return [];}}
function dto(x,summary=false,q=''){if(!x)return null;const n={...x,tags:parseTags(x.tags),display_title:titleFor(x)};delete n.last_mutation;if(summary){n.excerpt=excerpt(x.content,q);delete n.content;}return n;}
function imageDto(env,x){return {...x,url:(env.PICS.CDN_BASE_URL||'https://assets.example.invalid').replace(/\/+$/,'')+'/'+x.r2_key};}
async function reqJson(request){if(Number(request.headers.get('content-length')||0)>2000000)fail('笔记内容过长',413);let b;try{b=await request.json();}catch{fail('JSON 格式无效');}if(!b||typeof b!=='object'||Array.isArray(b))fail('请求格式无效');return b;}
function canonicalContent(s){return s.replaceAll('https://media.example.invalid/','https://assets.example.invalid/').replaceAll('https://share.example.invalid/','https://s.example.invalid/');}
function editInput(b,old=null){return {title:str(b.title??old?.title??'',200,'标题'),content:canonicalContent(str(b.content??old?.content??'',MAX_CONTENT,'正文')),tags:tags(b.tags??(old?parseTags(old.tags):[])),is_pinned:integer(b.is_pinned??old?.is_pinned??0,0,1,'置顶状态')};}
function searchFields(n){return [tokens(titleFor(n)+' '+(Array.isArray(n.tags)?n.tags.join(' '):'')).join(' '),tokens(n.content).join(' ')];}
async function noteRow(db,id){return db.prepare('SELECT '+NOTE_COLUMNS+' FROM notepad_notes WHERE id=?').bind(id).first();}
async function requireNote(db,id){const n=await noteRow(db,id);if(!n)fail('笔记不存在',404);return n;}
async function getImages(env,id){const r=await env.DB.prepare('SELECT '+IMAGE_COLS+' FROM notepad_images n JOIN images i ON i.md5=n.image_md5 WHERE n.note_id=? ORDER BY n.created_at DESC').bind(id).all();return (r.results||[]).map(x=>imageDto(env,x));}
async function detail(env,n){return {...dto(n),images:await getImages(env,n.id)};}
function indexOps(db,id,mutation,fields,deleted=false){
  const gate='EXISTS(SELECT 1 FROM notepad_notes WHERE id=? AND last_mutation=?)';
  const statements=[db.prepare('DELETE FROM notepad_fts WHERE note_id=? AND '+gate).bind(id,id,mutation)];
  if(!deleted)statements.push(db.prepare('INSERT INTO notepad_fts(note_id,title_tokens,body_tokens) SELECT ?,?,? WHERE '+gate).bind(id,...fields,id,mutation));
  return statements;
}
function revisionOp(db,n,mutation,stamp){
  return db.prepare('INSERT OR IGNORE INTO notepad_revisions(id,note_id,title,content,tags,version,created_at) SELECT ?,?,?,?,?,?,? WHERE EXISTS(SELECT 1 FROM notepad_notes WHERE id=? AND last_mutation=?)')
    .bind(crypto.randomUUID(),n.id,n.title,n.content,Array.isArray(n.tags)?JSON.stringify(n.tags):n.tags,n.version,stamp,n.id,mutation);
}
function pruneOp(db,id){return db.prepare('DELETE FROM notepad_revisions WHERE note_id=? AND id NOT IN(SELECT id FROM notepad_revisions WHERE note_id=? ORDER BY version DESC LIMIT 50)').bind(id,id);}
async function create(env,b){
  const id=uid(b.id),mutation=uid(b.mutation_id),n=editInput(b),now=Date.now();
  const existing=await noteRow(env.DB,id);if(existing){if(existing.last_mutation===mutation)return ok({note:await detail(env,existing)});return json({ok:false,error:'相同 ID 已存在',conflict:true,note:await detail(env,existing)},409);}
  const fields=searchFields(n),db=env.DB;
  await db.batch([
    db.prepare('INSERT OR IGNORE INTO notepad_notes(id,title,content,tags,is_pinned,version,last_mutation,created_at,updated_at) VALUES(?,?,?,?,?,1,?,?,?)').bind(id,n.title,n.content,JSON.stringify(n.tags),n.is_pinned,mutation,now,now),
    ...indexOps(db,id,mutation,fields),
    revisionOp(db,{id,...n,version:1},mutation,now)
  ]);
  const result=await requireNote(db,id);
  if(result.last_mutation!==mutation)return json({ok:false,error:'笔记已存在',conflict:true,note:await detail(env,result)},409);
  return ok({note:await detail(env,result)},201);
}
async function update(env,id,b,{rev=null,forceSnapshot=false}={}){
  const db=env.DB,old=await requireNote(db,id),mutation=uid(b.mutation_id),base=integer(b.base_version,1,Number.MAX_SAFE_INTEGER-1,'版本号');
  if(old.last_mutation===mutation)return ok({note:await detail(env,old)});
  if(old.deleted_at!==null||old.version!==base)return json({ok:false,error:old.deleted_at!==null?'笔记已进入回收站':'检测到其他设备修改',conflict:true,note:await detail(env,old)},409);
  const desired=rev?{...b,title:rev.title,content:rev.content,tags:parseTags(rev.tags)}:b,n=editInput(desired,old),now=Date.now(),fields=searchFields(n);
  if(n.title===old.title&&n.content===old.content&&JSON.stringify(n.tags)===old.tags&&n.is_pinned===old.is_pinned&&!forceSnapshot)return ok({note:await detail(env,old)});
  const last=await db.prepare('SELECT version,created_at,content,title FROM notepad_revisions WHERE note_id=? ORDER BY version DESC LIMIT 1').bind(id).first();
  const snapshot=forceSnapshot||!last||now-last.created_at>=300000||editSize(last.content,n.content)+editSize(last.title,n.title)>=200;
  const statements=[
    db.prepare('UPDATE notepad_notes SET title=?,content=?,tags=?,is_pinned=?,version=version+1,last_mutation=?,updated_at=? WHERE id=? AND version=? AND deleted_at IS NULL').bind(n.title,n.content,JSON.stringify(n.tags),n.is_pinned,mutation,now,id,base),
    ...indexOps(db,id,mutation,fields)
  ];
  if(forceSnapshot)statements.push(revisionOp(db,old,mutation,now));
  if(snapshot)statements.push(revisionOp(db,{id,...n,version:base+1},mutation,now),pruneOp(db,id));
  const result=await db.batch(statements),current=await requireNote(db,id);
  if(!result[0].meta.changes&&current.last_mutation!==mutation)return json({ok:false,error:'检测到其他设备修改',conflict:true,note:await detail(env,current)},409);
  return ok({note:await detail(env,current)});
}
async function list(env,p,search=false){
  const q=(p.get('q')||'').trim().slice(0,200),trash=p.get('trashed')==='1',tag=(p.get('tag')||'').slice(0,40);
  const limit=integer(Number(p.get('limit')||60),1,100,'每页数量'),offset=integer(Number(p.get('offset')||0),0,100000,'分页偏移');
  let where=[trash?'n.deleted_at IS NOT NULL':'n.deleted_at IS NULL'],params=[],join='',rank='';
  if(tag){where.push('EXISTS(SELECT 1 FROM json_each(n.tags) WHERE value=?)');params.push(tag);}
  if(q){
    const query=!trash?ftsQuery(q):null;
    if(query){join=' JOIN notepad_fts ON notepad_fts.note_id=n.id';where.push('notepad_fts MATCH ?');params.push(query);rank='bm25(notepad_fts,0.0,5.0,1.0),';}
    else{const like='%'+q.replace(/[\\%_]/g,c=>'\\'+c)+'%';where.push("(n.title LIKE ? ESCAPE '\\' OR n.content LIKE ? ESCAPE '\\' OR n.tags LIKE ? ESCAPE '\\')");params.push(like,like,like);}
  }
  const cols=NOTE_COLUMNS.split(',').map(k=>'n.'+k).join(',');
  const r=await env.DB.prepare('SELECT '+cols+' FROM notepad_notes n'+join+' WHERE '+where.join(' AND ')+' ORDER BY '+rank+' n.is_pinned DESC,n.updated_at DESC,n.id DESC LIMIT ? OFFSET ?').bind(...params,limit+1,offset).all();
  const rows=r.results||[];
  return ok({notes:rows.slice(0,limit).map(n=>dto(n,true,q)),next_offset:rows.length>limit?offset+limit:null});
}
async function tagCounts(db){
  const r=await db.prepare('SELECT value AS tag,COUNT(*) AS count FROM notepad_notes,json_each(notepad_notes.tags) WHERE deleted_at IS NULL GROUP BY value ORDER BY count DESC,value').all();
  const counts=await db.prepare('SELECT SUM(CASE WHEN deleted_at IS NULL THEN 1 ELSE 0 END) AS active,SUM(CASE WHEN deleted_at IS NOT NULL THEN 1 ELSE 0 END) AS trashed FROM notepad_notes').first();
  return {tags:r.results||[],active:counts.active||0,trashed:counts.trashed||0};
}
async function toggleTrash(env,id,b,restore=false){
  const db=env.DB,n=await requireNote(db,id),base=integer(b.base_version,1,Number.MAX_SAFE_INTEGER-1,'版本号'),mutation=uid(b.mutation_id),now=Date.now();
  if(n.last_mutation===mutation)return ok({note:await detail(env,n)});
  if(n.version!==base)return json({ok:false,error:'云端版本已变化',conflict:true,note:await detail(env,n)},409);
  if(restore?n.deleted_at===null:n.deleted_at!==null)return ok({note:await detail(env,n)});
  const fields=searchFields({...n,tags:parseTags(n.tags)});
  const res=await db.batch([db.prepare('UPDATE notepad_notes SET deleted_at=?,version=version+1,last_mutation=?,updated_at=? WHERE id=? AND version=?').bind(restore?null:now,mutation,now,id,base),...indexOps(db,id,mutation,fields,!restore)]);
  const result=await requireNote(db,id);
  if(!res[0].meta.changes&&result.last_mutation!==mutation)return json({ok:false,error:'云端版本已变化',conflict:true,note:await detail(env,result)},409);
  return ok({note:await detail(env,result)});
}
async function uploadImage(request,env,id){
  const note=await requireNote(env.DB,id);if(note.deleted_at!==null)fail('回收站笔记不可编辑',409);
  const size=Number(request.headers.get('content-length')||0);
  if(size>MAX_IMAGE+262144)fail('图片不能超过 20 MB',413);
  const u=new URL(request.url);let name=u.searchParams.get('filename')||'截图',mime=request.headers.get('content-type')||'application/octet-stream',bytes;
  if(mime.includes('multipart/form-data')){
    let body;try{body=await request.formData();}catch{fail('图片表单无效');}
    const file=body.get('file');if(!file||typeof file==='string'||typeof file.arrayBuffer!=='function')fail('请选择图片');
    if(file.size>MAX_IMAGE)fail('图片不能超过 20 MB',413);
    name=file.name;mime=file.type;bytes=await file.arrayBuffer();
  }else{
    if(!request.body)fail('请选择图片');
    const reader=request.body.getReader(),chunks=[];let total=0;
    while(true){const {done,value}=await reader.read();if(done)break;total+=value.byteLength;if(total>MAX_IMAGE){await reader.cancel();fail('图片不能超过 20 MB',413);}chunks.push(value);}
    const joined=new Uint8Array(total);let at=0;for(const c of chunks){joined.set(c,at);at+=c.length;}bytes=joined.buffer;
  }
  if(!bytes.byteLength||bytes.byteLength>MAX_IMAGE)fail('图片为空或超过 20 MB',413);
  name=String(name).slice(0,200);const detected=detectMedia(new Uint8Array(bytes),mime,name);
  if(!detected||!ACCEPT.has(detected.ext)||detected.kind!=='image')fail('仅支持 PNG、JPEG、WebP、GIF、AVIF、HEIC/HEIF 原图');
  const hash=Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',bytes)),b=>b.toString(16).padStart(2,'0')).join('');
  const endpoint=new URL('https://app.example.invalid/api/upload');endpoint.searchParams.set('filename',name);endpoint.searchParams.set('tags','记事本');
  const result=await handleUpload(new Request(endpoint,{method:'POST',headers:{'content-type':detected.mime},body:bytes}),env.PICS),data=await result.json();
  if(!result.ok||!data.ok||!data.image)fail(data.error||'图床上传失败，请重试',result.status>=500?502:400);
  const imageId=crypto.randomUUID(),now=Date.now();
  await env.DB.prepare('INSERT OR IGNORE INTO notepad_images(id,note_id,image_md5,orig_filename,sha256,created_at) SELECT ?,?,?,?,?,? WHERE EXISTS(SELECT 1 FROM notepad_notes WHERE id=? AND deleted_at IS NULL)').bind(imageId,id,data.image.md5,name,hash,now,id).run();
  const linked=await env.DB.prepare('SELECT '+IMAGE_COLS+' FROM notepad_images n JOIN images i ON i.md5=n.image_md5 WHERE n.note_id=? AND n.image_md5=?').bind(id,data.image.md5).first();
  if(!linked)fail('已上传至图床，但关联失败，请恢复笔记后重试',409);
  return ok({image:imageDto(env,linked)},201);
}
async function fullExport(env){
  const [notes,revs,imgs]=await Promise.all([env.DB.prepare('SELECT '+NOTE_COLUMNS+' FROM notepad_notes ORDER BY updated_at DESC').all(),env.DB.prepare('SELECT * FROM notepad_revisions ORDER BY note_id,version DESC').all(),env.DB.prepare('SELECT '+IMAGE_COLS+' FROM notepad_images n JOIN images i ON i.md5=n.image_md5 ORDER BY n.note_id,n.created_at').all()]);
  const groups=new Map(),history=new Map();
  for(const img of imgs.results||[]){if(!groups.has(img.note_id))groups.set(img.note_id,[]);groups.get(img.note_id).push(imageDto(env,img));}
  for(const rev of revs.results||[]){if(!history.has(rev.note_id))history.set(rev.note_id,[]);history.get(rev.note_id).push({...rev,tags:parseTags(rev.tags)});}
  return new Response(JSON.stringify({version:1,exported_at:new Date().toISOString(),notes:(notes.results||[]).map(n=>({...dto(n),images:groups.get(n.id)||[],revisions:history.get(n.id)||[]}))},null,2),{headers:{'content-type':'application/json; charset=utf-8','content-disposition':'attachment; filename="irin-notes-'+new Date().toISOString().slice(0,10)+'.json"','cache-control':'private, no-store'}});
}
export default {async fetch(request,env){
  const u=new URL(request.url),path=u.pathname,method=request.method;
  try{
    if(path==='/api/notes'&&method==='GET')return await list(env,u.searchParams);
    if(path==='/api/notes'&&method==='POST')return await create(env,await reqJson(request));
    if(path==='/api/search'&&method==='GET')return await list(env,u.searchParams,true);
    if(path==='/api/tags'&&method==='GET')return ok(await tagCounts(env.DB));
    if(path==='/api/export'&&method==='GET')return await fullExport(env);
    const m=path.match(/^\/api\/notes\/([^/]+)(?:\/(restore|images|revisions)(?:\/([^/]+)(?:\/(restore))?)?)?$/);
    if(m){
      const id=uid(m[1]),sub=m[2],item=m[3],action=m[4];
      if(!sub&&method==='GET')return ok({note:await detail(env,await requireNote(env.DB,id))});
      if(!sub&&method==='PATCH')return await update(env,id,await reqJson(request));
      if(!sub&&method==='DELETE'){
        if(u.searchParams.get('permanent')==='1'){
          const row=await requireNote(env.DB,id);if(row.deleted_at===null)fail('请先移至回收站',409);
          const base=integer(Number(u.searchParams.get('base_version')),1,Number.MAX_SAFE_INTEGER-1,'版本号');
          if(row.version!==base)return json({ok:false,error:'云端版本已变化',conflict:true,note:await detail(env,row)},409);
          const result=await env.DB.prepare('DELETE FROM notepad_notes WHERE id=? AND version=? AND deleted_at IS NOT NULL').bind(id,base).run();if(!result.meta.changes)fail('云端版本已变化',409);return ok();
        }
        return await toggleTrash(env,id,await reqJson(request));
      }
      if(sub==='restore'&&method==='POST')return await toggleTrash(env,id,await reqJson(request),true);
      if(sub==='images'&&!item&&method==='POST')return await uploadImage(request,env,id);
      if(sub==='images'&&item&&method==='DELETE'){const n=await requireNote(env.DB,id);if(n.deleted_at!==null)fail('回收站笔记不可编辑',409);await env.DB.prepare('DELETE FROM notepad_images WHERE note_id=? AND id=?').bind(id,uid(item)).run();return ok();}
      if(sub==='revisions'){
        await requireNote(env.DB,id);
        if(!item&&method==='GET'){
          const r=await env.DB.prepare('SELECT id,note_id,title,substr(content,1,160) AS preview,version,created_at FROM notepad_revisions WHERE note_id=? ORDER BY version DESC LIMIT 50').bind(id).all();return ok({revisions:r.results||[]});
        }
        if(item){const rev=await env.DB.prepare('SELECT * FROM notepad_revisions WHERE id=? AND note_id=?').bind(uid(item),id).first();if(!rev)fail('历史版本不存在',404);
          if(!action&&method==='GET')return ok({revision:{...rev,tags:parseTags(rev.tags)}});
          if(action==='restore'&&method==='POST')return await update(env,id,await reqJson(request),{rev,forceSnapshot:true});
        }
      }
    }
    return json({ok:false,error:'接口不存在'},404);
  }catch(e){if(e instanceof ApiError)return json({ok:false,error:e.message},e.status);console.error('notepad API error',method,path,e?.message);return json({ok:false,error:'服务器处理失败，请稍后重试'},500);}
}};
