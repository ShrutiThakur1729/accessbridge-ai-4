# Current service contracts

Gateway: GET /health; WebSocket text USER_INTENT frames containing task_id, transcript, screenElements/screen_state, current package and session_language. Feedback uses USER_INTENT_FEEDBACK and action_status. Binary audio requires HYBRID_AUDIO_START metadata, binary chunks, then HYBRID_AUDIO_END; short recordings may use audio_base64 and audio_mime_type in JSON. spoken_language selects BHASHINI ASR. Only synthetic inputs should be used until authentication is implemented.

Planner: GET /health; POST /api/v1/plan. Input aliases are defined in app/schemas/request.py. Output is ActionPlanResponse; directives are independently intercepted by SafetyService before dispatch. Unknown output fields are rejected.

Vision: POST /api/v1/analyze receives screenshot/image base64 and optional query text. Results depend on available OCR/model assets. No accuracy or live-device claim is made.

BHASHINI adapter: internal server API only; transcribe, translate and synthesize. No unauthenticated public speech endpoint was added. Failure codes include PROVIDER_NOT_CONFIGURED, LANGUAGE_UNSUPPORTED, MODEL_UNAVAILABLE, UNTRUSTED_ENDPOINT, RATE_LIMITED and INVALID_PROVIDER_RESPONSE.
