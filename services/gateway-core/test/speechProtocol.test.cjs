const { test } = require('node:test');
const assert = require('node:assert/strict');
const { handleSpeech } = require('../dist/services/speechProtocol.js');
test('speech rejects invalid audio without invoking provider', async () => {
  const result=await handleSpeech({type:'SPEECH_TRANSCRIBE',request_id:'a',audio_base64:'YWJj'}, {transcribe:()=>assert.fail()});
  assert.equal(result.type,'SPEECH_ERROR'); assert.equal(result.error,'AUDIO_INVALID');
});
test('transcription preserves medical detail and separates requested and detected languages',async()=>{
  const wav=Buffer.alloc(46); wav.write('RIFF');wav.writeUInt32LE(38,4);wav.write('WAVEfmt ',8);wav.writeUInt32LE(16,16);
  wav.writeUInt16LE(1,20);wav.writeUInt16LE(1,22);wav.writeUInt32LE(16000,24);wav.writeUInt32LE(32000,28);
  wav.writeUInt16LE(2,32);wav.writeUInt16LE(16,34);wav.write('data',36);wav.writeUInt32LE(2,40);
  const result=await handleSpeech({type:'SPEECH_TRANSCRIBE',request_id:'a',audio_base64:wav.toString('base64'),spoken_language:'hi',response_language:'mr'},
    {transcribe:async()=>({transcript:'दवा 2.5 mg 08:30'})});
  assert.equal(result.original_transcript,result.normalized_transcript); assert.equal(result.detected_language,null);
  assert.equal(result.spoken_language,'hi'); assert.equal(result.response_language,'mr'); assert.equal(result.action_type,undefined);
});

test('rejects corrupt PCM metadata and overlong audio before provider',async()=>{
  for(const length of [46,640046]) {
    const wav=Buffer.alloc(length);wav.write('RIFF');wav.writeUInt32LE(length-8,4);wav.write('WAVEfmt ',8);
    wav.writeUInt32LE(16,16);wav.writeUInt16LE(1,20);wav.writeUInt16LE(1,22);wav.writeUInt32LE(16000,24);
    wav.writeUInt32LE(length===46?100:32000,28);wav.writeUInt16LE(2,32);wav.writeUInt16LE(16,34);wav.write('data',36);wav.writeUInt32LE(length-44,40);
    const result=await handleSpeech({type:'SPEECH_TRANSCRIBE',request_id:'a',audio_base64:wav.toString('base64')},
      {transcribe:()=>assert.fail('invalid audio reached provider')});
    assert.equal(result.error,'AUDIO_INVALID');
  }
});
