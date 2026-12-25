import {detectMedia,handleUpload} from '../pics/worker.mjs';
const fields = 'id,title,target_date,note,repeat,pinned,created_at,updated_at';
function json(data,status=200) {
  return Response.json(data,{status,headers:{'Cache-Control':'private, no-store','X-Content-Type-Options':'nosniff'}});
}
function bad(error,status=400){return json({ok:false,error},status);}
function validDate(value){
  if(typeof value!=='string'||!/^\d{4}-\d{2}-\d{2}$/.test(value))return false;
  const [y,m,d]=value.split('-').map(Number);
  return y>=1900&&y<=9999&&new Date(Date.UTC(y,m-1,d)).toISOString().slice(0,10)===value;
}
async function readJson(request){
  if(!request.headers.get('content-type')?.toLowerCase().startsWith('application/json'))throw new Error('请求格式无效');
  if(Number(request.headers.get('content-length'))>16384)throw new Error('内容过长');
  // Limit streamed input even when Content-Length is absent.
  const reader=request.body?.getReader();
  if(!reader)throw new Error('缺少内容');
  let size=0,raw='';const decoder=new TextDecoder();
  try{
    while(true){const {done,value}=await reader.read();if(done)break;size+=value.byteLength;if(size>16384){await reader.cancel();throw new Error('内容过长');}raw+=decoder.decode(value,{stream:true});}
    raw+=decoder.decode();
  }finally{reader.releaseLock();}
  let v;try{v=JSON.parse(raw);}catch{throw new Error('请求格式无效');}
  return v;
}
async function values(request){
  const v=await readJson(request);
  const title=typeof v?.title==='string'?v.title.trim():'',note=typeof v?.note==='string'?v.note.trim():'';
  if(!title||title.length>100)throw new Error('请输入 1–100 字的事件名称');
  if(!validDate(v.target_date))throw new Error('请选择有效日期');
  if(note.length>1000)throw new Error('备注不能超过 1000 字');
  if(!['none','yearly'].includes(v.repeat)||typeof v.pinned!=='boolean')throw new Error('事件设置无效');
  return [title,v.target_date,note,v.repeat,v.pinned?1:0];
}
const UUID='[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}';
const commentRoute=new RegExp('^/api/events/('+UUID+')/comments(?:/('+UUID+'))?$');
const imageRoute=new RegExp('^/api/events/('+UUID+')/comment-images$');
const commentCols='id,event_id,content,created_at,updated_at';
const imageTypes=new Set(['png','jpg','webp','gif','avif','heic']);
const MAX_IMAGE=20*1024*1024;
async function eventExists(db,id){return !!await db.prepare('SELECT id FROM countdown_events WHERE id=?').bind(id).first();}
function imageDTO(env,row){
  return {md5:row.md5,name:row.original_name,mime_type:row.mime_type,url:(env.PICS.CDN_BASE_URL||'https://assets.example.invalid').replace(/\/+$/,'')+'/'+row.r2_key};
}
async function withImages(env,comments){
  if(!comments.length)return [];
  const ids=comments.map(c=>c.id),placeholders=ids.map(()=>'?').join(',');
  const result=await env.DB.prepare('SELECT a.comment_id,i.md5,i.r2_key,i.original_name,i.mime_type FROM countdown_comment_images a JOIN images i ON i.md5=a.image_md5 WHERE a.comment_id IN ('+placeholders+') ORDER BY a.position').bind(...ids).all();
  const grouped=new Map();
  for(const image of result.results||[]){if(!grouped.has(image.comment_id))grouped.set(image.comment_id,[]);grouped.get(image.comment_id).push(imageDTO(env,image));}
  return comments.map(c=>({...c,images:grouped.get(c.id)||[]}));
}
async function commentDetail(env,eventId,id){
  const c=await env.DB.prepare('SELECT '+commentCols+' FROM countdown_comments WHERE event_id=? AND id=?').bind(eventId,id).first();
  return c?(await withImages(env,[c]))[0]:null;
}
async function commentValues(request,db){
  const v=await readJson(request);
  if(!v||typeof v.content!=='string'||v.content.length>2000||!Array.isArray(v.images)||v.images.length>9)throw new Error('评论最多 2000 字和 9 张照片');
  const content=v.content.trim(),images=[...new Set(v.images)];
  if(!content&&!images.length)throw new Error('请输入评论或选择照片');
  if(images.some(id=>typeof id!=='string'||!/[a-f0-9]{32}/.test(id)||id.length!==32))throw new Error('照片无效');
  if(images.length){
    const r=await db.prepare('SELECT md5 FROM images WHERE mime_type LIKE ? AND md5 IN ('+images.map(()=>'?').join(',')+')').bind('image/%',...images).all();
    if((r.results||[]).length!==images.length)throw new Error('部分照片已不存在，请移除后重试');
  }
  return {content,images,id:v.id};
}
async function comments(request,env,eventId,id){
  const db=env.DB,method=request.method;
  if(!await eventExists(db,eventId))return bad('倒数日不存在',404);
  if(!id&&method==='GET'){
    const offset=Number(new URL(request.url).searchParams.get('offset')||0);
    if(!Number.isSafeInteger(offset)||offset<0||offset>1000000)return bad('分页无效');
    const r=await db.prepare('SELECT '+commentCols+' FROM countdown_comments WHERE event_id=? ORDER BY created_at DESC,id DESC LIMIT 41 OFFSET ?').bind(eventId,offset).all();
    const rows=r.results||[];
    return json({ok:true,comments:await withImages(env,rows.slice(0,40)),next_offset:rows.length>40?offset+40:null});
  }
  if(!id&&method==='POST'||id&&method==='PUT'){
    let v;try{v=await commentValues(request,db);}catch(e){return bad(e.message);}
    const now=Date.now();
    const commentId=id||v.id;
    if(typeof commentId!=='string'||!new RegExp('^'+UUID+'$').test(commentId))return bad('评论 ID 无效');
    const existing=await commentDetail(env,eventId,commentId);
    if(!id&&existing)return json({ok:true,comment:existing});
    if(id&&!existing)return bad('评论不存在',404);
    const ops=id?[
      db.prepare('UPDATE countdown_comments SET content=?,updated_at=? WHERE event_id=? AND id=?').bind(v.content,now,eventId,id),
      db.prepare('DELETE FROM countdown_comment_images WHERE comment_id=? AND EXISTS(SELECT 1 FROM countdown_comments WHERE id=? AND event_id=?)').bind(id,id,eventId)
    ]:[db.prepare('INSERT INTO countdown_comments(id,event_id,content,created_at,updated_at) VALUES (?,?,?,?,?)').bind(commentId,eventId,v.content,now,now)];
    for(const [position,md5] of v.images.entries())ops.push(db.prepare('INSERT INTO countdown_comment_images(comment_id,image_md5,position) SELECT ?,?,? WHERE EXISTS(SELECT 1 FROM countdown_comments WHERE id=? AND event_id=?)').bind(commentId,md5,position,commentId,eventId));
    await db.batch(ops);
    const comment=await commentDetail(env,eventId,commentId);
    return comment?json({ok:true,comment},id?200:201):bad('评论不存在',404);
  }
  if(id&&method==='DELETE'){
    const r=await db.prepare('DELETE FROM countdown_comments WHERE event_id=? AND id=?').bind(eventId,id).run();
    return r.meta?.changes?json({ok:true}):bad('评论不存在',404);
  }
  return bad('不支持的请求方式',405);
}
async function uploadCommentImage(request,env,id){
  if(!await eventExists(env.DB,id))return bad('倒数日不存在',404);
  const mime=request.headers.get('content-type')||'application/octet-stream';
  if(Number(request.headers.get('content-length'))>MAX_IMAGE)return bad('照片不能超过 20 MB',413);
  if(!request.body)return bad('请选择照片');
  const reader=request.body.getReader(),chunks=[];let total=0;
  try{
    while(true){
      const {done,value}=await reader.read();if(done)break;total+=value.byteLength;
      if(total>MAX_IMAGE){await reader.cancel();return bad('照片不能超过 20 MB',413);}
      chunks.push(value);
    }
  }finally{reader.releaseLock();}
  if(!total)return bad('照片为空');
  const bytes=new Uint8Array(total);let at=0;for(const c of chunks){bytes.set(c,at);at+=c.length;}
  const name=(new URL(request.url).searchParams.get('filename')||'photo').slice(0,200);
  const detected=detectMedia(bytes,mime,name);
  if(!detected||detected.kind!=='image'||!imageTypes.has(detected.ext))return bad('仅支持 JPEG、PNG、WebP、GIF、AVIF、HEIC/HEIF 照片');
  const endpoint=new URL('/api/upload',request.url);endpoint.searchParams.set('filename',name);endpoint.searchParams.set('tags','倒数日');
  const result=await handleUpload(new Request(endpoint,{method:'POST',headers:{'content-type':detected.mime},body:bytes}),env.PICS);
  const data=await result.json();
  if(!result.ok||!data.ok||!data.image)return bad(data.error||'图床上传失败',result.status>=500?502:400);
  const image=data.image;
  return json({ok:true,image:{md5:image.md5,name:image.original_name,mime_type:image.mime_type,url:image.url}},201);
}
export default {
  async fetch(request,env){
    const path=new URL(request.url).pathname;
    const match=path.match(/^\/api\/events\/([0-9a-f-]{36})$/);
    const collection=path==='/api/events';
    const cr=path.match(commentRoute),ir=path.match(imageRoute);
    if(!collection&&!match&&!cr&&!ir)return bad('未找到接口',404);
    const method=request.method;
    try{
      if(cr)return await comments(request,env,cr[1],cr[2]);
      if(ir)return method==='POST'?await uploadCommentImage(request,env,ir[1]):bad('不支持的请求方式',405);
      if(collection&&method==='GET'){
        const result=await env.DB.prepare('SELECT '+fields+' FROM countdown_events ORDER BY pinned DESC,target_date ASC,created_at DESC').all();
        return json({ok:true,events:result.results||[]});
      }
      if(collection&&method==='POST'||match&&method==='PUT'){
        let v;try{v=await values(request);}catch(e){return bad(e.message);}
        const now=Date.now(),id=match?match[1]:crypto.randomUUID();
        if(collection){
          await env.DB.prepare('INSERT INTO countdown_events ('+fields+') VALUES (?,?,?,?,?,?,?,?)').bind(id,...v,now,now).run();
        }else{
          const r=await env.DB.prepare('UPDATE countdown_events SET title=?,target_date=?,note=?,repeat=?,pinned=?,updated_at=? WHERE id=?').bind(...v,now,id).run();
          if(!r.meta?.changes)return bad('事件不存在',404);
        }
        const event=await env.DB.prepare('SELECT '+fields+' FROM countdown_events WHERE id=?').bind(id).first();
        return json({ok:true,event},collection?201:200);
      }
      if(match&&method==='DELETE'){
        const r=await env.DB.prepare('DELETE FROM countdown_events WHERE id=?').bind(match[1]).run();
        if(!r.meta?.changes)return bad('事件不存在',404);
        return json({ok:true});
      }
      return bad('不支持的请求方式',405);
    }catch(e){console.error('Countdown operation failed',method,e.message);return bad('暂时无法访问倒数日，请稍后重试',500);}
  }
};
