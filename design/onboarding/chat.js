const messages=[];
function appendChat(text){
 const question=text.toLowerCase();
 let reply,points=[];
 if(!review)reply='I don’t have any timeline records to answer from yet. You can connect a source in You.';
 else if(/overlap|walk.*phone/.test(question)){
 const matches=week.filter(r=>overlap(r)>0);
 reply='Your walk and phone break overlapped on '+matches.length+' of the seven days. Thursday had the longest overlap at '+Math.max(...matches.map(overlap))+' minutes.';
 }else{
 const key=/sleep|tired|bed/.test(question)?4:/step|mov|walk/.test(question)?6:/phone|pickup|unlock/.test(question)?7:null;
 if(key===null)reply='In this preview I can compare sleep, steps, or phone pickups. Try “Which day did I sleep the longest?”';
 else{
 const low=/least|lowest|shortest|fewest/.test(question),rows=observations.slice(selectedWeek*5,selectedWeek*5+5);
 const value=r=>key===4?Math.floor(r[4]/60)+'h '+r[4]%60+'m':r[key].toLocaleString()+(key===6?' steps':' pickups');
 const extreme=rows.reduce((best,r)=>(low?r[key]<best[key]:r[key]>best[key])?r:best);
 reply='For '+rows[0][0]+'–'+rows[4][0].split(' ')[1]+', your '+(low?'lowest':'highest')+' '+({4:'sleep duration',6:'step count',7:'pickup count'}[key])+' was '+value(extreme)+' on '+extreme[0]+'.';
 points=rows.map(r=>({label:r[0],value:value(r),height:r[key]/Math.max(...rows.map(x=>x[key])),active:r===extreme}));
 }}
 messages.push({text,reply,points})
}
function chatView(){
 title('Ask Momo');
 insert('<div class="chat-log" role="log" aria-label="Conversation"></div>');
 const log=main.lastChild;
 function message(text,side){
 const el=document.createElement('div');el.className='bubble '+side;
 if(side==='momo'){const shell=document.createElement('template');shell.innerHTML=hero;const avatar=shell.content.querySelector('svg');avatar.setAttribute('viewBox','78 32 200 172');avatar.querySelector('ellipse')?.remove();avatar.classList.add('chat-avatar');el.append(avatar);const label=document.createElement('small');label.textContent='Momo';el.append(label)}
 el.append(document.createTextNode(text));log.append(el);return el
 }
 function pair(m){const user=message(m.text,'mine');if(m.file)showFile(user,m.file);const el=message(m.reply,'momo');
 if(m.points.length){const bars=document.createElement('div');bars.className='chat-chart';m.points.forEach(p=>{const col=document.createElement('span');col.title=p.label+' · '+p.value;col.ariaLabel=col.title;col.innerHTML='<i style="height:'+Math.round(36*p.height)+'px;background:'+(p.active?'#c5b8ef':'#747080')+'"></i>'+p.label.split(' ')[1];bars.append(col)});el.append(bars)}}
 if(!messages.length)message(review?'What would you like to know about your week?':'What would you like to explore?','momo');messages.forEach(pair);
 const suggestions=review?['When did I sleep the longest?','Which day had the fewest pickups?','When did I move the most?']:[];
 insert('<div class="chat-bottom"><div class="prompts" aria-label="Suggested questions"></div><div class="pending"></div><form class="composer"><input type="file" hidden><button type="button" class="attach" aria-label="Attach a file or image"><svg viewBox="0 0 24 24" width="22" height="22" aria-hidden="true"><path d="m9 13 6-6a2.4 2.4 0 0 1 3.4 3.4l-8 8a4.4 4.4 0 0 1-6.2-6.2l9-9" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"/></svg></button><textarea rows="1" aria-label="Message Momo" placeholder="Message Momo"></textarea><button type="submit" aria-label="Send message" disabled>↑</button></form></div>');
 const bottom=main.lastChild,form=bottom.querySelector('form'),input=form.querySelector('textarea'),send=form.querySelector('[type=submit]'),picker=form.querySelector('[type=file]'),pending=bottom.querySelector('.pending');
 let file;
 function showFile(parent,f){const item=document.createElement('div');item.className='file-item';if(f.url){const img=new Image();img.src=f.url;img.alt='Attached image';item.append(img)}item.append(document.createTextNode(f.name));parent.append(item)}
 function update(){send.disabled=!input.value.trim()&&!file}
 for(const prompt of suggestions){const b=document.createElement('button');b.textContent=prompt;b.onclick=()=>{input.value=prompt;form.requestSubmit()};bottom.querySelector('.prompts').append(b)}
 form.querySelector('.attach').onclick=()=>picker.click();
 picker.onchange=()=>{const f=picker.files[0];if(!f)return;if(file?.url)URL.revokeObjectURL(file.url);file={name:f.name,url:f.type.startsWith('image/')?URL.createObjectURL(f):null};pending.replaceChildren();showFile(pending,file);const remove=document.createElement('button');remove.textContent='Remove';remove.onclick=()=>{if(file.url)URL.revokeObjectURL(file.url);file=null;picker.value='';pending.replaceChildren();update()};pending.append(remove);update()};
 input.oninput=update;form.onsubmit=e=>{e.preventDefault();if(!input.value.trim()&&!file)return;appendChat(input.value.trim());const m=messages.at(-1);if(file){m.file=file;m.reply='Attachment added to this preview. File analysis needs a connected model.';m.points=[]}pair(m);file=null;pending.replaceChildren();picker.value='';input.value='';update();log.scrollTop=log.scrollHeight};
 input.onkeydown=e=>{if(e.key==='Enter'&&!e.shiftKey&&!e.isComposing){e.preventDefault();form.requestSubmit()}};
 requestAnimationFrame(()=>log.scrollTop=log.scrollHeight)
}
