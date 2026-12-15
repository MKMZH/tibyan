# Architecture

## Modules

| Module | Type | Responsibility |
|---|---|---|
| `engine/sms` | Pure Kotlin (JVM) | Deterministic message parser: normalisation (Arabic-Indic digits, RTL marks), OTP/promo filtering, money/date/card/merchant extraction, institution discovery, confidence scoring. |
| `engine/accounting` | Pure Kotlin (JVM) | Effect rules (what counts as income/expense), de-duplication, pending→completed, refunds/reversals, period summaries, salary cycle, budget formula, recurring-payment detection. |
| `app` | Android | Encrypted Room DB, SMS receiver + inbox import (WorkManager), ingestion pipeline, repositories, assistant tools, Compose UI. |

The spec suggested ~20 modules (`core/*`, `feature/*`). That split is deferred on purpose: with one developer it adds build time and boilerplate without isolating anything the engines don't already isolate. The `app` module is organised by package (`data`, `sms`, `work`, `assistant`, `ui/screens`) so it can be split later without code changes.

## Data flow

```
SMS broadcast / inbox import / share / paste
        │  (raw text = untrusted data)
        ▼
messages table (durable queue, unique fingerprint)  ── OTP? → body wiped, IGNORED
        ▼
FinancialMessageParser (engine/sms) → ParsedMessage + confidence + evidence
        ▼
account discovery → categoriser (learned rules → built-in hints) → Deduplicator
        ▼
transactions table (+ audit_log)   needsReview → not counted until confirmed
        ▼
LedgerRepository.snapshot() → BudgetCalculator / Summaries / RecurringDetector
        ▼
UI + Assistant (read-only tools)
```

## Architecture decisions (ADR summary)

1. **Deterministic parser first, AI second.** Bank SMS formats are semi-structured; numbers, dates and card suffixes are extracted deterministically and validated. A local LLM (planned) is used only for low-confidence messages and for wording assistant replies. It never produces the stored amount without validation.
2. **Integer minor units.** All money is `Long` halalas; parsing uses `BigDecimal`. No `Float`/`Double` in finance code.
3. **Duplicates are kept, not deleted.** They are stored with `excluded = true` and `linkedToId`, so the ledger stays auditable.
4. **Review items don't count.** A transaction with `needsReview` is excluded from all totals until the user confirms or edits it.
5. **Credit limit ≠ cash.** Balances reported as credit-available are never added to liquid money.
6. **Cash withdrawal is a move, not an expense.** Cash spending is recorded manually in the cash wallet; ATM fees are expenses.
7. **SQLCipher + Keystore.** A random 32-byte passphrase is wrapped by an AES-256-GCM Keystore key and stored in `noBackupFilesDir`. Android cloud backup/device transfer exclude all app data.
8. **Destructive migrations disabled.** Room schema JSON is exported to `app/schemas/`; future versions must add explicit migrations.
9. **Manual DI is avoided; Hilt is used** as requested, with KSP for Room and Hilt.
10. **App is forced RTL** regardless of system language; numbers are wrapped in LTR isolates (`U+2066…U+2069`) so amounts render correctly inside Arabic text.

## Phase status (spec §36)

| Phase | Status |
|---|---|
| 1. Feasibility | SMS permissions and receiver implemented; **not yet verified on the S24 Ultra** (no device in the build environment). Local LLM not yet integrated. |
| 2. Financial foundation | Done: DB, accounting engine, SMS engine, account discovery, de-dup, balance tracking. |
| 3. UI | Done: design system, onboarding, dashboard, accounts, transactions, review. Charts not yet. |
| 4. Planning | Mostly done: salary cycle, budget, obligations/installments/debts, goals, subscriptions. Virtual wallets not yet. |
| 5. Advanced intelligence | Partial: deterministic assistant with read-only tools, simulator, forecast. LLM, proactive alerts and health score not yet. |
| 6. Complementary | Not started: widgets, calendar, reports/charts, document import, export, backup. |
| 7. Personal launch | Partial: signed release APK, docs, CI. Device testing pending. |
