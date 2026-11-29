import test from 'node:test';
import assert from 'node:assert/strict';
import { gateway, permits } from './server.mjs';

const config={origin:'https://fieldnote.example',issuer:'https://identity.example',owner:'owner',clientId:'assistant',phoneKey:'phone-test-key'};

test('introspection binds scope, client, owner, issuer, expiry and resource',()=>{
  const claims={active:true,iss:config.issuer,sub:config.owner,client_id:config.clientId,aud:config.origin+'/mcp',
    exp:Date.now()/1000+60,scope:'fieldnote.read'};
  assert.equal(permits(claims,config),true);
  for (const [key,value] of Object.entries({active:false,iss:'other',sub:'other',client_id:'other',aud:'other',exp:0,scope:'other'}))
    assert.equal(permits({...claims,[key]:value},config),false);
});

test('authorized remote request crosses phone connection; offline and revoked calls fail',async t=>{
  let authorized=true;
  const server=gateway(config,async token=>authorized && token==='assistant-key');
  await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
  t.after(()=>server.close());
  const url='http://127.0.0.1:'+server.address().port;
  const post=(path,token,data)=>fetch(url+path,{method:'POST',headers:{Authorization:'Bearer '+token,'Content-Type':'application/json'},
    body:JSON.stringify(data)});
  const request={jsonrpc:'2.0',id:5,method:'tools/list'};
  const response={jsonrpc:'2.0',id:5,result:{tools:[]}};
  assert.equal((await post('/mcp','no',request)).status,401);
  assert.equal((await post('/mcp','assistant-key',request)).status,503);
  assert.equal((await post('/phone/poll','no',{})).status,401);
  const phone=post('/phone/poll',config.phoneKey,{});
  let client;
  let envelope;
  for(let i=0;i<20;i++){
    client=post('/mcp','assistant-key',request);
    const delivered=await Promise.race([phone.then(()=>true),client.then(()=>false)]);
    if(delivered){envelope=await (await phone).json();break;}
  }
  assert.deepEqual(envelope.request,request);
  assert.equal((await post('/phone/reply',config.phoneKey,{ticket:envelope.ticket,status:200,body:response})).status,204);
  assert.deepEqual(await (await client).json(),response);
  authorized=false;
  assert.equal((await post('/mcp','assistant-key',request)).status,401);
});
