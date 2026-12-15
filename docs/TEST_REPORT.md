# Test report — v0.1.0 (2026-12-14)

Environment: Linux build container, JDK 21 (target 17), Gradle 8.14.3, AGP 8.7.3, Android SDK 35. **No Android device or emulator was available** (no KVM), so on-device behaviour, performance, battery and thermals are **not tested**.

## Results (actually executed)

| Suite | Tests | Failed |
|---|---|---|
| `engine/sms` FinancialMessageParserTest | 28 | 0 |
| `engine/accounting` AccountingTest | 15 | 0 |
| `app` PipelineIntegrationTest (Robolectric, real Room schema, in-memory, debug + release variants) | 1 ×2 | 0 |
| Android lint (debug) | — | 0 errors, 64 warnings (mostly newer dependency versions) |
| `assembleRelease` (R8, signed, arm64-v8a) | — | OK, ~10 MB |

Run with `./gradlew test :app:lintDebug`.

## Covered cases (spec §35)

| Case | Covered by |
|---|---|
| Two messages for the same transaction (SMS + share) | Accounting `smsAndNotificationForSameTxAreDuplicates`, integration |
| Two different transactions with the same amount | `sameAmountDifferentMerchantIsNotDuplicate`, `sameAmountSameMerchantHoursApartIsNotDuplicate` |
| Transfer between own accounts | Parser `internalTransfer`, accounting `internalTransferAndCardRepaymentAreNotExpenses` |
| Purchase then refund | `refund`, `purchaseThenRefundNetsToZero` |
| Purchase then cancellation | `reversal`, integration (EXTRA cancelled) |
| Purchase with international fees | `internationalPurchaseWithSarChargeAndFees`, `internationalFeesIncludedInExpense` |
| Pending then completed | `pendingHold`, `pendingThenCompletedIsCountedOnce` |
| Declined transaction | `declinedPurchase`, `declinedNotCounted` |
| Cash withdrawal then cash purchase | `atmWithdrawal`, `cashWithdrawalIsAMoveButAtmFeeIsExpense` |
| Credit-card purchase then repayment | `creditCardPayment`, `internalTransferAndCardRepaymentAreNotExpenses` |
| Salary deposit / non-salary deposit | `salaryDeposit`, `depositThatIsNotSalary` |
| Bank format variations | multiline Arabic, one-line Arabic with Arabic-Indic digits, English, mixed |
| Unknown bank | `unknownBankDiscovered` |
| OTP message | `otpIsDroppedWithoutContent`, `otpEnglish`, integration (body wiped) |
| Prompt-injection text in message | `promptInjectionDoesNotChangeAmountAndForcesReview` |
| Spoofed sender (phone number claiming a bank) | `phoneNumberSenderGoesToReview` |
| Out-of-order arrival / missing date | `reportedDateUsesYearFromReceivedTime`, `missingDateFallsBackToReceivedTime` |
| Reported vs computed balance mismatch | **Not covered** — computed balance not implemented yet |
| Backup/restore, reboot, permission loss, offline | **Not covered** — needs device / features not built yet |

## Accuracy metrics
No accuracy percentage is claimed: the test corpus is small and synthetic. A labelled corpus of the user's own (redacted) bank formats is needed to measure amount/type/bank/category accuracy and false-booking rate meaningfully.
