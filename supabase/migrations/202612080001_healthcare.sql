begin;
create table public.profiles (
 id uuid primary key default gen_random_uuid(), owner_id uuid not null unique references auth.users(id) on delete cascade,
 display_name text not null default '', created_at timestamptz not null default now()
);
create table public.caregivers (
 id uuid primary key default gen_random_uuid(), owner_id uuid not null references auth.users(id) on delete cascade,
 caregiver_id uuid not null references auth.users(id) on delete cascade,
 read_health boolean not null default false, revoked_at timestamptz,
 created_at timestamptz not null default now(), unique(owner_id,caregiver_id), check(owner_id <> caregiver_id)
);
create table public.language_preferences (
 id uuid primary key default gen_random_uuid(), owner_id uuid not null unique references auth.users(id) on delete cascade,
 spoken_language text not null default 'en' check(spoken_language in ('en','hi','mr')),
 response_language text not null default 'en' check(response_language in ('en','hi','mr')), created_at timestamptz not null default now()
);
create table public.consent_records (
 id uuid primary key default gen_random_uuid(), owner_id uuid not null references auth.users(id) on delete cascade,
 purpose text not null, granted boolean not null, expires_at timestamptz, created_at timestamptz not null default now()
);
create table public.medication_reminders (
 id uuid primary key default gen_random_uuid(), owner_id uuid not null references auth.users(id) on delete cascade,
 medicine_name text not null check(length(medicine_name) between 1 and 200), dose_text text not null,
 scheduled_at timestamptz not null, timezone text not null, recurrence text not null default 'none' check(recurrence in ('none','daily','weekly')),
 status text not null default 'scheduled' check(status in ('scheduled','taken','skipped','cancelled')),
 created_at timestamptz not null default now()
);
create table public.prescriptions (
 id uuid primary key default gen_random_uuid(), owner_id uuid not null references auth.users(id) on delete cascade,
 storage_path text not null check(split_part(storage_path,'/',1)=owner_id::text), label text not null default '',
 created_at timestamptz not null default now()
);
create table public.appointments (
 id uuid primary key default gen_random_uuid(), owner_id uuid not null references auth.users(id) on delete cascade,
 provider_name text not null, scheduled_at timestamptz, status text not null default 'draft' check(status in ('draft','confirmed','cancelled')),
 external_reference text, created_at timestamptz not null default now(), check(status <> 'confirmed' or external_reference is not null)
);
create table public.healthcare_tasks (
 id uuid primary key default gen_random_uuid(), owner_id uuid not null references auth.users(id) on delete cascade,
 session_id uuid not null, original_transcript text not null, normalized_transcript text not null,
 spoken_language text not null, detected_language text, response_language text not null,
 intent text not null, parameters jsonb not null default '{}',
 risk text not null check(risk in ('GREEN','YELLOW','RED')), status text not null default 'draft'
 check(status in ('draft','awaiting_confirmation','executing','completed','failed','cancelled')),
 created_at timestamptz not null default now(), unique(id,owner_id)
);
create table public.task_steps (
 id uuid primary key default gen_random_uuid(), owner_id uuid not null references auth.users(id) on delete cascade,
 task_id uuid not null, step_number integer not null check(step_number>0), action text not null,
 status text not null default 'pending' check(status in ('pending','executing','verified','failed','cancelled')),
 created_at timestamptz not null default now(), unique(task_id,step_number),
 foreign key(task_id,owner_id) references public.healthcare_tasks(id,owner_id) on delete cascade
);
create table public.safety_events (
 id uuid primary key default gen_random_uuid(), owner_id uuid not null references auth.users(id) on delete cascade,
 task_id uuid, event_code text not null, created_at timestamptz not null default now(),
 foreign key(task_id,owner_id) references public.healthcare_tasks(id,owner_id)
);
create table public.device_sessions (
 id uuid primary key default gen_random_uuid(), owner_id uuid not null references auth.users(id) on delete cascade,
 device_label text not null, revoked_at timestamptz, expires_at timestamptz not null, created_at timestamptz not null default now()
);
create table public.telemetry_events (
 id uuid primary key default gen_random_uuid(), owner_id uuid not null references auth.users(id) on delete cascade,
 event_code text not null check(event_code in ('task_duration','api_latency','provider_failure','planner_failure','execution_success','execution_failure','accessibility_failure')),
 duration_ms integer check(duration_ms>=0), created_at timestamptz not null default now()
);

