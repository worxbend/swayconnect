## Summary

<!-- Describe what this pull request changes and why. -->

## Related Issues / Docs

<!-- Link any related issues or spec sections (e.g., docs/PROTOCOL.md, docs/DESIGN.md). -->

## Verification

- [ ] `just ci` (`fmt-check`, `lint`, `doc`, `test`, `deny`)
- [ ] `just real` (if touching audio, media, app launch, launcher, or virtual keyboard)
- [ ] Android: `./gradlew :protocol:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` (if touching `clients/android` or `protocol/vectors`)

## Security Checklist

- [ ] No raw sway command strings or shell invocations introduced
- [ ] No secrets, tokens, or sensitive titles written to logs or process arguments
- [ ] Scope checks and read-only / panic-switch behavior preserved
