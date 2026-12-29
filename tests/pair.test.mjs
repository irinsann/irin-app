import {DatabaseSync} from 'node:sqlite';
import {readFileSync} from 'node:fs';
import {runInNewContext} from 'node:vm';
import assert from 'node:assert/strict';
import test from 'node:test';
import {pair} from '../src/api/pair.js';
const db=new DatabaseSync(':memory:');
db.exec(readFileSync('migrations/0007_pair.sql','utf8'));
const store={prepare:sql=>({bind:(...args)=>({first:()=>db.prepare(sql).get(...args),run:()=>({meta:db.prepare(sql).run(...args)})})})};
const origin='https://app.irin.im';
function post(body,owner='one',from=origin){
  return pair(new Request(origin+'/localsend/pair',{method:'POST',headers:{Origin:from,'Content-Type':'application/json'},body:JSON.stringify(body)}),store,owner);
}
test('pairing is same origin, scoped, expires and accepts one answer',async()=>{
 const sdp='v=0\r\nm=application 9 UDP/DTLS/SCTP webrtc-datachannel\r\n';
 const create={action:'create',sdp};
 assert.equal((await post(create,'one','https://example.net')).status,403);
 const key=await (await post(create)).json(),code=key.code;
 assert.match(code,/^\d{8}$/);
 assert.equal((await post({action:'join',code},'two')).status,404);
 assert.equal((await (await post({action:'join',code})).json()).offer,sdp);
 assert.equal((await post({action:'answer',code,sdp})).status,200);
 assert.equal((await post({action:'answer',code,sdp})).status,409);
 assert.equal((await post({action:'poll',code,secret:'wrong'})).status,410);
 assert.equal((await (await post({action:'poll',...key})).json()).answer,sdp);
 db.exec('UPDATE irin_pair SET expires=0');
 assert.equal((await post({action:'poll',...key})).status,410);
 await post({action:'remove',...key});
 assert.equal(db.prepare('SELECT COUNT(*) AS n FROM irin_pair').get().n,0);
});
function device(){
 const elements={},saved=[],opened=[];
 const get=id=>elements[id]??={files:[],append(a){saved.push(a)},replaceChildren(){}};
 const ch={bufferedAmount:0,send(data){queueMicrotask(()=>this.peer.onmessage({data}))}};
 const context={document:{getElementById:get,createElement:()=>({})},window:{addEventListener(){},open:u=>opened.push(u)},URL,Blob,setTimeout,clearTimeout,ch};
 runInNewContext(readFileSync('public/localsend/app.js','utf8')+'\ncurrent={pc:{close(){}}};bind(current,ch);ch.onopen()',context);
 return {get,saved,ch,opened};
}
test('simulated channels: accept before transfer, multi-chunk both ways, empty files, LAN validation',async()=>{
 const a=device(),b=device();a.ch.peer=b.ch;b.ch.peer=a.ch;
 for(const [x,y] of [[a,b],[b,a]]){
  const bytes=Buffer.alloc(602117,77);
  x.get('files').files=[new File([bytes],'测试.bin'),new File([],'empty.txt')];
  x.get('send').onclick();await new Promise(r=>setImmediate(r));
  assert.equal(y.saved.length,0);assert.equal(y.get('accept').hidden,false);
  y.get('accept').onclick();
  for(let n=0;n<200&&y.saved.length<2;n++)await new Promise(r=>setTimeout(r,5));
  assert.equal(y.saved.length,2);
  assert.deepEqual(Buffer.from(await (await fetch(y.saved[0].href)).arrayBuffer()),bytes);
  assert.equal((await (await fetch(y.saved[1].href)).arrayBuffer()).byteLength,0);
  assert.match(x.get('state').textContent,/已收到/);
 }
 for(const value of ['https://example.com','http://192.168.9.9@example.com','192.168.9.9:53317']){
  a.get('address').value=value;a.get('native').onsubmit({preventDefault(){}});
 }
 assert.deepEqual(a.opened,['http://192.168.9.9:53317/']);
});
