package app.tibyan.ui

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import app.tibyan.assistant.AssistantEngine
import app.tibyan.data.IngestionPipeline
import app.tibyan.data.LedgerRepository
import app.tibyan.data.RIYADH
import app.tibyan.data.SettingsRepository
import app.tibyan.data.Snapshot
import app.tibyan.data.db.AccountEntity
import app.tibyan.data.db.AssistantMemoryEntity
import app.tibyan.data.db.CategoryEntity
import app.tibyan.data.db.GoalEntity
import app.tibyan.data.db.ObligationEntity
import app.tibyan.data.db.TibyanDatabase
import app.tibyan.data.db.TransactionEntity
import app.tibyan.data.toMillis
import app.tibyan.data.toLedger
import app.tibyan.data.db.owners
import app.tibyan.engine.accounting.RecurringPattern
import app.tibyan.engine.sms.RawMessage
import app.tibyan.security.KeyManager
import app.tibyan.work.Work
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import javax.inject.Inject

private fun <T> kotlinx.coroutines.flow.Flow<T>.state(vm: ViewModel, initial: T): StateFlow<T> =
    stateIn(vm.viewModelScope, SharingStarted.WhileSubscribed(5000), initial)

@HiltViewModel
class AppViewModel @Inject constructor(val settingsRepo: SettingsRepository) : ViewModel() {
    val settings = settingsRepo.settings.map<app.tibyan.data.AppSettings, app.tibyan.data.AppSettings?> { it }.state(this, null)
    fun toggleHide() = viewModelScope.launch { settingsRepo.update { it.copy(hideAmounts = !it.hideAmounts) } }
}

