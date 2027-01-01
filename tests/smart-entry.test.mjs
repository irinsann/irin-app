import test from 'node:test';
import assert from 'node:assert/strict';
import {planDraft,parseNaturalText} from '../src/ledger/ai.js';
const text='明天下午三点半开会，午饭花了二十五块五';
const items=[
 {source:'明天下午三点半开会',module:'calendar',action:'create',title:'开会',date:'2027-01-01',time:'15:30',id:33},
 {source:'午饭花了二十五块五',module:'ledger',action:'create',ledgerText:'午饭25.5元'}
];
const ask=run=>planDraft({AI:{run}},{module:'auto',text});
test('send full utterance unchanged and use model ordering and fields',async()=>{
 let calls=0;
 const r=await ask(async(model,params)=>{calls++;assert.equal(params.messages[1].content,text);return {response:{items}};});
 assert.equal(calls,1);
 assert.equal(r.items[0].draft.time,'15:30');
 assert.equal(r.items[0].draft.id,undefined);
 assert.equal(r.items[1].ledgerText,'午饭25.5元');
});
test('reject unsafe or malformed batches without partial local interpretation',async()=>{
 for(const bad of [{action:'delete'},{action:'update'},{module:'drive'},{date:'2027-02-29'},{time:'25:00'},{source:'另一段'}]){
  await assert.rejects(ask(async()=>({response:{items:[items[1],{...items[0],...bad}]}})));
 }
 await assert.rejects(ask(async()=>{throw Error('offline')}));
});
test('retry a model failure, never match by title to infer an update',async()=>{
 let calls=0;
 const r=await ask(async()=>++calls===1?'bad':JSON.stringify({items:[items[0]]}));
 assert.equal(calls,2);assert.equal(r.items[0].action,'create');
});
test('new ledger path follows model amount, legacy ambiguity check remains',async()=>{
 const args=[{AI:{run:async()=>({response:{amount:25.5,tx_type:'expense',title:'午饭'}})}},'午餐30元折后25.5元',{today:'2026-12-31'}];
 assert.equal((await parseNaturalText(...args,true)).draft.amount,25.5);
 assert.equal((await parseNaturalText(...args)).draft.amount,null);
});
test('image-only drafts accept extracted text but not embedded update instructions',async()=>{
 const image=Buffer.concat([Buffer.from([255,216,255]),Buffer.alloc(100),Buffer.from([255,217])]).toString('base64');
 const request={image,module:'auto',text:''};
 const run=async(model,{messages})=>{
  assert.equal(messages[1].content[1].image_url.url,'data:image/jpeg;base64,'+image);
  return {response:{items:[items[1]]}};
 };
 assert.equal((await planDraft({AI:{run}},request)).items[0].module,'ledger');
 await assert.rejects(planDraft({AI:{run}}, {...request,image:'not a photo'}));
 await assert.rejects(planDraft({AI:{run:async()=>({response:{items:[{...items[0],action:'update',original:'会议'}]}})}},request));
});

import {resolveRecord} from '../src/subscriptions/lib/store.js';
const source='充值了三个月腾讯视频会员，50，是季卡';
async function subscription(fields, action='create', phrase=source){
 const entry={module:'subscription',source:phrase,title:'腾讯视频会员',price:50,period:'quarter',action,...fields};
 const result=await planDraft({AI:{run:async()=>({response:{items:[entry]}})}},{module:'auto',text:phrase});
 return result.items[0].draft;
}
test('quarterly recharge corrects duplicated dates; persisted record agrees',async()=>{
 const draft=await subscription({start:'2026-12-31',date:'2026-12-31'});
 assert.equal(draft.start,'2026-12-31');assert.equal(draft.date,'2027-03-30');
 assert.equal(draft.price,50);assert.equal(draft.period,'quarter');assert.equal(draft.autoExpiry,true);
 const record=resolveRecord({},{start_date:draft.start,period:draft.period,price:draft.price},{isCreate:true});
 assert.equal(record.expiry_date,draft.date);
});
test('subscription calendar covers month end, leap year, weekly and daily cards',async()=>{
 for(const [start,period,expected] of [['2024-01-31','month','2024-02-29'],['2026-01-31','quarter','2026-04-30'],['2024-02-29','year','2025-02-28'],['2026-12-31','week','2027-01-06'],['2026-12-31','day','2026-12-31'],['2026-07-01','half_year','2026-12-31']]){
  assert.equal((await subscription({start,period})).date,expected);
 }
});
test('explicit expiry, lifetime and partial updates stay independent',async()=>{
 const manual=await subscription({start:'2026-12-31',date:'2027-03-31',expiryExplicit:true},'create','腾讯季卡12月31日开通，2027年3月31日到期');
 assert.equal(manual.date,'2027-03-31');assert.equal(manual.autoExpiry,undefined);
 assert.equal((await subscription({period:'lifetime',date:'2026-12-31'})).date,undefined);
 const edit=await subscription({original:'腾讯视频会员'},'update');
 assert.equal(edit.start,undefined);assert.equal(edit.date,undefined);
});
test('single-module parsing uses supplied Beijing date for a new quarter',async()=>{
 const r=await planDraft({AI:{run:async()=>({response:{title:'腾讯视频',period:'quarter',price:50,expiryExplicit:false}})}},{text:source,today:'2026-12-31',module:'subscription'});
 assert.equal(r.draft.date,'2027-03-30');
});

test('inventory draft is opt-in and strips untrusted storage fields',async()=>{
 const source='归物：昨天买的耳机399.90元放在书桌左抽屉';
 const item={module:'belongings',action:'create',source,title:'耳机',date:'2026-12-31',state:'使用中',price:399.90,category:'数码',note:'书桌左抽屉',id:'bad',deleted:true,image:'https://example.org'};
 const parse=(change={},options={inventory:true})=>planDraft({AI:{run:async()=>({response:{items:[{...item,...change}]}})}},{module:'auto',text:source,...options});
 assert.deepEqual((await parse()).items[0].draft,{title:'耳机',date:item.date,state:'使用中',price:399.9,category:'数码',note:'书桌左抽屉'});
 await assert.rejects(parse({},{}));
 for(const bad of [{price:-1},{price:0.123},{state:'报废'},{date:'2026-02-29'},{action:'update'},{action:'delete'}])await assert.rejects(parse(bad));
 await assert.rejects(parse({module:'ledger',ledgerText:'耳机399.9元'},{inventory:true,scope:'belongings'}));
});
test('mixed wish, item update and schedule remain separate',async()=>{
 const batch=[{module:'belongings',action:'create',source:'想买相机',title:'相机',state:'心愿'},{module:'belongings',action:'update',original:'耳机',source:'耳机改为闲置',state:'闲置'},items[0]];
 const r=await planDraft({AI:{run:async()=>({response:{items:batch}})}},{module:'auto',inventory:true,text:batch.map(x=>x.source).join('，')});
 assert.equal(r.items[0].draft.state,'心愿');assert.equal(r.items[1].draft.title,'耳机');assert.equal(r.items[2].draft.kind,'schedule');
});
test('ledger keeps the original classified span when a model omits its rewrite',async()=>{
 const source='午饭吃了25元';
 const r=await planDraft({AI:{run:async()=>({response:{items:[{source,module:'ledger',action:'create'}]}})}},{module:'auto',text:source,inventory:true});
 assert.equal(r.items[0].ledgerText,source);
});
