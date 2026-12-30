const $=x=>document.getElementById(x),token=location.hash.slice(1);let share=null,parent=null,path=[],offset=null,timer;
const node=(t,v,c)=>{const a=document.createElement(t);if(v!==undefined)a.textContent=v;if(c)a.className=c;return a;};
const btn=(t,fn,c)=>{const a=node('button',t,c);a.type='button';a.onclick=fn;return a;};
function msg(s){clearTimeout(timer);$('message').textContent=s;$('message').hidden=false;timer=setTimeout(()=>$('message').hidden=true,4500);}
async function api(p,body){const o={credentials:'same-origin',cache:'no-store'};if(body!==undefined){o.method='POST';o.headers={'content-type':'application/json'};o.body=JSON.stringify(body);}const r=await fetch('/api/share'+p,o),b=await r.json();if(!b.ok)throw Object.assign(new Error(b.error||'访问失败'),{password:b.password_required,status:r.status});return b;}
function format(n){if(n<1024)return n+' B';let v=n/1024,i=0,u=['KB','MB','GB','TB'];while(v>=1024&&i<3){v/=1024;i++;}return v.toFixed(v<10?2:1)+' '+u[i];}
function previewable(n){return /^image\/(png|jpeg|gif|webp|avif|heic|heif|bmp|x-icon)$/.test(n.mime)||/^(audio|video)\//.test(n.mime)||n.mime==='application/pdf'||/^text\/(plain|markdown|csv)$/.test(n.mime)||/\.(txt|md|csv)$/i.test(n.name);}
async function open(pw){try{const r=await api('/open',{token,password:pw});share=r.share;parent=share.root.id;path=[];$('status').hidden=true;$('share').hidden=false;$('root-title').textContent=share.root.name;$('details').textContent=(share.root.kind==='folder'?'共享文件夹':format(share.root.size))+' · '+(share.expires_at?'有效至 '+new Date(share.expires_at).toLocaleString('zh-CN'):'长期有效')+(share.max_downloads?' · 剩余授权下载 '+Math.max(0,share.max_downloads-share.downloads)+' 次':'');if(share.root.kind==='file'){render([share.root],false);$('path').textContent='分享文件';}else load();}
catch(e){$('status').querySelector('h1').textContent=e.password?'需要提取码':'无法打开分享';$('status-text').textContent=e.message;$('password-form').hidden=!e.password;if(e.password)$('password').focus();}}
function updatePath(){const x=$('path');x.replaceChildren(btn(share.root.name,()=>{parent=share.root.id;path=[];load()}));for(let i=0;i<path.length;i++){x.append(node('span','›'),btn(path[i].name,()=>{path=path.slice(0,i+1);parent=path[i].id;load()}));}}
async function load(more=false){try{const r=await api('/'+share.id+'/list?parent='+encodeURIComponent(parent)+(more&&offset!==null?'&offset='+offset:''));offset=r.next??null;updatePath();render(r.items,more);$('more').hidden=offset===null;}catch(e){msg(e.message);}}
async function action(n,preview=false,b){if(b)b.disabled=true;try{const r=await api('/'+share.id+'/ticket',{node_id:n.id,preview});if(preview){const root=$('preview-content');root.replaceChildren();$('preview-name').textContent=n.name;let el;if(n.mime.startsWith('image/')){el=node('img');el.src=r.url;el.alt=n.name;}else if(n.mime.startsWith('video/')){el=node('video');el.controls=true;el.src=r.url;}else if(n.mime.startsWith('audio/')){el=node('audio');el.controls=true;el.src=r.url;}else if(n.mime==='application/pdf'){el=node('iframe');el.src=r.url;el.title=n.name;}else{el=node('pre','正在读取…');if(n.size>2*1024**2)el.textContent='文件较大，请下载查看。';else fetch(r.url,{credentials:'same-origin'}).then(x=>{if(!x.ok)throw new Error();return x.text()}).then(t=>el.textContent=t).catch(()=>el.textContent='预览失败');}root.append(el);$('preview').showModal();if(el.tagName==='IMG'&&n.size<=64*1024*1024)showMotion(el,r.url);}else{const a=node('a');a.href=r.url;a.download=n.name;document.body.append(a);a.click();a.remove();}if(share.max_downloads){share.downloads++;$('details').textContent=$('details').textContent.replace(/剩余授权下载 \d+ 次/,'剩余授权下载 '+Math.max(0,share.max_downloads-share.downloads)+' 次');}}
 catch(e){msg(e.message)}finally{if(b)b.disabled=false;}}
function render(items,append){const root=$('list');if(!append)root.replaceChildren();if(!items.length&&!append){root.append(node('div','文件夹为空','empty'));return;}for(const n of items){const row=node('div',undefined,'file-row'),nm=node('div',undefined,'name'),text=node('div');text.append(node('strong',n.name),node('small',n.kind==='folder'?'文件夹':format(n.size)));nm.append(node('span',n.kind==='folder'?'▰':'▤'),text);const a=node('div',undefined,'actions');if(n.kind==='folder')a.append(btn('打开',()=>{path.push({id:n.id,name:n.name});parent=n.id;load()}));else{if(share.allow_preview&&previewable(n))a.append(btn('预览',e=>action(n,true,e.currentTarget)));a.append(btn('下载',e=>action(n,false,e.currentTarget),'primary'));}row.append(nm,a);root.append(row);}}
$('password-form').onsubmit=e=>{e.preventDefault();open($('password').value)};$('more').onclick=()=>load(true);$('close-preview').onclick=()=>$('preview').close();$('preview').onclose=()=>$('preview-content').replaceChildren();if(/^[a-f0-9]{64}$/.test(token))open('');else{$('status').querySelector('h1').textContent='需要有效的分享链接';$('status-text').textContent='请通过创建者提供的完整分享链接访问文件。';}

const readAscii=(bytes,i,n)=>String.fromCharCode(...bytes.subarray(i,i+n));
function motionRange(bytes) {
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  let attempts = 0;
  for (let i=bytes.indexOf(102, 8); i>=0 && i+12<=bytes.length; i=bytes.indexOf(102,i+1)) {
    if (bytes[i+1]!==116 || bytes[i+2]!==121 || bytes[i+3]!==112) continue;
    const start=i-4;
    if (view.getUint32(start)<16 || ++attempts>32) continue;
    let pos=start, moov=false, data=false;
    for(let n=0;n<256 && pos+8<=bytes.length;n++) {
      let size=view.getUint32(pos), header=8;
      const type=readAscii(bytes,pos+4,4);
      if(size===1 && pos+16<=bytes.length && !view.getUint32(pos+8)){
        header=16;size=view.getUint32(pos+12);
      } else if(size===0 && type==='mdat')size=bytes.length-pos;
      if(size<header || size>bytes.length-pos)break;
      if(type==='moov' && size>header)moov=true;
      if(type==='mdat' && size>header)data=true;
      pos+=size;
      if(moov && data)return {start,count:pos-start};
    }
  }
  return null;
}


async function showMotion(img,url){
 const controller=new AbortController(),dialog=$('preview');
 let blob;
 dialog.addEventListener('close',()=>{controller.abort();if(blob)URL.revokeObjectURL(blob)},{once:true});
 try{
  const res=await fetch(url,{signal:controller.signal});
  if(!res.ok)return;
  const bytes=new Uint8Array(await res.arrayBuffer()),clip=motionRange(bytes);
  if(!clip||!img.isConnected||!dialog.open)return;
  blob=URL.createObjectURL(new Blob([bytes.subarray(clip.start,clip.start+clip.count)],{type:'video/mp4'}));
  const play=node('button','◎ LIVE 播放'),video=node('video');
  video.controls=true;video.playsInline=true;video.src=blob;video.hidden=true;
  play.onclick=()=>{
   if(video.hidden){img.hidden=true;video.hidden=false;play.textContent='返回照片';video.play().catch(()=>msg('当前浏览器无法播放，请下载原件'))}
   else{video.pause();video.hidden=true;img.hidden=false;play.textContent='◎ LIVE 播放'}
  };
  img.before(play);img.after(video);
 }catch{}
}