/** Cards that can be the main one: used ≥3 times and not credit cards (a credit card is a debt, not a salary account). */
fun mainCardOptions(db: TibyanDatabase) = combine(db.transactions().observeCardUsage(), db.accounts().observeActive()) { usage, accts ->
    val credit = accts.filter { it.kind == app.tibyan.data.db.AccountKind.CREDIT_CARD || it.kind == app.tibyan.data.db.AccountKind.BNPL }
        .mapNotNull { it.cardLast4 }.toSet()
    usage.owners().filter { it.n >= 3 && it.last4 !in credit }
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    db: TibyanDatabase, private val ledger: LedgerRepository, private val settings: SettingsRepository,
    @dagger.hilt.android.qualifiers.ApplicationContext private val appContext: android.content.Context,
) : ViewModel() {
    val mainCards = mainCardOptions(db).state(this, emptyList())
    val primaryCard = settings.settings.map { it.primaryCard }.state(this, null)
    fun choosePrimary(card: String) = viewModelScope.launch {
        settings.update { it.copy(primaryCard = card, anchorBalanceMinor = null, anchorAt = null) }
    }
    val snapshot: StateFlow<Snapshot?> = combine(
        db.transactions().observeCount(), db.accounts().observeActive(), settings.settings, db.planning().observeObligations(),
    ) { a, b, c, d -> listOf(a, b, c, d) }.mapLatest { list ->
        ledger.snapshot().also { app.tibyan.widget.BudgetWidget.refresh(appContext, ledger, (list[2] as app.tibyan.data.AppSettings).hideAmounts) }
    }.state(this, null)
    /** Report of the cycle that just ended, shown for the first 5 days after a salary. */
    val cycleReport = snapshot.mapLatest { s ->
        if (s != null && java.time.temporal.ChronoUnit.DAYS.between(s.cycleStart, s.today) in 0..5) ledger.cycleReport() else null
    }.state(this, null)
    // With a main card, only its operations (same rule as the transactions list and the totals).
    val recent = combine(db.transactions().observeRecent(80), settings.settings) { l, _ -> l }
        .mapLatest { l -> val sc = ledger.scope(); (if (sc.all) ledger.collapseMirrors(l, sc) else l.filter(sc::includes)).take(8) }
        .state(this, emptyList())
    val reviewCount = db.transactions().observeNeedsReviewCount().state(this, 0)
    val userName = settings.settings.map { it.userName }.state(this, null)

    /** Spending trend for Home: bars for the chosen range and the change against the range before it. */
    enum class Range(val label: String) { WEEK("أسبوع"), MONTH("شهر"), QUARTER("3 أشهر"), YEAR("سنة") }
    data class Trend(val bars: List<app.tibyan.ui.components.Bar>, val totalMinor: Long, val previousMinor: Long, val weekMinor: Long, val avgDailyMinor: Long)
    val range = MutableStateFlow(Range.MONTH)
    val trend: StateFlow<Trend?> = combine(db.transactions().observeCount(), settings.settings, range) { _, _, r -> r }.mapLatest { r ->
        val today = LocalDate.now(app.tibyan.data.RIYADH)
        val days = when (r) { Range.WEEK -> 7L; Range.MONTH -> 30L; Range.QUARTER -> 91L; Range.YEAR -> 365L }
        val from = today.minusDays(days - 1)
        val daily = ledger.dailySpending(from.minusDays(days), today)
        fun sum(a: LocalDate, b: LocalDate) = daily.filterKeys { !it.isBefore(a) && !it.isAfter(b) }.values.sum().coerceAtLeast(0)
        val ar = java.util.Locale("ar")
        val bars = when (r) {
            Range.WEEK -> (0 until 7).map { i -> val d = from.plusDays(i.toLong()); app.tibyan.ui.components.Bar(d.format(java.time.format.DateTimeFormatter.ofPattern("EEE", ar)), (daily[d] ?: 0).coerceAtLeast(0), d == today) }
            Range.MONTH -> (0 until 30).map { i -> val d = from.plusDays(i.toLong()); app.tibyan.ui.components.Bar(if (i % 7 == 0) "${d.dayOfMonth}" else "", (daily[d] ?: 0).coerceAtLeast(0), d == today) }
            Range.QUARTER -> (0 until 13).map { i -> val a = from.plusDays(i * 7L); val b = minOf(a.plusDays(6), today); app.tibyan.ui.components.Bar(if (i % 3 == 0) "${a.dayOfMonth}/${a.monthValue}" else "", sum(a, b), !b.isBefore(today)) }
            Range.YEAR -> (0 until 12).map { i -> val m = today.withDayOfMonth(1).minusMonths(11L - i); app.tibyan.ui.components.Bar(app.tibyan.ui.components.Fmt.monthShort(m), sum(m, m.plusMonths(1).minusDays(1)), i == 11) }
        }
        val total = sum(from, today)
        Trend(bars, total, sum(from.minusDays(days), from.minusDays(1)), sum(today.minusDays(6), today), total / days)
    }.state(this, null)
    val budgetMode = settings.settings.map { it.budgetMode }.state(this, "salary")
    val unconfirmedAccounts = db.accounts().observeUnconfirmedCount().state(this, 0)
    val queued = db.messages().observeQueued().state(this, 0)
    val categories = db.categories().observeAll().map { l -> l.associateBy { it.id } }.state(this, emptyMap())
    fun setCurrentBalance(minor: Long, done: (String) -> Unit) = viewModelScope.launch {
        val r = runCatching { ledger.setCurrentBalance(minor) }
        done(r.map { "سُجّل الرصيد على ${it.name}" }.getOrElse { "لم أجد حسابًا جاريًا بعد" })
    }
}

data class TxFilter(val query: String = "", val category: String? = null, val accountId: Long? = null, val minAmount: Long? = null, val days: Int = 90, val reviewOnly: Boolean = false, val allAccounts: Boolean = false)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TransactionsViewModel @Inject constructor(private val db: TibyanDatabase, private val ledger: LedgerRepository, settings: SettingsRepository) : ViewModel() {
    val primary = settings.settings.map { it.primaryCard }.state(this, null)
    fun confirmAll(list: List<TransactionEntity>) = viewModelScope.launch { list.forEach { ledger.confirm(it) } }
    fun excludeAll(list: List<TransactionEntity>) = viewModelScope.launch { list.forEach { ledger.edit(it, it.copy(excluded = true), learn = false) } }

