begin;
create table public.medication_doses (
 id uuid primary key default gen_random_uuid(), owner_id uuid not null references auth.users(id) on delete cascade,
 reminder_id uuid not null references public.medication_reminders(id) on delete cascade,
 due_at timestamptz not null, status text not null check(status in ('taken','skipped')),
 created_at timestamptz not null default now(), unique(reminder_id,due_at)
);
alter table public.medication_doses enable row level security;
grant select,insert on public.medication_doses to authenticated;
revoke all on public.medication_doses from anon;
create policy owner_dose_select on public.medication_doses for select to authenticated using(owner_id=(select auth.uid()));
create policy owner_dose_insert on public.medication_doses for insert to authenticated with check(
 owner_id=(select auth.uid()) and exists(select 1 from public.medication_reminders r where r.id=reminder_id and r.owner_id=(select auth.uid()))
);
create index medication_doses_owner_due on public.medication_doses(owner_id,due_at);
create trigger audit_changes after insert on public.medication_doses for each row execute function public.audit_health_change();

create function public.create_reviewed_reminder(p_id uuid,p_medicine text,p_dose text,p_at timestamptz,p_timezone text,p_recurrence text)
returns public.medication_reminders language plpgsql security invoker set search_path='' as $$
declare result public.medication_reminders; created boolean;
begin
 if auth.uid() is null then raise exception 'Sign in required'; end if;
 if length(trim(p_medicine)) not between 1 and 200 or length(trim(p_dose)) not between 1 and 200
   or p_at is null or p_at>now()+interval '366 days' or p_recurrence not in ('none','daily','weekly')
   or not exists(select 1 from pg_timezone_names where name=p_timezone) then raise exception 'Invalid reminder details'; end if;
 select * into result from public.medication_reminders where id=p_id and owner_id=auth.uid();
 if found then
  if result.medicine_name<>p_medicine or result.dose_text<>p_dose or result.scheduled_at<>p_at or result.timezone<>p_timezone or result.recurrence<>p_recurrence
   then raise exception 'Reminder retry details differ'; end if;
  return result;
 end if;
 if p_at<=now() then raise exception 'Reminder time has passed'; end if;
 insert into public.medication_reminders(id,owner_id,medicine_name,dose_text,scheduled_at,timezone,recurrence)
 values(p_id,auth.uid(),p_medicine,p_dose,p_at,p_timezone,p_recurrence) returning * into result;
 insert into public.consent_records(owner_id,purpose,granted) values(auth.uid(),'medication_reminder:'||p_id::text,true);
 return result;
end $$;

create function public.record_medication_dose(p_id uuid,p_due timestamptz,p_status text)
returns public.medication_reminders language plpgsql security invoker set search_path='' as $$
declare result public.medication_reminders; previous text;
begin
 if auth.uid() is null or p_status not in ('taken','skipped') or p_due is null then raise exception 'Invalid dose record'; end if;
 select * into result from public.medication_reminders where id=p_id and owner_id=auth.uid() for update;
 if not found then raise exception 'Reminder unavailable'; end if;
 select status into previous from public.medication_doses where reminder_id=p_id and due_at=p_due and owner_id=auth.uid();
 if found then
  if previous<>p_status then raise exception 'Dose already recorded differently'; end if;
  return result;
 end if;
 if result.status<>'scheduled' or result.scheduled_at<>p_due then raise exception 'Schedule changed; refresh before recording'; end if;
 insert into public.medication_doses(owner_id,reminder_id,due_at,status) values(auth.uid(),p_id,p_due,p_status);
 if result.recurrence='none' then
  update public.medication_reminders set status=p_status where id=p_id returning * into result;
 else
  update public.medication_reminders set scheduled_at=((scheduled_at at time zone timezone)+
   case recurrence when 'daily' then interval '1 day' else interval '7 days' end) at time zone timezone
   where id=p_id returning * into result;
 end if;
 return result;
end $$;
revoke all on function public.create_reviewed_reminder(uuid,text,text,timestamptz,text,text) from public,anon;
revoke all on function public.record_medication_dose(uuid,timestamptz,text) from public,anon;
grant execute on function public.create_reviewed_reminder(uuid,text,text,timestamptz,text,text) to authenticated;
grant execute on function public.record_medication_dose(uuid,timestamptz,text) to authenticated;
commit;
