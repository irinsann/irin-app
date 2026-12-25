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
async function values(request){
  if(!request.headers.get('content-type')?.toLowerCase().startsWith('application/json'))throw new Error('请求格式无效');
  if(Number(request.headers.get('content-length'))>8192)throw new Error('内容过长');
  // Limit streamed input even when Content-Length is absent.
  const reader=request.body?.getReader();
  if(!reader)throw new Error('缺少内容');
  let size=0,raw='';const decoder=new TextDecoder();
  try{
    while(true){const {done,value}=await reader.read();if(done)break;size+=value.byteLength;if(size>8192){await reader.cancel();throw new Error('内容过长');}raw+=decoder.decode(value,{stream:true});}
    raw+=decoder.decode();
  }finally{reader.releaseLock();}
  let v;try{v=JSON.parse(raw);}catch{throw new Error('请求格式无效');}
  const title=typeof v?.title==='string'?v.title.trim():'',note=typeof v?.note==='string'?v.note.trim():'';
  if(!title||title.length>100)throw new Error('请输入 1–100 字的事件名称');
  if(!validDate(v.target_date))throw new Error('请选择有效日期');
  if(note.length>1000)throw new Error('备注不能超过 1000 字');
  if(!['none','yearly'].includes(v.repeat)||typeof v.pinned!=='boolean')throw new Error('事件设置无效');
  return [title,v.target_date,note,v.repeat,v.pinned?1:0];
}
export default {
  async fetch(request,env){
    const path=new URL(request.url).pathname;
    const match=path.match(/^\/api\/events\/([0-9a-f-]{36})$/);
    const collection=path==='/api/events';
    if(!collection&&!match)return bad('未找到接口',404);
    const method=request.method;
    try{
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
