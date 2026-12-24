// Functions used by the timer and independently testable.
export const DEFAULT_SETTINGS={focus_minutes:25,short_break_minutes:5,long_break_minutes:15,long_break_interval:4,daily_goal_count:8,auto_start_break:0,sound_enabled:1};
export const MODES={focus:'专注',short_break:'短休',long_break:'长休'};
export function localDate(now=new Date()){
  const d=now instanceof Date?now:new Date(now);
  return [d.getFullYear(),String(d.getMonth()+1).padStart(2,'0'),String(d.getDate()).padStart(2,'0')].join('-');
}
export function shiftDate(s,days){const d=new Date(s+'T00:00:00Z');d.setUTCDate(d.getUTCDate()+days);return d.toISOString().slice(0,10);}
export function planSeconds(settings,mode){return 60*(settings[mode==='focus'?'focus_minutes':mode==='short_break'?'short_break_minutes':'long_break_minutes']||DEFAULT_SETTINGS[mode==='focus'?'focus_minutes':mode==='short_break'?'short_break_minutes':'long_break_minutes']);}
export function remainingMs(timer,now=Date.now()){if(!timer)return 0;return Math.max(0,Math.min(timer.planned_seconds*1000,timer.runUntil==null?timer.remainingMs:timer.runUntil-now));}
export function actualSeconds(timer,now=Date.now()){return Math.max(0,timer.planned_seconds-Math.ceil(remainingMs(timer,now)/1000));}
export function pauseTimer(timer,now=Date.now()){return {...timer,remainingMs:remainingMs(timer,now),runUntil:null};}
export function resumeTimer(timer,now=Date.now()){return {...timer,runUntil:now+remainingMs(timer,now)};}
export function timeString(seconds){const s=Math.max(0,Math.ceil(seconds));return String(Math.floor(s/60)).padStart(2,'0')+':'+String(s%60).padStart(2,'0');}
export function durationString(seconds){const m=Math.floor(Math.max(0,Number(seconds)||0)/60);return m>=60?Math.floor(m/60)+' 小时'+(m%60?' '+m%60+' 分':''):m+' 分钟';}
export function nextMode(type,count,interval){return type==='focus'?(count%interval===0?'long_break':'short_break'):'focus';}
export function uuid7(now=Date.now()){
  const bytes=crypto.getRandomValues(new Uint8Array(16));
  let t=BigInt(now);for(let i=5;i>=0;i--){bytes[i]=Number(t&255n);t>>=8n;}
  bytes[6]=(bytes[6]&15)|112;bytes[8]=(bytes[8]&63)|128;
  const h=Array.from(bytes,b=>b.toString(16).padStart(2,'0')).join('');return h.slice(0,8)+'-'+h.slice(8,12)+'-'+h.slice(12,16)+'-'+h.slice(16,20)+'-'+h.slice(20);
}
