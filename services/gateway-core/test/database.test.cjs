const { test } = require('node:test');
const assert = require('node:assert/strict');
const { readFile } = require('node:fs/promises');
const { PGlite } = require('@electric-sql/pglite');
test('migration enforces ownership, consent revocation, audit and private documents', { timeout: 60000 }, async () => {
  const db = new PGlite();
  const patient = '11111111-1111-4111-8111-111111111111';
  const other = '22222222-2222-4222-8222-222222222222';
  try {
    await db.exec(`create role anon; create role authenticated;
      create schema auth; create table auth.users(id uuid primary key);
      create function auth.uid() returns uuid language sql stable as $$select nullif(current_setting('request.jwt.claim.sub',true),'')::uuid$$;
      grant usage on schema auth to authenticated; grant execute on function auth.uid() to authenticated;
      create schema storage;
      create table storage.buckets(id text primary key,name text,public boolean,file_size_limit bigint,allowed_mime_types text[]);
      create table storage.objects(id uuid default gen_random_uuid(),bucket_id text,name text);
      alter table storage.objects enable row level security;
      grant usage on schema storage to authenticated; grant all on storage.objects to authenticated;
      create function storage.foldername(text) returns text[] language sql as $$select string_to_array($1,'/')$$;
      insert into auth.users values('${patient}'),('${other}');`);
    await db.exec(await readFile('../../supabase/migrations/202612080001_healthcare.sql','utf8'));
    const asUser = async id => db.exec(`reset role; set role authenticated; select set_config('request.jwt.claim.sub','${id}',false)`);
    await asUser(patient);
    await db.exec(`insert into medication_reminders(owner_id,medicine_name,dose_text,scheduled_at,timezone)
      values('${patient}','user supplied medicine','user supplied dose',now(),'Asia/Kolkata')`);
    await assert.rejects(db.exec(`insert into profiles(owner_id) values('${other}')`));
    await db.exec(`insert into storage.objects(bucket_id,name) values('health-documents','${patient}/rx.pdf')`);
    await assert.rejects(db.exec(`insert into storage.objects(bucket_id,name) values('health-documents','${other}/rx.pdf')`));
    await asUser(other);
    assert.equal((await db.query('select * from medication_reminders')).rows.length,0);
    assert.equal((await db.query('select * from storage.objects')).rows.length,0);
    await assert.rejects(db.exec(`insert into caregivers(owner_id,caregiver_id,read_health) values('${patient}','${other}',true)`));
    await asUser(patient);
    await db.exec(`insert into caregivers(owner_id,caregiver_id,read_health) values('${patient}','${other}',true)`);
    await asUser(other);
    assert.equal((await db.query('select * from medication_reminders')).rows.length,1);
    assert.equal((await db.query(`update medication_reminders set dose_text='tampered' returning id`)).rows.length,0);
    await asUser(patient);
    await db.exec('update caregivers set revoked_at=now()');
    assert.ok((await db.query('select * from audit_history')).rows.length>=3);
    await assert.rejects(db.exec('delete from audit_history'));
    await asUser(other);
    assert.equal((await db.query('select * from medication_reminders')).rows.length,0);
    await db.exec('reset role');
    assert.equal((await db.query("select public from storage.buckets where id='health-documents'")).rows[0].public,false);
  } finally { await db.close(); }
});
