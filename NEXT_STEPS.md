# Next steps

1. Git authentication is repaired and both implementation checkpoints are delivered. For subsequent checkpoints use `git -c credential.https://github.com.useHttpPath=false push` and verify the remote SHA. Never force push.
2. Finish Phase 1: Android WAV capture/playback, provider-independent speech lifecycle/cancellation, transcription display, automatic explicit native fallback, and separate spoken/detected/response language metadata. See BHASHINI_INTEGRATION.md for tested adapter behavior and remaining gates.
3. Verify an account-accessible pipeline using replacement credentials from a secure environment, then test real en/hi/mr audio and failure handling. Do not mark mocked provider tests as live verification.
4. Continue phases 2â€“8 in AUDIT.md order. Authentication, ownership and safety need validation before any patient data or sensitive healthcare transaction.

Validation commands: `npm test` in services/gateway-core; `python -m pytest -q` in services/intent-safety; `gradlew.bat testDebugUnitTest assembleDebug` in apps/mobile-android with JAVA_HOME and ANDROID_HOME configured. Windows sandbox blocks loopback/event-loop sockets; the integration checks require the approved execution context.

External gates: source repository access; account-accessible BHASHINI pipeline; replacement credentials through secure environment; Supabase RLS tests with two users; Android device with accessibility permission; supported healthcare target apps. Existing login and unauthenticated gateway must not be exposed to patient data.
