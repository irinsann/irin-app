import {routes, resolveRoute, openapi, nativeAPI} from '../src/api/v1.js';
const check=(condition,label)=>{if(!condition)throw Error(label);};
const ids={id:'abc123',filename:'a.jpg',md5:'0123456789abcdef0123456789abcdef',scheduleId:'s1',imageId:'i1',revisionId:'r1',commentId:'c1',part:'1'};
const spec=openapi(),operations=new Set();
for(const route of routes)for(const method of route.methods){
  const example=route.path.replace(/\{([^}]+)\}/g,(_,name)=>ids[name]||'x');
  const resolved=resolveRoute('/api/v1/'+example,method);
  check(resolved.route===route,'Route mismatch '+method+' '+example);
  const op=spec.paths['/'+route.path][method.toLowerCase()];check(op,'Missing OpenAPI op');
  check(!operations.has(op.operationId),'Duplicate operationId');operations.add(op.operationId);
}
check(resolveRoute('/api/v1/pics/client-token','GET').status===404,'Client token must not be exposed');
check(resolveRoute('/api/v1/drive/nodes/a%2Fb','GET').status===404,'Encoded path separator');
check(resolveRoute('/api/v1/pics/images/batch-delete','GET').status===405,'Static path specificity');
check(resolveRoute('/api/v1/health','POST').allow==='GET','Method negotiation');
const auth={email:'test@example.invalid'};
const req=(path,init)=>new Request('https://app.example.invalid/api/v1/'+path,init);
if(typeof Request!=='undefined'){
  const health=await nativeAPI(req('health'),auth,()=>{throw Error('unexpected dispatch')});
  const h=await health.json();check(h.ok&&h.data.status==='ok'&&h.meta.request_id===health.headers.get('X-Request-ID'),'Health envelope');
  let dispatchCalled=false;
  const r=await nativeAPI(req('notes/notes?limit=1'),auth,async (module,request)=>{
    dispatchCalled=true;check(module==='notes'&&new URL(request.url).pathname==='/api/notes'&&new URL(request.url).search==='?limit=1','Forward path and query');
    return Response.json({ok:true,notes:[{id:'sample'}]},{status:200});
  });
  const result=await r.json();check(dispatchCalled&&result.data.notes[0].id==='sample'&&r.headers.get('Cache-Control')==='private, no-store','JSON streaming envelope');
  const conflict=await nativeAPI(req('notes/notes/a',{method:'PATCH',body:'{}'}),auth,async()=>Response.json({ok:false,error:'Conflict',conflict:true,note:{id:'a'}},{status:409}));
  const c=await conflict.json();check(!c.ok&&c.error.code==='CONFLICT'&&c.error.details.note.id==='a','Conflict metadata');
  const download=await nativeAPI(req('drive/nodes/a/preview'),auth,async()=>new Response('{"literal":true}',{headers:{'Content-Type':'application/json','Content-Disposition':'inline'}}));
  check(await download.text()==='{"literal":true}','File bytes unchanged');
  const wrong=await nativeAPI(req('health',{method:'POST'}),auth,()=>{throw Error('unexpected dispatch')});check(wrong.status===405&&wrong.headers.get('Allow')==='GET','405 response');
  const unavailable=await nativeAPI(req('notes/tags'),auth,async()=>Response.json({error:'PRIVATE INTERNAL'},{status:500}));
  check(!(await unavailable.text()).includes('PRIVATE INTERNAL'),'Server error disclosure');
}
(typeof print==='function'?print:console.log)('API v1 checks passed: '+routes.length+' paths, '+operations.size+' operations');
