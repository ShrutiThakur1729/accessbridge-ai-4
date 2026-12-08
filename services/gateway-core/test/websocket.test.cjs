const { test } = require('node:test');
const assert = require('node:assert/strict');
const http = require('node:http');
const { WebSocketServer, WebSocket } = require('ws');
const { once } = require('node:events');
const { setupWebSocketServer } = require('../dist/websockets/wsHandler.js');
test('WebSocket authenticates identity, echoes trusted screen context and rejects replayed feedback', {timeout:15000}, async()=>{
  process.env.SUPABASE_URL='https://fixture.supabase.co';process.env.SUPABASE_PUBLISHABLE_KEY='fixture';
  const id='11111111-1111-4111-8111-111111111111';
  const old=global.fetch; let planned=0; const writes=[];
  global.fetch=async(url,options)=>{
    if(String(url).endsWith('/auth/v1/user')) return new Response(JSON.stringify({id}));
    if(String(url).includes('/rest/v1/')) { writes.push({url:String(url),method:options.method,body:JSON.parse(options.body)}); return new Response('[]'); }
    const body=JSON.parse(options.body); assert.equal(body.user_id,id);planned++;
    const healthcare_task={id:body.task_id,owner_id:id,status:'draft',steps:[],parameters:{}};
    if(planned>1)return new Response(JSON.stringify({is_completed:true,steps:[],healthcare_task}));
    return new Response(JSON.stringify({is_completed:false,steps:[{action:'CLICK',target_text:'Search'}],healthcare_task}));
  };
  const server=http.createServer();const wss=new WebSocketServer({server});setupWebSocketServer(wss);
  await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
  const ws=new WebSocket(`ws://127.0.0.1:${server.address().port}`,{headers:{Authorization:'Bearer fixture'}});
  const queue=[];let wake;
  ws.on('message',raw=>{const data=JSON.parse(raw);if(data.type==='SPEECH_CAPABILITIES')return;queue.push(data);wake?.();});
  const next=async()=>{if(!queue.length)await new Promise(resolve=>wake=resolve);wake=null;return queue.shift();};
  try {
    await once(ws,'open');
    ws.send(JSON.stringify({type:'USER_INTENT',user_id:'forged',task_id:'task',transcript:'search',screen_token:'screen1',current_package_name:'app'}));
    const directive=await next();assert.equal(directive.screen_token,'screen1');assert.equal(directive.expected_package,'app');
    assert.ok(directive.directive_id);
    ws.send(JSON.stringify({type:'USER_INTENT_FEEDBACK',task_id:'task',executed_directive_id:'forged',action_status:'SUCCESS'}));
    const rejected=await next();assert.equal(rejected.execution_state,'ERROR');assert.equal(planned,1);
    assert.equal(rejected.is_completed,false);
    ws.send(JSON.stringify({type:'USER_INTENT_FEEDBACK',task_id:'task',executed_directive_id:directive.directive_id,action_status:'SUCCESS'}));
    const completed=await next();assert.equal(completed.is_completed,true);assert.equal(planned,2);
    const completionIndex=writes.findIndex(w=>w.method==='PATCH'&&w.body.status==='completed');
    assert.ok(completionIndex>0);
    assert.match(writes[completionIndex-1].url,/task_steps/);
    assert.equal(writes[completionIndex-1].body[0].status,'verified');
    ws.send(JSON.stringify({type:'USER_INTENT',task_id:'fresh',transcript:'search'}));
    const premature=await next();assert.equal(premature.is_completed,false);assert.match(premature.speech_response,/could not verify/);
  } finally { ws.terminate(); for(const c of wss.clients)c.terminate();await new Promise(resolve=>wss.close(resolve));await new Promise(resolve=>server.close(resolve));global.fetch=old; }
});
