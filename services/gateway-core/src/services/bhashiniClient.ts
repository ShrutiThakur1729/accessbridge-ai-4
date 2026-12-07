/** Server-only ULCA configuration -> Dhruva compute adapter. */
export type Language = "en" | "hi" | "mr";
export type SpeechTask = "asr" | "translation" | "tts";
export interface BhashiniSettings {
  userId: string;
  udyatKey: string;
  inferenceKey?: string;
  pipelineId: string;
  configUrl: string;
  inferenceUrl: string;
}

export class SpeechProviderError extends Error {
  constructor(public readonly code: string) { super(code); }
}

export function languageCode(value: string): Language {
  const code = value.toLowerCase().split('-')[0];
  if (code !== 'en' && code !== 'hi' && code !== 'mr') throw new SpeechProviderError('LANGUAGE_UNSUPPORTED');
  return code;
}

export class BhashiniClient {
  constructor(private settings: BhashiniSettings, private request: typeof fetch = fetch,
    private pause: (ms: number) => Promise<void> = ms => new Promise(resolve => setTimeout(resolve, ms))) {}

  private async post(url: string, headers: Record<string, string>, body: unknown): Promise<any> {
    for (let attempt = 0; attempt < 3; attempt++) {
      let response: Response;
      try {
        response = await this.request(url, {
          method: 'POST', headers: { 'Content-Type': 'application/json', ...headers },
          body: JSON.stringify(body), signal: AbortSignal.timeout(15000), redirect: 'error'
        });
      } catch { throw new SpeechProviderError('PROVIDER_UNAVAILABLE'); }
      if ((response.status === 429 || response.status >= 500) && attempt < 2) {
        const retry = Number(response.headers.get('retry-after'));
        await this.pause(Number.isFinite(retry) && retry > 0 ? Math.min(retry * 1000, 3000) : 250 * 2 ** attempt);
        continue;
      }
      if (!response.ok) throw new SpeechProviderError(response.status === 429 ? 'RATE_LIMITED' : 'PROVIDER_REJECTED');
      try { return await response.json(); }
      catch { throw new SpeechProviderError('INVALID_PROVIDER_RESPONSE'); }
    }
    throw new SpeechProviderError('PROVIDER_UNAVAILABLE');
  }

  async compute(task: SpeechTask, source: Language, inputData: unknown,
    target?: Language, options: Record<string, unknown> = {}): Promise<any> {
    const s = this.settings;
    if (!s.userId || !s.udyatKey || !s.pipelineId) throw new SpeechProviderError('PROVIDER_NOT_CONFIGURED');
    // Only the two documented hosts receive credentials. Never follow redirects.
    const configUrl = new URL(s.configUrl);
    if (configUrl.origin !== 'https://meity-auth.ulcacontrib.org' || configUrl.username || configUrl.password)
      throw new SpeechProviderError('UNTRUSTED_ENDPOINT');
    const language = { sourceLanguage: languageCode(source), ...(target ? { targetLanguage: languageCode(target) } : {}) };
    const configured = await this.post(s.configUrl, { userID: s.userId, ulcaApiKey: s.udyatKey }, {
      pipelineTasks: [{ taskType: task, config: { language } }],
      pipelineRequestConfig: { pipelineId: s.pipelineId }
    });
    const candidates = configured?.pipelineResponseConfig?.find((entry: any) => entry.taskType === task)?.config;
    const model = Array.isArray(candidates) && candidates.find((entry: any) =>
      entry?.language?.sourceLanguage === source && (!target || entry.language.targetLanguage === target));
    if (!model || typeof model.serviceId !== 'string' || !model.serviceId)
      throw new SpeechProviderError('MODEL_UNAVAILABLE');
    const endpoint = configured.pipelineInferenceAPIEndPoint;
    // Pin the callback to the configured documented inference URL to prevent credential exfiltration.
    if (endpoint?.callbackUrl !== s.inferenceUrl || s.inferenceUrl !== 'https://dhruva-api.bhashini.gov.in/services/inference/pipeline')
      throw new SpeechProviderError('UNTRUSTED_ENDPOINT');
    const header = endpoint.inferenceApiKey;
    if (header?.name?.toLowerCase() !== 'authorization') throw new SpeechProviderError('INVALID_PROVIDER_RESPONSE');
    const key = s.inferenceKey || header.value;
    if (typeof key !== 'string' || !key) throw new SpeechProviderError('INVALID_PROVIDER_RESPONSE');
    if (task === 'tts' && (!Array.isArray(model.supportedVoices) || !model.supportedVoices.includes(options.gender)))
      throw new SpeechProviderError('VOICE_UNAVAILABLE');
    const result = await this.post(endpoint.callbackUrl, { [header.name]: key }, {
      pipelineTasks: [{ taskType: task, config: { ...options, language, serviceId: model.serviceId } }], inputData
    });
    const output = result?.pipelineResponse?.find((entry: any) => entry.taskType === task);
    if (!output) throw new SpeechProviderError('INVALID_PROVIDER_RESPONSE');
    return output;
  }

  async transcribe(audio: Buffer, language: Language, mimeType: string) {
    const formats: Record<string, string> = { 'audio/wav': 'wav', 'audio/x-wav': 'wav', 'audio/flac': 'flac', 'audio/mpeg': 'mp3' };
    const audioFormat = formats[mimeType];
    if (!audioFormat) throw new SpeechProviderError('AUDIO_FORMAT_UNSUPPORTED');
    const output = await this.compute('asr', language, { audio: [{ audioContent: audio.toString('base64') }] }, undefined, { audioFormat });
    const text = output.output?.[0]?.source;
    if (typeof text !== 'string' || !text.trim()) throw new SpeechProviderError('NO_SPEECH');
    // Do not silently normalize or translate medicine names, dosage, dates or frequency.
    return { transcript: text, originalTranscript: text, normalizedTranscript: text, language, provider: 'bhashini' };
  }

  async translate(text: string, source: Language, target: Language): Promise<string> {
    if (source === target) return text;
    const output = await this.compute('translation', source, { input: [{ source: text }] }, target);
    const translated = output.output?.[0]?.target;
    if (typeof translated !== 'string' || !translated.trim()) throw new SpeechProviderError('INVALID_PROVIDER_RESPONSE');
    return translated;
  }

  async synthesize(text: string, language: Language, gender = 'female'): Promise<string> {
    const output = await this.compute('tts', language, { input: [{ source: text }] }, undefined, { gender });
    const audio = output.audio?.[0]?.audioContent;
    if (typeof audio !== 'string' || !audio || !/^[A-Za-z0-9+/]+={0,2}$/.test(audio))
      throw new SpeechProviderError('INVALID_PROVIDER_RESPONSE');
    return audio;
  }
}

export const bhashini = new BhashiniClient({
  userId: process.env.BHASHINI_USER_ID || '', udyatKey: process.env.BHASHINI_UDYAT_KEY || '',
  inferenceKey: process.env.BHASHINI_INFERENCE_KEY, pipelineId: process.env.BHASHINI_PIPELINE_ID || '',
  configUrl: process.env.BHASHINI_CONFIG_URL || 'https://meity-auth.ulcacontrib.org/ulca/apis/v0/model/getModelsPipeline',
  inferenceUrl: process.env.BHASHINI_INFERENCE_URL || 'https://dhruva-api.bhashini.gov.in/services/inference/pipeline'
});
