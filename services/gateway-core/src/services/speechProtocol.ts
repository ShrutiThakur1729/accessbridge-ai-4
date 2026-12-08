import { bhashini, BhashiniClient, languageCode, SpeechProviderError } from './bhashiniClient.js';

/** Speech requests never dispatch Android actions. Caller reviews transcription before planning. */
export async function handleSpeech(message: Record<string, any>, provider: BhashiniClient = bhashini) {
  const request_id = typeof message.request_id === 'string' ? message.request_id.slice(0, 100) : '';
  try {
    if (!request_id || message.request_id.length > 100) throw new SpeechProviderError('INVALID_REQUEST');
    const spoken = languageCode(String(message.spoken_language || 'en'));
    const preferred = languageCode(String(message.response_language || spoken));
    if (message.type === 'SPEECH_TRANSCRIBE') {
      const encoded = message.audio_base64;
      if (typeof encoded !== 'string' || encoded.length > 900000 || !/^[A-Za-z0-9+/]+={0,2}$/.test(encoded))
        throw new SpeechProviderError('AUDIO_INVALID');
      const audio = Buffer.from(encoded, 'base64');
      // Android sends 16kHz mono PCM16 WAV, max 20 seconds.
      if (audio.length < 46 || audio.length > 640044 || audio.length % 2 !== 0 || audio.toString('base64') !== encoded
        || audio.toString('ascii', 0, 4) !== 'RIFF' || audio.toString('ascii', 8, 16) !== 'WAVEfmt '
        || audio.readUInt32LE(16) !== 16 || audio.readUInt32LE(28) !== 32000 || audio.readUInt16LE(32) !== 2
        || audio.readUInt16LE(20) !== 1 || audio.readUInt16LE(22) !== 1 || audio.readUInt32LE(24) !== 16000
        || audio.readUInt16LE(34) !== 16 || audio.toString('ascii', 36, 40) !== 'data'
        || audio.readUInt32LE(40) !== audio.length - 44 || audio.readUInt32LE(4) !== audio.length - 8)
        throw new SpeechProviderError('AUDIO_INVALID');
      const result = await provider.transcribe(audio, spoken, 'audio/wav', 16000);
      return { type: 'SPEECH_RESULT', request_id, original_transcript: result.transcript,
        normalized_transcript: result.transcript, spoken_language: spoken, detected_language: null,
        language_source: 'user_selected', response_language: preferred, provider: 'bhashini' };
    }
    if (message.type === 'SPEECH_SYNTHESIZE') {
      const text = message.text;
      if (typeof text !== 'string' || !text.trim() || text.length > 2000) throw new SpeechProviderError('TEXT_INVALID');
      // Synthesize in the language the planner actually supplied. Never silently translate medical details.
      const language = languageCode(String(message.text_language || preferred));
      return { type: 'SPEECH_AUDIO', request_id, language_code: language,
        audio_base64: await provider.synthesize(text, language) };
    }
    throw new SpeechProviderError('INVALID_REQUEST');
  } catch (error) {
    return { type: 'SPEECH_ERROR', request_id,
      error: error instanceof SpeechProviderError ? error.code : 'PROVIDER_UNAVAILABLE', fallback: 'android_native' };
  }
}
