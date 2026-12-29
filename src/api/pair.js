// One short-lived, single-use offer per signed-in identity. No file data.
const reply=(body,status=200)=>Response.json(body,{status,headers:{'Cache-Control':'private, no-store'}});
export async function pair(request,db,owner){
  if(!owner || request.method!=='POST' || request.headers.get('Origin')!==new URL(request.url).origin ||
    request.headers.get('Content-Type')!=='application/json')return reply({},403);
  if(Number(request.headers.get('content-length')||0)>32768)return reply({},413);
  const {action,code,secret,sdp}=await request.json().catch(()=>null)||{};
  const now=Date.now();
  if(['create','answer'].includes(action) && (typeof sdp!=='string'||sdp.length>24000||
    !sdp.startsWith('v=0')||!sdp.includes('m=application ')||/^m=(audio|video)/m.test(sdp)))return reply({},400);
  const q=(sql,...params)=>db.prepare(sql).bind(...params);
  if(action==='create'){
    const id=String(crypto.getRandomValues(new Uint32Array(1))[0]%100000000).padStart(8,'0');
    const key=crypto.randomUUID();
    await q('INSERT OR REPLACE INTO irin_pair(owner,code,secret,offer,expires) VALUES(?,?,?,?,?)',owner,id,key,sdp,now+120000).run();
    return reply({code:id,secret:key});
  }
  if(typeof code!=='string'||!/^\d{8}$/.test(code))return reply({},400);
  const filter=' WHERE owner=? AND code=? AND expires>?';
  const args=[owner,code,now];
  if(action==='join'){
    const row=await q('SELECT offer FROM irin_pair'+filter+' AND answer IS NULL',...args).first();
    return row?reply(row):reply({},404);
  }
  if(action==='answer'){
    const r=await q('UPDATE irin_pair SET answer=?'+filter+' AND answer IS NULL',sdp,...args).run();
    return reply({},r.meta.changes?200:409);
  }
  if(typeof secret!=='string')return reply({},403);
  if(action==='poll'){
    const row=await q('SELECT answer FROM irin_pair'+filter+' AND secret=?',...args,secret).first();
    return row?reply(row):reply({},410);
  }
  if(action==='remove'){
    await q('DELETE FROM irin_pair WHERE owner=? AND code=? AND secret=?',owner,code,secret).run();
    return reply({});
  }
  return reply({},400);
}