    val filter = MutableStateFlow(TxFilter())
    val results: StateFlow<List<TransactionEntity>> = filter.flatMapLatest { f ->
        if (f.reviewOnly) db.transactions().observeNeedsReview()
        else {
            val to = LocalDateTime.now(RIYADH).plusDays(1).toMillis()
            val from = LocalDate.now(RIYADH).minusDays(f.days.toLong()).atStartOfDay().toMillis()
            // With a main card, only the main account's rows unless the user asks for all accounts: the other
            // side of a top-up or own transfer (wallet rows) would otherwise show the same money twice.
            combine(db.transactions().search(f.query.trim(), f.category, f.accountId, f.minAmount, from, to, 1000), settings.settings) { l, s ->
                val sc = ledger.scope()
                when {
                    f.accountId != null -> l
                    s.primaryCard == null || f.allAccounts -> ledger.collapseMirrors(l, sc)
                    else -> l.filter(sc::includes)
                }
            }
        }
    }.state(this, emptyList())
    val categories = db.categories().observeAll().state(this, emptyList())
    val accounts = db.accounts().observeActive().state(this, emptyList())
    fun set(block: (TxFilter) -> TxFilter) = filter.update(block)
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TxDetailViewModel @Inject constructor(
    handle: SavedStateHandle, private val db: TibyanDatabase, private val ledger: LedgerRepository,
) : ViewModel() {
    private val id: Long = checkNotNull(handle["id"])
    val tx = db.transactions().observe(id).state(this, null)
    val audit = db.audit().observeFor(id).state(this, emptyList())
    val categories = db.categories().observeAll().state(this, emptyList())
    val accounts = db.accounts().observeActive().state(this, emptyList())
    val message = MutableStateFlow<String?>(null)

    init {
        viewModelScope.launch {
            db.transactions().byId(id)?.sourceMessageId?.let { mid -> message.value = db.messages().byId(mid)?.body }
        }
    }

    fun save(old: TransactionEntity, new: TransactionEntity) = viewModelScope.launch { ledger.edit(old, new) }
    fun confirm(t: TransactionEntity) = viewModelScope.launch { ledger.confirm(t) }
}

@HiltViewModel
class AccountsViewModel @Inject constructor(private val db: TibyanDatabase, private val ledger: LedgerRepository) : ViewModel() {
    val accounts = db.accounts().observeActive().state(this, emptyList())
    fun update(a: AccountEntity) = viewModelScope.launch { db.accounts().update(a) }
    fun merge(from: AccountEntity, into: AccountEntity) = viewModelScope.launch { ledger.mergeAccounts(from, into) }
    val usage = db.accounts().observeUsage().map { l -> l.associate { it.accountId to it } }.state(this, emptyMap())

    /** Folds every account of one bank into a single one (the confirmed one, else the most used). */
    fun mergeBank(all: List<AccountEntity>) = viewModelScope.launch {
        // Credit cards and BNPL are debts with their own balance: they are never folded into a current account.
        val list = all.filter { it.kind != app.tibyan.data.db.AccountKind.CREDIT_CARD && it.kind != app.tibyan.data.db.AccountKind.BNPL }
        if (list.size < 2) return@launch
        val u = usage.value
        val target = list.maxBy { (if (it.confirmed) 1_000_000 else 0) + (if (it.reportedBalanceMinor != null) 1000 else 0) + (u[it.id]?.n ?: 0) }
        val bankName = target.institutionName
        list.filter { it.id != target.id }.forEach { ledger.mergeAccounts(it, target) }
        db.accounts().byId(target.id)?.let { db.accounts().update(it.copy(name = if (list.size > 1) bankName else it.name)) }
    }

