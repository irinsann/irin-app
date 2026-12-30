import {registerHooks} from 'node:module';
import {readFileSync} from 'node:fs';
import assert from 'node:assert/strict';
import test from 'node:test';

const hook=registerHooks({load(url,context,next){
  if(url.endsWith('/src/diary/auth.js'))return {format:'module',shortCircuit:true,source:'export async function authenticateRequest(){return {ok:true,email:"test"}}'};
  return next(url,context);
}});
const app=(await import('../src/index.js')).default;
hook.deregister();
const env={ASSETS:{fetch:async r=>new Response(readFileSync('public'+new URL(r.url||r).pathname))}};
const get=(path,method='GET')=>app.fetch(new Request('https://app.irin.im'+path,{method}),env,{});
test('retired web routes are not served',async()=>{
  for(const path of ['/localsend','/localsend/','/localsend/app.js','/localsend/page.txt','/localsend/pair']){
    assert.equal((await get(path)).status,404);
  }
  assert.equal((await get('/localsend/pair','POST')).status,404);
});
test('workspace, deep links, fragments and offline revision agree',async()=>{
  const shell=await get('/');
  const rev=shell.headers.get('x-irin-release');
  assert.ok(rev);
  assert.ok(readFileSync('public/sw.js','utf8').includes("const RELEASE = '"+rev+"'"));
  const home=await shell.text();
  assert.match(home,/ir-mast/);
  assert.doesNotMatch(home,/ir-scene|id="ridge"|id="pine"/);
  assert.doesNotMatch(home,/localsend|互传/i);
  assert.match(home,/id="ir-plan"/);
  assert.match(home,/id="ir-settings"/);
  const routes=[...home.split('<template')[0].matchAll(/data-app="(\w+)"/g)].map(m=>m[1]);
  assert.equal(new Set(routes).size,8);
  for(const name of routes){
    const res=await get('/'+name);
    assert.equal(res.status,200);
    assert.ok((await res.text()).includes('data-module="'+name+'"'));
    const frag=await get('/'+name+'/fragment?v='+rev);
    assert.equal(frag.headers.get('x-irin-fragment'),name);
    assert.doesNotMatch(await frag.text(),/<script/i);
    assert.equal((await get('/'+name+'/fragment?v=old')).status,409);
  }
});
test('home and subscriptions share one desktop rail with a single active link',async()=>{
  const rails=[];
  for(const path of ['/','/subscriptions']){
    const html=await (await get(path)).text();
    const rail=html.match(/<nav class="ir-rail"[^>]*>(.*?)<\/nav>/s)[1];
    assert.equal(rail.match(/aria-current="page"/g).length,1);
    assert.ok(rail.includes('href="'+path+'" aria-current="page"'));
    rails.push(rail.replace('aria-current="page"',''));
  }
  assert.equal(rails[0],rails[1]);
});
test('subscription actions stay in the list header, outside the overview',async()=>{
  const html=await (await get('/subscriptions/fragment')).text();
  assert.doesNotMatch(html,/class="topbar"/);
  const header=html.slice(html.indexOf('class="list-head"'),html.indexOf('id="member-list"'));
  for(const id of ['add-member-btn','export-btn']){
    assert.ok(header.includes('id="'+id+'"'));
    assert.equal(html.split('id="'+id+'"').length,2);
  }
});
