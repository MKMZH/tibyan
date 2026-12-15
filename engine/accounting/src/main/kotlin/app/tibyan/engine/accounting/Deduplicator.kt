package app.tibyan.engine.accounting

import app.tibyan.engine.sms.TxStatus
import app.tibyan.engine.sms.TxType
import java.time.Duration

/**
 * Decides how a new transaction relates to existing ones. Matching never relies on the amount alone:
 * it needs a shared reference, or the same amount + the same card/account + a matching merchant within
 * a short window.
 */
object Deduplicator {
    sealed interface Decision {
        data object New : Decision
        /** Same transaction reported twice (SMS + notification, re-import). Do not book again. */
        data class Duplicate(val existingId: Long, val reason: String) : Decision
        /** A completed transaction that finalises an earlier pending hold: the pending one is superseded. */
        data class CompletesPending(val pendingId: Long) : Decision
        /** A refund/reversal linked to the purchase it cancels. */
        data class Cancels(val purchaseId: Long) : Decision
    }

    private val DUP_WINDOW = Duration.ofMinutes(10)
    private val PENDING_WINDOW = Duration.ofDays(10)
    private val REFUND_WINDOW = Duration.ofDays(120)

    fun decide(new: LedgerTx, existing: List<LedgerTx>): Decision {
        val candidates = existing.filter { !it.excluded && it.id != new.id }

        // 1. Same bank reference number = same transaction, regardless of source.
        if (new.reference != null) {
            candidates.firstOrNull { it.reference == new.reference && it.type == new.type && it.amountMinor == new.amountMinor }
                ?.let { return Decision.Duplicate(it.id, "same_reference") }
        }

        // 2. Near-identical report within minutes from another channel.
        candidates.firstOrNull { e ->
            e.type == new.type && e.status == new.status && e.amountMinor == new.amountMinor &&
                sameInstrument(e, new) && merchantsCompatible(e, new) &&
                Duration.between(e.occurredAt, new.occurredAt).abs() <= DUP_WINDOW
        }?.let { return Decision.Duplicate(it.id, "same_amount_instrument_merchant_time") }

        // 3. Completed purchase finalising a pending hold.
        if (new.status == TxStatus.COMPLETED && new.type.isPurchase) {
            candidates.filter {
                it.status == TxStatus.PENDING && it.type.isPurchase && it.linkedToId == null &&
                    sameInstrument(it, new) && merchantsCompatible(it, new) &&
                    !new.occurredAt.isBefore(it.occurredAt.minusHours(1)) &&
                    Duration.between(it.occurredAt, new.occurredAt) <= PENDING_WINDOW &&
                    // Hotels/fuel can finalise a different amount; allow ±20% when merchant matches exactly.
                    withinRatio(it.amountMinor, new.amountMinor, if (it.merchant != null && it.merchant == new.merchant) 0.2 else 0.0)
            }.minByOrNull { Duration.between(it.occurredAt, new.occurredAt).abs() }
                ?.let { return Decision.CompletesPending(it.id) }
        }

        // 4. Refund / reversal of an earlier purchase.
        if (new.type == TxType.REFUND || new.type == TxType.REVERSAL) {
            candidates.filter {
                it.type.isPurchase && it.status == TxStatus.COMPLETED && it.linkedToId == null &&
                    it.amountMinor >= new.amountMinor && sameInstrument(it, new) && merchantsCompatible(it, new) &&
                    !it.occurredAt.isAfter(new.occurredAt) &&
                    Duration.between(it.occurredAt, new.occurredAt) <= REFUND_WINDOW
            }.minByOrNull { Duration.between(it.occurredAt, new.occurredAt) }
                ?.let { return Decision.Cancels(it.id) }
        }
        return Decision.New
    }

    private fun sameInstrument(a: LedgerTx, b: LedgerTx): Boolean = when {
        a.cardLast4 != null && b.cardLast4 != null -> a.cardLast4 == b.cardLast4
        a.accountId != null && b.accountId != null -> a.accountId == b.accountId
        else -> false // not enough evidence to call them the same
    }

    private fun merchantsCompatible(a: LedgerTx, b: LedgerTx): Boolean {
        val x = a.merchant?.let(::norm) ?: return b.merchant == null
        val y = b.merchant?.let(::norm) ?: return false
        return x == y || x.startsWith(y) || y.startsWith(x)
    }

    private fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    private fun withinRatio(a: Long, b: Long, ratio: Double): Boolean {
        if (ratio == 0.0) return a == b
        val diff = kotlin.math.abs(a - b).toDouble()
        return diff <= a * ratio
    }
}
