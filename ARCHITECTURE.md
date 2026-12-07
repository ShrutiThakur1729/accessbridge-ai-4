# Current architecture

Android Compose UI -> native speech recognition -> WebSocket gateway -> Python planner -> independent SafetyService -> gateway directive -> Android AccessibilityService -> execution feedback. Vision fallback routes screenshots through the gateway to the Python vision service. Native Android TTS reads responses.

Gateway owns per-socket task context; planner has process-local conversation/task dictionaries. Restart loses task state. Neither is a durable healthcare store. Groq is called using the OpenAI-compatible SDK when configured. Otherwise navigation heuristics are used; they are not clinical reasoning.

Trust boundaries still requiring implementation: authenticate socket identity; authorize each task; bind confirmations to a user/session/action/screen; redact sensitive UI fields; protect internal service endpoints; verify execution results independently. Device accessibility access is explicitly granted by the Android user.

BHASHINI belongs behind a provider-independent backend speech adapter. Supabase will supply identity, ownership-scoped healthcare records, consent and private document storage. Android must receive only public configuration and user session tokens.