    fun hideAll(list: List<AccountEntity>) = viewModelScope.launch { list.forEach { db.accounts().update(it.copy(hidden = true)) } }
    fun txFor(id: Long) = db.transactions().observeForAccount(id)
    val categories = db.categories().observeAll().map { l -> l.associateBy { it.id } }.state(this, emptyMap())
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PlanningViewModel @Inject constructor(
    private val db: TibyanDatabase, private val ledger: LedgerRepository, val settingsRepo: SettingsRepository,
) : ViewModel() {
    val settings = settingsRepo.settings.state(this, app.tibyan.data.AppSettings())
    val obligations = db.planning().observeObligations().state(this, emptyList())
    val goals = db.planning().observeGoals().state(this, emptyList())
    val snapshot = combine(db.transactions().observeCount(), settingsRepo.settings, db.planning().observeObligations()) { a, b, c -> Triple(a, b, c) }
        .mapLatest { ledger.snapshot() }.state(this, null)
    val recurring: StateFlow<List<RecurringPattern>> = db.transactions().observeCount().mapLatest { ledger.recurring() }.state(this, emptyList())

    val forecast = db.transactions().observeCount().mapLatest { ledger.forecast() }.state(this, null)

    /** Saving target for the monthly plan; starts from the amount reserved each salary (or 500 SAR). */
    val planTarget = MutableStateFlow<Long?>(null)
    val plan = combine(db.transactions().observeCount(), settingsRepo.settings, planTarget) { _, s, t -> t ?: s.savingsReserveMinor.takeIf { it > 0 } ?: 50_000L }
        .mapLatest { t -> t to ledger.spendingPlan(t) }.state(this, null)
    fun reserveForPlan(t: Long) = viewModelScope.launch { settingsRepo.update { it.copy(savingsReserveMinor = t) } }
    fun saveObligation(o: ObligationEntity) = viewModelScope.launch { db.planning().upsertObligation(o) }
    fun archiveObligation(id: Long) = viewModelScope.launch { db.planning().archiveObligation(id) }
    fun saveGoal(g: GoalEntity) = viewModelScope.launch { db.planning().upsertGoal(g) }
    fun deleteGoal(id: Long) = viewModelScope.launch { db.planning().deleteGoal(id) }
    fun updateSettings(block: (app.tibyan.data.AppSettings) -> app.tibyan.data.AppSettings) = viewModelScope.launch { settingsRepo.update(block) }
}

data class ChatMessage(val fromUser: Boolean, val text: String, val basis: String? = null, val suggestions: List<String> = emptyList())

@HiltViewModel
class AssistantViewModel @Inject constructor(
    private val engine: AssistantEngine, private val db: TibyanDatabase,
    @dagger.hilt.android.qualifiers.ApplicationContext private val appContext: android.content.Context,
) : ViewModel() {
    val aiInstalled get() = app.tibyan.ai.LocalModel.usable(appContext)
    val messages = MutableStateFlow(
        listOf(ChatMessage(false, "هلا! أنا مساعدك المالي. أجاوبك من عملياتك اللي على جوالك بس. اسألني بأسلوبك، مثلًا: «كيف وضعي هذا الشهر؟» أو «انصحني».", suggestions = listOf("كيف وضعي هذا الشهر؟", "انصحني", "وين راحت فلوسي؟", "كم أقدر أصرف يوميًا؟")))
    )
    val busy = MutableStateFlow(false)
    val memory = db.planning().observeMemory().state(this, emptyList())

    fun ask(q: String) {
        if (q.isBlank() || busy.value) return
        messages.update { it + ChatMessage(true, q.trim()) }
        busy.value = true
        viewModelScope.launch {
            val r = runCatching { engine.answer(q) }.getOrElse { app.tibyan.assistant.AssistantReply("حدث خطأ أثناء التحليل، ولم تتأثر بياناتك.", null) }
            // The engine's answer shows right away; if the model is installed it then rewrites it in place.
            // Any failure (crash of the model process, timeout, rejected by the guard) keeps the engine text.
            // The engine answers what it understands (reliable, instant). Only a question it did not
            // understand goes to the on-device model, with the user's figures as the only facts.
            val notUnderstood = r.basis == null && r.text.startsWith("ما فهمت")
            val useAi = aiInstalled && notUnderstood
            var slot = -1
            messages.update { slot = it.size; it + ChatMessage(false, if (useAi) "لحظة، أفكّر في سؤالك…" else r.text, if (useAi) "✨ الذكاء الاصطناعي" else r.basis, r.suggestions) }
            busy.value = false
            if (useAi) {
                val facts = runCatching { engine.factsForModel() }.getOrDefault("")
                val ai = app.tibyan.ai.LocalModel.rephrase(appContext, q, facts)
                messages.update { list ->
                    if (slot !in list.indices) list else list.toMutableList().also {
                        it[slot] = if (ai != null) it[slot].copy(text = ai, basis = "✨ الذكاء الاصطناعي • الأرقام من حساباتك") else it[slot].copy(text = r.text, basis = null)
                    }
                }
            }
        }
    }

    fun remember(text: String) = viewModelScope.launch { db.planning().insertMemory(AssistantMemoryEntity(text = text)) }
}

data class ImportState(val running: Boolean, val phase: String?, val read: Int, val total: Int, val processed: Int, val result: String?)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: TibyanDatabase,
    private val ledger: LedgerRepository,
    val settingsRepo: SettingsRepository,
    private val pipeline: IngestionPipeline,
    private val diagnostics: app.tibyan.data.Diagnostics,
) : ViewModel() {
    suspend fun diagnosticReport(): String = diagnostics.report()

    /** Writes the report to app cache (replaced on each export) and returns a shareable content:// Uri. */
    fun diagnosticFile(text: String): android.net.Uri {
        val dir = java.io.File(context.cacheDir, "diagnostics").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val f = java.io.File(dir, "tibyan-diagnostics.txt").apply { writeText(text) }
        return androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".files", f)
    }

