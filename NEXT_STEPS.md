# Next steps

1. Push the validated Phase 0 checkpoint, then begin Phase 1.
2. Implement Phase 1 against official BHASHINI configuration and compute contracts. Use a configured/discovered pipeline ID, never a model/service ID as the pipeline ID. Test response-derived service selection, timeouts, 429 and malformed responses.
3. Connect voice routing and language metadata, then complete phases 2–8 in AUDIT.md order.

External gates: source repository access; account-accessible BHASHINI pipeline; replacement credentials through secure environment; Supabase RLS tests with two users; Android device with accessibility permission; supported healthcare target apps. Existing login and unauthenticated gateway must not be exposed to patient data.

