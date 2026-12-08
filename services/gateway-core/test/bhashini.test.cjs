const { test } = require('node:test');
const assert = require('node:assert/strict');
const { BhashiniClient, languageCode } = require('../dist/services/bhashiniClient.js');
const inferenceUrl = 'https://dhruva-api.bhashini.gov.in/services/inference/pipeline';
const settings = { userId: 'fixture-user', udyatKey: 'fixture-key', pipelineId: 'fixture-pipeline',
  configUrl: 'https://meity-auth.ulcacontrib.org/ulca/apis/v0/model/getModelsPipeline', inferenceUrl };
const json = value => new Response(JSON.stringify(value), { status: 200 });
const wav = Buffer.alloc(46);
wav.write('RIFF'); wav.writeUInt32LE(38,4); wav.write('WAVEfmt ',8); wav.writeUInt32LE(16,16);
wav.writeUInt16LE(1,20); wav.writeUInt16LE(1,22); wav.writeUInt32LE(16000,24); wav.writeUInt32LE(32000,28);
wav.writeUInt16LE(2,32); wav.writeUInt16LE(16,34); wav.write('data',36); wav.writeUInt32LE(2,40);
function configuration(language, task = 'asr', target) {
  return { pipelineResponseConfig: [{ taskType: task, config: [{ serviceId: 'discovered-service',
    language: { sourceLanguage: language, targetLanguage: target }, supportedVoices: ['female'] }] }],
    pipelineInferenceAPIEndPoint: { callbackUrl: inferenceUrl, inferenceApiKey: { name: 'Authorization', value: 'fixture-inference' } } };
}

for (const language of ['en', 'hi', 'mr']) {
  test(`ASR selects returned ${language} service and preserves transcript`, async () => {
    const calls = [];
    const client = new BhashiniClient(settings, async (url, options) => {
      calls.push({ url, ...options, body: JSON.parse(options.body) });
      return calls.length === 1 ? json(configuration(language)) : json({ pipelineResponse: [
        { taskType: 'asr', output: [{ source: 'Medicine 2.5 mg at 08:30' }] }] });
    });
    const result = await client.transcribe(wav, language, 'audio/wav',16000);
    assert.equal(result.originalTranscript, result.normalizedTranscript);
    assert.equal(calls[0].headers.userID, 'fixture-user');
    assert.equal(calls[0].body.pipelineRequestConfig.pipelineId, 'fixture-pipeline');
    assert.equal(calls[1].headers.Authorization, 'fixture-inference');
    assert.equal(calls[1].headers.ulcaApiKey, undefined);
    assert.equal(calls[1].body.pipelineTasks[0].config.serviceId, 'discovered-service');
    assert.equal(calls[1].body.pipelineTasks[0].config.audioFormat, 'wav');
    assert.equal(calls[1].body.pipelineTasks[0].config.samplingRate, 16000);
    assert.equal(calls[1].redirect, 'error');
  });
}

test('rejects missing model without sending audio to compute', async () => {
  let calls = 0;
  const client = new BhashiniClient(settings, async () => { calls++; return json(configuration('hi')); });
  await assert.rejects(client.transcribe(Buffer.from('fixture'), 'mr', 'audio/wav'), /MODEL_UNAVAILABLE/);
  assert.equal(calls, 1);
});

test('rejects untrusted callback before forwarding inference key or audio', async () => {
  let calls = 0;
  const client = new BhashiniClient(settings, async () => {
    calls++;
    const config = configuration('en');
    config.pipelineInferenceAPIEndPoint.callbackUrl = 'https://example.com/steal';
    return json(config);
  });
  await assert.rejects(client.transcribe(Buffer.from('fixture'), 'en', 'audio/wav'), /UNTRUSTED_ENDPOINT/);
  assert.equal(calls, 1);
});

test('rate limits retry only three times and expose no provider body', async () => {
  let calls = 0;
  const client = new BhashiniClient(settings, async () => { calls++; return new Response('private details', { status: 429 }); }, async () => {});
  await assert.rejects(client.transcribe(Buffer.from('fixture'), 'en', 'audio/wav'), /RATE_LIMITED/);
  assert.equal(calls, 3);
});

test('network errors become safe typed failures', async () => {
  const client = new BhashiniClient(settings, async () => { throw new Error('private detail'); });
  await assert.rejects(client.transcribe(Buffer.from('fixture'), 'en', 'audio/wav'), /PROVIDER_UNAVAILABLE/);
});

test('unsupported format fails before any network request', async () => {
  const client = new BhashiniClient(settings, async () => { assert.fail('unexpected request'); });
  await assert.rejects(client.transcribe(Buffer.from('fixture'), 'en', 'audio/webm'), /AUDIO_FORMAT_UNSUPPORTED/);
  assert.equal(languageCode('mr-IN'), 'mr');
  assert.throws(() => languageCode('zz'), /LANGUAGE_UNSUPPORTED/);
});

test('translation respects target language and reads target text', async () => {
  let calls = 0;
  const client = new BhashiniClient(settings, async () => ++calls === 1 ? json(configuration('en', 'translation', 'hi')) :
    json({ pipelineResponse: [{ taskType: 'translation', output: [{ target: 'नमस्ते' }] }] }));
  assert.equal(await client.translate('hello', 'en', 'hi'), 'नमस्ते');
});

test('TTS selects a supported voice and returns audio', async () => {
  let calls = 0;
  const client = new BhashiniClient(settings, async () => ++calls === 1 ? json(configuration('mr', 'tts')) :
    json({ pipelineResponse: [{ taskType: 'tts', config: {audioFormat:'wav',encoding:'base64'}, audio: [{ audioContent: wav.toString('base64') }] }] }));
  assert.equal(await client.synthesize('नमस्कार', 'mr'), wav.toString('base64'));
});

test('malformed compute response is not treated as success', async () => {
  let calls = 0;
  const client = new BhashiniClient(settings, async () => ++calls === 1 ? json(configuration('en')) : json({}));
  await assert.rejects(client.transcribe(Buffer.from('fixture'), 'en', 'audio/wav'), /INVALID_PROVIDER_RESPONSE/);
});

test('rejects oversized response before JSON parsing', async () => {
  let cancelled=false;
  const stream = new ReadableStream({pull(controller){controller.enqueue(new Uint8Array(8_100_001));},cancel(){cancelled=true;}});
  const client = new BhashiniClient(settings, async () => new Response(stream));
  await assert.rejects(client.transcribe(wav,'en','audio/wav'),/INVALID_PROVIDER_RESPONSE/);
  assert.equal(cancelled,true);
});

test('malformed config shape is a typed failure', async () => {
  const client = new BhashiniClient(settings, async () => json({pipelineResponseConfig:{}}));
  await assert.rejects(client.transcribe(wav,'en','audio/wav'),/INVALID_PROVIDER_RESPONSE/);
});

test('TTS rejects non-audio and conflicting output encoding', async () => {
  for (const response of [
    {audio:[{audioContent:'YWJj'}]},
    {audio:[{audioContent:wav.toString('base64')}],config:{audioFormat:'mp3'}},
    {audio:[{audioContent:'A'.repeat(8_000_004)}]}
  ]) {
    let calls=0;
    const client = new BhashiniClient(settings,async()=>++calls===1?json(configuration('en','tts')):
      json({pipelineResponse:[{taskType:'tts',...response}]}));
    await assert.rejects(client.synthesize('Hello','en'),/INVALID_PROVIDER_RESPONSE/);
  }
});