    val settings = settingsRepo.settings.state(this, app.tibyan.data.AppSettings())
    val rules = db.rules().observeAll().state(this, emptyList())
    val memory = db.planning().observeMemory().state(this, emptyList())
    val categories = db.categories().observeAll().state(this, emptyList())
    val messageStats = db.messages().observeStats().state(this, emptyList())
    val cards = mainCardOptions(db).state(this, emptyList())

    val importState: StateFlow<ImportState?> = WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(Work.IMPORT).map { infos ->
        val w = infos.lastOrNull() ?: return@map null
        val p = if (w.state == WorkInfo.State.SUCCEEDED) w.outputData else w.progress
        val result = if (w.state == WorkInfo.State.SUCCEEDED)
            "اكتمل: ${p.getInt("booked", 0)} مسجلة • ${p.getInt("review", 0)} للمراجعة • ${p.getInt("duplicates", 0)} مكررة • ${p.getInt("ignored", 0)} غير مالية"
        else if (w.state == WorkInfo.State.CANCELLED) "أُوقف الاستيراد — يمكن استكماله من حيث توقف" else null
        ImportState(!w.state.isFinished, p.getString("phase"), p.getInt("read", 0), p.getInt("total", 0), p.getInt("processed", 0), result)
    }.state(this, null)

    fun update(block: (app.tibyan.data.AppSettings) -> app.tibyan.data.AppSettings) = viewModelScope.launch { settingsRepo.update(block) }
    fun startImport() = viewModelScope.launch { Work.startImport(context, settings.value.processOnlyWhileCharging) }
    fun stopImport() = Work.stopImport(context)
    /**
     * Distinct layouts of messages still in review, with every digit replaced by '#' (no amounts, card,
     * account or reference numbers leave the phone). The user sees the text before choosing to share it.
     */
    suspend fun redactedReviewSamples(limit: Int = 25): String {
        val samples = db.messages().reviewSamples()
        val seen = LinkedHashMap<String, String>()
        for (smp in samples) {
            val masked = app.tibyan.engine.sms.TextNormalizer.normalize(smp.body).replace(Regex("\\d"), "#").trim()
            val shape = masked.replace(Regex("[A-Za-z\\u0621-\\u064a.]+"), "w").replace(Regex("\\s+"), " ")
            if (shape !in seen && seen.size < limit) seen[shape] = "المرسل: ${smp.sender}\nالسبب: ${smp.reasons}\n$masked"
        }
        return "عينات تِبيان للمراجعة (${seen.size} صيغة من ${samples.size} رسالة) — كل الأرقام مخفية\n\n" +
            seen.values.joinToString("\n\n-----\n\n")
    }

    /** Merchant names only (no amounts, dates or card numbers), plus the category ids to answer with. */
    suspend fun unclassifiedList(): String {
        val list = ledger.unclassifiedMerchants()
        val cats = db.categories().all().filter { it.mergedInto == null && it.id != "other" && it.id != "income" }
        return buildString {
            append("متاجر غير مصنفة في تِبيان (${list.size}) — أسماء فقط\n")
            append("صنّف كل متجر بصيغة: اسم المتجر => رمز التصنيف\n")
            append("التصنيفات: " + cats.joinToString("، ") { "${it.id} (${it.nameAr})" } + "\n\n")
            list.forEach { (m, n) -> append("$m  [$n]\n") }
        }
    }

    suspend fun importRules(text: String) = ledger.importRules(text)

    fun reanalyze() = viewModelScope.launch { pipeline.resetForReanalysis(); Work.processNow(context) }
    fun deleteRule(id: Long) = viewModelScope.launch { db.rules().delete(id) }
    fun deleteMemory(id: Long) = viewModelScope.launch { db.planning().deleteMemory(id) }
    fun clearMemory() = viewModelScope.launch { db.planning().clearMemory() }
    fun saveCategory(c: CategoryEntity) = viewModelScope.launch { db.categories().upsert(c) }
    fun mergeCategory(from: CategoryEntity, into: String) = viewModelScope.launch {
        db.categories().moveTransactions(from.id, into)
        db.categories().upsert(from.copy(mergedInto = into))
    }

