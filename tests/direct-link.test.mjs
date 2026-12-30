import test from 'node:test';
import assert from 'node:assert/strict';
import {DatabaseSync} from 'node:sqlite';
import {readFileSync} from 'node:fs';
import drive from '../src/drive/worker.js';

test('opaque file links enforce scope, expiry and revocation without redirecting',async()=>{
 const sql=new DatabaseSync(':memory:');
 sql.exec(readFileSync('migrations/0003_drive.sql','utf8'));
 const id=crypto.randomUUID(),folder=crypto.randomUUID();
 sql.exec("INSERT INTO drive_objects(id,r2_key,size,mime,created_at) VALUES('item','secret-key',3,'image/jpeg',1)");
 sql.prepare("INSERT INTO drive_nodes(id,kind,name,object_id,created_at,updated_at) VALUES(?,'file','private-2026-12-31.jpg','item',1,1)").run(id);
 sql.prepare("INSERT INTO drive_nodes(id,kind,name,created_at,updated_at) VALUES(?,'folder','secret',1,1)").run(folder);
 const env={DB:{prepare:q=>({bind:(...p)=>({first:()=>sql.prepare(q).get(...p),run:()=>sql.prepare(q).run(...p),all:()=>({results:sql.prepare(q).all(...p)})})}),batch:rows=>rows.map(r=>r.run())},
 STORAGE:{get:async(k,o)=>o?{range:{offset:1,length:2},body:'bc'}:{body:'abc'},head:async()=>({})}};
 const create=async data=>drive.fetch(new Request('https://example.org/api/shares',{method:'POST',body:JSON.stringify({target_id:id,direct:true,...data})}),env);
 const read=(link,options)=>drive.publicFetch(new Request(link,options),env);
 const {share}=await (await create({})).json();
 assert.match(new URL(share.link).pathname,/^\/d\/[0-9a-f]{64}$/);
 assert.equal(new URL(share.link).search,'');
 assert.equal((await read(share.link,{method:'HEAD'})).status,200);
 const res=await read(share.link);
 assert.equal(res.headers.get('content-disposition'),'inline');
 assert.equal(await res.text(),'abc');
 assert.equal((await read(share.link,{headers:{range:'bytes=1-2'}})).status,206);
 for(const opts of [{target_id:folder},{password:'1234'},{max_downloads:1}])assert.equal((await create(opts)).status,400);
 const normal=(await (await create({direct:false,password:'1234'})).json()).share;
 assert.equal((await read(new URL('/d/'+normal.link.split('#')[1],share.link))).status,404);
 await drive.fetch(new Request('https://example.org/api/shares/'+share.id,{method:'DELETE'}),env);
 assert.equal((await read(share.link)).status,404);
 const other=(await (await create({})).json()).share;
 sql.prepare('UPDATE drive_shares SET expires_at=1 WHERE id=?').run(other.id);
 assert.equal((await read(other.link)).status,404);
 sql.close();
});
