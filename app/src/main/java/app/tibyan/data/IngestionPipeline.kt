package app.tibyan.data

import androidx.room.withTransaction
import app.tibyan.data.db.AccountEntity
import app.tibyan.data.db.AccountKind
import app.tibyan.data.db.MessageEntity
import app.tibyan.data.db.TibyanDatabase
import app.tibyan.data.db.TransactionEntity
import app.tibyan.data.db.owners
import app.tibyan.engine.accounting.Deduplicator
import app.tibyan.engine.sms.CardType
import app.tibyan.engine.sms.FinancialMessageParser
import app.tibyan.engine.sms.MessageKind
import app.tibyan.engine.sms.ParsedMessage
import app.tibyan.engine.sms.RawMessage
import app.tibyan.engine.sms.TxType
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

val RIYADH: ZoneId = ZoneId.of("Asia/Riyadh")
fun Long.toLdt(): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(this), RIYADH)
fun LocalDateTime.toMillis(): Long = atZone(RIYADH).toInstant().toEpochMilli()

/**
 * Message -> ledger pipeline: queue (durable) -> parse -> discover account -> categorise -> de-duplicate
 * -> book. Everything happens on-device. Each message is processed in its own DB transaction so an
 * interrupted import resumes where it stopped.
 */
@Singleton
class IngestionPipeline @Inject constructor(
    private val db: TibyanDatabase,
    private val ledger: LedgerRepository,
) {
    data class Outcome(val booked: Int, val review: Int, val ignored: Int, val duplicates: Int)

    /** Stores the message durably first. Returns false if it was already known (same fingerprint). */
    suspend fun enqueue(raw: RawMessage): Boolean {
        val m = MessageEntity(
            fingerprint = fingerprint(raw),
            sender = raw.sender,
            body = raw.body,
            receivedAt = raw.receivedAt.toMillis(),
            source = raw.source.name,
        )
        return db.messages().insert(m) > 0
    }

    /**
     * Re-runs every stored message through the current engine. Keeps the user's manual and edited
     * transactions, confirmed accounts and learned rules; removes auto-booked rows and auto-discovered
     * accounts that end up unused. OTP messages stay empty (their text was never kept).
     */
    suspend fun resetForReanalysis() = db.withTransaction {
        db.transactions().deleteAutomatic()
        db.transactions().deleteOrphanAudit()
        // Balances read from messages are rebuilt from the messages; a balance the user typed stays.
        db.accounts().all().filter { it.reportedBalanceMinor != null && it.balanceType != "MANUAL" }
            .forEach { db.accounts().update(it.copy(reportedBalanceMinor = null, reportedBalanceAt = null)) }
        db.accounts().deleteUnconfirmedUnused()
        db.messages().requeueAll()
    }

    suspend fun processQueue(batch: Int = 200, onProgress: suspend (Int) -> Unit = {}): Outcome {
        var booked = 0; var review = 0; var ignored = 0; var dups = 0; var done = 0
        val parser = FinancialMessageParser()
        while (true) {
            val items = db.messages().queued(batch)
            if (items.isEmpty()) break
            for (m in items) {
                val r = runCatching { processOne(parser, m) }
                when (r.getOrNull()) {
                    Result.BOOKED -> booked++
                    Result.REVIEW -> review++
                    Result.DUPLICATE -> dups++
                    Result.IGNORED -> ignored++
                    null -> db.messages().update(m.copy(state = "FAILED", error = r.exceptionOrNull()?.javaClass?.simpleName))
                }
                done++
            }
            onProgress(done)
        }
        consolidateCrossBank()
        assignCardOwners()
        pairOwnTransfers()
        oneAccountPerInstitution()
        autoResolveReview()
        return Outcome(booked, review, ignored, dups)
    }

    /**
     * A message from bank X can mention a card or account of bank Y ("top-up from card 4411", "transfer from
     * 3300"). That created phantom accounts at X. When the same card/account number appears under several
     * institutions, it belongs to the one with the most transactions; the others' unconfirmed accounts are
     * folded into their institution's general account.
     */
    /**
     * Money leaving one of the user's accounts and arriving in another (Al Rajhi → Barq, Barq → Al Rajhi)
     * shows up as "out" at one and "in" at the other. Same amount within an hour between two different
     * accounts = a move between the user's own accounts: neither income nor spending.
     */
    suspend fun pairOwnTransfers() = db.withTransaction {
        val txs = db.transactions().since(System.currentTimeMillis() - 400L * 24 * 3600 * 1000)
            .filter { !it.excluded && !it.manual && it.status == "COMPLETED" }
        val acc = db.accounts().all().associateBy { it.id }
        fun root(id: Long?) = id?.let { acc[it]?.mergedIntoId ?: it }
        val used = HashSet<Long>()
        val ins = txs.filter { it.type == "TRANSFER_IN" || it.type == "DEPOSIT" }
        val outs = txs.filter { it.type == "TRANSFER_OUT" || it.type == "INTERNAL_TRANSFER" }
        for (i in ins.sortedBy { it.occurredAt }) {
            val o = outs.filter { it.id !in used && it.amountMinor == i.amountMinor && root(it.accountId) != root(i.accountId) &&
                kotlin.math.abs(it.occurredAt - i.occurredAt) <= 60L * 60 * 1000 }
                .minByOrNull { kotlin.math.abs(it.occurredAt - i.occurredAt) } ?: continue
            used += o.id
            db.transactions().update(i.copy(type = TxType.INTERNAL_TRANSFER.name, category = null, needsReview = false, reviewReasons = "paired_own_transfer,own_in"))
            if (o.type == "TRANSFER_OUT") db.transactions().update(o.copy(type = TxType.INTERNAL_TRANSFER.name, category = null, reviewReasons = "paired_own_transfer,own_out"))
        }
    }

    /**
     * Every bank/wallet keeps a single current account; the extra numbers found in messages (old cards,
     * funding cards, other sub-accounts) are folded into it automatically. Credit cards/BNPL stay separate.
     */
    suspend fun oneAccountPerInstitution() = db.withTransaction {
        val usage = db.transactions().all().groupingBy { it.accountId }.eachCount()
        val main = ledger.primaryCard()
        db.accounts().all()
            .filter { it.mergedIntoId == null && (it.kind == AccountKind.BANK || it.kind == AccountKind.WALLET) }
            // Once a main card is chosen, another card with no account number of its own (e.g. a Visa card
            // with its own balance) stays a separate account instead of being folded into the main one.
            .filter { main == null || it.cardLast4 == null || it.cardLast4 == main || it.accountSuffix != null }
            .groupBy { it.institutionId }
            .forEach { (_, list) ->
                if (list.size < 2) return@forEach
                val target = list.maxBy { (if (it.confirmed) 1_000_000 else 0) + (usage[it.id] ?: 0) }
                list.filter { it.id != target.id }.forEach { ledger.mergeAccounts(it, target) }
                db.accounts().byId(target.id)?.let { db.accounts().update(it.copy(name = it.institutionName, confirmed = true)) }
            }
    }

    /** Review reasons that the app can settle itself (older rows from before these rules). */
    suspend fun autoResolveReview() = db.withTransaction {
        val auto = setOf("large_amount", "foreign_amount_without_sar", "no_sar_amount", "date_from_received_time", "unverified_institution", "sar_estimated_fx", "sar_estimated_usd_peg")
        for (t in db.transactions().all().filter { it.needsReview && !it.excluded }) {
            val reasons = t.reviewReasons.split(",").filter { it.isNotBlank() }.toSet()
            if (!auto.containsAll(reasons)) continue
            var fixed = t.copy(needsReview = false, reviewReasons = (reasons - "no_sar_amount" - "foreign_amount_without_sar").joinToString(","))
            if (t.amountMinor == 0L && t.originalAmountMinor != null && t.originalCurrency != null) {
                val rate = app.tibyan.engine.sms.Currencies.approxSarRate[t.originalCurrency] ?: continue
                val sar = java.math.BigDecimal.valueOf(t.originalAmountMinor, app.tibyan.engine.sms.Currencies.exponent(t.originalCurrency))
                    .multiply(java.math.BigDecimal(rate)).movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).toLong()
                fixed = fixed.copy(amountMinor = sar, reviewReasons = fixed.reviewReasons + ",sar_estimated_fx")
            }
            db.transactions().update(fixed)
        }
    }

    /** Each card belongs to one bank; the same digits in other banks' messages (top-ups, transfers) are detached. */
    suspend fun assignCardOwners() = db.withTransaction {
        db.transactions().cardUsage().owners().forEach { db.transactions().detachForeignCard(it.last4, it.institutionId) }
    }

    suspend fun consolidateCrossBank() = db.withTransaction {
        val accounts = db.accounts().all().filter { it.mergedIntoId == null && it.kind != AccountKind.CASH }
        val txCount = db.transactions().all().groupingBy { it.accountId }.eachCount()
        fun ids(a: AccountEntity) = listOfNotNull(a.cardLast4?.let { "c$it" }, a.accountSuffix?.let { "a$it" }, a.cardLast4?.let { "a$it" }, a.accountSuffix?.let { "c$it" })
        val byId = HashMap<String, MutableList<AccountEntity>>()
        accounts.forEach { a -> ids(a).map { it.drop(1) }.distinct().forEach { byId.getOrPut(it) { mutableListOf() } += a } }
        for ((_, group) in byId) {
            if (group.map { it.institutionId }.distinct().size < 2) continue
            val owner = group.maxBy { (if (it.confirmed) 1_000_000 else 0) + (txCount[it.id] ?: 0) }
            for (a in group) {
                if (a.institutionId == owner.institutionId || a.confirmed || a.mergedIntoId != null) continue
                val general = accounts.firstOrNull { it.institutionId == a.institutionId && it.cardLast4 == null && it.accountSuffix == null }
                    ?: a.copy(id = 0, name = a.institutionName, cardLast4 = null, accountSuffix = null, reportedBalanceMinor = null, reportedBalanceAt = null)
                        .let { it.copy(id = db.accounts().insert(it)) }
                db.transactions().reassignAccount(a.id, general.id)
                db.accounts().update(a.copy(mergedIntoId = general.id, hidden = true))
            }
        }
    }

    private enum class Result { BOOKED, REVIEW, DUPLICATE, IGNORED }

    private suspend fun processOne(parser: FinancialMessageParser, m: MessageEntity): Result {
        val raw = RawMessage(m.sender, m.body, m.receivedAt.toLdt(), RawMessage.Source.valueOf(m.source))
        val p = parser.parse(raw)
        if (p.kind != MessageKind.FINANCIAL) {
            // OTP bodies are wiped immediately: never stored, never visible to the assistant.
            val body = if (p.kind == MessageKind.OTP) "" else m.body
            db.messages().update(m.copy(kind = p.kind.name, state = "IGNORED", body = body))
            return Result.IGNORED
        }
        return db.withTransaction {
            val account = resolveAccount(p)
            // A balance stated in a message about another card (e.g. a credit card's available limit) never
            // becomes this account's balance.
            p.balance?.takeIf { p.cardLast4 == null || account?.cardLast4 == null || account.cardLast4 == p.cardLast4 }
                ?.let { b -> updateReportedBalance(account, b.minor, p.balanceType?.name, (p.occurredAt ?: raw.receivedAt).toMillis()) }
            if (p.type == TxType.BALANCE_ONLY) {
                db.messages().update(m.copy(kind = p.kind.name, state = "PROCESSED"))
                return@withTransaction Result.IGNORED
            }
            var tx = toEntity(p, m.id, account?.id)
            // Note: "سداد فاتورة … بطاقة:6953;فيزا" is a bill PAID WITH the credit card (a card expense/debt),
            // not a repayment of the card. Only «سداد» wording without «فاتورة» is a repayment (parser rule).
            // Transfer to one of the user's own accounts = moving money, not spending.
            if (p.type == TxType.TRANSFER_OUT && p.toAccountSuffix != null &&
                db.accounts().all().any { it.accountSuffix == p.toAccountSuffix }
            ) tx = tx.copy(type = TxType.INTERNAL_TRANSFER.name)
            val categorized = tx.copy(category = ledger.categorize(tx.merchant, TxType.valueOf(tx.type)))
            // Re-analysis of a message the user already confirmed or edited: keep their row, but refresh what
            // the reader got wrong before (e.g. an amount misread) unless they changed that field themselves.
            db.transactions().manualForMessage(m.id)?.let { old ->
                val edited = db.audit().userEditedFields(old.id).toSet()
                val fixed = old.copy(
                    amountMinor = if ("amount" in edited) old.amountMinor else categorized.amountMinor,
                    feesMinor = if ("amount" in edited) old.feesMinor else categorized.feesMinor,
                    type = if ("type" in edited) old.type else categorized.type,
                    merchant = if ("merchant" in edited) old.merchant else categorized.merchant,
                    cardLast4 = old.cardLast4 ?: categorized.cardLast4,
                    occurredAt = if ("date" in edited || "occurredAt" in edited) old.occurredAt else categorized.occurredAt,
                )
                if (fixed != old) {
                    db.transactions().update(fixed.copy(updatedAt = System.currentTimeMillis()))
                    if (fixed.amountMinor != old.amountMinor) db.audit().insert(app.tibyan.data.db.AuditEntity(transactionId = old.id, field = "amount", oldValue = old.amountMinor.toString(), newValue = fixed.amountMinor.toString(), actor = "system"))
                }
                db.messages().update(m.copy(kind = p.kind.name, state = "PROCESSED"))
                return@withTransaction Result.DUPLICATE
            }
            val outcome = ledger.book(categorized)
            db.messages().update(m.copy(kind = p.kind.name, state = "PROCESSED"))
            when {
                outcome is Deduplicator.Decision.Duplicate -> Result.DUPLICATE
                categorized.needsReview -> Result.REVIEW
                else -> Result.BOOKED
            }
        }
    }

    private fun toEntity(p: ParsedMessage, messageId: Long, accountId: Long?): TransactionEntity {
        val sar = p.bookableSar
        val reasons = p.issues.toMutableList()
        if (sar == null) reasons += "no_sar_amount"
        return TransactionEntity(
            accountId = accountId,
            sourceMessageId = messageId,
            type = p.type.name,
            status = p.status.name,
            amountMinor = sar?.minor ?: 0,
            feesMinor = p.fees?.takeIf { it.currency == "SAR" }?.minor ?: 0,
            originalAmountMinor = p.amount?.takeIf { it.currency != "SAR" }?.minor,
            originalCurrency = p.amount?.currency?.takeIf { it != "SAR" },
            occurredAt = (p.occurredAt ?: LocalDateTime.now(RIYADH)).toMillis(),
            merchant = p.merchant,
            beneficiary = p.beneficiary,
            counterparty = p.counterparty,
            reference = p.reference,
            cardLast4 = p.cardLast4,
            paymentMethod = p.paymentMethod?.name,
            location = p.location,
            confidence = p.confidence,
            needsReview = p.needsReview || sar == null,
            reviewReasons = reasons.joinToString(","),
        )
    }

    /** Finds the account by institution + card/account suffix; creates an unconfirmed one if new. */
    private suspend fun resolveAccount(p: ParsedMessage): AccountEntity? {
        val inst = p.institution ?: return null
        val all = db.accounts().all()
        val sameInst = all.filter { it.institutionId == inst.id }
        val match = sameInst.firstOrNull { p.cardLast4 != null && it.cardLast4 == p.cardLast4 }
            ?: sameInst.firstOrNull { p.accountSuffix != null && it.accountSuffix == p.accountSuffix }
            ?: sameInst.firstOrNull { p.cardLast4 == null && p.accountSuffix == null && it.cardLast4 == null && it.accountSuffix == null }
        if (match != null) {
            // Learn the link between a card and its account (e.g. "عبر9001" + "من7700" in one message).
            var filled = match.copy(cardLast4 = match.cardLast4 ?: p.cardLast4, accountSuffix = match.accountSuffix ?: p.accountSuffix)
            // A message that calls this card a credit card reclassifies an auto-discovered account.
            if (p.cardType == CardType.CREDIT && filled.kind == AccountKind.BANK && !filled.confirmed) {
                filled = filled.copy(kind = AccountKind.CREDIT_CARD, balanceType = "CREDIT_AVAILABLE")
            }
            // A card that has its own account was folded into another card's account: give it back its own.
            val parent = filled.mergedIntoId?.let { db.accounts().byId(it) }
            if (parent != null && filled.cardLast4 != null && parent.cardLast4 != null && parent.cardLast4 != filled.cardLast4) {
                filled = filled.copy(mergedIntoId = null)
                db.accounts().update(filled)
                db.transactions().reassignCard(parent.id, filled.id, filled.cardLast4!!)
                return filled
            }
            if (filled != match) db.accounts().update(filled)
            return parent ?: filled
        }
        val kind = when {
            inst.id == "tamara" || inst.id == "tabby" -> AccountKind.BNPL
            inst.id in setOf("urpay", "stcbank", "barq", "tiqmo") -> AccountKind.WALLET
            p.cardType == CardType.CREDIT || p.balanceType?.name == "CREDIT_AVAILABLE" -> AccountKind.CREDIT_CARD
            else -> AccountKind.BANK
        }
        val suffix = p.cardLast4?.let { " •$it" } ?: p.accountSuffix?.let { " •$it" } ?: ""
        val entity = AccountEntity(
            institutionId = inst.id, institutionName = inst.nameAr, institutionKnown = inst.known,
            kind = kind, name = inst.nameAr + suffix, cardLast4 = p.cardLast4, accountSuffix = p.accountSuffix,
        )
        return entity.copy(id = db.accounts().insert(entity))
    }

    private suspend fun updateReportedBalance(a: AccountEntity?, minor: Long, type: String?, at: Long) {
        if (a == null) return
        if (a.reportedBalanceAt != null && a.reportedBalanceAt > at) return // older message, keep newer balance
        val t = if (a.kind == AccountKind.CREDIT_CARD || a.kind == AccountKind.BNPL) "CREDIT_AVAILABLE" else type
        db.accounts().update(a.copy(reportedBalanceMinor = minor, reportedBalanceAt = at, balanceType = t))
    }

    companion object {
        /** Same sender + same body + same minute = same message (re-import, duplicate broadcast). */
        fun fingerprint(raw: RawMessage): String {
            val minute = raw.receivedAt.withSecond(0).withNano(0)
            val d = MessageDigest.getInstance("SHA-256").digest("${raw.sender}|$minute|${raw.body.trim()}".toByteArray())
            return d.joinToString("") { "%02x".format(it) }
        }
    }
}