    /** Pasted or shared bank message -> same pipeline as SMS. */
    fun importText(sender: String, text: String, onDone: (Boolean) -> Unit) = viewModelScope.launch {
        val added = pipeline.enqueue(RawMessage(sender.ifBlank { "shared" }, text, LocalDateTime.now(RIYADH), RawMessage.Source.SHARE))
        pipeline.processQueue()
        onDone(added)
    }

    /** Irreversible: closes the DB, deletes it, destroys the Keystore key and settings. */
    fun wipeAll(onDone: () -> Unit) = viewModelScope.launch {
        Work.stopImport(context)
        db.close()
        context.deleteDatabase(TibyanDatabase.NAME)
        KeyManager.destroy(context)
        settingsRepo.clear()
        onDone()
    }
}

@HiltViewModel
class OnboardingViewModel @Inject constructor(val settingsRepo: SettingsRepository, @ApplicationContext private val context: Context) : ViewModel() {
    fun setImportDays(d: Int) = viewModelScope.launch { settingsRepo.update { it.copy(importFromDays = d) } }
    fun setPayDay(d: Int) = viewModelScope.launch { settingsRepo.update { it.copy(payDay = d) } }
    fun startImport() = Work.startImport(context)
    fun finish(bio: Boolean) = viewModelScope.launch { settingsRepo.update { it.copy(onboardingDone = true, biometricLock = bio) } }
}


enum class CardPeriod(val label: String) { CYCLE("دورة الراتب"), MONTH("هذا الشهر"), LAST_MONTH("الشهر الماضي"), THREE_MONTHS("آخر 3 أشهر"), YEAR("هذه السنة") }

data class CardView(
    val txs: List<TransactionEntity>,
    val summary: app.tibyan.engine.accounting.PeriodSummary,
    val from: LocalDate,
    val toExclusive: LocalDate,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CardsViewModel @Inject constructor(private val db: TibyanDatabase, private val ledger: LedgerRepository, settings: SettingsRepository) : ViewModel() {
    /** null = all cards together. */
    val selected = MutableStateFlow<String?>(null)
    val period = MutableStateFlow(CardPeriod.CYCLE)
    val cards = db.transactions().observeCardUsage().map { it.owners().filter { c -> c.n >= 3 } }.state(this, emptyList())
    val categories = db.categories().observeAll().map { l -> l.associateBy { it.id } }.state(this, emptyMap())

    /** The main card from Settings: when set, this screen shows only that card. */
    val primary = settings.settings.map { it.primaryCard }.state(this, null)
    val trend = combine(db.transactions().observeCount(), settings.settings) { a, b -> a to b }.mapLatest { ledger.cycleTrend() }.state(this, emptyList())
    val budget = combine(db.transactions().observeCount(), settings.settings) { a, b -> a to b }.mapLatest { ledger.snapshot().budget }.state(this, null)

    val view: StateFlow<CardView?> = combine(selected, period, settings.settings) { c, p, s -> Triple(s.primaryCard ?: c, p, s) }.flatMapLatest { (card, p, s) ->
        val today = LocalDate.now(RIYADH)
        val (from, to) = when (p) {
            CardPeriod.CYCLE -> {
                val cfg = ledger.cycleConfig(s)
                app.tibyan.engine.accounting.SalaryCycle.currentCycleStart(today, cfg) to app.tibyan.engine.accounting.SalaryCycle.nextPayDate(today, cfg)
            }
            CardPeriod.MONTH -> today.withDayOfMonth(1) to today.withDayOfMonth(1).plusMonths(1)
            CardPeriod.LAST_MONTH -> today.withDayOfMonth(1).minusMonths(1) to today.withDayOfMonth(1)
            CardPeriod.THREE_MONTHS -> today.minusMonths(3) to today.plusDays(1)
            CardPeriod.YEAR -> today.withDayOfYear(1) to today.withDayOfYear(1).plusYears(1)
        }
        val rows = if (s.primaryCard != null) {
            db.transactions().observeBetween(from.atStartOfDay().toMillis(), to.atStartOfDay().toMillis()).map { l ->
                val sc = ledger.scope()
                l.filter(sc::includes)
            }
        } else db.transactions().observeByCard(card, from.atStartOfDay().toMillis(), to.atStartOfDay().toMillis())
        rows.map { txs ->
            CardView(
                txs,
                app.tibyan.engine.accounting.Summaries.summarize(txs.map { it.toLedger() }, from.atStartOfDay(), to.atStartOfDay()),
                from, to,
            )
        }
    }.state(this, null)
}
