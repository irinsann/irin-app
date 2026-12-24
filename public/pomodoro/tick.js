let interval=null;
self.onmessage=e=>{if(e.data==='start'){clearInterval(interval);interval=setInterval(()=>self.postMessage(Date.now()),500);self.postMessage(Date.now());}else if(e.data==='stop'){clearInterval(interval);interval=null;}};
