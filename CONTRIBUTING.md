# Contributing

1. Use **synthetic data only** in tests, fixtures, screenshots and issues. Never paste real bank messages; redact card/account digits, names and balances.
2. Money is `Long` minor units. No `Float`/`Double` in financial code.
3. Parser changes need a test in `engine/sms/.../FinancialMessageParserTest.kt`; accounting changes need a test in `engine/accounting`.
4. Run `./gradlew test` before opening a PR.
5. Schema changes: bump the Room version and add an explicit `Migration`; commit the exported schema in `app/schemas/`.
6. Commit messages: Conventional Commits (`feat:`, `fix:`, `test:`, `docs:`, `chore:`). Versioning: SemVer.
