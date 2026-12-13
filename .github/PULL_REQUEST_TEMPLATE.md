## Summary

Describe the user-facing benefit and why this change is needed.

## Changes

- 
- 

## Verification

- [ ] Android unit tests pass.
- [ ] Debug APK builds.
- [ ] Native CMake/JNI targets build, if changed.
- [ ] Room migrations are tested, if schema changed.
- [ ] Permissions and offline behaviour were reviewed.

**Commands run:**

    ./gradlew --no-daemon testDebugUnitTest assembleDebug

**Device testing:** list the device, Android version, model, backend and settings. Write "not tested" where applicable.

## Compatibility and limitations

List unsupported devices, models, projector pairs, file types or known regressions.

## Privacy / security review

- [ ] No new network permission or unexpected network request.
- [ ] User data remains in app-private storage unless explicitly exported.
- [ ] No sensitive information is included in screenshots or logs.

## Screenshots or logs

Add only if useful. Redact personal information.
