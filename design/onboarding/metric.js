const params=new URLSearchParams(location.search);
const measures={
 sleep:{label:'Sleep',col:4,format:v=>Math.floor(v/60)+'h '+v%60+'m',other:'arrival',source:'Watch sleep records',color:'#aacbea'},
 steps:{label:'Steps',col:6,format:v=>v.toLocaleString()+' steps',other:'travel',source:'Daily step counts',color:'#a5d8be'},
 pickups:{label:'Phone pickups',col:7,format:v=>v+' pickups',other:'arrival',source:'Phone unlocks',color:'#beb5fc'},
 arrival:{label:'Arrival home',col:3,format:v=>(v-12)+' pm'},
 travel:{label:'Travel time',col:5,format:v=>v+' min'}
};
const key=['sleep','steps','pickups'].includes(params.get('measure'))?params.get('measure'):'sleep';
const metric=measures[key];
const week=Math.min(2,Math.max(0,parseInt(params.get('week'),10)||0));
const rows=observations.slice(week*5,week*5+5);
const main=document.querySelector('main');
main.style.setProperty('--ink',metric.color);
main.innerHTML='<header><a href="sample-week.html" aria-label="Back to Home">‹</a><span>Sample history</span></header><h1>'+metric.label+'</h1><p class="period">'+rows[0][0]+' – '+rows.at(-1)[0]+'</p><section class="weekcard"><small>Daily average</small><strong class="average"></strong><div class="bars" role="group" aria-label="Select a day"></div></section><section class="context"><h2>What else was happening?</h2><label>Compare with <select></select></label><div class="story" aria-live="polite"></div></section><small class="source-line"></small>';
if(document.referrer.includes('/onboarding/index.html'))main.querySelector('a').onclick=e=>{e.preventDefault();history.back()};
const q=s=>main.querySelector(s);
q('.average').textContent=metric.format(Math.round(rows.reduce((sum,r)=>sum+r[metric.col],0)/rows.length));
const pick=q('select');
Object.entries(measures).filter(([k])=>k!==key).forEach(([k,m])=>pick.add(new Option(m.label,k,false,k===metric.other)));
let day=4;
function render(){
 const other=measures[pick.value],r=rows[day],v=r[metric.col],c=r[other.col];
 const phrase=(k,val)=>({arrival:'you got home at '+measures.arrival.format(val),sleep:'your watch recorded '+measures.sleep.format(val)+' of sleep',steps:'you took '+measures.steps.format(val),travel:'you spent '+val+' minutes travelling',pickups:'you picked up your phone '+val+' times'})[k];
 q('.story').innerHTML='<small>'+r[0]+'</small><p>On this day, '+phrase(key,v)+' and '+phrase(pick.value,c)+'.</p>';
 [...q('.bars').children].forEach((b,i)=>b.setAttribute('aria-pressed',String(i===day)));
 q('.source-line').textContent='Sample records · '+metric.source;
}
rows.forEach((r,i)=>{const b=document.createElement('button');b.innerHTML='<i style="height:'+Math.round(76*r[metric.col]/Math.max(...rows.map(r=>r[metric.col])))+'px"></i>'+['Mon','Tue','Wed','Thu','Fri'][i]+'<b>'+r[0].split(' ')[1]+'</b>';b.ariaLabel=r[0]+', '+metric.format(r[metric.col]);b.onclick=()=>{day=i;render()};q('.bars').append(b)});
pick.onchange=render;render()
