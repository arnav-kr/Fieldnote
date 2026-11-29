const lenses = [
 {goal:goals[0], title:'Some evenings leave more room between pickups.', body:'After you arrived home, the first stretch without unlocking your phone lasted longer on evenings with Do Not Disturb on. That showed up in all three weeks.',sources:'Arrival times · Phone unlocks · Do Not Disturb',unit:'min',labels:['Quiet mode on','Quiet mode off'],group:r=>r[1],value:r=>r[2],next:'Try a quiet arrival',idea:'If you want a little time to yourself, try turning on Do Not Disturb when you get home.',tint:'#beb5fc'},
 {goal:goals[1], title:'Late trips home go with shorter nights.', body:'I lined up when you got home with sleep from your watch. On evenings you arrived at eight or later, your recorded sleep was shorter each week.',sources:'Arrival times · Watch sleep records',unit:'min',labels:['Home by 6','Home 8 or later'],group:r=>r[3]<20,value:r=>r[4], next:'Give late nights a softer landing',idea:'Try keeping the first half hour at home free on your next late evening.',tint:'#aac9e5'},
 {goal:goals[2], title:'You moved less on your longest travel days.', body:'Across three weeks, your step count was lower on weekdays when you spent over an hour travelling.',sources:'Travel time · Daily step counts',unit:'steps',labels:['Over 1 hr travelling','Up to 1 hr'],group:r=>r[5]>60,value:r=>r[6],next:'Make room on travel days',idea:'On your next long travel day, see whether a short walk fits before you leave.',tint:'#a5d8be'}
];
let lensIndex=0;
let selectedWeek=2;
let selectedMeasure=0;
const savedIdeas=new Set();
function homeView(){
 const lens=lenses[lensIndex];
 const selected=review?lens.goal:s.goal===goals[3]?s.custom:s.goal;
 title(profile.name?'Hi, '+profile.name.trim().split(/\s+/)[0]:'Overview');
 if(!review){
   if(selected){block('Your goal','');main.lastChild.querySelector('p').textContent=selected}
   block(ready().length?'Getting to know your routine':'Give Momo a place to start',ready().length?'As moments build up, I’ll look for connections that keep showing up across your weeks.':'Choose a source so I can start looking for connections that matter to you.');
   button(ready().length?'Review sources':'Choose a source',()=>go('sources'));return
 }
 insert('<label class="goal-picker"><span>Your goal</span><select aria-label="Your goal"></select></label>');
 const picker=main.lastChild.querySelector('select');
 lenses.forEach((l,i)=>picker.add(new Option(l.goal,String(i),false,i===lensIndex)));
 picker.onchange=()=>{lensIndex=Number(picker.value);profile.goalIndex=lensIndex;storeProfile();draw();main.querySelector('select').focus()};

 insert('<section class="overview"><div class="overview-head"><h2>Your week</h2><select aria-label="Dashboard week"><option>2–6 Nov</option><option>9–13 Nov</option><option selected>16–20 Nov</option></select></div><div class="metrics"></div></section>');
 const dashboard=main.lastChild;
 function renderMetrics(){
   const rows=observations.slice(selectedWeek*5,selectedWeek*5+5);
   const sleep=Math.round(rows.reduce((total,r)=>total+r[4],0)/rows.length);
   const metrics=[['Pickups',rows.reduce((sum,r)=>sum+r[7],0).toString(),'over five days'],['Sleep',Math.floor(sleep/60)+'h '+sleep%60+'m','nightly average'],['Steps',rows.reduce((total,r)=>total+r[6],0).toLocaleString('en-US'),'over five days']];
   dashboard.querySelector('.metrics').innerHTML=metrics.map(([name,value,scope])=>'<button><small>'+name+'</small><strong>'+value+'</strong><small>'+scope+'</small></button>').join('');
   dashboard.querySelectorAll(".metrics button").forEach((b,i)=>b.onclick=()=>metricDetail(i));
   historyView(dashboard,selectedWeek,lens);
 }
 dashboard.querySelector('select').selectedIndex=selectedWeek;
 dashboard.querySelector('select').onchange=e=>{selectedWeek=e.target.selectedIndex;renderMetrics()};renderMetrics();
 insert('<button class="replay-card"><small>19 November · Replay</small><strong>Your day in a nutshell →</strong><span>Places, phone activity and heart rate</span></button>');main.lastChild.onclick=()=>location.assign("replay.html");
 if(!profile.notes)return;
 const shell=document.createElement('template');shell.innerHTML=hero;
 const momo=shell.content.querySelector('svg');
 momo.setAttribute('viewBox','77 30 206 178');momo.querySelector('ellipse').remove();
 insert('<section class="momo-note" style="--note:'+lens.tint+'"><div class="note-top"><span>A note from Momo</span></div><h2>'+lens.title+'</h2><details><summary>Explore this finding</summary><p>'+lens.body+'</p><p>'+lens.sources+'</p><div class="comparisons"></div></details></section>');
 const card=main.lastChild;card.querySelector('.note-top').prepend(momo);
 for(let i=0;i<3;i++){
   const chunk=observations.slice(i*5,i*5+5);
   const line=document.createElement('div');line.className='week-comparison';
   const stats=[true,false].map((group,n)=>{const rows=chunk.filter(r=>lens.group(r)===group);const mean=Math.round(rows.reduce((sum,r)=>sum+lens.value(r),0)/rows.length);return lens.labels[n]+' · '+mean.toLocaleString('en-US')+' '+lens.unit});
   line.innerHTML='<strong>'+chunk[0][0]+'–'+chunk[4][0].split(' ')[1]+'</strong><span>'+stats.join('<br>')+'</span>';card.querySelector('.comparisons').append(line)
 }
 const context=[
   ['Nov 18 · Back home','Your phone stayed locked for 11 minutes after you got home. The next recorded activity was a recipe search.'],
   ['Nov 19 → Nov 20','You arrived home at 8 pm. My Activity shows a cooking video at 9:10 pm. Your watch recorded 6h 24m of sleep that night. That gives us a clearer picture of what kept your evening busy.'],
   ['Nov 19 · Travel and movement','Your location history recorded 82 minutes of travel. Your watch counted 4,820 steps across the whole day.']
 ][lensIndex];
 const moment=document.createElement('aside');moment.className='context-note';moment.innerHTML='<strong>'+context[0]+'</strong><p>'+context[1]+'</p>';card.querySelector('details').insertBefore(moment,card.querySelector('.comparisons'));
 card.querySelector('.comparisons').insertAdjacentHTML('beforeend','<small>Weekday averages · 2–20 November</small>');
 insert('<section class="next-idea"><small>Something to try</small><h2>'+lens.next+'</h2><p>'+lens.idea+'</p><button></button></section>');
 card.querySelector("details").append(main.lastChild);
 const save=card.querySelector('button');
 function update(){const on=savedIdeas.has(lensIndex);save.textContent=on?'Saved for later ✓':'Save this idea';save.setAttribute('aria-pressed',on)}
 save.onclick=()=>{savedIdeas.has(lensIndex)?savedIdeas.delete(lensIndex):savedIdeas.add(lensIndex);persistIdeas();update()};update();
}
function historyView(dashboard,weekIndex,lens){
 const old=dashboard.querySelector('.history');if(old)old.remove();
 const section=document.createElement('section');section.className='history';
 section.innerHTML='<h3>History</h3><label>Show <select aria-label="History measure"><option>Sleep</option><option>Phone pickups</option><option>Daily steps</option></select></label><div class="history-bars" role="group" aria-label="Daily values"></div><output aria-live="polite"></output>';
 dashboard.append(section);
 const rows=observations.slice(weekIndex*5,weekIndex*5+5);
 function plot(){
 const metric=section.querySelector('select').selectedIndex, col=[4,7,6][metric],peak=Math.max(...rows.map(r=>r[col]));
 const format=n=>metric===0?Math.floor(n/60)+'h '+n%60+'m':metric===1?n+' pickups':n.toLocaleString('en-US')+' steps';
 const bars=section.querySelector('.history-bars');bars.replaceChildren();
 rows.forEach((r,i)=>{const b=document.createElement('button');b.type='button';b.innerHTML='<i style="height:'+Math.round(r[col]/peak*52)+'px"></i><span>'+['Mon','Tue','Wed','Thu','Fri'][i]+'</span>';b.ariaLabel=r[0]+', '+format(r[col]);b.onclick=()=>{for(const el of bars.children)el.setAttribute('aria-pressed',String(el===b));const output=section.querySelector('output');output.textContent=r[0]+' · '+format(r[col]);const note=document.createElement('p');note.className='chart-note';const avatar=document.createElement('template');avatar.innerHTML=hero;const face=avatar.content.querySelector('svg');face.setAttribute('viewBox','78 32 200 172');face.setAttribute('aria-hidden','true');face.querySelector('ellipse')?.remove();const speaker=document.createElement('span');speaker.className='sr-only';speaker.textContent='Momo says: ';note.append(face,speaker);note.append([('You got home at '+(r[3]-12)+' pm that evening.'),('Do Not Disturb was '+(r[1]?'on':'off')+' when you arrived home.'),('Your location history recorded '+r[5]+' minutes of travel.')][metric]);output.append(note)};bars.append(b)});bars.lastChild.click()
 }
 section.querySelector('select').selectedIndex=selectedMeasure;section.querySelector('select').onchange=e=>{selectedMeasure=e.target.selectedIndex;plot()};plot()
}
