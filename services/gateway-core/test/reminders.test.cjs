const {test}=require('node:test');
const assert=require('node:assert/strict');
const {ReminderConfirmations,validateReminder}=require('../dist/services/reminders.js');
const now=Date.parse('2026-12-08T10:00:00Z');
const details=()=>({medicine_name:'User medicine',dose_text:'2.5 mg',scheduled_at:'2026-12-09T08:30:00+05:30',timezone:'Asia/Kolkata',recurrence:'daily'});
test('review preserves medicine and dose; validates future time, timezone and recurrence',()=>{
  const value=validateReminder(details(),now);
  assert.equal(value.dose_text,'2.5 mg');assert.equal(value.scheduled_at,'2026-12-09T03:00:00.000Z');
  for(const patch of [{dose_text:''},{scheduled_at:'2027-02-31T10:00:00Z'},{scheduled_at:'2026-12-07T10:00:00Z'},{timezone:'bad'},{recurrence:'hourly'},{owner_id:'forged'}])
    assert.throws(()=>validateReminder({...details(),...patch},now));
});
test('confirmation binds owner/details, expires and shares one write across retries',async()=>{
  let clock=now, writes=0;
  const reviews=new ReminderConfirmations(()=>clock);
  const review=reviews.preview('patient',details());
  const input={challenge_id:review.challenge_id,confirmed:true};
  const save=async(id,draft)=>{writes++;await new Promise(r=>setTimeout(r,5));return {id,...draft};};
  await assert.rejects(reviews.confirm('other',input,save));
  await assert.rejects(reviews.confirm('patient',{...input,confirmed:false},save));
  await assert.rejects(reviews.confirm('patient',{...input,dose_text:'100 mg'},save));
  review.details.dose_text='tampered';
  const [a,b]=await Promise.all([reviews.confirm('patient',input,save),reviews.confirm('patient',input,save)]);
  assert.deepEqual(a,b);assert.equal(a.dose_text,'2.5 mg');assert.equal(writes,1);
  assert.deepEqual(await reviews.confirm('patient',input,save),a);assert.equal(writes,1);
  clock+=300001;await assert.rejects(reviews.confirm('patient',input,save));
});
test('temporary save failure can retry the same id without changed details',async()=>{
  const reviews=new ReminderConfirmations(()=>now), review=reviews.preview('patient',details());let id;
  const input={challenge_id:review.challenge_id,confirmed:true};
  await assert.rejects(reviews.confirm('patient',input,async value=>{id=value;throw new Error('network');}));
  await reviews.confirm('patient',input,async value=>{assert.equal(value,id);return {id:value};});
});
