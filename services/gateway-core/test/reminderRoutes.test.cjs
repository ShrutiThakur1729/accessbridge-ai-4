const {test}=require('node:test');
const assert=require('node:assert/strict');
const express=require('express');
const {reminderRoutes}=require('../dist/reminderRoutes.js');
test('reminder HTTP workflow authenticates, previews, confirms exact details and retries safely',async()=>{
  process.env.SUPABASE_URL='https://fixture.supabase.co';process.env.SUPABASE_PUBLISHABLE_KEY='fixture';
  const owner='11111111-1111-4111-8111-111111111111',original=global.fetch;let writes=0,saved;
  global.fetch=async(url,options)=>{
    if(String(url).startsWith('http://127.0.0.1'))return original(url,options);
    if(String(url).endsWith('/auth/v1/user'))return new Response(JSON.stringify({id:owner}));
    if(options.method==='PATCH') {saved=JSON.parse(options.body);return new Response(JSON.stringify([{status:'cancelled'}]));}
    writes++;saved=JSON.parse(options.body);return new Response(JSON.stringify({id:saved.p_id,medicine_name:saved.p_medicine,dose_text:saved.p_dose}));
  };
  const app=express();app.use(express.json());app.use('/reminders',reminderRoutes);
  const server=app.listen(0,'127.0.0.1');await new Promise(resolve=>server.once('listening',resolve));
  const post=(path,body,auth=true)=>fetch(`http://127.0.0.1:${server.address().port}/reminders/${path}`,{method:'POST',headers:{'Content-Type':'application/json',...(auth?{Authorization:'Bearer fixture'}:{})},body:JSON.stringify(body)});
  try {
    const details={medicine_name:'Exact medicine',dose_text:'5 mg',scheduled_at:new Date(Date.now()+86400000).toISOString(),timezone:'Asia/Kolkata',recurrence:'daily'};
    assert.equal((await post('preview',details,false)).status,401);
    const preview=await (await post('preview',details)).json();assert.equal(writes,0);
    assert.equal((await post('confirm',{challenge_id:preview.challenge_id,confirmed:false})).status,400);
    const confirmed=await post('confirm',{challenge_id:preview.challenge_id,confirmed:true});assert.equal(confirmed.status,200);
    assert.equal(saved.p_dose,details.dose_text);assert.equal(saved.p_medicine,details.medicine_name);
    await post('confirm',{challenge_id:preview.challenge_id,confirmed:true});assert.equal(writes,1);
    assert.equal((await post(`${owner}/cancel`,{due_at:details.scheduled_at,confirmed:false})).status,400);
    assert.equal((await post(`${owner}/cancel`,{due_at:details.scheduled_at,confirmed:true})).status,200);
    assert.deepEqual(saved,{status:'cancelled'});
  } finally {global.fetch=original;server.closeAllConnections();await new Promise(resolve=>server.close(resolve));}
});
