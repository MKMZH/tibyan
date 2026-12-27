# Changelog

All notable changes follow [Semantic Versioning](https://semver.org/).

## 0.16.1

- Budgets tab icon: wallet (was a piggy bank).
- Monthly report: single expenses bigger than the salary (min 5,000 SAR) are named separately and left out of the month-to-month comparison, which previously showed huge differences from one big payment.

## 0.16.0 — redesign, phase 1

- Design system: new palette (light/dark, WCAG-minded), money colours (income/expense/warning) as a theme local, spacing/radius tokens, tabular figures, lighter weights; flat cards with hairline borders instead of shadows.
- Navigation: الرئيسية / العمليات / التحليلات / الميزانيات / المزيد. New «المزيد» hub (assistant, banks & cards, installments & subscriptions, categories, rules, review, messages, AI, settings, about). The assistant opens from «اسأل تِبيان» on Home and from المزيد.
- Home: time-based greeting with optional name (Settings ← الملف الشخصي), main card (remaining, income, spending, days to salary, share of cycle income spent), quick numbers (today, available today, last 7 days, daily budget), spending trend with week/month/3 months/year and change vs the previous period, smart note, top categories with bars, last 5 operations.
- Charts: tap a bar to see its value; bars grow in on load; amounts follow «hide amounts».
- Transactions: «اليوم/أمس» headers with each day's spending; rows show category and time.

## 0.15.1

- Card repayments and ATM withdrawals show «−» in lists (money leaving the account), like other debits.

## 0.15.0

- Categories «إيجار البيت» (rent) and «سداد بطاقة ائتمانية» (credit_card), added for existing users too. With a main card, card repayments are categorised «سداد بطاقة ائتمانية» and count as spending (the card's own purchases are not shown); any repayment the user puts under that category counts too. Both are fixed items in the monthly plan. «إيجار»/Ejar merchants go to rent.

## 0.14.3

- Home «آخر العمليات» follows the main card (same scope as the transactions list and totals); other cards' operations no longer appear there.

## 0.14.2

- Another card's balance (e.g. a Visa paying a bill, «رصيد» in the message) no longer becomes the main account's balance. With a main card chosen, other cards without an account number stay separate accounts (not folded by «one account per bank» or the typed balance); a card folded by older versions is given its own account back. Re-analysis rebuilds balances read from messages (a typed balance stays), so the wrong figure is corrected after updating.

## 0.14.1

- Main card: only its own account counts. Another card at the same bank (its own card number on its account) no longer adds its balance to the budget or its purchases to the main card's lists.

## 0.14.0

- Planning: «خطة الصرف لهذا الشهر». Built from the previous salary cycle per category (one-off payments bigger than the salary left out). The user picks a saving (500 / 1,000 / 2,000 or any amount); fixed items stay, flexible spending is trimmed first (up to 40%), then essentials (up to 10%). Shows the cycle total, the daily amount for non-fixed spending, whether the target is reachable (else the most that is), and per category last → suggested with live progress this cycle. One tap reserves the amount from every salary (existing savings reserve, so the daily budget follows the plan).
- Salary notification adds this month's plan (target, cycle limit, per day).

## 0.13.1

- Parser: a date later than the SMS arrival is never used (falls back to arrival time); a date may no longer be "tomorrow". Re-analysis also refreshes the date of confirmed rows unless the user edited it. Fixes a purchase shown on the next day and missing from today's spending.
- Widget: on big sizes text, badge, stat boxes, progress bar and buttons scale with the widget (up to 1.5x) instead of leaving empty bands.

## 0.13.0

- Widget redesign: one size-aware layout. Small: amount + «+ مصروف». Taller: progress of this cycle's spending against its income. Large: «باقي لك اليوم» / «صرفت اليوم» boxes. Wider: «+ كاش» and «+ دخل» buttons that open the matching quick entry. Days badge, themed colours.
- Assistant: saving goals with an amount («ابغى خطه للمحافظة على 500 ريال في الراتب الجاي», «ادخار 500 …») get a concrete plan (set it aside on salary day, what stays per day, which flexible categories to trim).
- On-device AI: no longer rewrites answers the engine understood (it was adding wrong content); it answers only questions the engine did not understand, from a facts pack (salary, remaining, daily, top categories, typical month). Removed the few-shot example that leaked into answers.
- Home «الالتزامات القادمة» opens the installments page; the obligation dialog's delete button reads «حذف الالتزام».

## 0.12.3

- Fix: SAB «… بمبلغ (001) SAR 100.00 …» was read as 1.00 SAR. A number in brackets, or a zero-padded one, without a currency next to it is never the amount.
- Re-analysis now refreshes rows the user had confirmed or edited (keeps one row, corrects fields the user did not change, audit entry «system»), instead of keeping the old misread value.

## 0.12.2

- Fix: the 3/6-month forecast showed a monthly spending of ~110,000 SAR. One payment bigger than a month's income (a transfer to another account, a large purchase, a misread amount) inflated the average. Such single payments are now left out of the typical month (median of the last cycles) and listed under the forecast, each opening its transaction to check or exclude.

## 0.12.1

- Fix: the app closed (and came back at its lock screen) while the AI answered. The model now runs in its own process (`:llm`, bound with waived priority), so a native crash or a memory kill there never takes the app down; context capped at 1024 tokens to use less memory.
- Crash memory (`AiState`): a death during a GPU answer switches to the CPU; a second one switches the model off until «إعادة المحاولة».
- The assistant shows the engine's answer immediately and replaces it in place when the model's wording arrives (120 s timeout).

## 0.12.0

- Charts on «المصروفات»: spending per day against the daily budget, a category donut, and the last salary cycles.
- Optional on-device AI (beta): LiteRT-LM 0.20.1 runtime with Qwen3.5 2B (Apache-2.0, ~2 GB) downloaded on request from Hugging Face; GPU first, CPU fallback; thinking off. It only rewrites the engine's answer, and `AiGuard` rejects replies with numbers not in the facts, an unconditional "yes you can", loan advice or English text, falling back to the engine's answer. Prompt and guard were tested against the real model (LiteRT-LM Python runtime).
- Toolchain: Kotlin 2.3.21, AGP 8.13.2, KSP 2.3.15, Hilt 2.58 (+ kotlin-metadata-jvm 2.4.21), Room 2.8.4, coroutines 1.11. APK grows to ~31 MB (AI runtime).

## 0.11.1

- Widget redesign: larger, vertically centred text that grows with the widget size; today's budget worded («باقي لك اليوم…» / «تجاوزت ميزانية اليوم بـ…») instead of a bare negative number.
- Per-widget settings (on add and via long-press → Settings): theme (emerald / dark / light), what to show (both / remaining only / today only), and a «+ مصروف» button that opens quick entry.

## 0.11.0

- Planning is about the future: savings goals with progress and the monthly amount needed, «أقدر أشتري؟» (works from the remaining-until-salary figure, so no typed balance is needed) and a 3/6-month forecast from the average of the last complete salary cycles.
- Salary settings (pay day, weekend rule, savings and emergency reserves) moved to Settings.
- Manual obligations and detected subscriptions moved to the installments page («الأقساط والالتزامات»).

## 0.10.0

- Quick entry on Home: one tap to add an expense, cash spending, ATM withdrawal, income or a transfer (today / yesterday / 2 days ago). Bank-side entries count in «remaining until salary»; cash spending does not count twice.
- Balance updates itself: when a bank message about the main account carries its balance, that becomes the starting point automatically (newest of typed or reported).
- Notifications: after each purchase/income on the main account («صرفت 45 في KUDU • باقي لك اليوم 12»), a high-priority alert when today's budget is exceeded, a daily summary at 9:30 pm, and a once-per-salary report. Amounts only on an unlocked phone. Toggles in Settings.
- Home-screen widget: remaining until salary and today's budget (masked when «hide amounts» is on).
- Installments page: each lender (financing, Tabby, Tamara…) with the last payment, next expected date and the remaining balance read from the bank message; Home tile «أقساط الدورة».
- Report of the previous cycle on Home for 5 days after a salary.
- Long-press any transaction: change its category in one tap (learned for that shop) or exclude it.
- «All accounts» shows each move between your own accounts once.
- «What's new» after each update (all missed versions together, once), and the full history in About.

## 0.9.0

- Mandatory updates from the project's public GitHub releases: on every launch/return the app reads `update.json` from the latest release; a newer version shows a full-screen «حدّث التطبيق الآن» that blocks the app until installed (remembered offline). In-app download with SHA-256 check, then Android's installer; browser fallback. Only github.com links are accepted.
- `tools/release.sh` builds, signs and publishes a release with its manifest.
- Repository prepared for publishing: test fixtures and built-in merchant list use synthetic or public data only.

## 0.8.3

- Bottom bar: «حساباتي» moved to Settings; its place is now «المصروفات» (the spending screen).

## 0.8.2

- New app icon: a gold wallet with a sparkle on emerald (also used for themed/monochrome icons).

## 0.8.1

- Transactions: with a main card the list shows the main account only (chip «كل الحسابات» shows everything), so a wallet top-up and its return no longer appear six times across the bank and the wallet.
- Moves between the user's own accounts are named and signed: «شحن محفظة barq −», «تحويل وارد من حسابك +», «تحويل إلى حسابك −».

## 0.8.0

- Assistant is conversational: it keeps the topic, so short follow-ups work («قللها»، «ليش؟»، «والمطاعم؟»); new answers for «كيف وضعي / الخطة» (pace vs salary, biggest item, tip), «انصحني» (advice from the user's own numbers vs the 3-month average, installment share, subscriptions, today's overspend), cutting subscriptions (most expensive first, yearly saving, duplicate AI tools) and cutting a category; greetings and thanks; every answer offers one-tap follow-up questions; an unclear question gets the closest suggestions instead of a fixed list. Still fully on-device and rule-based: every figure comes from the accounting engine.
- Dark mode: text on the first-run screens used black on black; the default text colour now follows the theme everywhere.

## 0.7.2

- A mada/visa purchase is never classified as a transfer to a person, even at a shop registered under a person's name or when a rule says so; such shops become «التسوق». The person-name guess was removed.
- With a main card set, «مصروفات البطاقات» shows the whole main account like Home (financing installments, bills and transfers that carry no card number were missing), so both screens show the same totals; the header names the main card instead of «كل البطاقات».

## 0.7.1

- Transfers to people are labelled «حوالة إلى …» / «حوالة • …».
- «أكثر المتاجر صرفًا» lists shops only (no people, installments, Tabby/Tamara) with the amount aligned at the end.
- The bottom bar stays visible on every screen.
- With a main card set, «مصروفات البطاقات» shows that card only.
- Home tiles all have the same height.

## 0.7.0

- Main account: after the first import the app asks which card you spend from (credit cards are not offered). Every figure — remaining until salary, spending, categories, assistant — follows that card's account only: its income, its spending, repayments of the same bank's credit cards and top-ups of wallets from it. Other banks, wallets and cards are left out (see «مصروفات البطاقات»). Changing the main account clears the reference balance.
- Paired own transfers now remember their direction (in/out) so they count correctly on the main account.
- Automatic merchant classification: a built-in list of common Saudi merchants, name rules (markets, cafés, restaurants, pharmacies, fuel, salons, tailors, stationery…), people's names → transfers, and unknown shops → shopping instead of "other". New category «العناية الشخصية».
- Tapping a category in «مصروفات البطاقات» lists its transactions.
- Clearer filter bars (labelled rows, outlined chips with a check mark).
- The Home tab always returns to the home screen.
- Pay day on a weekend: Friday moves to Thursday, Saturday moves to Sunday.

## [0.6.2] — 2026-12-14
### Fixed
- A utility "bill issued" notice that mentioned "pay with Al Rajhi points" was booked as an Al Rajhi purchase. Institutions are now identified by sender ID only (never by a bank name in the text), and "bill issued / reminder" wordings are notices.
### Added
- Automatic re-analysis in the background after every app update (keeps manual/edited transactions, learned rules and the reference balance).

 — 2026-12-14
### Changed
- No manual steps for predictable outcomes: large amounts are recorded (flagged only); foreign amounts without a SAR figure get an estimated SAR value from built-in approximate rates (marked "estimated"); older review rows with these reasons are resolved automatically when the app opens.
- One current account per bank/wallet, merged automatically (credit cards/BNPL stay separate). Removed the merge button and the "accounts awaiting confirmation" banner.

 — 2026-12-14
### Changed
- One method, no mode choice: spending is always salary-to-salary; the remaining figure = carry-over from before the salary + money in since − money out since − obligations/reserves. The balance is typed once ever; the carry-over is derived from it and every later movement (same cash rules as the salary view) keeps it current across cycles.
- Home shows "salary … • carried over …"; Settings shows the reference balance with an option to reset it.
### Fixed
- Refunds/reversals reduce money out instead of counting as income in the cash view.

 — 2026-12-14
### Fixed (from real-world diagnostics)
- «سداد فاتورة … بطاقة:XXXX;فيزا» is a bill paid WITH the credit card (card debt), not a card repayment; it no longer reduces the salary cash.
- Money moved from a credit card into the user's account («تحويل من بطاقة … الى حساب») now adds to the salary cash.

 — 2026-12-14
### Added
- Diagnostics: the "remaining from salary" cash view row by row (+/−), and redacted message text of payment/transfer rows (long numbers and people's names masked).

 — 2026-12-14
### Fixed
- With a main card chosen, "remaining from salary" ignored credit-card repayments and other cash leaving the salary account (they mention another card number). The main card now filters spending statistics only; the salary cash view always counts every outflow since the salary.

 — 2026-12-14
### Changed
- Salary-to-salary cycle is the default view: the Home figure, spending tile ("cycle spending since …"), smart note and the assistant's "this month" questions all use the current salary cycle. No balance entry needed; the balance prompt is hidden in this mode (still available via Settings → auto/balance).

 — 2026-12-14
### Added
- One-step "type your current balance" on the Home card: picks the main current account, folds the same bank's other current accounts into it (credit cards stay separate), records the balance now and switches the budget to the running balance.

 — 2026-12-14
### Fixed (from a diagnostics report)
- Credit-card repayments («سداد … بطاقة») were booked as bills; they are card repayments now, also when the card is known to be a credit card.
- Amounts like "1234.56" were read as card number "1234".
- Tamara/Tabby's own installment messages double-counted the bank's debit; they are notices now.
- Money moved between the user's own accounts (Al Rajhi ↔ Barq …) was income at one end and spending at the other; same amount within an hour between two accounts is now an internal move.
- "Merge accounts" no longer folds credit cards/BNPL into the current account.
### Added
- Running balance: confirm a balance once; the app adds every later movement automatically.
- Budget mode "auto" (default): running balance when confirmed, otherwise salary-based.
- Salary mode is a cash view: money in since the salary − money out (debit purchases, transfers, installments, card repayments); credit-card purchases count when the card is repaid. Deficit wording explains it comes from money held before the salary.

 — 2026-12-14
### Added
- Full diagnostics report (Settings → About): the exact Home calculation, every income/spending row of the current cycle with type, amount, merchant, card, bank and flags, rows not counted and why, salary candidates, card owners and accounts. People's names are masked; no message text or OTPs. Previewed, then shared as a .txt file.

 — 2026-12-14
### Added
- Salary-based budget (new default): the cycle starts on the day the salary actually arrives; available-to-spend = income since the salary − net spending since then − unpaid obligations − reserves. No balance confirmation needed. Balance-based mode remains in Settings.
- Salary detection without the word «راتب»: the largest incoming payment (≥1,500 SAR) near pay day that repeats (±15%) about a month earlier.
- Home card shows the salary amount/date it is based on; tapping it shows the full calculation.
### Changed
- With a main card, card-less movements on any account of that card's bank (salary, transfers, installments) are included; other cards never are.

 — 2026-12-14
### Fixed
- An Al Rajhi card was labelled "D360" / "Barq" because those wallets' top-up messages mention the funding card. Wallet top-ups no longer carry the funding card; each card is owned by the bank where it is used for purchases, and mentions of it in other banks' messages are detached. The main-card scope uses only the owner bank's account.
- Card pickers hide cards seen fewer than 3 times (old/replaced cards, one-off mentions).

 — 2026-12-14
### Added
- Main card (Settings): when chosen, the dashboard, salary-cycle budget, available-to-spend, subscriptions and the assistant use only that card's transactions plus card-less debits on its own account. Other cards are never mixed in. The Home card shows which card is in effect.

 — 2026-12-14
### Fixed
- The "uncategorised merchants" list included wallet top-ups and internal moves (e.g. Barq); only real spending is listed now.

 — 2026-12-14
### Added
- "Classify all merchants": export the list of uncategorised merchants (names only, no amounts or card numbers), then paste rules back ("STORE => category"); rules apply to all past and future transactions and stay editable.
- More built-in merchants: Lovable, Cursor, GitHub, Notion, Canva, Adobe, Microsoft, EA, Roblox, Supercell, Dokan, Salla, Zid.

 — 2026-12-14
### Changed
- Accounts screen grouped by bank, with "merge into one account" per bank and a collapsed "rare numbers" section (≤2 transactions, no balance) that can be hidden in one tap.
- The Home banner only counts discovered accounts that matter (a balance or ≥3 transactions).

 — 2026-12-14
### Fixed
- Phone numbers (e.g. "اتصل بـ 8001160131") were read as 8-billion amounts: "بـ" is no longer an amount label, long digit runs without currency are never amounts, sanity cap lowered to 100M SAR.
- Phantom accounts: a message from one bank mentioning another bank's card/account (top-up from card, transfer from account) no longer creates an account at the wrong bank; existing ones are folded automatically.

 — 2026-12-14
### Fixed (second batch of redacted samples)
- "خصم تمويل" is an installment; any single debit ≥ 20,000 SAR goes to review.
- Wallet top-ups (Barq "Money Added", bank purchases at Barq/STC Pay/urpay/tiqmo) are internal moves, not spending.
- Al Rajhi short "تحويل / اليكترون … الى:1234" layouts are outgoing transfers; to one of the user's own account numbers they become internal transfers.
- New-device notices and Tamara/Tabby refund notices are informational.
- Declined transactions never need review (they are never counted).
- Numbers glued to Latin letters ("S24", "M3") are not amounts.
- Foreign amounts without a SAR figure (e.g. EUR) consistently go to review instead of being guessed.

 — 2026-12-14
### Fixed (from redacted review samples)
- Ads: senders ending in "-AD" and "terms and conditions" phrasing are promotions.
- Numeric short-code senders (900, 808808 …) are service receipts, not bank messages (prevents double counting).
- Card statements, Tasaheel installment-plan setup, card activation and maintenance notices are informational.
- "بطاقة ائتمانية:تحويل من بطاقة … الى حساب" is an internal transfer (not spending); the card is classified as a credit card and its "رصيد" is available credit, never cash.
- Financing installment: "المبلغ المتبقي" and "إجمالي المبلغ المستحق" lines are no longer read as extra amounts.
- Dates with one-digit day/month ("26/9/5").
- "الاثنين" was matched as the currency «ين»; Arabic currency names now need word boundaries.
- USD-only purchases are estimated in SAR at the 3.75 peg (shown as estimated).
- Cards ending "المنتهية بـ 1234" are read as card numbers, not amounts.

 — 2026-12-14
### Fixed
- Al Rajhi OTP wordings («رمز مؤقت:…», «الرمز:…», «بعدم مشاركة الرمز») were booked as transactions and sent to review. Any labelled code is now treated as OTP and its text is wiped (re-analysis also wipes previously stored ones).
### Added
- "Prepare redacted samples": distinct layouts of messages still in review with every digit masked, previewed before sharing.

 — 2026-12-14
### Added
- Card spending screen: pick a card (or all cards) and a period (salary cycle, this/last month, 3 months, year) to see net spending, daily average, refunds, categories, top merchants and that card's transactions. Reachable from the Home "month spending" tile and from Accounts.

 — 2026-12-14
### Fixed
- Hundreds of false review items and "discovered accounts": notices from stores, delivery apps, telecom and government services that mention an amount were treated as unknown banks. A sender that is not a known institution and gives no card/account evidence is now ignored (the bank's own message records the payment, so this also prevents double counting).
### Added
- "Re-analyse all messages" (Import screen): re-runs stored messages through the current engine, keeping manual/edited transactions, confirmed accounts and learned rules.
- Review screen grouped by source with "approve all" / "exclude all" (with confirmation).
- More institutions: GIB (meem), Emirates NBD, Barq, tiqmo.

 — 2026-12-14
### Fixed
- "Available to spend" could be hugely inflated: balances from auto-discovered, unconfirmed accounts (duplicates, old/closed accounts, financing figures) were summed. Only user-confirmed accounts now count; tapping the card on Home shows exactly which balances were counted and which were not, and why.
- Financing/loan "remaining" amounts are no longer treated as a liquid balance.
- Al Rajhi layouts: card after «عبر», account after «من»/«الى», merchant glued to «لـ», Samsung Pay.
- Learned category rules now apply across branches of the same merchant ("PANDA 178" = "PANDA 52").
- A card and its account seen in the same message are linked to one account instead of two.

 — 2026-12-14
### Added
- Deterministic Arabic/English bank SMS engine: Arabic-Indic digits, multi-currency, OTP/promo filtering, open institution discovery, confidence + evidence.
- Accounting engine: effect rules, de-duplication, pending→completed, refunds/reversals, salary cycle with weekend shift, daily budget, recurring-payment detection.
- Encrypted Room/SQLCipher database with Keystore-wrapped key; audit log; learned merchant rules.
- SMS receiver and resumable inbox import (WorkManager); share/paste intake.
- Compose UI (RTL, IBM Plex Sans Arabic, emerald/gold, AMOLED dark): onboarding, lock, dashboard, transactions + search, detail/edit, review queue, accounts (confirm/merge/balance), planning (budget, obligations, goals, subscriptions, purchase simulator), assistant, settings, categories, rules, memory, AI center, about.
- Tests: 28 parser, 15 accounting, 1 end-to-end Robolectric integration.
