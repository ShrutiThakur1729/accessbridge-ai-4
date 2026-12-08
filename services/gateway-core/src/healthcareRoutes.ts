import { Router, raw } from 'express';
import { authenticate, userRequest, supabaseConfig } from './services/supabase.js';
import crypto from 'crypto';

export const healthcareRoutes = Router();
const tables = new Set(['profiles', 'caregivers', 'language_preferences', 'consent_records', 'medication_reminders',
  'prescriptions', 'appointments', 'healthcare_tasks', 'task_steps', 'safety_events', 'device_sessions', 'telemetry_events']);

healthcareRoutes.get('/:table', async (req, res) => {
  try {
    const user = await authenticate(req.headers.authorization);
    if (!tables.has(req.params.table)) { res.sendStatus(404); return; }
    res.json(await userRequest(user, `/rest/v1/${req.params.table}?owner_id=eq.${user.id}&limit=100&order=created_at.desc`));
  } catch { res.status(401).json({ error: 'AUTH_OR_DATA_UNAVAILABLE' }); }
});

healthcareRoutes.post('/:table', async (req, res) => {
  try {
    const user = await authenticate(req.headers.authorization);
    if (!tables.has(req.params.table) || !req.body || Array.isArray(req.body)) { res.sendStatus(400); return; }
    const { owner_id: ignoredOwner, id: ignoredId, created_at: ignoredCreated, ...fields } = req.body;
    res.status(201).json(await userRequest(user, `/rest/v1/${req.params.table}`, 'POST', { ...fields, owner_id: user.id }));
  } catch { res.status(400).json({ error: 'AUTH_OR_VALIDATION_FAILED' }); }
});

healthcareRoutes.post('/documents/sign', async (req, res) => {
  try {
    const user = await authenticate(req.headers.authorization);
    const path = req.body?.path;
    if (typeof path !== 'string' || !path.startsWith(`${user.id}/`) || path.includes('..') || !/^[a-zA-Z0-9/_ .-]+$/.test(path)) {
      res.sendStatus(400); return;
    }
    res.json(await userRequest(user, `/storage/v1/object/sign/health-documents/${path.split('/').map(encodeURIComponent).join('/')}`, 'POST', { expiresIn: 60 }));
  } catch { res.status(403).json({ error: 'DOCUMENT_NOT_AUTHORIZED' }); }
});

healthcareRoutes.patch('/:table/:id', async (req,res) => {
  try {
    const user = await authenticate(req.headers.authorization);
    if (!tables.has(req.params.table) || ['consent_records','safety_events','telemetry_events'].includes(req.params.table) ||
        !/^[a-f0-9-]{36}$/i.test(req.params.id) || !req.body || Array.isArray(req.body)) { res.sendStatus(400); return; }
    const {owner_id,id,created_at,...fields}=req.body;
    res.json(await userRequest(user,`/rest/v1/${req.params.table}?id=eq.${req.params.id}&owner_id=eq.${user.id}`,'PATCH',fields));
  } catch { res.status(400).json({error:'AUTH_OR_VALIDATION_FAILED'}); }
});

healthcareRoutes.put('/documents/upload', raw({type:['application/pdf','image/jpeg','image/png'],limit:'8mb'}), async(req,res)=>{
  try {
    const user=await authenticate(req.headers.authorization);
    if (!Buffer.isBuffer(req.body) || req.body.length===0) {res.sendStatus(400);return;}
    const contentType=req.headers['content-type']?.split(';')[0] || '';
    const extension: Record<string,string>={'application/pdf':'pdf','image/jpeg':'jpg','image/png':'png'};
    if (!extension[contentType]) {res.sendStatus(415);return;}
    const path=`${user.id}/${crypto.randomUUID()}.${extension[contentType]}`;
    const {url,key}=supabaseConfig();
    const response=await fetch(`${url}/storage/v1/object/health-documents/${path}`,{method:'POST',
      headers:{apikey:key,Authorization:`Bearer ${user.token}`,'Content-Type':contentType,'x-upsert':'false'},
      body:new Uint8Array(req.body),signal:AbortSignal.timeout(15000),redirect:'error'});
    if (!response.ok) {res.status(502).json({error:'UPLOAD_FAILED'});return;}
    res.status(201).json({path});
  } catch {res.status(403).json({error:'UPLOAD_NOT_AUTHORIZED'});}
});
