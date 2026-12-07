# BHASHINI integration — Phase 1 in progress

## Implemented and contract-tested
`services/gateway-core/src/services/bhashiniClient.ts` implements configuration followed by compute for ASR, translation and TTS. It selects a service returned for the requested language pair. No catalogue model ID or pipeline ID is invented. Initial language codes are en, hi and mr.

Configuration uses `userID` and `ulcaApiKey`. Compute uses the returned Authorization header and pinned Dhruva URL; an explicitly supplied inference key can override its value. Credentials stay on the server. Redirects and unexpected endpoints are rejected. Requests time out after 15 seconds; 429 and 5xx responses retry at most twice with bounded delays. Provider bodies are not included in error logs.

Set BHASHINI_USER_ID, BHASHINI_UDYAT_KEY and BHASHINI_PIPELINE_ID in the gateway environment. Optional BHASHINI_INFERENCE_KEY must belong to the same account. Use separate BHASHINI_CONFIG_URL and BHASHINI_INFERENCE_URL; the ambiguous BHASHINI_API_BASE_URL is intentionally unused. Root .env.example documents names, but dotenv reads the service working directory: export variables or use the service's ignored .env file.

Gateway audio frames invoke BHASHINI when the pipeline ID is configured. WAV, FLAC and MP3 are accepted by this adapter. The format is sent explicitly; no sample rate is guessed. WebM is rejected rather than mislabeled. Original and normalized ASR strings remain identical; no automatic medical terminology rewriting is performed. The language currently reflects the requested ASR language, **not** verified language detection.

On BHASHINI failure, the gateway reports STT_UNAVAILABLE. It does not silently upload audio to another cloud provider. Android's current native recognizer/TTS remains the working speech path and now respects the stored language. Its automatic re-recording fallback is not yet wired.

## Remaining Phase 1 work
- Android WAV capture and playback of BHASHINI audio, with explicit recording state and cancellation.
- Separate spoken/detected/response language fields across persisted session and task schemas.
- Connect translation/TTS to response delivery without silently changing medicine names, dose, frequency or dates.
- Account-accessible pipeline discovery/config verification and real en/hi/mr recordings, code switching and provider-failure device tests.
- Evaluate ALD/TLD, VAD, denoising, ITN, NER, OCR and punctuation only when compatible capabilities are verified. None is assumed enabled.
- Glossary subscription is unverified. The supplied workbook is a template, not an active medical terminology dataset.

## Official contracts consulted
- [Configuration request](https://dibd-bhashini.gitbook.io/bhashini-apis/pipeline-config-call/request-payload)
- [Configuration response](https://dibd-bhashini.gitbook.io/bhashini-apis/pipeline-config-call/response-payload)
- [Compute request](https://dibd-bhashini.gitbook.io/bhashini-apis/pipeline-compute-call/request-payload)
- [Compute response](https://dibd-bhashini.gitbook.io/bhashini-apis/pipeline-compute-call/response-payload)
- [Pipeline search](https://dibd-bhashini.gitbook.io/bhashini-apis/pipeline-search-call)

Contract tests use fixture responses and demonstrate adapter behavior only. They do not prove account access, speech accuracy, medical accuracy, latency or provider availability.
