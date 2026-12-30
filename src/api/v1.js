// Stable native-client gateway. The allowlist is also the OpenAPI source.
// Legacy module routes remain unchanged; authenticated requests delegate to
// existing handlers, including their validation, data and transaction rules.
const catalogue = {
  diary: [
    ['me','GET'],['geo/reverse','GET'],['entries','GET POST'],['entries/{id}','PATCH DELETE'],
    ['entries/{id}/restore','POST'],['entries/{id}/related','GET'],['calendar','GET'],
    ['on-this-day','GET'],['tags','GET'],['media/upload','POST','upload'],
    ['media/{filename}','GET','download'],['ai/recall','POST'],['ai/summaries','GET'],
    ['ai/summaries/generate','POST'],['ai/reindex','POST'],['export','GET','download'],
  ],
  ledger: [
    ['bootstrap','GET'],['uploads','POST','upload'],['ai/parse-text','POST'],
    ['ai/parse-image','POST','upload'],['transactions','GET POST'],['transactions/{id}','PATCH DELETE'],
    ['prepaid-cards','GET POST'],['prepaid-cards/{id}','PATCH DELETE'],
    ['prepaid-cards/{id}/topup','POST'],['prepaid-cards/{id}/spend','POST'],['debt/overview','GET'],
    ['installments','POST'],['installments/{id}','PATCH DELETE'],['installments/{id}/settle','POST'],
    ['installments/{id}/schedules/{scheduleId}/pay','POST'],['installments/{id}/schedules/{scheduleId}/unpay','POST'],
    ['accounts','GET POST'],['accounts/{id}','PATCH'],['categories','POST'],['stats','GET'],
    ['backups','GET'],['backups/run','POST'],['backups/{id}/download','GET','download'],['export','GET','download'],
  ],
  pomodoro: [
    ['settings','GET PUT'],['sessions','GET POST'],['sessions/{id}','GET PATCH DELETE'],
    ['sessions/{id}/images','POST','upload'],['sessions/{id}/images/{imageId}','DELETE'],
    ['stats/summary','GET'],['stats/heatmap','GET'],['stats/tags','GET'],['export','GET','download'],
  ],
  countdown: [
    ['events','GET POST'],['events/{id}','PUT DELETE'],['events/{id}/comments','GET POST'],
    ['events/{id}/comments/{commentId}','PUT DELETE'],['events/{id}/comment-images','POST','upload'],
  ],
  notes: [
    ['notes','GET POST'],['search','GET'],['tags','GET'],['export','GET','download'],
    ['notes/{id}','GET PATCH DELETE'],['notes/{id}/restore','POST'],['notes/{id}/images','POST','upload'],
    ['notes/{id}/images/{imageId}','DELETE'],['notes/{id}/revisions','GET'],
    ['notes/{id}/revisions/{revisionId}','GET'],['notes/{id}/revisions/{revisionId}/restore','POST'],
  ],
  drive: [
    ['list','GET'],['stats','GET'],['settings','PUT'],['folders','POST'],['uploads','GET POST'],
    ['uploads/{id}','GET DELETE'],['uploads/{id}/parts/{part}','PUT','binary'],
    ['uploads/{id}/complete','POST'],['shares','GET POST'],['shares/{id}','DELETE'],
    ['shares/{id}/visits','GET'],['nodes/{id}','GET PATCH DELETE'],['nodes/{id}/restore','POST'],
    ['nodes/{id}/copy','POST'],['nodes/{id}/preview','GET HEAD','download'],['nodes/{id}/download','GET HEAD','download'],
  ],
  pics: [
    ['me','GET'],['upload','POST','upload'],['images','GET'],['tags','GET'],
    ['images/batch-delete','POST'],['images/{md5}','PATCH DELETE'],
  ],
  subscriptions: [
    ['health','GET'],['session','GET'],['members','GET POST'],['members/{id}','GET PATCH PUT DELETE'],
    ['records','GET POST'],['records/{id}','PATCH PUT DELETE'],['records/{id}/renew','POST'],
    ['summary','GET'],['rate','GET PUT'],['rate/refresh','POST'],['export','GET','download'],
  ],
};
const builtins = [['planner/draft','POST'],['health','GET'],['session','GET'],['openapi.json','GET','schema']];
export const routes = [...builtins.map(([path,methods,kind])=>({path,methods:methods.split(' '),kind,module:null})),
  ...Object.entries(catalogue).flatMap(([module,items])=>items.map(([path,methods,kind])=>({path:module+'/'+path,methods:methods.split(' '),kind,module})))];
