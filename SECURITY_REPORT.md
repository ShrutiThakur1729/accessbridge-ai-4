# Security status

Credentials from the request are not stored in this repository. Rotate exposed credentials in their provider consoles and provision replacements through a secure environment.

Confirmed baseline risks: unverified Android login; unauthenticated WebSocket identity; process-local task state; generic keyword safety; no expiring/replay-resistant consent; permissive CORS; no RLS/private document storage implementation. Do not expose the prototype publicly or supply patient data until these boundaries are implemented and tested.

Phase 0 mitigations: strict plan extra-field validation; safety regression coverage; raw planner directive, STT error-body, safety prompt-preview and Android parse-payload logging removed in touched code; STT network timeout; dependency audit and compatible repairs. Remaining dependency findings and final build results are tracked in TEST_RESULTS.md.

Sensitive healthcare actions remain blocked by the existing safety interceptor. This does not prove all multilingual or obfuscated unsafe instructions are detected.
