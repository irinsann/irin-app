// Treat dates as calendar dates, never as local-time timestamps.
const DAY=86400000;
export function todayDate(now=Date.now()){
  return new Date(now+8*3600000).toISOString().slice(0,10);
}
export function dayNumber(date){
  const [y,m,d]=date.split('-').map(Number);
  return Math.round(Date.UTC(y,m-1,d)/DAY);
}
function occurrence(year,month,day){
  const last=new Date(Date.UTC(year,month,0)).getUTCDate();
  return String(year).padStart(4,'0')+'-'+String(month).padStart(2,'0')+'-'+String(Math.min(day,last)).padStart(2,'0');
}
export function eventDays(event,today=todayDate()){
  let target=event.target_date;
  if(event.repeat==='yearly'&&target<today){
    const [,month,day]=target.split('-').map(Number);
    const year=Number(today.slice(0,4));
    target=occurrence(year,month,day);
    if(target<today)target=occurrence(year+1,month,day);
  }
  return {target,delta:dayNumber(target)-dayNumber(today)};
}
export function compareEvents(a,b,today=todayDate()){
  const x=eventDays(a,today).delta,y=eventDays(b,today).delta;
  return Number(b.pinned)-Number(a.pinned)||Number(x<0)-Number(y<0)||(x<0&&y<0?y-x:x-y)||b.created_at-a.created_at;
}
