import assert from 'node:assert/strict';
import test from 'node:test';
import {readFileSync} from 'node:fs';
import {runInNewContext} from 'node:vm';
import {motionRange} from '../src/pics/worker.mjs';
function checks(motionRange,livePairs,assert){
  const box=(tag,body)=>[0,0,0,8+body.length,...Array.from(tag+body,x=>x.charCodeAt(0))];
  const jpeg=[255,216,255,224,0,4,0,0,255,217];
  const movie=[...box('ftyp','isom0000'),...box('mdat','payload'),...box('moov','metadata')];
  const embedded=new Uint8Array([...jpeg,...movie,83,69,70,84]);
  const range=motionRange(embedded);
  assert(range.start===jpeg.length && range.count===movie.length);
  assert(!motionRange(embedded.subarray(0,-10)));
  assert(!motionRange(new Uint8Array(jpeg)));
  const a={name:'IMG_100.HEIC'},v={name:'img_100.mov'};
  assert(livePairs([v,a]).get(a)===v);
  assert(livePairs([a,v,{name:'IMG_100.jpg'}]).size===0);
  assert(livePairs([a,{name:'other.mov'}]).size===0);
}
test('Motion Photo range and same-batch Live Photo pairing',()=>{
  const src=readFileSync('public/pics/app.js','utf8');
  const pair=runInNewContext(src.slice(src.indexOf('function livePairs'),src.indexOf('export function mount'))+';livePairs');
  checks(motionRange,pair,assert);
});
