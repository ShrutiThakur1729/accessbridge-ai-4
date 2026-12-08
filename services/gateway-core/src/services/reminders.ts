import crypto from 'crypto';

export interface ReminderDraft {
  medicine_name: string; dose_text: string; scheduled_at: string;
  timezone: string; recurrence: 'none' | 'daily' | 'weekly';
}
export class ReminderError extends Error {}

export function validateReminder(input: any, now = Date.now()): ReminderDraft {
  if (!input || Array.isArray(input) || typeof input !== 'object') throw new ReminderError('INVALID_DETAILS');
  const fields = ['medicine_name','dose_text','scheduled_at','timezone','recurrence'];
  if (Object.keys(input).some(key => !fields.includes(key)) || fields.some(key => typeof input[key] !== 'string'))
    throw new ReminderError('INVALID_DETAILS');
  if (!input.medicine_name.trim() || input.medicine_name.length > 200 || !input.dose_text.trim() || input.dose_text.length > 200 ||
      /[\u0000-\u001f]/.test(input.medicine_name + input.dose_text)) throw new ReminderError('INVALID_DETAILS');
  const when = Date.parse(input.scheduled_at);
  if (!Number.isFinite(when) || !/^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d(?:\.\d{1,3})?(?:Z|[+-]\d\d:\d\d)$/.test(input.scheduled_at) ||
      when <= now || when > now + 366 * 86400000) throw new ReminderError('INVALID_FUTURE_TIME');
  // Reject normalized invalid calendar dates such as February 31.
  const [year, month, day] = input.scheduled_at.slice(0,10).split('-').map(Number);
  const [hour,minute,second]=input.scheduled_at.slice(11,19).split(':').map(Number);
  if (hour>23 || minute>59 || second>59 || month < 1 || month > 12 || day < 1 || day > new Date(Date.UTC(year,month,0)).getUTCDate())
    throw new ReminderError('INVALID_FUTURE_TIME');
  try { new Intl.DateTimeFormat('en', {timeZone: input.timezone}).format(when); }
  catch { throw new ReminderError('INVALID_TIMEZONE'); }
  if (!['none','daily','weekly'].includes(input.recurrence)) throw new ReminderError('INVALID_RECURRENCE');
  return {...input, scheduled_at: new Date(when).toISOString()};
}

interface Challenge { owner: string; id: string; expires: number; draft: ReminderDraft; result?: unknown; flight?: Promise<unknown>; }
export class ReminderConfirmations {
  private pending = new Map<string, Challenge>();
  constructor(private clock = Date.now) {}
  preview(owner: string, input: unknown) {
    const now = this.clock();
    for (const [key,value] of this.pending) if (value.expires <= now) this.pending.delete(key);
    if (this.pending.size >= 1000 || [...this.pending.values()].filter(item=>item.owner===owner).length >= 10)
      throw new ReminderError('TOO_MANY_PENDING_REVIEWS');
    const draft=validateReminder(input,now), token=crypto.randomBytes(32).toString('base64url');
    const challenge={owner,id:crypto.randomUUID(),expires:now+5*60000,draft};
    this.pending.set(token,challenge);
    return {challenge_id:token,expires_at:new Date(challenge.expires).toISOString(),details:{...draft}};
  }
  async confirm(owner: string, input: any, save: (id: string,draft: ReminderDraft)=>Promise<unknown>) {
    if (!input || input.confirmed !== true || typeof input.challenge_id !== 'string' ||
        Object.keys(input).some(key=>!['challenge_id','confirmed'].includes(key))) throw new ReminderError('EXPLICIT_CONFIRMATION_REQUIRED');
    const item=this.pending.get(input.challenge_id);
    if (!item || item.owner!==owner || item.expires<=this.clock()) throw new ReminderError('REVIEW_EXPIRED_OR_INVALID');
    if (item.result !== undefined) return item.result; // Idempotent retry; no second write.
    if (item.flight) return item.flight;
    if (Date.parse(item.draft.scheduled_at) <= this.clock()) throw new ReminderError('TIME_PASSED_REVIEW_AGAIN');
    item.flight=save(item.id,{...item.draft}).then(result=>{item.result=result;return result;}).finally(()=>{item.flight=undefined;});
    return item.flight;
  }
}
