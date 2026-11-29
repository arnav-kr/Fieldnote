const tabs = {day:['Home','house-simple'],patterns:['Patterns','compass'],ask:['Ask','chat-circle'],you:['You','user']};
let review = location.hash === '#sample-week' || s.finished;
const week = [{"ws": "17:18", "we": "17:42", "ps": "17:24", "pe": "18:06"}, {"ws": "16:00", "we": "16:20", "ps": "18:02", "pe": "18:25"}, {"ws": "16:10", "we": "16:35", "ps": "17:40", "pe": "18:34"}, {"ws": "17:18", "we": "17:42", "ps": "17:20", "pe": "18:05"}, {"ws": "16:50", "we": "17:10", "ps": "18:01", "pe": "18:31"}, {"ws": "16:00", "we": "16:25", "ps": "17:30", "pe": "18:35"}, {"ws": "17:06", "we": "17:35", "ps": "17:15", "pe": "17:51"}];
let dayIndex = 6;
let origin = 'patterns';
let conversation = '';
function dayName(i) { return ['Monday','Tuesday','Wednesday','Thursday','Friday','Saturday','Sunday'][i] }
function minutes(time) { const [h,m]=time.split(':').map(Number); return h*60+m }
function overlap(row) { return Math.max(0,Math.min(minutes(row.we),minutes(row.pe))-Math.max(minutes(row.ws),minutes(row.ps))) }
function navigate(page) { if(location.hash==='#sample-week'){s.page=page;draw();window.scrollTo(0,0)}else go(page) }
function block(heading,body){insert('<section class="panel"><h2>'+heading+'</h2><p class="sub">'+body+'</p></section>')}
function feature(){
 insert('<button class="feature"><small>Movement × Phone activity</small><strong>When walks and phone breaks overlap</strong><span class="link">Explore the pattern →</span></button>');
 main.lastChild.onclick=()=>{origin=s.page;navigate('finding')};
}
function dayView(){
 title('Your day',review?dayName(dayIndex)+' · '+(16+dayIndex)+' November':'');
 if(!review){
   if(s.goal){block('Your focus','');main.lastChild.querySelector('p').textContent=s.goal===goals[3]?s.custom:s.goal}
   block(ready().length?'Listening for your first moment':'Where your timeline begins',ready().length?'Your connected sources will add moments here as they arrive.':'Choose a source and Momo can start putting moments together.');
   button(ready().length?'Review sources':'Choose a source',()=>go('sources'));return
 }
 insert('<div class="weekdays" role="group" aria-label="Choose a day"></div>');
 week.forEach((r,i)=>{const b=document.createElement('button');b.innerHTML='<small>'+dayName(i).slice(0,2)+'</small>'+(16+i);b.ariaLabel=dayName(i)+' '+(16+i)+' November';b.setAttribute('aria-pressed',i===dayIndex);b.onclick=()=>{dayIndex=i;draw();main.querySelectorAll(".weekdays button")[i].focus()};main.lastChild.append(b)});
 const r=week[dayIndex];
 insert('<section class="panel"><h2>Afternoon rhythm</h2>'+[['Walk',r.ws,r.we,'#88dcba'],['Phone',r.ps,r.pe,'#b6acff']].map(([label,start,end,color])=>'<div class="lane"><span>'+label+'</span><div class="track" aria-label="'+start+' to '+end+'"><i style="background:'+color+';left:'+((minutes(start)-960)/180*100)+'%;width:'+((minutes(end)-minutes(start))/180*100)+'%"></i></div></div>').join('')+'<div class="axis"><span>4 pm</span><span>7 pm</span></div></section>');
 feature();insert('<h2>Moments</h2><div class="panel"><div class="line"><time>'+r.ps+'–'+r.pe+'</time> Phone break</div><div class="line"><time>'+r.ws+'–'+r.we+'</time> Walk</div></div>');
}
function companion(){
 header.firstElementChild.outerHTML='<span class="brand">Fieldnote</span>';progress.textContent=review?'Sample history':'';
 const page=s.page;
 if(page==='day')homeView();
 if(page==='timeline')dayView();
 if(page==='patterns')patternList();
 if(page==='finding')patternDetail();
 if(page==='ask')chatView();
 if(page==='you')profileView();
 const dock=document.createElement('nav');dock.className='dock';dock.ariaLabel='Main navigation';
 for(const [key,[label,glyph]] of Object.entries(tabs)){const active=key===(page==='finding'?origin:page);const b=document.createElement('button');b.ariaLabel=label;b.title=label;if(active)b.setAttribute('aria-current','page');b.innerHTML='<img alt="" src="../system/icons/'+glyph+(active?'-fill':'')+'.svg">';b.onclick=()=>{profilePage="you";navigate(key)};dock.append(b)}
 actions.after(dock);main.querySelector('h1').focus({preventScroll:true})
}
