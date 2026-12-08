export class AuthenticationError extends Error {}
export interface Identity { id: string; token: string; }

export function supabaseConfig() {
  const url = process.env.SUPABASE_URL || '';
  const key = process.env.SUPABASE_PUBLISHABLE_KEY || '';
  if (!/^https:\/\/[a-z0-9-]+\.supabase\.co$/.test(url) || !key) throw new AuthenticationError('AUTH_NOT_CONFIGURED');
  return { url, key };
}

export async function authenticate(header: unknown, request: typeof fetch = fetch): Promise<Identity> {
  if (typeof header !== 'string' || !/^Bearer [A-Za-z0-9._-]+$/.test(header) || header.length > 8192)
    throw new AuthenticationError('UNAUTHENTICATED');
  const { url, key } = supabaseConfig();
  const response = await request(`${url}/auth/v1/user`, {
    headers: { apikey: key, Authorization: header }, signal: AbortSignal.timeout(8000), redirect: 'error'
  }).catch(() => { throw new AuthenticationError('AUTH_UNAVAILABLE'); });
  if (!response.ok) throw new AuthenticationError('UNAUTHENTICATED');
  const user = await response.json().catch(() => { throw new AuthenticationError('AUTH_UNAVAILABLE'); }) as { id?: string };
  if (!user.id || !/^[0-9a-f-]{36}$/i.test(user.id)) throw new AuthenticationError('UNAUTHENTICATED');
  return { id: user.id, token: header.slice(7) };
}

/** All patient operations use the user's JWT and RLS, never a service-role key. */
export async function userRequest(identity: Identity, path: string, method = 'GET', body?: unknown) {
  const { url, key } = supabaseConfig();
  const response = await fetch(`${url}${path}`, { method,
    headers: { apikey: key, Authorization: `Bearer ${identity.token}`, 'Content-Type': 'application/json', Prefer: 'resolution=merge-duplicates,return=representation' },
    ...(body === undefined ? {} : { body: JSON.stringify(body) }), signal: AbortSignal.timeout(10000), redirect: 'error' });
  if (!response.ok) throw new Error(`DATA_SERVICE_${response.status}`);
  return response.status === 204 ? null : response.json();
}
