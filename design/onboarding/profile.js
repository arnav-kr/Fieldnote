const profileKey='fieldnote-profile-'+(review?'sample':'local');
let profile={name:'',goalIndex:0,notes:true,sourceAccess:{}};
try{Object.assign(profile,JSON.parse(localStorage.getItem(profileKey)||'{}'))}catch{}
function storeProfile(){try{localStorage.setItem(profileKey,JSON.stringify(profile))}catch{}}
let profilePage='you';
function openProfile(page){
 profilePage=page;
 navigate('you');
}
function profileRow(parent,label,value,action){
 const row=document.createElement('button');row.className='profile-row';
 const name=document.createElement('strong'),detail=document.createElement('span');
 name.textContent=label;detail.textContent=value;row.append(name,detail);
 row.onclick=action;parent.append(row);return row
}
function group(){const box=document.createElement('div');box.className='profile-group';main.append(box);return box}
function profileView(){
 const section=profilePage;
 const parent=section in settingsGroups||section==='preferences'||section==='connections'?'settings':'you';
 if(section!=='you'){header.firstElementChild.outerHTML='<button class="back">Back</button>';header.firstElementChild.onclick=()=>openProfile(parent)}
 const activeGoal=review?lenses[lensIndex].goal:s.goal===goals[3]?s.custom:s.goal;
 if(section in settingsGroups){settingsDetail(section);return}
 if(section==='you'){
   title('You');
   const who=group();who.classList.add('identity');const monogram=document.createElement('b');monogram.textContent=Array.from(profile.name||'You')[0].toUpperCase();who.append(monogram);
   profileRow(who,profile.name||'Your profile','Edit',()=>openProfile('identity'));
   const items=group();profileRow(items,'Your goal',activeGoal||'Choose a goal',()=>openProfile('goal'));
   profileRow(items,'Saved ideas',String(savedIdeas.size),()=>openProfile('saved'));
   profileRow(items,'Settings','›',()=>openProfile('settings'));return
 }
 if(section==='identity'){
   title('Your profile');insert('<label class="profile-field">What should Momo call you?<input maxlength="40" autocomplete="given-name" placeholder="Your name"></label>');
   const input=main.querySelector('input');input.value=profile.name;button('Save',()=>{profile.name=input.value.trim();storeProfile();openProfile('you')});return
 }
 if(section==='goal'){
   title('Your goal','Choose what you’d like Momo to look for.');
   const picks=group();lenses.forEach((lens,i)=>profileRow(picks,lens.goal,activeGoal===lens.goal?'Selected':'',()=>{lensIndex=i;profile.goalIndex=i;s.goal=goals[i];if(!review)save();storeProfile();openProfile('you')}));
   if(!review)profileRow(picks,'In my own words','›',()=>{profilePage='you';go('goal')});return
 }
 if(section==='saved'){
   title('Saved ideas');if(!savedIdeas.size){block('A place for ideas you want to try','Save a suggestion from Momo on Home to find it here.');return}
   for(const i of savedIdeas){const l=lenses[i];block(l.next,l.idea);profileRow(main.lastChild,'Remove from saved','',()=>{savedIdeas.delete(i);persistIdeas();openProfile('saved')})}return
 }
 if(section==='settings'){
   title('Settings');const items=group();profileRow(items,'Momo on Home',profile.notes?'Showing':'Hidden',()=>openProfile('preferences'));
   profileRow(items,'Connected sources','Manage',()=>openProfile('connections'));for(const [id,label] of Object.entries(settingsGroups))profileRow(items,label,'›',()=>openProfile(id));return
 }
 if(section==='preferences'){
   title('Momo on Home','Choose whether a personal finding appears below your dashboard.');
   const items=group();const toggle=profileRow(items,'Show Momo’s note',profile.notes?'On':'Off',()=>{profile.notes=!profile.notes;storeProfile();toggle.lastChild.textContent=profile.notes?'On':'Off';toggle.setAttribute('aria-checked',String(profile.notes))});
   toggle.setAttribute('role','switch');toggle.setAttribute('aria-checked',String(profile.notes));return
 }
 title('Connected sources',review?'Sample connections. Pausing a source keeps its existing history.':'Manage which sources can add new records.');
 const items=group();
 if(review){
   for(const label of ['Phone activity','Google My Activity','Location history','Health records']){
     const enabled=profile.sourceAccess[label]!==false;
     const row=profileRow(items,label,enabled?'Active':'Paused',()=>{const on=profile.sourceAccess[label]===false;profile.sourceAccess[label]=on;storeProfile();row.lastChild.textContent=on?'Active':'Paused';row.setAttribute('aria-checked',String(on))});
     row.setAttribute('role','switch');row.setAttribute('aria-checked',String(enabled))
   }
 }else{
   for(const [k,src] of Object.entries(sources)){
     const connected=s.access[k]==='connected';
     profileRow(items,src.name,connected?'Disconnect':'Connect',()=>{if(connected){delete s.access[k];if(k==='health')s.healthRecords=[];save();openProfile('connections')}else{s.source=k;go('reason')}})
   }
 }
}
function persistIdeas(){profile.saved=[...savedIdeas];storeProfile()}
for(const i of profile.saved||[])if(lenses[i])savedIdeas.add(i);
if(review&&lenses[profile.goalIndex])lensIndex=profile.goalIndex;
const settingsGroups={checkins:'Check-ins',answers:'How Momo answers',privacy:'Data and sharing'};
function choice(box,label,values,key,initial){
 const field=document.createElement('label');field.className='setting-choice';field.append(label);
 const input=document.createElement('select');values.forEach(v=>input.add(new Option(v,v)));input.value=profile[key]||initial;
 input.onchange=()=>{profile[key]=input.value;storeProfile()};field.append(input);box.append(field);return input
}
function settingsDetail(section){
 title(settingsGroups[section]);
 if(section==='checkins'){
   const box=group();
   const enabled=choice(box,'Quiet hours',['Off','On'],'quiet','Off');
   const times=document.createElement('div');box.append(times);
   for(const [k,label,v] of [['quietStart','From','22:00'],['quietEnd','Until','07:00']]){
     const field=document.createElement('label');field.className='setting-choice';field.append(label);
     const input=document.createElement('input');input.type='time';input.value=profile[k]||v;input.onchange=()=>{profile[k]=input.value;storeProfile()};field.append(input);times.append(field)
   }
   times.hidden=enabled.value==='Off';enabled.addEventListener('change',()=>times.hidden=enabled.value==='Off');
   const field=document.createElement('label');field.className='setting-choice';field.append('Long phone session (minutes)');const input=document.createElement('input');Object.assign(input,{type:'number',min:1,max:180,value:profile.sessionMinutes||25});input.onchange=()=>{if(input.reportValidity()&&input.value){profile.sessionMinutes=Number(input.value);storeProfile()}};field.append(input);box.append(field);return
 }
 if(section==='answers'){
   const option=choice(group(),'Answer using',['Timeline summary','Model on this phone','My server','AI provider'],'answerMode','Timeline summary');
   const text={'Timeline summary':'Use the timeline already saved on your phone.','Model on this phone':'Choose or download a compatible model in the Android app.','My server':'Connect your own model server in the Android app.','AI provider':'Choose a provider and enter its key in the Android app.'};
   const update=()=>main.querySelector('.mode-help').textContent=text[option.value];insert('<p class="mode-help"></p>');option.addEventListener('change',update);update();return
 }
 block('Access for other assistants','Android lets you choose which sources to share, how far back access goes, and whether to include precise location.');
 block('Erase saved history','The Android app asks for confirmation before erasing its journal.');
}