const split = path=>path.split('/');
const matches=(pattern,actual)=>pattern.length===actual.length&&pattern.every((part,i)=>part.startsWith('{')?!!actual[i]&&!/%2f|%5c/i.test(actual[i]):part===actual[i]);
const routeParts=routes.map(route=>({route,parts:split(route.path)}));
export function resolveRoute(path,method){
  if(!path.startsWith('/api/v1/'))return {status:404};
  const parts=split(path.slice('/api/v1/'.length));
  const found=routeParts.filter(x=>matches(x.parts,parts)).sort((a,b)=>a.parts.filter(x=>x.startsWith('{')).length-b.parts.filter(x=>x.startsWith('{')).length)[0]?.route;
  if(!found)return {status:404};
  if(!found.methods.includes(method))return {status:405,allow:found.methods.join(', ')};
  return {route:found,tail:found.module?'/api/'+parts.slice(1).join('/'):null};
}
const version='1';
const codes={400:'INVALID_REQUEST',401:'UNAUTHENTICATED',403:'FORBIDDEN',404:'NOT_FOUND',405:'METHOD_NOT_ALLOWED',409:'CONFLICT',410:'GONE',413:'PAYLOAD_TOO_LARGE',415:'UNSUPPORTED_MEDIA_TYPE',416:'RANGE_NOT_SATISFIABLE',422:'VALIDATION_FAILED',429:'RATE_LIMITED',500:'INTERNAL_ERROR',502:'UPSTREAM_ERROR',503:'UNAVAILABLE',504:'TIMEOUT'};
const messages={400:'请求无效',401:'请先登录',403:'无权访问',404:'接口或资源不存在',405:'不支持的请求方法',409:'资源状态已变化',413:'请求内容过大',416:'请求的范围无效',429:'请求过于频繁',500:'服务暂时不可用，请稍后重试'};
function baseHeaders(id,original){const h=new Headers(original);h.set('Cache-Control','private, no-store');h.set('X-API-Version',version);h.set('X-Request-ID',id);h.set('X-Content-Type-Options','nosniff');return h;}
const meta=id=>({api_version:version,request_id:id});
function json(value,status,id,original){const h=baseHeaders(id,original);h.delete('content-length');h.delete('content-encoding');h.delete('content-disposition');h.set('Content-Type','application/json; charset=utf-8');return new Response(JSON.stringify(value),{status,headers:h});}
export function failure(status,id=crypto.randomUUID(),message,details,headers){
  const code=codes[status]||(status>=500?'INTERNAL_ERROR':'REQUEST_FAILED');
  const error={code,message:status>=500?messages[500]:(message||messages[status]||'请求失败')};
  if(details&&status<500&&Object.keys(details).length)error.details=details;
  return json({ok:false,error,meta:meta(id)},status,id,headers);
}
const success=(data,id)=>json({ok:true,data,meta:meta(id)},200,id);
// Stream existing JSON directly into the versioned envelope. No extra parse
// and stringify of large lists; exports and range responses stay byte-for-byte.
async function normalize(response,id,method,kind){
  const h=baseHeaders(id,response.headers),type=h.get('content-type')||'';
  if(method==='HEAD'||[204,304].includes(response.status))return new Response(null,{status:response.status,headers:h});
  if(!response.ok){
    let data={};if(type.includes('json'))try{data=await response.json();}catch{}
    const details={};for(const k of ['field','conflict','note','current_version','retry_after'])if(data&&Object.hasOwn(data,k))details[k]=data[k];
    const message=typeof data?.error==='string'?data.error:typeof data?.message==='string'?data.message:undefined;
    return failure(response.status,id,message,details,h);
  }
  if(kind==='download'||!type.includes('json')||h.has('content-disposition')||!response.body)return new Response(response.body,{status:response.status,headers:h});
  h.delete('content-length');h.delete('content-encoding');h.delete('etag');
  const reader=response.body.getReader(),encoder=new TextEncoder();
  const body=new ReadableStream({
    start(controller){controller.enqueue(encoder.encode('{"ok":true,"data":'));},
    async pull(controller){try{const {value,done}=await reader.read();if(done){controller.enqueue(encoder.encode(',"meta":'+JSON.stringify(meta(id))+'}'));controller.close();reader.releaseLock();}else controller.enqueue(value);}catch(e){controller.error(e);}},
    cancel(reason){return reader.cancel(reason);},
  });
  return new Response(body,{status:response.status,headers:h});
}
const objectSchema={type:'object',additionalProperties:true};
const queryParameters={
  'diary/entries':['q','tag','date','month','location','trash','limit','offset'],
  'diary/geo/reverse':['lat','lng'],'diary/calendar':['start','end'],'diary/on-this-day':['date'],'diary/export':['format'],
  'ledger/bootstrap':['month'],'ledger/stats':['month'],'ledger/export':['format'],
  'notes/notes':['q','tag','limit','offset','trashed'], 'notes/search':['q','tag','limit','offset'],
  'drive/list':['parent','q','sort','view','type','tag','offset'],
  'pics/images':['q','tag','ext','limit','page'], 'ledger/transactions':['q','month','tx_type','category_id','account_id','prepaid_card_id','limit','summary'],
};
export function openapi(){
  const paths={};
  for(const r of routes){
    const ops={};paths['/'+r.path]=ops;
    for(const method of r.methods){
      const params=[...r.path.matchAll(/\{([^}]+)\}/g)].map(m=>({name:m[1],in:'path',required:true,schema:{type:'string'}}));
      const op={operationId:method.toLowerCase()+'_'+r.path.replace(/[^\w]+/g,'_'),tags:[r.module||'system'],summary:method+' /'+r.path,
        parameters:params, responses:{'200':{description:r.kind==='download'?'Original file or module export, never enveloped':'Successful JSON envelope',content:r.kind==='download'?{'application/octet-stream':{schema:{type:'string',format:'binary'}},'application/json':{schema:{}}}:r.kind==='schema'?{'application/json':{schema:objectSchema}}:{'application/json':{schema:{'$ref':'#/components/schemas/Success'}}}},default:{description:'Error envelope (Access edge may redirect before Worker)',content:{'application/json':{schema:{'$ref':'#/components/schemas/Error'}}}}}};
      if(method==='GET'&&queryParameters[r.path])op.parameters.push(...queryParameters[r.path].map(name=>({name,in:'query',required:false,schema:{type:'string'}})));
      if(['POST','PUT','PATCH'].includes(method)){const content=r.kind==='binary'?{'application/octet-stream':{schema:{type:'string',format:'binary'}}}:r.kind==='upload'?{'application/octet-stream':{schema:{type:'string',format:'binary'}},'multipart/form-data':{schema:objectSchema},'application/json':{schema:objectSchema}}:{'application/json':{schema:objectSchema}};op.requestBody={required:false,content};}
      if(method==='POST')op.responses['201']=op.responses['200'];
      if(r.kind==='download'){op.responses['206']=op.responses['200'];op.responses['416']=op.responses.default;}
      if(method==='HEAD')for(const response of Object.values(op.responses))delete response.content;
      ops[method.toLowerCase()]=op;
    }
  }
  return {openapi:'3.1.0',info:{title:'Irin Native API',version:'1.0.0',description:'Authenticated v1 gateway. DTOs and query semantics follow existing module handlers; schemas for module-specific payloads are intentionally open during the migration.'},servers:[{url:'/api/v1'}],security:[{CloudflareAccess:[]}],paths,components:{securitySchemes:{CloudflareAccess:{type:'apiKey',in:'cookie',name:'CF_Authorization',description:'Valid Cloudflare Access session required; no new native authentication credential is issued.'}},schemas:{Meta:{type:'object',required:['api_version','request_id'],properties:{api_version:{const:'1'},request_id:{type:'string'}}},Success:{type:'object',required:['ok','data','meta'],properties:{ok:{const:true},data:{},meta:{'$ref':'#/components/schemas/Meta'}}},Error:{type:'object',required:['ok','error','meta'],properties:{ok:{const:false},error:{type:'object',required:['code','message'],properties:{code:{type:'string'},message:{type:'string'},details:objectSchema}},meta:{'$ref':'#/components/schemas/Meta'}}}}}};
}
export async function nativeAPI(request,auth,dispatch,plan){
  const id=crypto.randomUUID();
  const url=new URL(request.url),resolved=resolveRoute(url.pathname,request.method);
  if(!resolved.route)return failure(resolved.status,id,undefined,undefined,resolved.allow?{Allow:resolved.allow}:undefined);
  const {route,tail}=resolved;
  if(!route.module){
    if(route.path==='planner/draft'){
      if(Number(request.headers.get('content-length'))>1600000)return failure(413,id);
      try{return success(await plan(await request.json()),id);}
      catch{return failure(422,id,'无法解析，请补充名称和日期后重试');}
    }
    if(route.path==='health')return success({status:'ok',version},id);
    if(route.path==='session')return success({authenticated:true,user:{email:auth.email},auth:'cloudflare_access',modules:Object.keys(catalogue)},id);
    return json(openapi(),200,id);
  }
  try{
    url.pathname=tail;
    return await normalize(await dispatch(route.module,new Request(url,request)),id,request.method,route.kind);
  }catch(error){console.error('API v1',route.path,id,error?.name);return failure(500,id);}
}
