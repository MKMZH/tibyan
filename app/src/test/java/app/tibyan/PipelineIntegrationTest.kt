package app.tibyan

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.tibyan.data.Categories
import app.tibyan.data.IngestionPipeline
import app.tibyan.data.LedgerRepository
import app.tibyan.data.RIYADH
import app.tibyan.data.SettingsRepository
import app.tibyan.data.db.TibyanDatabase
import app.tibyan.engine.sms.RawMessage
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import app.tibyan.data.toMillis
import app.tibyan.data.toLedger
import app.tibyan.data.db.owners
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/**
 * End-to-end on the real Room schema (in-memory, without SQLCipher which needs the device's native
 * library): queue -> parse -> account discovery -> categorise -> de-dup -> ledger -> budget snapshot.
 * All messages are synthetic.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class PipelineIntegrationTest {
    private lateinit var db: TibyanDatabase
    private lateinit var ledger: LedgerRepository
    private lateinit var pipeline: IngestionPipeline
    private val now = LocalDateTime.now(RIYADH).withHour(12).withMinute(0)

    @Before fun setUp() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, TibyanDatabase::class.java).allowMainThreadQueries().build()
        val settings = SettingsRepository(ctx)
        settings.update { it.copy(payDay = 27, savingsReserveMinor = 0, emergencyReserveMinor = 0, budgetMode = "balance", primaryCard = null, anchorBalanceMinor = null, anchorAt = null) }
        ledger = LedgerRepository(db, settings)
        pipeline = IngestionPipeline(db, ledger)
        db.categories().insertAll(Categories.defaults)
    }

    @After fun tearDown() = db.close()

    private suspend fun feed(sender: String, body: String, minutesAgo: Long = 0, source: RawMessage.Source = RawMessage.Source.SMS) =
        pipeline.enqueue(RawMessage(sender, body, now.minusMinutes(minutesAgo), source))

    @Test fun fullFlow() = runBlocking {
        val ts = now.toLocalDate().toString() // yyyy-MM-dd for synthetic message dates
        feed("AlRajhiBank", "شراء عبر نقاط البيع\nبطاقة: 4821;مدى\nمبلغ: 45.50 SAR\nلدى: STARBUCKS RIYADH\nفي: $ts 11:50\nالرصيد المتاح: 5,000.00 SAR", 10)
        // Same transaction shared again from another channel a minute later (different text → different fingerprint).
        feed("AlRajhiBank", "Purchase POS\nCard **4821 mada\nAmount SAR 45.50\nAt: STARBUCKS RIYADH\n$ts 11:51", 9, RawMessage.Source.SHARE)
        // Exact same SMS re-imported: rejected at the queue.
        val again = feed("AlRajhiBank", "شراء عبر نقاط البيع\nبطاقة: 4821;مدى\nمبلغ: 45.50 SAR\nلدى: STARBUCKS RIYADH\nفي: $ts 11:50\nالرصيد المتاح: 5,000.00 SAR", 10)
        assertFalse(again)
        feed("AlRajhiBank", "رمز التحقق: 551234 لا تشارك الرمز", 8)
        feed("+966500000000", "مصرف الراجحي: شراء بمبلغ 900 ريال بطاقة 1234", 7)
        feed("AlRajhiBank", "شراء\nبطاقة: 4821\nمبلغ: 120 SAR\nلدى: EXTRA\nفي: $ts 11:55", 6)
        feed("AlRajhiBank", "تم إلغاء عملية الشراء\nبطاقة: 4821\nمبلغ: 120 SAR\nلدى: EXTRA\nفي: $ts 11:58", 3)

        val out = pipeline.processQueue()
        assertEquals(1, out.duplicates)
        assertEquals(1, out.review)

        // OTP body was wiped.
        val all = db.transactions().all()
        assertTrue(all.none { it.merchant?.contains("551234") == true })
        val otpRows = db.messages().queued(100) // nothing left queued
        assertTrue(otpRows.isEmpty())

        // Account discovered with its balance.
        val acct = db.accounts().all().single { it.institutionId == "alrajhi" }
        assertEquals("4821", acct.cardLast4)
        assertEquals(500000L, acct.reportedBalanceMinor)

        // Categorised from built-in hints.
        assertEquals("cafes", all.first { it.merchant == "STARBUCKS RIYADH" && !it.excluded }.category)

        // Today's net spending: 45.50 (duplicate excluded, EXTRA purchase cancelled, phone-sender in review).
        // Auto-discovered balance must NOT count until the user confirms the account.
        val before = ledger.snapshot(now)
        assertEquals(4550L, before.todaySpentMinor)
        assertEquals(null, before.liquidMinor)
        assertEquals(null, before.budget)
        assertEquals(1, before.uncountedAccounts.size)
        db.accounts().update(acct.copy(confirmed = true))
        val snap = ledger.snapshot(now)
        assertNotNull(snap.budget)
        assertEquals(500000L, snap.liquidMinor)

        // Learning: user recategorises STARBUCKS -> restaurants; the next STARBUCKS purchase follows.
        val sb = all.first { it.merchant == "STARBUCKS RIYADH" && !it.excluded }
        ledger.edit(sb, sb.copy(category = "restaurants"))
        feed("AlRajhiBank", "شراء\nبطاقة: 4821\nمبلغ: 30 SAR\nلدى: STARBUCKS RIYADH\nفي: $ts 11:59", 1)
        pipeline.processQueue()
        val next = db.transactions().all().first { it.amountMinor == 3000L }
        assertEquals("restaurants", next.category)
        // Same chain, different branch number -> same learned rule.
        feed("AlRajhiBank", "شراء PoS\nعبر4821;مدى\nبـSR 12.00\nلـSTARBUCKS RIYADH 22\n$ts 11:59".replace("$ts", ts), 0)
        pipeline.processQueue()
        assertEquals("restaurants", db.transactions().all().first { it.amountMinor == 1200L }.category)
        assertEquals(1, db.rules().all().size)
    }

    @Test fun notificationsFromStoresCreateNothing_andReanalysisKeepsUserWork() = runBlocking {
        val ts = now.toLocalDate().toString()
        feed("Jahez", "تم الدفع بنجاح لطلبك رقم 88213 بقيمة 45.50 ريال", 30)
        feed("STC", "تم استلام مبلغ 230 ريال لسداد فاتورتك", 29)
        feed("NoonPromo", "خصم 50 ريال على طلبك القادم", 28)
        feed("AlRajhiBank", "شراء PoS\nعبر9001;مدى\nبـSR 45.50\nلـJAHEZ\n$ts 11:20", 27)
        pipeline.processQueue()
        assertEquals(1, db.accounts().all().count { it.kind != app.tibyan.data.db.AccountKind.CASH })
        assertEquals(0, db.transactions().all().count { it.needsReview })
        assertEquals(1, db.transactions().all().size)

        // User edits a transaction and confirms the account, then re-analyses everything.
        val t = db.transactions().all().single()
        ledger.edit(t, t.copy(category = "restaurants"))
        val acct = db.accounts().all().first { it.institutionId == "alrajhi" }
        db.accounts().update(acct.copy(confirmed = true))
        pipeline.resetForReanalysis()
        pipeline.processQueue()
        val after = db.transactions().all()
        // Edited row kept; re-parsed copy recognised as its duplicate, so still counted once.
        assertEquals(1, after.count { !it.excluded })
        assertEquals("restaurants", after.first { !it.excluded }.category)
        assertTrue(db.accounts().all().any { it.id == acct.id && it.confirmed })
        assertEquals(45_50L, ledger.snapshot(now).todaySpentMinor)
    }

    @Test fun spendingPerCard() = runBlocking {
        val ts = now.toLocalDate().toString()
        feed("AlRajhiBank", "شراء PoS\nعبر1111;مدى\nبـSR 100.00\nلـPANDA 1\n$ts 10:00", 50)
        feed("AlRajhiBank", "شراء PoS\nعبر2222;مدى\nبـSR 40.00\nلـALDREES 9\n$ts 10:30", 40)
        feed("AlRajhiBank", "شراء PoS\nعبر1111;مدى\nبـSR 25.00\nلـKUDU\n$ts 11:00", 30)
        pipeline.processQueue()
        val cards = db.transactions().observeCards().first().map { it.last4 }.toSet()
        assertEquals(setOf("1111", "2222"), cards)
        val from = now.toLocalDate().atStartOfDay()
        val c1 = db.transactions().observeByCard("1111", from.toMillis(), from.plusDays(1).toMillis()).first()
        val s1 = app.tibyan.engine.accounting.Summaries.summarize(c1.map { it.toLedger() }, from, from.plusDays(1))
        assertEquals(12_500L, s1.netExpenseMinor)
    }

    @Test fun rajhiOtpNeverBookedAndBodyWiped() = runBlocking {
        feed("AlRajhiBank", "رمز مؤقت:1234\nلـ:تحويل داخلي - التطبيق\nالمبلغ:SAR 71.00", 5)
        feed("AlRajhiBank", "ننصح بعدم مشاركة الرمز لحمايتك من الاحتيال\nالرمز:654321\nبطاقة:*9001\nمبلغ:SAR 69.00\nلدى:dokan.sa", 4)
        pipeline.processQueue()
        assertEquals(0, db.transactions().all().size)
        assertEquals(0, db.messages().reviewSamples().size)
    }

    @Test fun creditCardBalanceNeverCountsAsCash() = runBlocking {
        val d = now.toLocalDate()
        val ts = "${d.year % 100}/${d.monthValue}/${d.dayOfMonth}"
        feed("AlRajhiBank", "شراء انترنت\nبطاقة:9002 ;فيزا\nمبلغ: 75 SAR\nلدى:OPENAI *C\nرسوم وضريبة: 2.07 SAR\nاجمالي المبلغ المستحق: 77.07 SAR\nرصيد:12000.00 SAR\nفي:$ts 09:00", 60)
        feed("AlRajhiBank", "بطاقة ائتمانية:تحويل\nمن بطاقة:9002;فيزا\nالى حساب:7700\nمبلغ:SR 500.00\n$ts 10:00", 50)
        pipeline.processQueue()
        val card = db.accounts().all().single { it.cardLast4 == "9002" }
        assertEquals(app.tibyan.data.db.AccountKind.CREDIT_CARD, card.kind)
        db.accounts().update(card.copy(confirmed = true))
        val snap = ledger.snapshot(now)
        assertEquals(null, snap.liquidMinor)          // available credit is not cash
        assertEquals(7707L, snap.todaySpentMinor)     // 75 + 2.07 fees; the 500 transfer is not spending
    }

    @Test fun transferToOwnAccountIsInternal_andWalletTopUpNotSpending() = runBlocking {
        val d = now.toLocalDate()
        val ts = "${d.year % 100}/${d.monthValue}/${d.dayOfMonth}"
        feed("AlRajhiBank", "حوالة واردة\nمبلغ:SAR 100\nالى:5501\n$ts 08:00", 90)       // reveals own account 5501
        feed("AlRajhiBank", "تحويل\nالى:5501\nمبلغ:SR 300.00\n$ts 09:00", 80)              // to own account
        feed("AlRajhiBank", "تحويل\nالى:8888\nمبلغ:SR 50.00\n$ts 09:30", 70)               // to someone else
        feed("AlRajhiBank", "شراء انترنت\nبطاقة:9001;مدى\nمن:7700\nمبلغ:SAR 250.50\nلدى:Barq\nفي:$ts 10:00", 60)
        pipeline.processQueue()
        val txs = db.transactions().all()
        assertEquals("INTERNAL_TRANSFER", txs.first { it.amountMinor == 30000L }.type)
        assertEquals("TRANSFER_OUT", txs.first { it.amountMinor == 5000L }.type)
        assertEquals(5000L, ledger.snapshot(now).todaySpentMinor)   // only the transfer to someone else
    }

    @Test fun otherBankMentioningMyCardDoesNotCreatePhantomAccount() = runBlocking {
        val d = now.toLocalDate()
        val ts = "${d.year % 100}/${d.monthValue}/${d.dayOfMonth}"
        repeat(3) { i -> feed("AlRajhiBank", "شراء PoS\nعبر9001;مدى\nبـSR ${10 + i}.00\nلـSHOP$i\n$ts 0$i:00", 100L - i) }
        feed("D360", "تم إضافة مبلغ إلى حسابك\nمبلغ: 200 SAR\nمن بطاقة: **9001\n2026-12-01 10:00", 50)
        pipeline.processQueue()
        val visible = db.accounts().all().filter { it.mergedIntoId == null && it.kind != app.tibyan.data.db.AccountKind.CASH }
        assertTrue(visible.none { it.institutionId == "d360" && it.cardLast4 == "9001" })
        assertTrue(visible.any { it.institutionId == "alrajhi" && it.cardLast4 == "9001" })
    }

    @Test fun mergingBankAccountsKeepsFutureMessagesTogether() = runBlocking {
        val d = now.toLocalDate()
        val ts = "${d.year % 100}/${d.monthValue}/${d.dayOfMonth}"
        feed("AlRajhiBank", "شراء PoS\nعبر1111;مدى\nبـSR 10.00\nلـA\n$ts 08:00", 90)
        feed("AlRajhiBank", "شراء PoS\nعبر2222;مدى\nبـSR 20.00\nلـB\n$ts 08:10", 80)
        pipeline.processQueue()
        val rajhi = db.accounts().all().filter { it.institutionId == "alrajhi" }
        assertEquals(2, rajhi.size)
        ledger.mergeAccounts(rajhi[1], rajhi[0])
        feed("AlRajhiBank", "شراء PoS\nعبر2222;مدى\nبـSR 30.00\nلـC\n$ts 08:20", 70)
        pipeline.processQueue()
        assertTrue(db.transactions().all().all { it.accountId == rajhi[0].id })
        assertEquals(1, db.accounts().all().count { it.institutionId == "alrajhi" && it.mergedIntoId == null })
        // Per-card view still separates them.
        assertEquals(2, db.transactions().all().count { it.cardLast4 == "2222" })
    }

    @Test fun exportUnclassifiedThenImportRules() = runBlocking {
        val d = now.toLocalDate()
        val ts = "${d.year % 100}/${d.monthValue}/${d.dayOfMonth}"
        feed("AlRajhiBank", "شراء PoS\nعبر1111;مدى\nبـSR 10.00\nلـMYSTERY SHOP 12\n$ts 08:00", 90)
        feed("AlRajhiBank", "شراء PoS\nعبر1111;مدى\nبـSR 15.00\nلـMYSTERY SHOP 7\n$ts 08:30", 80)
        feed("AlRajhiBank", "شراء PoS\nعبر1111;مدى\nبـSR 20.00\nلـABC TRADING\n$ts 09:00", 70)
        feed("AlRajhiBank", "شراء انترنت\nبطاقة:1111;مدى\nمبلغ:SAR 100.00\nلدى:barq\nفي:$ts 09:10", 65)   // top-up: not listed
        pipeline.processQueue()
        // Unknown shops are classified automatically as general shopping: nothing left unclassified.
        assertTrue(ledger.unclassifiedMerchants().isEmpty())
        assertEquals(setOf("shopping"), db.transactions().all().filter { it.type != "INTERNAL_TRANSFER" }.map { it.category }.toSet())
        val r = ledger.importRules("MYSTERY SHOP => grocery\nABC TRADING | التسوق\nbad line\nX => nonexistent")
        assertEquals(2, r.applied)
        assertEquals(listOf("nonexistent"), r.unknownCategory)
        assertTrue(ledger.unclassifiedMerchants().isEmpty())
        assertEquals(setOf("grocery", "shopping"), db.transactions().all().filter { it.type != "INTERNAL_TRANSFER" }.map { it.category }.toSet())
        assertEquals("INTERNAL_TRANSFER", db.transactions().all().single { it.merchant == "barq" }.type)
    }

    @Test fun mainCardScopesAllFigures() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val settings = SettingsRepository(ctx)
        val d = now.toLocalDate()
        val ts = "${d.year % 100}/${d.monthValue}/${d.dayOfMonth}"
        // Main debit card 1111 on account 7700 (linked by a message that shows both).
        feed("AlRajhiBank", "شراء انترنت بـ10 SR\nعبر1111;مدى\nمن7700\nلـSHOP A\n$ts 08:00", 90)
        feed("AlRajhiBank", "شراء PoS\nعبر1111;مدى\nبـSR 20.00\nلـSHOP B\n$ts 08:10", 85)
        feed("AlRajhiBank", "تحويل\nالى:8888\nمبلغ:SR 50.00\nمن:7700\n$ts 08:20", 80)       // from the card's account
        feed("AlRajhiBank", "شراء PoS\nعبر2222;مدى\nبـSR 300.00\nلـOTHER CARD\n$ts 08:30", 75)  // other card
        pipeline.processQueue()
        assertEquals(38000L, ledger.snapshot(now).todaySpentMinor)
        settings.update { it.copy(primaryCard = "1111") }
        assertEquals(8000L, ledger.snapshot(now).todaySpentMinor)        // 10 + 20 + 50, not the 300 of the other card
        assertEquals("1111", ledger.snapshot(now).primaryCard)
        settings.update { it.copy(primaryCard = null) }
    }

    @Test fun cardBelongsToTheBankWhereItBuys() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val settings = SettingsRepository(ctx)
        val d = now.toLocalDate()
        val ts = "${d.year % 100}/${d.monthValue}/${d.dayOfMonth}"
        repeat(3) { i -> feed("AlRajhiBank", "شراء PoS\nعبر9001;مدى\nبـSR ${10 + i}.00\nلـSHOP$i\n$ts 0$i:00", 200L - i) }
        repeat(5) { i -> feed("barq app", "Money Added to your Barq wallet\namount: ${50 + i}.0 SAR\nvia: Card\ncard number: **9001, mada\n${d} 1$i:00", 150L - i) }
        repeat(5) { i -> feed("D360", "تم إضافة مبلغ إلى حسابك\nمبلغ: ${100 + i} SAR\nمن بطاقة: **9001\n${d} 2$i:00", 100L - i) }
        pipeline.processQueue()
        val owners = db.transactions().cardUsage().owners()
        assertEquals(listOf("alrajhi"), owners.filter { it.last4 == "9001" }.map { it.institutionId })
        assertTrue(db.transactions().all().filter { it.cardLast4 == "9001" }.all { t -> db.accounts().byId(t.accountId!!)!!.institutionId == "alrajhi" })
        settings.update { it.copy(primaryCard = "9001") }
        assertEquals(3300L, ledger.snapshot(now).todaySpentMinor)   // 10+11+12, no D360/Barq movements
        settings.update { it.copy(primaryCard = null) }
    }

    @Test fun salaryModeDeductsSpendingFromSalary() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val settings = SettingsRepository(ctx)
        val pay = now.toLocalDate().minusDays(3)
        settings.update { it.copy(budgetMode = "salary", payDay = pay.dayOfMonth, shiftWeekendEarlier = false) }
        fun d(x: java.time.LocalDate) = "${x.year % 100}/${x.monthValue}/${x.dayOfMonth}"
        val prev = pay.minusMonths(1)
        // Salary message WITHOUT the word "راتب" (recognised because it repeats monthly with the same amount).
        feed("AlRajhiBank", "حوالة واردة\nمبلغ:SAR 10000\nالى:5501\n${d(prev)} 06:00", java.time.temporal.ChronoUnit.MINUTES.between(prev.atTime(6, 0), now))
        feed("AlRajhiBank", "حوالة واردة\nمبلغ:SAR 10000\nالى:5501\n${d(pay)} 06:00", java.time.temporal.ChronoUnit.MINUTES.between(pay.atTime(6, 0), now))
        feed("AlRajhiBank", "شراء PoS\nعبر9001;مدى\nبـSR 400.00\nلـSHOP\n${d(pay.plusDays(1))} 12:00", java.time.temporal.ChronoUnit.MINUTES.between(pay.plusDays(1).atTime(12, 0), now))
        feed("AlRajhiBank", "بطاقة ائتمانية:تحويل\nمن بطاقة:9002;فيزا\nالى حساب:5501\nمبلغ:SR 500.00\n${d(pay.plusDays(1))} 13:00", java.time.temporal.ChronoUnit.MINUTES.between(pay.plusDays(1).atTime(13, 0), now))
        pipeline.processQueue()
        val snap = ledger.snapshot(now)
        assertEquals(1_000_000L, snap.salaryMinor)
        assertEquals(pay, snap.salaryDate)
        assertEquals(pay, snap.cycleStart)
        assertNotNull(snap.budget)
        assertEquals(1_000_000L + 50_000L - 40_000L, snap.budget!!.freeToSpendMinor)   // + 500 moved from credit card into the account
        settings.update { it.copy(budgetMode = "balance", payDay = 27, shiftWeekendEarlier = true) }
    }

    @Test fun diagnosticsReportMasksPeople() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val d = now.toLocalDate()
        val ts = "${d.year % 100}/${d.monthValue}/${d.dayOfMonth}"
        feed("SAB", "حوالة محلية صادرة\nمن حساب: **1122\nإلى: سارة\nالمبلغ: 1,000 SAR\n$ts 08:00", 60)
        feed("AlRajhiBank", "شراء PoS\nعبر9001;مدى\nبـSR 25.00\nلـKUDU\n$ts 09:00", 50)
        pipeline.processQueue()
        val r = app.tibyan.data.Diagnostics(db, ledger, SettingsRepository(ctx)).report()
        assertTrue(r.contains("KUDU"))
        assertTrue(r.contains("→س***"))
        assertFalse(r.contains("سارة"))
        assertTrue(r.contains("--- calculation ---"))
        assertTrue(r.contains("--- REMAINING ("))
        assertTrue(r.contains("إلى: ***"))   // person's name masked in message text too
    }

    private fun ago(t: java.time.LocalDateTime) = java.time.temporal.ChronoUnit.MINUTES.between(t, now)
    private fun dd(x: java.time.LocalDate) = "${x.year % 100}/${x.monthValue}/${x.dayOfMonth}"

    @Test fun runningBalanceAfterOneConfirmation() = runBlocking {
        val d = now.toLocalDate()
        feed("AlRajhiBank", "شراء PoS\nعبر9001;مدى\nبـSR 10.00\nلـA\n${dd(d)} 06:00", ago(d.atTime(6, 0)))
        pipeline.processQueue()
        val acct = db.accounts().all().first { it.cardLast4 == "9001" }
        // User confirms 1,000 SAR at 07:00, then life goes on.
        db.accounts().update(acct.copy(confirmed = true, reportedBalanceMinor = 100_000, reportedBalanceAt = d.atTime(7, 0).toMillis(), balanceType = "MANUAL"))
        feed("AlRajhiBank", "شراء PoS\nعبر9001;مدى\nبـSR 100.00\nلـB\n${dd(d)} 08:00", ago(d.atTime(8, 0)))
        feed("AlRajhiBank", "شراء انترنت بـ50 SR\nعبر9001;مدى\nمن7700\nلـC\n${dd(d)} 09:00", ago(d.atTime(9, 0)))
        pipeline.processQueue()
        assertEquals(85_000L, ledger.snapshot(now).liquidMinor)   // 1000 − 100 − 50 (the 10 before confirmation is ignored)
    }

    @Test fun movesBetweenOwnAccountsAreNotIncomeOrSpending() = runBlocking {
        val d = now.toLocalDate()
        feed("AlRajhiBank", "تحويل\nالى:8888\nمبلغ:SR 50.00\nمن:7700\n${dd(d)} 09:19", ago(d.atTime(9, 19)))
        feed("barq app", "تم إيداع 50 SAR في محفظتك", ago(d.atTime(9, 20)))
        pipeline.processQueue()
        val txs = db.transactions().all()
        assertTrue(txs.all { it.type == "INTERNAL_TRANSFER" })
        assertEquals(0L, ledger.snapshot(now).todaySpentMinor)
    }

    @Test fun salaryCashViewCountsCardRepaymentNotCardPurchases() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val settings = SettingsRepository(ctx)
        val pay = now.toLocalDate().minusDays(3)
        settings.update { it.copy(budgetMode = "salary", payDay = pay.dayOfMonth, shiftWeekendEarlier = false) }
        feed("AlRajhiBank", "إيداع راتب\nالمبلغ: 10,000.00 ريال\nإلى حساب: **5501\n${dd(pay)} 06:00", ago(pay.atTime(6, 0)))
        // credit card is known as credit (statement/transfer wording) then used for a purchase
        feed("AlRajhiBank", "بطاقة ائتمانية:تحويل\nمن بطاقة:9002;فيزا\nالى حساب:5501\nمبلغ:SR 1.00\n${dd(pay)} 07:00", ago(pay.atTime(7, 0)))
        feed("AlRajhiBank", "شراء انترنت\nبطاقة:9002 ;فيزا\nمبلغ: 300 SAR\nلدى:SHOP\nفي:${dd(pay.plusDays(1))} 10:00", ago(pay.plusDays(1).atTime(10, 0)))
        feed("AlRajhiBank", "سداد بطاقة\nبطاقة:9002;فيزا\nمبلغ:SAR 1400\n${dd(pay.plusDays(1))} 11:00", ago(pay.plusDays(1).atTime(11, 0)))
        feed("AlRajhiBank", "شراء PoS\nعبر9001;مدى\nبـSR 200.00\nلـGROCER\n${dd(pay.plusDays(1))} 12:00", ago(pay.plusDays(1).atTime(12, 0)))
        pipeline.processQueue()
        val snap = ledger.snapshot(now)
        assertEquals(1_000_000L + 100L, snap.cashInMinor)               // salary + 1 SAR moved from the credit card
        assertEquals(140_000L + 20_000L, snap.cashOutMinor)          // repayment + debit purchase; card purchase is debt
        assertEquals(1_000_100L - 160_000L, snap.budget!!.freeToSpendMinor)
        assertEquals("CREDIT_CARD_PAYMENT", db.transactions().all().first { it.amountMinor == 140_000L }.type)
        settings.update { it.copy(budgetMode = "balance", payDay = 27, shiftWeekendEarlier = true) }
    }

    @Test fun oneStepBalanceMergesCurrentAccountsAndTracks() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val settings = SettingsRepository(ctx)
        settings.update { it.copy(budgetMode = "auto") }
        val d = now.toLocalDate()
        feed("AlRajhiBank", "شراء PoS\nعبر9001;مدى\nبـSR 10.00\nلـA\n${dd(d)} 06:00", ago(d.atTime(6, 0)))
        feed("AlRajhiBank", "حوالة واردة\nمبلغ:SAR 400\nالى:3301\n${dd(d)} 06:30", ago(d.atTime(6, 30)))   // another current account
        feed("AlRajhiBank", "بطاقة ائتمانية:تحويل\nمن بطاقة:9002;فيزا\nالى حساب:3301\nمبلغ:SR 1.00\n${dd(d)} 06:40", ago(d.atTime(6, 40)))
        pipeline.processQueue()
        val acct = ledger.setCurrentBalance(25_000)
        assertEquals(1, db.accounts().all().count { it.institutionId == "alrajhi" && it.kind == app.tibyan.data.db.AccountKind.BANK && it.mergedIntoId == null })
        assertTrue(db.accounts().all().any { it.kind == app.tibyan.data.db.AccountKind.CREDIT_CARD && it.mergedIntoId == null })
        assertEquals(25_000L, ledger.snapshot(now).liquidMinor)
        assertEquals("balance", ledger.snapshot(now).mode)
        // A later deposit into the former second account now lands on the same balance.
        feed("AlRajhiBank", "حوالة واردة\nمبلغ:SAR 100\nالى:3301\n${dd(d)} 23:59", 0)
        pipeline.processQueue()
        assertEquals(acct.id, db.transactions().all().first { it.amountMinor == 10_000L }.accountId)
        settings.update { it.copy(budgetMode = "balance") }
    }

    @Test fun anotherCardsBalanceNeverBecomesTheMainBalance() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val settings = SettingsRepository(ctx)
        val d = now.toLocalDate()
        feed("AlRajhiBank", "شراء PoS\nعبر9001;مدى\nبـSR 10.00\nلـA\n${dd(d)} 06:00", ago(d.atTime(6, 0)))
        // A second card (synthetic 9003) paying a bill; its "رصيد" is that card's money, not the main account's.
        feed("AlRajhiBank", "سداد فاتورة\nبطاقة:9003;فيزا\nمبلغ:SAR 50\nرصيد:SAR 7000.00\n${d} 07:00", ago(d.atTime(7, 0)))
        pipeline.processQueue()
        settings.update { it.copy(primaryCard = "9001") }
        ledger.setCurrentBalance(25_000)                                       // main account, typed: 250.00
        feed("AlRajhiBank", "سداد فاتورة\nبطاقة:9003;فيزا\nمبلغ:SAR 60\nرصيد:SAR 6940.00\n${d} 11:00", ago(d.atTime(11, 0)))
        pipeline.processQueue()
        val dump = db.accounts().all().joinToString("\n") { "${it.id} ${it.kind} card=${it.cardLast4} suf=${it.accountSuffix} merged=${it.mergedIntoId} bal=${it.reportedBalanceMinor} ${it.balanceType}" }
        val main = db.accounts().all().first { it.cardLast4 == "9001" && it.mergedIntoId == null }
        assertEquals(dump, 25_000L, main.reportedBalanceMinor)
        assertTrue(dump, db.accounts().all().any { it.cardLast4 == "9003" && it.mergedIntoId == null })
        val free = ledger.snapshot(now).budget?.freeToSpendMinor ?: 0
        assertTrue("$free\n$dump", free < 100_000)
        // State left by older versions: the other card folded into the main account and its balance on it.
        val other = db.accounts().all().first { it.cardLast4 == "9003" }
        ledger.mergeAccounts(other, main)
        db.accounts().update(db.accounts().byId(main.id)!!.copy(reportedBalanceMinor = 694_000, balanceType = "LEDGER"))
        pipeline.resetForReanalysis(); pipeline.processQueue()
        val fixed = db.accounts().all().first { it.cardLast4 == "9001" && it.mergedIntoId == null }
        assertTrue("${fixed.reportedBalanceMinor}", fixed.reportedBalanceMinor != 694_000L)
        assertTrue((ledger.snapshot(now).budget?.freeToSpendMinor ?: 0) < 100_000)
        // Lists show only the main card's operations.
        val sc = ledger.scope()
        val shown = db.transactions().all().filter { !it.excluded }.filter(sc::includes)
        assertTrue(shown.joinToString { "${it.amountMinor}/${it.cardLast4}" }, shown.none { it.cardLast4 == "9003" } && shown.any { it.cardLast4 == "9001" })
        settings.update { it.copy(primaryCard = null) }
    }

    @Test fun mainCardDoesNotHideCashLeavingTheSalary() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val settings = SettingsRepository(ctx)
        val pay = now.toLocalDate().minusDays(3)
        settings.update { it.copy(budgetMode = "salary", payDay = pay.dayOfMonth, shiftWeekendEarlier = false) }
        feed("AlRajhiBank", "إيداع راتب\nالمبلغ: 10,000.00 ريال\nإلى حساب: **5501\n${dd(pay)} 06:00", ago(pay.atTime(6, 0)))
        feed("AlRajhiBank", "بطاقة ائتمانية:تحويل\nمن بطاقة:9002;فيزا\nالى حساب:5501\nمبلغ:SR 1.00\n${dd(pay)} 07:00", ago(pay.atTime(7, 0)))
        repeat(3) { i -> feed("AlRajhiBank", "شراء PoS\nعبر9001;مدى\nبـSR 100.00\nلـSHOP$i\n${dd(pay.plusDays(1))} 1$i:00", ago(pay.plusDays(1).atTime(10 + i, 0))) }
        feed("AlRajhiBank", "سداد بطاقة\nبطاقة:9002;فيزا\nمبلغ:SAR 1400\n${dd(pay.plusDays(1))} 15:00", ago(pay.plusDays(1).atTime(15, 0)))
        pipeline.processQueue()
        settings.update { it.copy(primaryCard = "9001") }
        val snap = ledger.snapshot(now)
        assertEquals(1_000_100L - 30_000L - 140_000L, snap.budget!!.freeToSpendMinor)   // repayment still counted
        assertEquals(30_000L, snap.cycleSummary.netExpenseMinor)                         // stats: main card only
        settings.update { it.copy(primaryCard = null, budgetMode = "balance", payDay = 27, shiftWeekendEarlier = true) }
    }

    /** A full salary cycle (synthetic figures): exact expected remaining. */
    @Test fun ownersCycleFromDiagnostics() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val settings = SettingsRepository(ctx)
        val pay = now.toLocalDate().minusDays(3)
        settings.update { it.copy(budgetMode = "salary", payDay = pay.dayOfMonth, shiftWeekendEarlier = false) }
        val a = dd(pay); val b = dd(pay.plusDays(1))
        fun at(day: Int, h: Int) = ago(pay.plusDays(day.toLong()).atTime(h, 0))
        feed("AlRajhiBank", "حوالة محلية واردة بـSR 8000.00\nلـ7700\nمن1111;X\n$a 01:00", at(0, 1))
        feed("AlRajhiBank", "بطاقة ائتمانية:تحويل\nمن بطاقة:9002;فيزا\nالى حساب:7700\nمبلغ:SR 55.50\n$a 02:00", at(0, 2))     // cash advance: +
        feed("AlRajhiBank", "سداد فاتورة\nبطاقة:9002;فيزا\nمبلغ:900 SAR\nرصيد:7000.00 SAR\n$a 03:00", at(0, 3))            // bill paid BY card: not cash
        feed("AlRajhiBank", "حوالة بين حساباتك\nمبلغ:SR 1234.56\nمن:7700\nالى:2700\n$a 04:00", at(0, 4))                     // internal: 0
        feed("AlRajhiBank", "بطاقة فيزا:سداد بـSR 1234.56\nعبر9002;فيزا\nرصيد:8000.00 SR\n$a 05:00", at(0, 5))               // repayment: −
        feed("AlRajhiBank", "خصم: قسط تمويل 058\nمن: 7700\nالقسط: 2500.00 SAR\nالمبلغ المتبقي: 40000.00 SAR\n$b 06:00", at(1, 6)) // −
        feed("AlRajhiBank", "شراء PoS\nعبر9001;مدى\nبـSR 100.00\nلـSHOP\n$b 07:00", at(1, 7))                                // −
        pipeline.processQueue()
        val types = db.transactions().all().associate { it.amountMinor to it.type }
        assertEquals("BILL_PAYMENT", types[90_000L])
        assertEquals("CREDIT_CARD_PAYMENT", types[123_456L])
        val snap = ledger.snapshot(now)
        assertEquals(800_000L + 5_550L, snap.cashInMinor)
        assertEquals(123_456L + 250_000L + 10_000L, snap.cashOutMinor)
        settings.update { it.copy(budgetMode = "balance", payDay = 27, shiftWeekendEarlier = true) }
    }

    @Test fun oneMethodCarryOverThenAutomatic() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val settings = SettingsRepository(ctx)
        val pay = now.toLocalDate().minusDays(3)
        settings.update { it.copy(payDay = pay.dayOfMonth, shiftWeekendEarlier = false) }
        feed("AlRajhiBank", "إيداع راتب\nالمبلغ: 8,000.00 ريال\nإلى حساب: **7700\n${dd(pay)} 01:00", ago(pay.atTime(1, 0)))
        feed("AlRajhiBank", "شراء PoS\nعبر9001;مدى\nبـSR 7906.45\nلـBIG\n${dd(pay)} 02:00", ago(pay.atTime(2, 0)))
        pipeline.processQueue()
        assertEquals(9_355L, ledger.snapshot(now).budget!!.freeToSpendMinor)        // 93.55 from the salary alone
        ledger.setCurrentBalance(25_000)                                              // typed once: 250.00
        var snap = ledger.snapshot(now)
        assertEquals(25_000L, snap.budget!!.freeToSpendMinor)
        assertEquals(15_645L, snap.carryOverMinor)                                    // 156.45 carried over
        feed("AlRajhiBank", "شراء PoS\nعبر9001;مدى\nبـSR 20.00\nلـCAFE\n${dd(now.toLocalDate())} 23:59", 0)
        pipeline.processQueue()
        snap = ledger.snapshot(now.withHour(23).withMinute(59).plusSeconds(30))
        assertEquals(23_000L, snap.liquidMinor)                                       // keeps itself up to date
        settings.update { it.copy(anchorBalanceMinor = null, anchorAt = null, payDay = 27, shiftWeekendEarlier = true) }
    }

    @Test fun mainAccountOnlyCountsItsOwnMoney() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val settings = SettingsRepository(ctx)
        val pay = now.toLocalDate().minusDays(3)
        settings.update { it.copy(payDay = pay.dayOfMonth, shiftWeekendEarlier = false) }
        feed("AlRajhiBank", "إيداع راتب\nالمبلغ: 10,000.00 ريال\nإلى حساب: **7700\n${dd(pay)} 01:00", ago(pay.atTime(1, 0)))
        feed("AlRajhiBank", "شراء PoS\nعبر9001;مدى\nبـSR 100.00\nلـSHOP\n${dd(pay)} 02:00", ago(pay.atTime(2, 0)))
        feed("AlRajhiBank", "شراء PoS\nعبر9001;مدى\nبـSR 120.00\nلـSHOP2\n${dd(pay)} 02:30", ago(pay.atTime(2, 30)))
        feed("AlRajhiBank", "شراء PoS\nعبر9001;مدى\nبـSR 30.00\nلـSHOP3\n${dd(pay)} 02:40", ago(pay.atTime(2, 40)))
        feed("AlRajhiBank", "سداد بطاقة\nبطاقة:9002;فيزا\nمبلغ:SAR 1000\n${dd(pay)} 03:00", ago(pay.atTime(3, 0)))           // repayment leaves the account
        feed("AlRajhiBank", "شراء PoS\nعبر9002;فيزا\nبـSR 700.00\nلـCREDIT SHOP\n${dd(pay)} 04:00", ago(pay.atTime(4, 0)))  // credit card: not cash
        // Another bank's card, used often: not the main account.
        for (h in 5..8) feed("SNB-AlAhli", "شراء عبر نقاط البيع\nبطاقة: **5555\nالمبلغ: 50 SAR\nلدى: OTHER BANK SHOP\n${dd(pay)} 0$h:00", ago(pay.atTime(h, 0)))
        pipeline.processQueue()
        settings.update { it.copy(primaryCard = "9001") }
        val snap = ledger.snapshot(now)
        assertEquals(1_000_000L, snap.cashInMinor)
        assertEquals(125_000L, snap.cashOutMinor)                        // 100 + 120 + 30 + 1000; not the 700 nor the 200 at the other bank
        settings.update { it.copy(primaryCard = null, payDay = 27, shiftWeekendEarlier = true) }
    }

    @Test fun madaPurchaseAtPersonNamedShopIsNotATransfer() = runBlocking {
        val d = now.toLocalDate()
        ledger.importRules("SAMEER NASERJ => transfers")
        feed("AlRajhiBank", "شراء PoS\nعبر4411;مدى-سامسونج باي\nبـ40 SR\nلـSAMEER NASERJ\n${dd(d)} 09:58", ago(d.atTime(9, 58)))
        pipeline.processQueue()
        val t = db.transactions().all().single { it.amountMinor == 4_000L }
        assertEquals("PURCHASE_POS", t.type)
        assertEquals("shopping", t.category)
    }

    @Test fun assistantFollowsTheConversation() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val settings = SettingsRepository(ctx)
        val pay = now.toLocalDate().minusDays(3)
        settings.update { it.copy(payDay = pay.dayOfMonth, shiftWeekendEarlier = false) }
        feed("AlRajhiBank", "إيداع راتب\nالمبلغ: 9,000.00 ريال\nإلى حساب: **7700\n${dd(pay)} 01:00", ago(pay.atTime(1, 0)))
        for (m in 1..3) {
            val d = now.toLocalDate().minusMonths(m.toLong())
            feed("AlRajhiBank", "شراء انترنت\nبطاقة:9001;مدى\nمبلغ:SAR 85.99\nلدى:Google ChatGPT\nفي:${dd(d)} 10:00", ago(d.atTime(10, 0)))
        }
        feed("AlRajhiBank", "شراء PoS\nعبر9001;مدى\nبـSR 40.00\nلـKUDU\n${dd(pay)} 13:00", ago(pay.atTime(13, 0)))
        pipeline.processQueue()
        val ai = app.tibyan.assistant.AssistantEngine(ledger, db)
        assertTrue(ai.answer("كم ادفع على الاشتراكات").text.contains("ChatGPT"))
        val cut = ai.answer("مقدر اقللها")                                   // follow-up without naming the topic
        assertTrue(cut.text, cut.text.contains("لو ألغيته توفر"))
        val plan = ai.answer("اتكلم عن الخطه")
        assertTrue(plan.text, plan.text.contains("المتبقي للصرف حتى الراتب"))
        assertTrue(ai.answer("ليش").text.contains("طريقة الحساب"))           // "why?" explains the last answer
        val lost = ai.answer("زززز ببب")
        assertTrue(lost.text.contains("ما فهمت") && lost.suggestions.isNotEmpty())
        assertTrue(ai.answer("انصحني").text.startsWith("هذي نصايحي"))
        // The owner's own wording for a saving goal.
        val g1 = ai.answer("ابغى خطه للمحافظة على 500 ريال في الراتب الجاي").text
        assertTrue(g1, g1.contains("خطة توفير") && g1.contains("500"))
        val g2 = ai.answer("ادخار 500 ريال من الراتب الجاي").text
        assertTrue(g2, g2.contains("حوّل"))
        settings.update { it.copy(payDay = 27, shiftWeekendEarlier = true) }
    }

    @Test fun walletRoundTripShowsOnceOnMainAccountAndNetsZero() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val settings = SettingsRepository(ctx)
        val d = now.toLocalDate()
        val iso = d.toString()
        feed("AlRajhiBank", "شراء PoS\nعبر4411;مدى\nبـSR 5.00\nلـKUDU\n${dd(d)} 09:00", ago(d.atTime(9, 0)))
        feed("AlRajhiBank", "شراء PoS\nعبر4411;مدى\nبـSR 6.00\nلـKUDU\n${dd(d)} 09:10", ago(d.atTime(9, 10)))
        feed("barq app", "إضافة اموال لمحفظة برق\nالمبلغ: 50.0 SAR\nالبطاقة: **4411\nفي: $iso 10:49", ago(d.atTime(10, 49)))
        feed("barq app", "حوالة صادرة داخلية\nالمبلغ: 50.00 SAR\nإلى : **9800\n$iso 10:50", ago(d.atTime(10, 50)))
        feed("AlRajhiBank", "شراء انترنت بـSR 50\nعبر4411;مدى\nمن3300\nلـbarq\n${dd(d)} 10:50", ago(d.atTime(10, 50)))
        feed("barq app", "حوالة واردة داخلية\n50.00 SAR\nحساب المرسل: **9800\n$iso 11:08", ago(d.atTime(11, 8)))
        feed("barq app", "حوالة صادرة محلية\nمبلغ50.00SAR\nرسوم0.00SAR\nلحساب3300\n$iso 11:19", ago(d.atTime(11, 19)))
        feed("AlRajhiBank", "حوالة محلية واردة بـSR 50\nلـ3300\nمن0099;AHMED SAMPLE\n${dd(d)} 11:20", ago(d.atTime(11, 20)))
        pipeline.processQueue()
        settings.update { it.copy(primaryCard = "4411") }
        val sc = ledger.scope()
        val main = db.transactions().all().filter { it.amountMinor == 5_000L && sc.includes(it) }
        assertEquals(2, main.size)                                                   // top-up out + money back in
        assertEquals(0L, main.sumOf { ledger.flow(it, sc, ledger.creditAccountIds()) })
        // "All accounts" shows each movement once: top-up (bank side) and the return (bank side); barq's own
        // round trip inside barq stays as it is (same account).
        val all = ledger.collapseMirrors(db.transactions().all().filter { it.amountMinor == 5_000L }, sc)
        assertEquals(4, all.size)
        assertTrue(main.all { m -> all.any { it.id == m.id } })
        settings.update { it.copy(primaryCard = null) }
    }

    @Test fun bankReportedBalanceBecomesTheStartingPointAutomatically() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val settings = SettingsRepository(ctx)
        val d = now.toLocalDate()
        for (h in 1..3) feed("AlRajhiBank", "شراء PoS\nعبر9001;مدى\nبـSR 10.00\nلـKUDU\n${dd(d)} 0$h:00", ago(d.atTime(h, 0)))
        feed("AlRajhiBank", "شراء PoS\nعبر9001;مدى\nبـSR 20.00\nلـKUDU\nالرصيد: 500.00 SAR\n${dd(d)} 05:00", ago(d.atTime(5, 0)))
        feed("AlRajhiBank", "شراء PoS\nعبر9001;مدى\nبـSR 30.00\nلـKUDU\n${dd(d)} 06:00", ago(d.atTime(6, 0)))
        pipeline.processQueue()
        settings.update { it.copy(primaryCard = "9001", anchorBalanceMinor = null, anchorAt = null) }
        val snap = ledger.snapshot(now)
        assertTrue(snap.anchorFromSms)
        assertEquals(47_000L, snap.liquidMinor)                                   // 500 reported, then −30
        settings.update { it.copy(primaryCard = null) }
    }

    @Test fun installmentsAndQuickEntryCountOnTheMainAccount() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val settings = SettingsRepository(ctx)
        val d = now.toLocalDate()
        for (h in 1..3) feed("AlRajhiBank", "شراء PoS\nعبر9001;مدى\nبـSR 10.00\nلـKUDU\n${dd(d)} 0$h:00", ago(d.atTime(h, 0)))
        for (m in 0..2) {
            val x = d.minusMonths(m.toLong())
            feed("AlRajhiBank", "خصم: قسط تمويل 058\nمن: 7700\nالقسط: 700.00 SAR\nالمبلغ المتبقي: ${9000 - m * 700}.00 SAR\n${dd(x)} 00:30", ago(x.atTime(0, 30)))
        }
        pipeline.processQueue()
        settings.update { it.copy(primaryCard = "9001") }
        val inst = ledger.installments()
        assertEquals(1, inst.size)
        assertEquals(70_000L, inst.single().lastMinor)
        assertEquals(900_000L, inst.single().remainingMinor)                       // from the newest message
        val before = ledger.snapshot(now).cashOutMinor
        val acct = db.accounts().all().first { it.id in ledger.scope().accountIds }
        ledger.addManual(app.tibyan.data.db.TransactionEntity(accountId = acct.id, sourceMessageId = null, type = "CASH_WITHDRAWAL",
            status = "COMPLETED", amountMinor = 20_000, occurredAt = now.minusMinutes(5).toMillis(), category = "cash"))
        assertEquals(before + 20_000L, ledger.snapshot(now).cashOutMinor)          // a hand-added ATM withdrawal counts
        settings.update { it.copy(primaryCard = null) }
    }

    @Test fun forecastIgnoresOneHugePayment() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val settings = SettingsRepository(ctx)
        val pay = now.toLocalDate().minusDays(2)
        settings.update { it.copy(payDay = pay.dayOfMonth, shiftWeekendEarlier = false) }
        for (m in 0..3) {
            val d = pay.minusMonths(m.toLong())
            feed("AlRajhiBank", "إيداع راتب\nالمبلغ: 10,000.00 ريال\nإلى حساب: **7700\n${dd(d)} 01:00", ago(d.atTime(1, 0)))
            for (k in 1..3) feed("AlRajhiBank", "شراء PoS\nعبر9001;مدى\nبـSR 2000.00\nلـSHOP$k\n${dd(d.plusDays(k.toLong()))} 10:00", ago(d.plusDays(k.toLong()).atTime(10, 0)))
        }
        // One transfer of 300,000 to another account in one of the past cycles.
        val big = pay.minusMonths(1).plusDays(10)
        feed("AlRajhiBank", "حوالة محلية صادرة\nمبلغ:SAR 300000\nالى:9999\nمن:7700\n${dd(big)} 12:00", ago(big.atTime(12, 0)))
        pipeline.processQueue()
        settings.update { it.copy(primaryCard = "9001") }
        val f = ledger.forecast()!!
        assertEquals(600_000L, f.monthlyExpenseMinor)                    // the usual 6,000, not ~106,000
        assertEquals(30_000_000L, f.oneOffs.single().amountMinor)
        settings.update { it.copy(primaryCard = null, payDay = 27, shiftWeekendEarlier = true) }
    }

    @Test fun reportLeavesOneBigPaymentOutOfTheComparison() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val settings = SettingsRepository(ctx)
        val pay = now.toLocalDate().minusDays(2)
        settings.update { it.copy(payDay = pay.dayOfMonth, shiftWeekendEarlier = false) }
        val m1 = pay.minusMonths(2); val m2 = pay.minusMonths(1)
        for (d in listOf(m1, m2, pay)) feed("AlRajhiBank", "إيداع راتب\nالمبلغ: 8,000.00 ريال\nإلى حساب: **7700\n${dd(d)} 01:00", ago(d.atTime(1, 0)))
        // Month before last: ordinary 1,000 + one big 20,000 payment. Last month: ordinary 1,200.
        feed("AlRajhiBank", "شراء PoS\nعبر9001;مدى\nبـSR 1000.00\nلـPANDA\n${dd(m1.plusDays(3))} 13:00", ago(m1.plusDays(3).atTime(13, 0)))
        feed("AlRajhiBank", "شراء PoS\nعبر9001;مدى\nبـSR 20000.00\nلـCAR SHOWROOM\n${dd(m1.plusDays(4))} 13:00", ago(m1.plusDays(4).atTime(13, 0)))
        feed("AlRajhiBank", "شراء PoS\nعبر9001;مدى\nبـSR 1200.00\nلـPANDA\n${dd(m2.plusDays(3))} 13:00", ago(m2.plusDays(3).atTime(13, 0)))
        pipeline.processQueue()
        settings.update { it.copy(primaryCard = "9001") }
        val r = ledger.cycleReport()!!
        assertTrue(r.text, r.text.contains("أكثر من الشهر اللي قبله") && r.text.contains("200.00"))
        assertTrue(r.text, r.text.contains("مبلغ كبير"))
        settings.update { it.copy(primaryCard = null, payDay = 27, shiftWeekendEarlier = true) }
    }

    @Test fun monthlyPlanTrimsFlexibleSpendingFirst() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val settings = SettingsRepository(ctx)
        val pay = now.toLocalDate().minusDays(2)
        settings.update { it.copy(payDay = pay.dayOfMonth, shiftWeekendEarlier = false) }
        val prev = pay.minusMonths(1)
        for (d in listOf(prev, pay)) feed("AlRajhiBank", "إيداع راتب\nالمبلغ: 8,000.00 ريال\nإلى حساب: **7700\n${dd(d)} 01:00", ago(d.atTime(1, 0)))
        val x = prev.plusDays(3)
        feed("AlRajhiBank", "خصم: قسط تمويل 058\nمن: 7700\nالقسط: 3000.00 SAR\nالمبلغ المتبقي: 30000.00 SAR\n${dd(x)} 06:00", ago(x.atTime(6, 0)))
        feed("AlRajhiBank", "شراء PoS\nعبر9001;مدى\nبـSR 1500.00\nلـKFC\n${dd(x)} 13:00", ago(x.atTime(13, 0)))
        feed("AlRajhiBank", "شراء PoS\nعبر9001;مدى\nبـSR 1000.00\nلـPANDA\n${dd(x)} 18:00", ago(x.atTime(18, 0)))
        pipeline.processQueue()
        settings.update { it.copy(primaryCard = "9001") }
        val p = ledger.spendingPlan(300_000)!!
        assertEquals(800_000L, p.incomeMinor)
        assertEquals(550_000L, p.lastSpentMinor)
        assertEquals(100_000L, p.lines.first { it.category == "restaurants" }.planMinor)   // 1,500 → 1,000
        assertEquals(100_000L, p.lines.first { it.category == "grocery" }.planMinor)       // untouched
        assertEquals(300_000L, p.lines.first { it.category == "installments" }.planMinor)  // fixed
        assertTrue(p.reachesTarget)
        val hard = ledger.spendingPlan(400_000)!!
        assertFalse(hard.reachesTarget)
        assertEquals(320_000L, hard.reachableMinor)                                         // 600 + 100 is all that can go
        settings.update { it.copy(primaryCard = null, payDay = 27, shiftWeekendEarlier = true) }
    }

    @Test fun reanalysisFixesAMisreadAmountTheUserHadConfirmed() = runBlocking {
        val d = now.toLocalDate()
        feed("SAB", "شراء عبر نقاط البيع\nباستخدام بطاقة الأول مدى-أثير (5800) بمبلغ (001) SAR 100.00 لدى ALDREES 866 في: ${d.dayOfMonth.toString().padStart(2, '0')}-${d.monthValue.toString().padStart(2, '0')}-${d.year} 10:54:35.", ago(d.atTime(10, 55)))
        pipeline.processQueue()
        val t = db.transactions().all().single()
        // Simulate the old misread (1.00) confirmed by the user, then an update that re-analyses everything.
        db.transactions().update(t.copy(amountMinor = 100, manual = true))
        ledger.edit(t.copy(amountMinor = 100, manual = true), t.copy(amountMinor = 100, manual = true, note = "ok"), learn = false)
        pipeline.resetForReanalysis(); pipeline.processQueue()
        val after = db.transactions().all()
        assertEquals(1, after.size)                                        // still one row, not two
        assertEquals(10_000L, after.single().amountMinor)                  // corrected to 100.00
        assertEquals("ok", after.single().note)                            // the user's own edit is kept
    }

    @Test fun noManualReviewOrMergingNeeded() = runBlocking {
        val d = now.toLocalDate()
        feed("barq app", "حوالة واردة داخلية\n50.00 SAR\nحساب المرسل: **9800\n${d} 08:00", ago(d.atTime(8, 0)))
        feed("barq app", "حوالة صادرة محلية\nمبلغ70.00SAR\nلحساب2428\n${d} 09:00", ago(d.atTime(9, 0)))
        feed("AlRajhiBank", "شراء انترنت\nبطاقة:9001;مدى\nمن:7700\nمبلغ:EUR 15.00\nلدى:LOVABLE\nفي:${dd(d)} 10:00", ago(d.atTime(10, 0)))
        feed("AlRajhiBank", "خصم تمويل\nمبلغ:SR 150000.00\nمن:7700\n${dd(d)} 11:00", ago(d.atTime(11, 0)))
        pipeline.processQueue()
        assertEquals(0, db.transactions().all().count { it.needsReview })
        assertEquals(1, db.accounts().all().count { it.institutionId == "barq" && it.mergedIntoId == null })
        assertEquals(6525L, db.transactions().all().first { it.merchant == "LOVABLE" }.amountMinor)   // 15 EUR ≈ 65.25 SAR
    }
}
