function replay(){
 const host=document.querySelector('main');
 host.innerHTML='<header><a href="sample-week.html" aria-label="Back to Home">‹</a><span>19 November · Sample day</span></header><h1>Your day in a nutshell</h1><div class="scene"><svg viewBox="0 0 360 202" role="img" aria-label="Illustrated route connecting the places visited this day"><defs> <pattern id="grid" width="50" height="30" patternUnits="userSpaceOnUse"><path d="m0 15 25-15 25 15-25 15Z" fill="none" stroke="#32343b" stroke-width=".7"/></pattern> <g id="tree"><ellipse cy="2" rx="8" ry="3" fill="#161d20"/><path d="M0 0v-9" stroke="#a88d77" stroke-width="2"/><path d="M-7-8q-2-7 4-10 5-6 9 0 5 8 0 11-6 3-13-1Z" fill="#526f64"/></g> <path id="journey" d="M52 139 C69 149 81 154 96 146 L143 119 Q157 111 170 117 L185 124 Q197 131 208 125 L253 99 Q262 93 279 99"/></defs><rect width="360" height="202" fill="#202329"/><rect width="360" height="202" fill="url(#grid)"/><g class="routes"></g><g class="places"></g><g class="person"><ellipse rx="11" ry="3" fill="#15151b"/><g stroke-linecap="round" stroke-linejoin="round"><path class="legs" fill="none" stroke="#cdc5e0" stroke-width="4"/><path d="M-4-13q-2-8 1-13 3-4 7-1l3 12q-4 4-11 2Z" fill="#ac98e4"/><circle cx="1" cy="-30" r="5.7" fill="#ddb593"/><path d="M-5-31q-1-8 7-7 4 0 5 5l-6-1-3 4Z" fill="#534039"/><path d="m2-23 5 5 5-4" fill="none" stroke="#ddb593" stroke-width="3"/><rect class="handset" x="10" y="-27" width="5" height="8" rx="1.5" fill="#c7d8e9"/></g></g></svg><span class="scene-status" hidden>No location at this time</span><div class="device-strip"><svg viewBox="0 0 24 24" aria-hidden="true"><rect x="5" y="2" width="14" height="20" rx="4" fill="none" stroke="currentColor" stroke-width="1.7"/><path d="M10 18h4" stroke="currentColor" stroke-linecap="round"/></svg><div><small>On the phone</small><strong class="app"></strong></div><span class="activity"></span></div></div><div class="replay-info"><h2></h2><p></p></div><section class="vitals"><div><small><b class="heart" aria-hidden="true">♥</b> Heart rate</small><strong class="hr"></strong></div><div><small>Steps so far</small><strong class="steps"></strong></div></section><section class="transport"><div class="time"><output></output><button class="play" aria-label="Play replay"></button></div><div class="rail"><div class="marks"></div><input type="range" aria-label="Seek through day" min="480" max="1270" step="any" value="480"></div><div class="ends"><span>08:00</span><span>21:10</span></div><h2>Chapters</h2><div class="chapters"></div></section>';
 if(window.dayCaption)host.querySelector('header span').textContent=window.dayCaption;
 const get=q=>host.querySelector(q),range=get('input'),play=get('button'),chapters=get('.chapters');let timer=0;
 const clock=m=>String(Math.floor(m/60)).padStart(2,'0')+':'+String(Math.floor(m)%60).padStart(2,'0');
 const steps=stepSamples;
 const first=episodes[0][0],last=episodes.at(-1)[0];
 range.min=first;range.max=last;range.value=first;
 get('.ends').innerHTML='<span>'+clock(first)+'</span><span>'+clock(last)+'</span>';
 const svgNode=(tag,attributes)=>{const node=document.createElementNS('http://www.w3.org/2000/svg',tag);for(const [key,value] of Object.entries(attributes))node.setAttribute(key,value);return node};
 const segments=episodes.map((row,i)=>{
   const next=episodes[i+1]||row, x=row[8],y=row[9], dx=next[8]-x,dy=next[9]-y;
   const path=svgNode('path',{visibility:x==null||next[8]==null?'hidden':'visible',d:x==null||y==null||next[8]==null||next[9]==null?'M0 0':'M'+(x??0)+' '+(y??0)+' C'+(x+dx*.45)+' '+y+' '+(x+dx*.55)+' '+(y+dy)+' '+(x+dx)+' '+(y+dy),fill:'none',stroke:'#545761','stroke-width':5,'stroke-linecap':'round'});
   get('.routes').append(path);return path
 });
 const trail=svgNode('path',{fill:'none',stroke:'#c6b5f3','stroke-width':3,'stroke-linecap':'round'});get('.routes').append(trail);
 const places=new Set();
 episodes.forEach(row=>{
   if(row[8]==null||row[9]==null||row[1]===''||row[3]==='Walking'||places.has(row[1]))return;places.add(row[1]);
   const g=svgNode('g',{transform:'translate('+row[8]+' '+row[9]+')',class:'map-label'});
   g.append(svgNode('path',{d:'m-12 -7 11 -6 12 6v9l-12 7-11-7Z',fill:'#827897'}),svgNode('path',{d:'m-12 -7 11 -6 12 6-12 7Z',fill:'#beaecd'}));
   const label=svgNode('text',{x:0,y:24,'text-anchor':'middle'});label.textContent=row[1];g.append(label);get('.places').append(g)
 });
 const setPlay=on=>{play.innerHTML=on?'❚❚':'▶';play.setAttribute('aria-label',on?'Pause replay':'Play replay');host.classList.toggle('playing',on)};
 let lastChapter='';
 episodes.forEach((e,i)=>{
   const key=e[2]+'|'+e[1];if(key===lastChapter)return;lastChapter=key; // one chapter per stretch, not per reading
   const mark=document.createElement('i');mark.style.left=((e[0]-first)/Math.max(1,last-first)*100)+'%';get('.marks').append(mark);
   const b=document.createElement('button');b.dataset.index=i;const label=document.createElement('small');label.textContent=clock(e[0]);b.append(label,document.createTextNode(e[2]));b.onclick=()=>{range.value=e[0];frame()};chapters.append(b)
 });
 function stop(){clearInterval(timer);timer=0;setPlay(false)}
 function frame(){const m=Number(range.value),i=episodes.findLastIndex(e=>e[0]<=m),[start,place,chapter,pose,orientation,app,activity,hr,x,y]=episodes[i],next=episodes[i+1],walk=pose==='Walking',t=walk&&next?(m-start)/(next[0]-start):0,route=segments[i], length=route.getTotalLength();
 const progress=next && next[8]!=null && x!=null && (walk||pose==='Moving')?Math.min(1,(m-start)/(next[0]-start)):0;
 get('.scene-status').hidden=x!=null;
 get('.person').style.visibility=x==null?'hidden':'visible';
 const point=length?route.getPointAtLength(length*progress):{x:x??0,y:y??0};
 trail.setAttribute('visibility',route.getAttribute('visibility'));trail.setAttribute('d',route.getAttribute('d'));trail.style.strokeDasharray=length;trail.style.strokeDashoffset=length*(1-progress);
 const upright=walk||pose==='Moving'||pose==='Standing'||pose==='';
 const stride=walk?Math.sin(m*2.5)*5:0;
 get('.person').setAttribute('transform','translate('+point.x+' '+point.y+') scale('+(next && next[8]!=null && next[8]<x?-1:1)+' 1)');
 get('.legs').setAttribute('d',upright?'M-2 -13 Q-4 -6 '+(-2-stride)+' 0 M3 -13 Q5 -7 '+(4+stride)+' 0':'M-2 -13 L5 -10 L4 0 M3 -13 L10 -10 L9 -2');
 get('.handset').setAttribute('transform',orientation==='Landscape'?'rotate(70 12 -23)':'');
 get('.handset').style.visibility=(app==='Screen off'||app==='No phone reading'||app==='Phone idle'||app.startsWith('Phone down')||orientation==='Flat')?'hidden':'visible';get('.app').textContent=app;get('.activity').textContent=activity;get('.replay-info h2').textContent=[...new Set([chapter,place].filter(Boolean))].join(' · ');get('.replay-info p').textContent=[pose,orientation?'Phone '+orientation.toLowerCase():''].filter(Boolean).join(' · ');get('.hr').textContent=hr?hr+' bpm':'—';get('.steps').textContent=steps[i]==null?'—':steps[i].toLocaleString();get('.heart').style.animationPlayState=hr?'running':'paused';host.style.setProperty('--beat',(hr?60/hr:1)+'s');get('.rail').style.setProperty('--played',(m-first)/Math.max(1,last-first)*100+'%');get('output').textContent=clock(m);range.setAttribute('aria-valuetext',clock(m));const shown=[...chapters.children],active=shown.filter(b=>Number(b.dataset.index)<=i).pop();shown.forEach(b=>b.setAttribute('aria-pressed',String(b===active)))}
 const originalTitles=episodes.map(e=>e[2]);
 window.nameChapters=names=>{episodes.forEach((e,i)=>{e[2]=names[originalTitles[i]]||originalTitles[i]});[...chapters.children].forEach(b=>{b.lastChild.textContent=episodes[Number(b.dataset.index)][2]});frame()};
 range.oninput=frame;
 range.onpointerup=()=>{const nearest=episodes.reduce((a,b)=>Math.abs(a[0]-range.value)<Math.abs(b[0]-range.value)?a:b);if(Math.abs(nearest[0]-range.value)<=7){range.value=nearest[0];frame()}};
 if(document.referrer.includes('/onboarding/index.html'))get('header a').onclick=e=>{e.preventDefault();history.back()};
 play.onclick=()=>{if(timer){stop();return}if(range.value===range.max)range.value=range.min;frame();setPlay(true);timer=setInterval(()=>{const m=Number(range.value),i=episodes.findLastIndex(e=>e[0]<=m),pose=episodes[i]?.[3],next=episodes[i+1];const moving=(pose==='Walking'||pose==='Moving')&&next&&next[8]!=null;
  range.value=Math.min(Number(range.max),m+(moving?0.12:Math.max(1,last-first)/900));frame();if(range.value===range.max)stop()},20)};
 if(window.mapsLink){const a=document.createElement('a');a.className='maps';a.href='https://fieldnote.invalid/open-maps';a.textContent='Open this route in Google Maps';get('.scene').after(a)}window.addEventListener('pagehide',stop);if(location.hash==='#commute')range.value=530;stop();frame()
}

replay();