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
