# AccessBridge AI

Android accessibility assistant for inclusive healthcare. Development is on `feat/accessbridge-completion`; merge requires owner approval.

This is an inherited prototype under active completion, not a validated healthcare product. See [audit](AUDIT.md), [progress](PROGRESS.md), and [next steps](NEXT_STEPS.md).

## Local checks
Gateway: `cd services/gateway-core`, `npm ci`, `npm run build`.

Planner: use Python 3.12, install `services/intent-safety/requirements.txt` and pytest, then run `python -m pytest -q` from that service directory.

Android: set JAVA_HOME to a compatible JDK and ANDROID_HOME to the Android SDK, then run `gradlew.bat testDebugUnitTest assembleDebug` inside `apps/mobile-android`.

Keep provider keys in environment variables or ignored local environment files. Never place privileged Supabase or language-provider keys inside Android.
