# Phase 0 audit — 2026-12-08

## Provenance
Target `ShrutiThakur1729/accessbridge-ai-4` cloned successfully and was empty. Source `accessbridge-ai-2` clone failed authentication; connected GitHub lookup returned 404. The supplied ZIP is the available baseline, preserved without replacement architecture. No AGENTS.md was present. The attached master prompt is a requirements reference; the user's explicit phased delivery and merge approval govern execution.

The poster prioritizes healthcare. The presentation describes a general four-tier interaction engine. The glossary workbook is a multilingual template, not evidence of an activated medical glossary subscription.

## Module findings
| Module | Existing implementation | Gaps / risks |
|---|---|---|
| Android | Compose welcome, onboarding, language, profile, dashboard; native speech/TTS; WebSocket; accessibility gestures and UI tree | Login accepts arbitrary OTP without a server; Google button is empty; local boolean is not authentication; endpoint configuration and secure transport need work |
| Gateway | WebSocket text/audio frames, planner/vision routing, feedback context | No verified user identity; client user_id trusted; no BHASHINI; missing compression dependency in service manifest; sensitive directive logging |
| Planner | Groq-compatible OpenAI client, strict steps, conversation state, recovery and app resolver | Generic navigation; no healthcare entity model or persisted workflow; model config accidentally overrides extra-field rejection |
| Safety | Independent pre-dispatch interception and hard stops | Keyword policy; no consent nonce, expiry or replay prevention; sensitive actions blocked rather than approved through UI |
| Vision | OpenCV, optional YOLO, EasyOCR, normalized coordinates | No device evidence; model availability unverified; multilingual OCR and stale-screen checks need validation |
| Supabase | None | Authentication, all migrations, RLS, private storage, caregiver consent and persistence missing |
| Healthcare | Generic app search/navigation only | Reminders, bookings, refill/prescription flows and records missing |
| Tests | Android template tests; three empty Python test files; WebSocket script | No baseline Python tests collected; no end-to-end or healthcare evidence |
| Delivery | Dockerfiles and Compose | Gateway isolated build broken by dependency placement; no CI; empty README; generated dist in ZIP |

## Stabilization scope
Restore the ZIP baseline on the requested feature branch; repair gateway dependency isolation and typed audio Blob construction; bound STT requests; remove raw speech/directive logging in touched paths; restore strict planner schema; add regression tests. Keep credentials external. No cloud database changes or healthcare transactions are performed during the audit.

## Dependency-aware sequence
0. Baseline and build/test harness.
1. BHASHINI config-to-compute adapter, verified service selection, voice routing, fallback and contract tests.
2. Supabase ownership migrations, auth/session validation and private documents; test RLS with distinct users.
3. Healthcare task schema and ambiguity handling on existing planner.
4. Fresh-screen semantic/vision execution validation and device tests.
5. Persisted reminders and supported healthcare workflows with truthful outcomes.
6. Independent approval binding, expiry, replay protection and emergency stop.
7. Connect accessible Android screens to authenticated workflows and multilingual speech.
8. Build, integration, security and real-device demo validation. Merge only after approval.

Production readiness requires all later gates; this audit does not certify the baseline as safe for patient use.
