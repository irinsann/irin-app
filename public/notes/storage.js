const dbp=new Promise(resolve=>{try{const r=indexedDB.open('irin-notes-v1',1);r.onupgradeneeded=()=>r.result.createObjectStore('kv');r.onsuccess=()=>resolve(r.result);r.onerror=()=>resolve(null);r.onblocked=()=>resolve(null);}catch{resolve(null);}});
const prefix='irin-notes-v1:';
async function run(mode,fn,backup){const db=await dbp;if(!db){try{return backup();}catch{return undefined;}}return new Promise((resolve,reject)=>{const tx=db.transaction('kv',mode),req=fn(tx.objectStore('kv'));tx.oncomplete=()=>resolve(req.result);tx.onerror=()=>reject(tx.error);tx.onabort=()=>reject(tx.error);});}
export const get=k=>run('readonly',s=>s.get(k),()=>JSON.parse(localStorage.getItem(prefix+k)||'null'));
export const put=(k,v)=>run('readwrite',s=>s.put(v,k),()=>localStorage.setItem(prefix+k,JSON.stringify(v)));
export const del=k=>run('readwrite',s=>s.delete(k),()=>localStorage.removeItem(prefix+k));
export const keys=()=>run('readonly',s=>s.getAllKeys(),()=>Object.keys(localStorage).filter(k=>k.startsWith(prefix)).map(k=>k.slice(prefix.length)));
