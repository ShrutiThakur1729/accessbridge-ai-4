# Validation evidence

- Baseline Python suite: no tests collected; all three supplied test files empty.
- Phase 0 regression suite: 7 passed (Python 3.12 / pytest), with inherited Pydantic deprecation warnings. Tests cover safety interception, strict plan schema and prompt-log privacy.
- Gateway: initial build exposed missing dependency and untyped vision JSON; fixes applied, repeat build passed. Compiled gateway HTTP smoke test passed outside the network-restricted sandbox.
- Android: initial sandbox attempt could not write Gradle cache; rerun passed: testDebugUnitTest and assembleDebug, 41 tasks; debug APK produced. Only inherited template unit test exists; no device test claimed.
- Source secret-pattern scan: no matching GitHub, Supabase secret, Groq or JWT credentials found outside dependencies and git metadata. This is a targeted scan, not a comprehensive security certification.
- Live providers, database/RLS, Docker services, real device, OCR accuracy and end-to-end healthcare flows: not validated.

- Planner API smoke checks: /health HTTP 200 and sensitive purchase /api/v1/plan HTTP 200 HARD_STOP passed outside the sandbox (Windows event-loop sockets were blocked inside).
- npm audit after compatible updates and unused ts-node-dev removal: zero vulnerabilities across 127 packages.

- Phase 1 checkpoint: `npm test` passed all 12 tests (11 mocked BHASHINI contract tests and one real local gateway HTTP smoke test). The TypeScript build passed as part of that command.
- Android language/log changes: `testDebugUnitTest assembleDebug` passed again in 26 seconds (8 executed tasks, 33 up-to-date). Native speech behavior is build-validated only; no physical-device speech test performed.
- Git delivery: authentication repaired through Git Credential Manager device sign-in; Phase 0 and partial Phase 1 checkpoints pushed successfully. Remote SHA verified against local 26fca04e1de0574beb581a62fb1025482a519e94. No merge performed.
