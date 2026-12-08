const { test } = require('node:test');
const assert = require('node:assert/strict');
const { authenticate } = require('../dist/services/supabase.js');
test('identity comes from Auth service and invalid sessions fail closed', async () => {
  process.env.SUPABASE_URL='https://fixture.supabase.co'; process.env.SUPABASE_PUBLISHABLE_KEY='fixture';
  const id='11111111-1111-4111-8111-111111111111';
  assert.equal((await authenticate('Bearer test', async () => new Response(JSON.stringify({id})))).id,id);
  await assert.rejects(authenticate('Bearer expired',async () => new Response('',{status:401})));
  await assert.rejects(authenticate(undefined,async () => { assert.fail(); }));
  await assert.rejects(authenticate('Bearer test', async () => new Response('{}')));
});
