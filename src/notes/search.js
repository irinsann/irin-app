const cjk=/[\p{Script=Han}\p{Script=Hiragana}\p{Script=Katakana}\p{Script=Hangul}]/u;
export function titleFor(note){const explicit=String(note.title||'').trim();if(explicit)return explicit;const first=String(note.content||'').split(/\r?\n/).find(x=>x.trim())||'';return first.replace(/^\s*#{1,6}\s*/,'').replace(/^[-*>]\s+/,'').trim().slice(0,100)||'无标题笔记';}
export function tokens(value){
  const words=[];let run='',kind='';
  function flush(){if(!run)return;if(kind==='cjk'){const chars=[...run];if(chars.length===1)words.push(chars[0]);else for(let i=0;i<chars.length-1;i++)words.push(chars[i]+chars[i+1]);}else words.push(run);run='';kind='';}
  for(const char of String(value||'').normalize('NFKC').toLowerCase()){
    const k=cjk.test(char)?'cjk':(/[\p{L}\p{N}]/u.test(char)?'word':'');
    if(!k){flush();continue;}if(kind&&kind!==k)flush();kind=k;run+=char;
  }
  flush();return words;
}
export function ftsQuery(value){const q=String(value||'').trim();const terms=[...new Set(tokens(q))].slice(0,24);if(!terms.length||terms.some(t=>[...t].length===1&&cjk.test(t)))return null;return terms.map(t=>'"'+t.replace(/"/g,'""')+'"').join(' AND ');}
export function excerpt(value,q,max=180){const raw=String(value||'').replace(/\s+/g,' ').trim();if(!raw)return '';const needles=[String(q||'').trim(),...tokens(q)].filter(Boolean);let at=-1;const low=raw.toLowerCase();for(const n of needles){at=low.indexOf(n.toLowerCase());if(at>=0)break;}const from=Math.max(0,at-45);return (from?'…':'')+raw.slice(from,from+max)+(raw.length>from+max?'…':'');}
export function editSize(a,b){if(a===b)return 0;let start=0,end=0;while(start<Math.min(a.length,b.length)&&a[start]===b[start])start++;while(end<Math.min(a.length,b.length)-start&&a[a.length-1-end]===b[b.length-1-end])end++;return Math.max(a.length,b.length)-start-end;}