do $$ declare t text; begin
 foreach t in array array['profiles','caregivers','language_preferences','consent_records','medication_reminders','prescriptions',
 'appointments','healthcare_tasks','task_steps','safety_events','device_sessions','telemetry_events'] loop
  execute format('alter table public.%I enable row level security',t);
  execute format('revoke all on public.%I from anon',t);
  execute format('grant select,insert,update,delete on public.%I to authenticated',t);
  execute format('create index on public.%I(owner_id,created_at)',t);
  execute format('create policy owner_select on public.%I for select to authenticated using ((select auth.uid())=owner_id)',t);
  execute format('create policy owner_insert on public.%I for insert to authenticated with check ((select auth.uid())=owner_id)',t);
  if t not in ('consent_records','safety_events','telemetry_events') then
   execute format('create policy owner_update on public.%I for update to authenticated using ((select auth.uid())=owner_id) with check ((select auth.uid())=owner_id)',t);
   execute format('create policy owner_delete on public.%I for delete to authenticated using ((select auth.uid())=owner_id)',t);
  end if;
 end loop;
end $$;
create policy caregiver_view_grant on public.caregivers for select to authenticated using(caregiver_id=(select auth.uid()));
do $$ declare t text; begin
 foreach t in array array['medication_reminders','prescriptions','appointments'] loop
  execute format('create policy consented_caregiver_read on public.%I for select to authenticated using (exists (select 1 from public.caregivers c where c.owner_id=%I.owner_id and c.caregiver_id=(select auth.uid()) and c.read_health and c.revoked_at is null))',t,t);
 end loop;
end $$;

create table public.audit_history (
 id bigint generated always as identity primary key, owner_id uuid not null, table_name text not null,
 record_id uuid not null, operation text not null, created_at timestamptz not null default now()
);
alter table public.audit_history enable row level security;
revoke all on public.audit_history from anon, authenticated;
grant select on public.audit_history to authenticated;
create policy owner_read_audit on public.audit_history for select to authenticated using(owner_id=(select auth.uid()));
create function public.audit_health_change() returns trigger language plpgsql security definer set search_path='' as $$
begin
 if TG_OP='DELETE' then
  insert into public.audit_history(owner_id,table_name,record_id,operation) values(old.owner_id,TG_TABLE_NAME,old.id,TG_OP); return old;
 end if;
 insert into public.audit_history(owner_id,table_name,record_id,operation) values(new.owner_id,TG_TABLE_NAME,new.id,TG_OP); return new;
end $$;
revoke all on function public.audit_health_change() from public;
do $$ declare t text; begin
 foreach t in array array['caregivers','consent_records','prescriptions','medication_reminders','appointments','healthcare_tasks'] loop
 execute format('create trigger audit_changes after insert or update or delete on public.%I for each row execute function public.audit_health_change()',t);
 end loop;
end $$;

insert into storage.buckets(id,name,public,file_size_limit,allowed_mime_types)
values('health-documents','health-documents',false,10485760,array['application/pdf','image/jpeg','image/png']);
create policy owner_document_read on storage.objects for select to authenticated
using(bucket_id='health-documents' and (storage.foldername(name))[1]=(select auth.uid())::text);
create policy owner_document_insert on storage.objects for insert to authenticated
with check(bucket_id='health-documents' and (storage.foldername(name))[1]=(select auth.uid())::text);
create policy owner_document_delete on storage.objects for delete to authenticated
using(bucket_id='health-documents' and (storage.foldername(name))[1]=(select auth.uid())::text);
commit;
