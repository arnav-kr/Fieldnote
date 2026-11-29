const patternMeasures=[
 {col:2,name:'Time before first pickup',unit:'min',higher:true},
 {col:4,name:'Sleep that night',unit:'min',higher:true},
 {col:6,name:'Daily steps',unit:'steps',higher:true}
];
const conditions=[
 {test:r=>r[1],labels:['Quiet mode on','Quiet mode off'],subject:'evenings with quiet mode on',source:'Phone settings'},
 {test:r=>r[3]>=20,labels:['Home at 8 pm or later','Home before 8 pm'],subject:'late arrivals home',source:'Location history'},
 {test:r=>r[5]>60,labels:['Travel over an hour','Travel up to an hour'],subject:'long travel days',source:'Location history'}
];
const resultSources=['Phone unlocks and arrival times','Watch sleep records','Watch step counts'];
let chosenPattern=null;
function patternCandidates(goal){
 const m=patternMeasures[goal];
 const mean=rows=>rows.reduce((sum,r)=>sum+r[m.col],0)/rows.length;
 return conditions.map(c=>{
   const weeks=[0,1,2].map(i=>{
     const rows=observations.slice(i*5,i*5+5),a=rows.filter(c.test),b=rows.filter(r=>!c.test(r));
     return {rows,a,b,x:mean(a),y:mean(b)}
   });
   const delta=weeks.reduce((s,w)=>s+w.x-w.y,0)/weeks.length, direction=Math.sign(delta);
   const repeats=weeks.filter(w=>Number.isFinite(w.x-w.y)&&Math.sign(w.x-w.y)===direction).length;
   const size=Math.abs(delta)/mean(observations);
   const topic=[direction>0?'Longer phone-free stretches':'Earlier phone pickups',direction>0?'Longer sleep':'Shorter sleep',direction>0?'More steps':'Fewer steps'][goal];
   return {c,m,weeks,repeats,size,delta,title:topic+' on '+c.subject,goal}
 }).filter(p=>p.repeats>=2&&p.size>=0.08).sort((a,b)=>b.repeats-a.repeats||b.size-a.size)
}
function patternValue(p,v){const n=Math.round(v);return p.goal===1?Math.floor(n/60)+'h '+n%60+'m':n.toLocaleString()+' '+p.m.unit}
function patternList(){
 title('Patterns');
 if(!review){block('Patterns take time','Momo looks for connections that repeat across weeks in the sources you connect.');return}
 insert('<label class="goal-picker"><span>Your goal</span><select aria-label="Pattern goal"></select></label>');
 const pick=main.querySelector('select');lenses.forEach((l,i)=>pick.add(new Option(l.goal,i,false,i===lensIndex)));
 pick.onchange=()=>{lensIndex=Number(pick.value);profile.goalIndex=lensIndex;storeProfile();draw();main.querySelector('select').focus()};
 const results=patternCandidates(lensIndex);
 if(!results.length){block('Still looking','There isn’t a repeated connection for this goal yet.');return}
 results.forEach((p,i)=>{
   insert('<button class="pattern-tile"><small>'+p.repeats+' of 3 weeks</small><strong>'+p.title+'</strong><span>'+p.c.source+' + '+resultSources[p.goal]+'</span><b>See why ↗</b></button>');
   const tile=main.lastChild;tile.style.setProperty('--accent',i===0?lenses[lensIndex].tint:'#e3dfeb');tile.onclick=()=>{chosenPattern=p;origin='patterns';navigate('finding')}
 })
}
function patternDetail(){
 const p=chosenPattern||patternCandidates(lensIndex)[0];
 header.firstElementChild.outerHTML='<button class="back">Back</button>';header.firstElementChild.onclick=()=>{navigate('patterns');main.querySelector('.pattern-tile')?.focus()};
 title(p.title);const why=['This tells you when you tend to have uninterrupted time after getting home.','This gives you a way to compare the nights before tired days.','This shows which kinds of days leave less or more room to move.'][p.goal];
 block('Why it matters',why+' '+p.c.labels[0]+' and '+p.c.labels[1].toLowerCase()+' differed by about '+Math.round(Math.abs(p.delta)).toLocaleString()+' '+p.m.unit+' on average across the three weekly comparisons.');
 const badge=document.createElement('template');badge.innerHTML=hero;const momo=badge.content.querySelector('svg');momo.setAttribute('viewBox','78 32 200 172');momo.querySelector('ellipse')?.remove();momo.classList.add('pattern-momo');main.lastChild.querySelector('h2').prepend(momo);
 insert('<section class="pattern-weeks"><h2>What Momo compared</h2><p>'+p.c.source+' + '+resultSources[p.goal]+'</p><div class="week-tabs" role="group" aria-label="Evidence week"></div><div class="week-proof"></div></section>');
 const tabs=main.querySelector('.week-tabs'),proof=main.querySelector('.week-proof');
 function show(i){
 const w=p.weeks[i];[...tabs.children].forEach((b,n)=>b.setAttribute('aria-pressed',String(i===n)));
 proof.innerHTML='<small>'+p.m.name+' · daily average</small>'+[w.x,w.y].map((v,n)=>'<div class="proof-line"><span>'+p.c.labels[n]+'</span><strong>'+patternValue(p,v)+'</strong><i style="width:'+Math.round(100*v/Math.max(w.x,w.y))+'%"></i></div>').join('')+'<details><summary>See the five days</summary>'+w.rows.map(r=>'<div class="proof-record"><strong>'+r[0]+'</strong><span>'+p.c.labels[p.c.test(r)?0:1]+'</span><b>'+patternValue(p,r[p.m.col])+'</b></div>').join('')+'</details>'
 }
 p.weeks.forEach((w,i)=>{const b=document.createElement('button');b.textContent=w.rows[0][0]+'–'+w.rows[4][0].split(' ')[1];b.onclick=()=>show(i);tabs.append(b)});show(2);
 insert('<p class="sub">Based on 15 sample weekdays. Other parts of your routine may also play a role.</p>')
}
