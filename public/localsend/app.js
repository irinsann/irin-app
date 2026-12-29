const el=id=>document.getElementById(id);
const limit=128*1024*1024;
const state=text=>el('state').textContent=text;
const delay=ms=>new Promise(resolve=>setTimeout(resolve,ms));
let current,urls=[];
const size=n=>n<1024?n+' B':(n/1048576).toFixed(2)+' MB';
async function signal(action,body){
  const res=await fetch('/localsend/pair',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({action,...body}),keepalive:action==='remove'});
  if(!res.ok)throw Error([404,409,410].includes(res.status)?'配对码已失效或已被使用':'配对服务不可用，请检查登录状态');
  return res.json();
}
function update(){
  el('send').disabled=!current?.ready||!!current.busy||!el('files').files.length;
}
function clearOffer(s){
  if(s.key){signal('remove',s.key).catch(()=>{});s.key=null;}
}
function stop(message){
  const s=current;current=null;
  if(s){clearTimeout(s.timeout);clearOffer(s);s.pc.close();}
  el('setup').hidden=false;
  el('accept').hidden=el('stop').hidden=el('progress').hidden=true;
  el('code').textContent='';
  state(message);update();
}
el('stop').onclick=()=>stop('已断开');
window.addEventListener('pagehide',()=>stop('连接已关闭'));
async function local(pc,desc){
  await pc.setLocalDescription(desc);
  for(let i=0;i<60&&pc.iceGatheringState!=='complete';i++)await delay(80);
  return pc.localDescription.sdp;
}
async function connect(code){
  let s;
  try{
    if(!window.RTCPeerConnection)return state('浏览器不支持 WebRTC，请使用新版 Chrome 或 Safari。');
    const pc=new RTCPeerConnection({iceServers:[]});
    s=current={pc};
    el('setup').hidden=true;el('stop').hidden=false;
    state('正在配对…');
    s.timeout=setTimeout(()=>{if(current===s)stop('连接超时，请检查同一网络下的设备隔离设置。')},125000);
    pc.onconnectionstatechange=()=>{if(current===s&&['failed','closed'].includes(pc.connectionState))stop('连接中断，请重新配对')};
    if(code){
      const {offer}=await signal('join',{code});
      pc.ondatachannel=e=>bind(s,e.channel);
      await pc.setRemoteDescription({type:'offer',sdp:offer});
      const sdp=await local(pc,await pc.createAnswer());
      if(current===s)await signal('answer',{code,sdp});
    }else{
      bind(s,pc.createDataChannel('irin-files'));
      const sdp=await local(pc,await pc.createOffer());
      if(current!==s)return;
      s.key=await signal('create',{sdp});
      if(current!==s)return clearOffer(s);
      el('code').textContent=s.key.code;state('等待另一台设备输入配对码');
      while(current===s&&s.key){
        await delay(1200);
        if(current!==s||!s.key)return;
        const {answer}=await signal('poll',s.key);
        if(answer){
          await pc.setRemoteDescription({type:'answer',sdp:answer});
          clearOffer(s);break;
        }
      }
    }
  }catch(e){if(current===s)stop(e.message);else if(!s)state(e.message)}
}
el('create').onclick=()=>connect();
el('join').onsubmit=e=>{e.preventDefault();connect(el('pin').value)};
function progress(n,total){
  const p=el('progress');p.hidden=false;p.max=total||1;p.value=total?n:1;
}
function done(s,text){
  s.busy=null;s.incoming=null;s.outgoing=null;
  el('progress').hidden=el('accept').hidden=true;
  state(text);update();
}
function send(s,type,extra={}){
  s.channel.send(JSON.stringify({type,...extra}));
}
async function transmit(s){
  let bytes=0;
  for(const file of s.outgoing){
    for(let i=0;i<file.size;i+=16384){
      while(s.channel.bufferedAmount>524288&&current===s)await delay(15);
      if(current!==s)return;
      const data=await file.slice(i,i+16384).arrayBuffer();
      s.channel.send(data);bytes+=data.byteLength;progress(bytes,s.total);
    }
    send(s,'end');
  }
}
function bind(s,ch){
  if(current!==s||s.channel)return ch.close();
  s.channel=ch;ch.binaryType='arraybuffer';
  ch.onclose=ch.onerror=()=>{if(current===s)stop('连接已关闭')};
  ch.onopen=()=>{
    if(current!==s)return;
    clearTimeout(s.timeout);s.ready=true;el('code').textContent='';
    state('已直连 · 两端都可以发送文件');update();
  };
  ch.onmessage=event=>{
    if(current!==s)return;
    try{
      const data=event.data;
      if(typeof data!=='string'){
        const r=s.incoming;
        if(s.busy!=='receive'||!data.byteLength||r.count+data.byteLength>r.files[0].size)throw Error();
        r.parts.push(data);r.count+=data.byteLength;r.bytes+=data.byteLength;
        progress(r.bytes,s.total);return;
      }
      if(data.length>65536)throw Error();
      const {type,files}=JSON.parse(data);
      if(type==='offer'){
        if(s.busy){send(s,'reject');return;}
        if(!Array.isArray(files)||!files.length||files.length>100||files.some(f=>!Number.isSafeInteger(f.size)||f.size<0||typeof f.name!=='string'||f.name.length>255))throw Error();
        s.total=files.reduce((n,f)=>n+f.size,0);
        if(s.total>limit)throw Error();
        s.incoming={files,count:0,bytes:0,parts:[]};s.busy='ask';
        state('请求发送 '+files.length+' 个文件，共 '+size(s.total)+' · '+files.map(f=>f.name).join('、'));
        el('accept').hidden=false;update();return;
      }
      if(type==='reject'&&s.busy==='wait')return done(s,'对方正忙，请重试');
      if(type==='accept'&&s.busy==='wait'){
        s.busy='send';state('正在发送…');
        transmit(s).catch(()=>{if(current===s)stop('发送中断')});return;
      }
      if(type==='end'&&s.busy==='receive'){
        const r=s.incoming,f=r.files.shift();
        if(f.size!==r.count)throw Error();
        const a=document.createElement('a');
        a.href=URL.createObjectURL(new Blob(r.parts,{type:'application/octet-stream'}));
        urls.push(a.href);a.download=f.name.replace(/[\\/\x00-\x1f]/g,'_')||'file';
        a.textContent='保存 '+a.download+' · '+size(f.size);
        el('items').append(a);r.parts=[];r.count=0;
        if(!r.files.length){send(s,'received');done(s,'已接收，请点击文件保存');}
        return;
      }
      if(type==='received'&&s.busy==='send')return done(s,'对方已收到文件');
      throw Error();
    }catch{stop('文件数据异常，传输已停止')}
  };
}
el('accept').onclick=()=>{
  const s=current;
  if(!s||s.busy!=='ask')return;
  if(urls.length&&!confirm('接收新文件会清空上一批下载链接。已保存需要的文件吗？'))return;
  urls.forEach(url=>URL.revokeObjectURL(url));urls=[];el('items').replaceChildren();
  el('accept').hidden=true;s.busy='receive';state('接收中…');send(s,'accept');
};
el('send').onclick=()=>{
  const s=current,files=Array.from(el('files').files);
  if(!s?.ready||s.busy||!files.length)return;
  s.total=files.reduce((n,f)=>n+f.size,0);
  if(s.total>limit||files.length>100)return state('每批最多 100 个文件、128 MB');
  s.outgoing=files;s.busy='wait';update();
  send(s,'offer',{files:files.map(({name,size})=>({name,size}))});state('等待对方接收…');
};
el('files').onchange=()=>{
  const files=Array.from(el('files').files);
  el('selection').textContent=files.length+' 个文件 · '+size(files.reduce((n,f)=>n+f.size,0));
  el('nativeState').textContent='';update();
};
el('share').onclick=async()=>{
  const files=Array.from(el('files').files);
  const out=el('nativeState');
  if(!files.length){out.textContent='请先选择文件';return;}
  try{
    if(!navigator.canShare?.({files}))throw Error();
    await navigator.share({files});out.textContent='请在系统分享面板选择 LocalSend 并确认接收设备。';
  }catch(e){out.textContent=e.name==='AbortError'?'已取消':'此浏览器无法分享这些文件，请使用下方的客户端接收链接。'}
};
el('native').onsubmit=e=>{
  e.preventDefault();
  try{
    const raw=el('address').value.trim();
    const u=new URL(/^https?:\/\//i.test(raw)?raw:'http://'+raw);
    if(u.username||u.password||!(/^(10\.|192\.168\.|172\.(1[6-9]|2\d|3[01])\.)\d[\d.]*$/.test(u.hostname)&&u.hostname.split('.').length===4))throw Error();
    el('warning').textContent='';
    window.open(u.href,'_blank','noopener,noreferrer');
  }catch{el('warning').textContent='请填写客户端显示的完整局域网 IPv4 地址和端口。'}
};
