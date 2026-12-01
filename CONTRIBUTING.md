# Contributing / المساهمة

1. Fork, then branch: `feature/<name>` or `fix/<name>`.
2. Engine and domain logic goes in `:core` (pure Kotlin, no Android imports).
3. Run `./gradlew :core:test :core:koverVerify :app:testDebugUnitTest`.
4. Open a pull request using the template.

## Extension points
- `ComponentProvider`: supply extra parts (the UI currently reads only the built-in library).
- `DrcRule`: add a rule and pass it to `DesignRuleChecker`.

## Adding parts
Check pin order and land pattern against the manufacturer's datasheet. If unsure, leave pin names empty
so the part is flagged. A wrong pinout is worse than a missing one.
