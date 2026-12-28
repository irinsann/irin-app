// One atomic inventory per Access identity. Compare-and-swap also protects imports.
const maxBytes=1000000;
const dateRE=/^[1-9]\d{3}-\d\d-\d\d$/;
function check(ok){if(!ok)throw new RangeError('归物数据无效');}
function date(s){
 check(typeof s==='string'&&dateRE.test(s));
 const ms=Date.parse(s+'T00:00:00Z');
 check(Number.isFinite(ms)&&new Date(ms).toISOString().slice(0,10)===s);
 return ms/86400000;
}
function amount(n){check(Number.isSafeInteger(n)&&n>=0&&n<=99999999999);return n;}
function text(s,n){check(typeof s==='string'&&s.length<=n);}
function today(){return new Date(Date.now()+28800000).toISOString().slice(0,10);}
export function costs(x,day=today()){
 const retired=['已出掉','报废'].includes(x.state);
 const end=retired?x.retired:day;
 const days=date(end)-date(x.bought)+1;
 check(days>=1&&end<=day);
 let gross=amount(x.price);
 for(const f of x.fees){
  text(f.name,80);check(f.name.trim()&&date(f.date)>=date(x.bought)&&f.date<=end);
  gross+=amount(f.amount);
 }
 check(gross<=999999999999);
 const net=gross-amount(x.recovery);
 return {gross,net,days,daily:net/days,perUse:x.uses?net/x.uses:null};
}
export function summary(items,day=today()){
 check(Array.isArray(items)&&items.length<=2000);
 const ids=new Set(),out={gross:0,active:0,daily:0,count:0};
 for(const x of items){
  check(x&&typeof x.id==='string'&&/^[a-zA-Z0-9_-]{1,80}$/.test(x.id)&&!ids.has(x.id));
  ids.add(x.id);
  for(const [key,n] of Object.entries({name:120,category:60,tags:300,icon:32,image:2048,link:2048,note:3000}))text(x[key],n);
  check(x.name.trim()&&x.category.trim()&&typeof x.deleted==='boolean');
  check(!x.image||/^https:\/\/[^\s]+$/i.test(x.image));
  check(['心愿','使用中','闲置','已出掉','报废'].includes(x.state));
  check(Array.isArray(x.fees)&&x.fees.length<=500&&Number.isInteger(x.uses)&&x.uses>=0&&x.uses<=1000000000);
  amount(x.price);
  if(!['已出掉','报废'].includes(x.state))check(x.retired===''&&x.recovery===0);
  if(x.state==='心愿'){check(x.bought===''&&!x.fees.length&&!x.uses);continue;}
  const c=costs(x,day);
  if(x.deleted)continue;
  out.gross+=c.gross;
  if(x.state==='使用中'){out.count++;out.active+=c.gross;out.daily+=c.daily;}
 }
 return out;
}
export async function belongings(request,db,owner){
 const send=(status,value)=>Response.json(status===200?{ok:true,data:value}:{ok:false,error:{message:value}},{status,headers:{'Cache-Control':'private, no-store'}});
 if(!owner)return send(403,'需要登录');
 try{
  if(request.method==='GET'){
   const row=await db.prepare('SELECT revision,payload FROM irin_belongings WHERE owner=?').bind(owner).first();
   const items=row?JSON.parse(row.payload):[];
   return send(200,{revision:row?.revision||0,items,summary:summary(items)});
  }
  if(request.method!=='POST')return send(405,'仅支持 GET 和 POST');
  if(!request.headers.get('Content-Type')?.startsWith('application/json'))return send(415,'需要 JSON');
  if(Number(request.headers.get('content-length'))>maxBytes+1024)return send(413,'归物备份超过容量');
  let raw='',size=0;
  if(!request.body)return send(400,'缺少数据');
  const decoder=new TextDecoder();
  for await(const part of request.body){
   size+=part.byteLength;if(size>maxBytes+1024)return send(413,'归物备份超过容量');
   raw+=decoder.decode(part,{stream:true});
  }
  const {revision,items}=JSON.parse(raw+decoder.decode());
  check(Number.isSafeInteger(revision)&&revision>=0);
  const payload=JSON.stringify(items),stats=summary(items);
  if(new TextEncoder().encode(payload).length>maxBytes)return send(413,'归物备份超过容量');
  const stmt=revision===0?
   db.prepare('INSERT OR IGNORE INTO irin_belongings(owner,revision,payload) VALUES(?,1,?)').bind(owner,payload):
   db.prepare('UPDATE irin_belongings SET payload=?,revision=revision+1,updated_at=CURRENT_TIMESTAMP WHERE owner=? AND revision=?').bind(payload,owner,revision);
  const result=await stmt.run();
  return result.meta.changes===1?send(200,{revision:revision+1,summary:stats}):send(409,'云端版本已变化，请先处理同步冲突');
 }catch(e){
  if(e instanceof RangeError||e instanceof SyntaxError||e instanceof TypeError)return send(400,'请检查归物字段、日期与金额');
  return send(503,'归物同步暂不可用');
 }
}
