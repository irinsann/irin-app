const {chromium}=require('playwright-core');
const fs=require('node:fs'),assert=require('node:assert/strict');
const {DatabaseSync}=require('node:sqlite');
(async()=>{
 const {pair}=await import('../src/api/pair.js');
 const db=new DatabaseSync(':memory:');
 db.exec(fs.readFileSync('migrations/0007_pair.sql','utf8'));
 const store={prepare:sql=>({bind:(...args)=>({first:()=>db.prepare(sql).get(...args),run:()=>({meta:db.prepare(sql).run(...args)})})})};
 const browser=await chromium.launch({executablePath:process.env.CHROME,headless:true});
 try{
 const ctx=await browser.newContext({viewport:{width:360,height:740}});
 const origin='https://app.irin.im';
 await ctx.route('**/*',async r=>{
  const req=r.request(),path=new URL(req.url()).pathname;
  if(path==='/localsend/pair'){
   const res=await pair(new Request(req.url(),{method:'POST',headers:req.headers(),body:req.postData()}),store,'test');
   return r.fulfill({status:res.status,body:await res.text()});
  }
  if(path==='/localsend')return r.fulfill({contentType:'text/html; charset=utf-8',path:'public/localsend/page.txt'});
  if(['/localsend/app.js','/ui.css','/shared.css'].includes(path))return r.fulfill({path:'public'+path});
  return r.abort();
 });
 const a=await ctx.newPage(),b=await ctx.newPage();
 for(const p of [a,b]){
  p.setDefaultTimeout(12000);
  p.on('pageerror',console.error);
  await p.goto(origin+'/localsend');
  assert(await p.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));
 }
 await a.click('#create');
 await a.waitForFunction(()=>document.querySelector('#code').textContent.length===8);
 await b.fill('#pin',await a.textContent('#code'));await b.click('#join button');
 for(const [sender,receiver] of [[a,b],[b,a]]){
  const buffer=Buffer.alloc(602117,77);
  await sender.setInputFiles('#files',[{name:'测试.bin',mimeType:'application/octet-stream',buffer},{name:'empty.txt',mimeType:'text/plain',buffer:Buffer.alloc(0)}]);
  await sender.click('#send');await receiver.click('#accept');
  await receiver.waitForSelector('#items a:nth-child(2)');
  const [download]=await Promise.all([receiver.waitForEvent('download'),receiver.click('#items a:first-child')]);
  assert.deepEqual(fs.readFileSync(await download.path()),buffer);
  await sender.waitForFunction(()=>document.querySelector('#state').textContent.includes('已收到'));
 }
 await a.fill('#address','https://example.com');await a.click('#native button');
 assert(await a.textContent('#warning'));
 await a.fill('#address','192.168.9.9:53317');
 await a.evaluate(()=>window.open=u=>window.testURL=u);
 await a.click('#native button');assert.equal(await a.evaluate(()=>window.testURL),'http://192.168.9.9:53317/');
 console.log('PASS pair, bidirectional files, empty files, LAN URL, width');
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
