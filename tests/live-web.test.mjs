import {readFileSync} from 'node:fs';
import {test} from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
const shared=readFileSync('public/shared.js','utf8');
test('pair a photo and movie only with consent, preserving bytes and still name',async()=>{
 const handlers={};
 class Input{type='file';accept='image/*';multiple=false;dataset={};}
 class Transfer{files=[];items={add:f=>this.files.push(f)};}
 const window={},document={body:{dataset:{module:'ledger'}},addEventListener:(name,fn)=>{(handlers[name]??=[]).push(fn)}};
 let consent=true;
 vm.runInNewContext(shared.slice(shared.indexOf('// Keep both parts')),{
  document,window,MutationObserver:class{observe(){}},HTMLInputElement:Input,File,DataTransfer:Transfer,confirm:()=>consent
 });
 const input=new Input(),event={target:input,stopImmediatePropagation(){this.stopped=true}};
 handlers.click[0](event);
 assert.equal(input.multiple,true);
 const jpeg=new File(['photo'],'IMG_23.JPG',{type:'image/jpeg'});
 const mov=new File(['video'],'img_23.mov',{type:'video/quicktime'});
 input.files=[mov,jpeg];handlers.change[0](event);
 assert.equal(input.files.length,1);assert.equal(input.files[0].name,jpeg.name);
 assert.equal(await input.files[0].text(),'photovideo');
 consent=false;input.files=[jpeg,mov];handlers.change[0](event);assert.ok(event.stopped);
});
test('embedded video scanning uses the same validated ranges on both web viewers',()=>{
 const box=(tag,n)=>{const b=Buffer.alloc(n);b.writeUInt32BE(n);b.write(tag,4);return b};
 const photo=Buffer.alloc(64),clip=Buffer.concat([box('ftyp',24),box('moov',28),box('mdat',128)]);
 for(const path of ['public/shared.js','public/drive/share.js']){
  const s=readFileSync(path,'utf8');
  const fn=vm.runInNewContext(s.slice(s.indexOf('const readAscii='),s.indexOf('\n}',s.indexOf('function motionRange'))+2)+';motionRange');
  const range=fn(Buffer.concat([photo,clip]));
  assert.equal(range.start,64);assert.equal(range.count,clip.length);
  assert.equal(fn(Buffer.concat([photo,clip.subarray(0,-1)])),null);
 }
});
