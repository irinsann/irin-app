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
test('expanded menu, both chat protocols, and reply-only extraction',async()=>{
 const menu=(await (await toolsAPI(new Request(base+'assistant'),{})).json()).data.models;
 assert.equal(new Set(menu.map(m=>m.id)).size,14);
 for(const {id:model} of menu){
  const messages=[{role:'user',content:'问'},{role:'assistant',content:'答'},{role:'user',content:'继续'}];
  const req=new Request(base+'assistant',{method:'POST',body:JSON.stringify({task:'chat',messages,model})});
  const result=await toolsAPI(req,{AI:{run:async(id,body)=>{
   assert.equal(model,id);
   assert.deepEqual((body.input??body.messages).slice(1),messages);
   if(id.includes('mistralai'))assert.ok(!body.chat_template_kwargs);
   if(id.includes('gpt-oss'))return {output:[{type:'reasoning',content:[{text:'internal'}]},{type:'message',role:'assistant',content:[{type:'output_text',text:'回答'}]}],usage:{input_tokens:10,output_tokens:8}};
   return {choices:[{message:{content:'回答'}}],usage:{prompt_tokens:10,completion_tokens:8}};
  }}});
  const {data}=await result.json();assert.equal(data.text,'回答');assert.equal(data.usage.total,18);assert.ok(data.usage.usd>0);
 }
});

test('new models calculate cached input separately',async()=>{
 for(const [model,usd] of [['@cf/deepseek-ai/deepseek-v4.1-flash-1214',0.00001506],['@cf/zai-org/glm-5.3',0.0000606],['@cf/thinkingmachines/inkling-2-small',0.000014]]){
  const body={task:'chat',model,messages:[{role:'user',content:'hi'}]};
  const res=await toolsAPI(new Request(base+'assistant',{method:'POST',body:JSON.stringify(body)}),
   {AI:{run:async()=>({response:'**ok**',usage:{prompt_tokens:20,completion_tokens:10,prompt_tokens_details:{cached_tokens:10}}})}});
  const {data}=await res.json();
  assert.equal(data.text,'**ok**');
  assert.ok(Math.abs(data.usage.usd-usd)<1e-12);
 }
});
test('language directions, custom language names and legacy detection',async()=>{
 const api=async(task,source,target)=>{
  const body={task,source,target,model:'@cf/zai-org/glm-4.7-flash',messages:[{role:'user',content:'hello'}]};
  return toolsAPI(new Request(base+'assistant',{method:'POST',body:JSON.stringify(body)}),
   {AI:{run:async(_,params)=>({response:params.messages[0].content})}});
 };
 for(const [task,source,target] of [['translate','简体中文','英语'],['lookup','pt-BR','ქართული'],['translate','自动检测','毛利语']]){
  const {data}=await (await api(task,source,target)).json();
  assert.ok(data.text.includes(target));if(source!=='自动检测')assert.ok(data.text.includes(source));
  if(task==='lookup')assert.match(data.text,/词典/);
 }
 assert.match((await (await api('translate',undefined,'中英互译')).json()).data.text,/中文译成英文/);
 for(const invalid of ['','bad\nname','自动检测','1','x'.repeat(65),{}])assert.equal((await api('lookup','英语',invalid)).status,400);
});
