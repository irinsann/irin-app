import {test} from 'node:test';
import assert from 'node:assert/strict';
import {toolsAPI,readSite} from '../src/api/tools.js';
const base='https://app.example.invalid/api/v1/';
test('accounted chat uses selected model and real usage including cached tokens',async()=>{
 const api=async(body,run)=>toolsAPI(new Request(base+'assistant',{method:'POST',body:JSON.stringify(body)}),{AI:{run}});
 const request={task:'chat',model:'@cf/qwen/qwen3.8-27b',messages:[{role:'user',content:'hi'}]};
 const res=await api(request,async(model,params)=>{
  assert.equal(model,request.model);assert.equal(params.messages.at(-1).content,'hi');
  return {choices:[{message:{content:'hello'}}],usage:{prompt_tokens:100,completion_tokens:10,prompt_tokens_details:{cached_tokens:30}}};
 });
 const {data}=await res.json();assert.equal(data.usage.total,110);
 assert.ok(Math.abs(data.usage.usd-0.000065)<1e-10);
 assert.equal((await api({...request,model:'other'})).status,400);
 assert.equal((await api({...request,messages:[{role:'system',content:'hello'}]})).status,400);
 for(const task of ['translate','lookup']){
  const translated=await api({...request,task,target:'英语'},async(_,params)=>{
   assert.match(params.messages[0].content,/英语/);return {response:'Translation'};
  });
  assert.equal((await translated.json()).data.usage,null);
 }
});
test('publish, resolve and remove a private R2 bundle through its isolated public path',async()=>{
 const objects=new Map();
 const bucket={
  async put(k,v,options){objects.set(k,{v,customMetadata:options?.customMetadata})},
  async get(k,options){const row=objects.get(k);if(!row)return null;
   if(!options)return {json:async()=>JSON.parse(row.v)};
   const {offset,length}=options.range;return {body:row.v.slice(offset,offset+length)}},
  async list({prefix}){return {objects:[...objects].filter(([k])=>k.startsWith(prefix)).map(([key,v])=>({key,...v}))}},
  async delete(keys){for(const k of keys)objects.delete(k)}
 };
 const post=async paths=>{
  const form=new FormData();form.append('paths',JSON.stringify(paths));form.append('name','测试');
  paths.forEach((p,i)=>form.append('file'+i,new Blob([i?'body{}':'<h1>好</h1>']),'part'));
  return toolsAPI(new Request(base+'sites',{method:'POST',body:form}),{STORAGE:bucket});
 };
 for(const paths of [['a.js'],['index.html','../private.js'],['index.html','index.html'],['.env']])assert.equal((await post(paths)).status,400);
 const single=await post(['demo.html']);assert.equal(single.status,201);
 const {data}=await (await post(['index.html','资源/main.css'])).json();
 const read=path=>readSite(new Request(data.url+path),bucket);
 const home=await read('');assert.equal(await home.text(),'<h1>好</h1>');
 assert.match(home.headers.get('content-security-policy'),/sandbox allow-scripts;/);
 const asset=await read('资源/main.css');assert.equal(await asset.text(),'body{}');assert.match(asset.headers.get('content-type'),/text\/css/);
 assert.equal((await read('missing')).status,404);
 assert.equal((await (await toolsAPI(new Request(base+'sites'),{STORAGE:bucket})).json()).data.items.length,2);
 await toolsAPI(new Request(base+'sites?id='+data.id,{method:'DELETE'}),{STORAGE:bucket});
 assert.equal((await read('')).status,404);
});
