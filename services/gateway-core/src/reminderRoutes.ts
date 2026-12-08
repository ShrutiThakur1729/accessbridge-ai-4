import { Router } from 'express';
import { authenticate, AuthenticationError, userRequest } from './services/supabase.js';
import { ReminderConfirmations, ReminderError } from './services/reminders.js';

export const reminderRoutes=Router();
const confirmations=new ReminderConfirmations();
function failure(res:any,error:unknown) {
  const status=error instanceof AuthenticationError ? 401 : error instanceof ReminderError ? 400 : 503;
  res.status(status).json({error:error instanceof ReminderError ? error.message : status===401 ? 'SIGN_IN_REQUIRED' : 'REMINDERS_UNAVAILABLE'});
}
reminderRoutes.post('/preview',async(req,res)=>{
  try { const user=await authenticate(req.headers.authorization); res.json(confirmations.preview(user.id,req.body)); }
  catch(error) {failure(res,error);}
});
reminderRoutes.post('/confirm',async(req,res)=>{
  try {
    const user=await authenticate(req.headers.authorization);
    const result=await confirmations.confirm(user.id,req.body,(id,draft)=>userRequest(user,'/rest/v1/rpc/create_reviewed_reminder','POST',{
      p_id:id,p_medicine:draft.medicine_name,p_dose:draft.dose_text,p_at:draft.scheduled_at,p_timezone:draft.timezone,p_recurrence:draft.recurrence
    }));
    res.json(result);
  } catch(error) {failure(res,error);}
});
reminderRoutes.get('/',async(req,res)=>{
  try {
    const user=await authenticate(req.headers.authorization);
    const offset=Number(req.query.offset || 0);
    if(!Number.isInteger(offset)||offset<0||offset>10000)throw new ReminderError('INVALID_PAGE');
    res.json(await userRequest(user,`/rest/v1/medication_reminders?owner_id=eq.${user.id}&status=eq.scheduled&order=scheduled_at.asc,id.asc&limit=100&offset=${offset}`));
  } catch(error) {failure(res,error);}
});
reminderRoutes.post('/:id/doses',async(req,res)=>{
  try {
    const user=await authenticate(req.headers.authorization);
    if (!/^[a-f0-9-]{36}$/i.test(req.params.id) || !['taken','skipped'].includes(req.body?.status) ||
        typeof req.body?.due_at!=='string' || !Number.isFinite(Date.parse(req.body.due_at)) ||
        Object.keys(req.body).some(key=>!['status','due_at'].includes(key))) throw new ReminderError('INVALID_DOSE_RECORD');
    res.json(await userRequest(user,'/rest/v1/rpc/record_medication_dose','POST',{p_id:req.params.id,p_due:req.body.due_at,p_status:req.body.status}));
  } catch(error) {failure(res,error);}
});
reminderRoutes.post('/:id/cancel',async(req,res)=>{
  try {
    const user=await authenticate(req.headers.authorization);
    if(!/^[a-f0-9-]{36}$/i.test(req.params.id) || req.body?.confirmed!==true || typeof req.body?.due_at!=='string' ||
        !Number.isFinite(Date.parse(req.body.due_at)) || Object.keys(req.body).some(key=>!['confirmed','due_at'].includes(key)))
      throw new ReminderError('REVIEW_CANCELLATION_REQUIRED');
    const result=await userRequest(user,`/rest/v1/medication_reminders?id=eq.${req.params.id}&owner_id=eq.${user.id}&status=eq.scheduled&scheduled_at=eq.${encodeURIComponent(req.body.due_at)}`,'PATCH',{status:'cancelled'});
    if(!Array.isArray(result)||result.length!==1){res.status(409).json({error:'SCHEDULE_CHANGED_REFRESH_REQUIRED'});return;}
    res.json(result[0]);
  } catch(error){failure(res,error);}
});
