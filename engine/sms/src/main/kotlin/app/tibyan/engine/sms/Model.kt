package app.tibyan.engine.sms

import java.time.LocalDateTime

/** What kind of message this is, before any financial interpretation. */
enum class MessageKind { FINANCIAL, OTP, PROMOTIONAL, NON_FINANCIAL }

enum class TxType {
    PURCHASE_POS, PURCHASE_ONLINE, PURCHASE_INTERNATIONAL,
    SALARY, DEPOSIT, TRANSFER_IN, TRANSFER_OUT, INTERNAL_TRANSFER,
    CASH_WITHDRAWAL, CASH_DEPOSIT,
    BILL_PAYMENT, INSTALLMENT, SUBSCRIPTION, FEE,
    REFUND, REVERSAL, CREDIT_CARD_PAYMENT,
    BALANCE_ONLY, UNKNOWN;

    val isPurchase get() = this == PURCHASE_POS || this == PURCHASE_ONLINE || this == PURCHASE_INTERNATIONAL
}

enum class TxStatus { COMPLETED, PENDING, DECLINED, REVERSED }

enum class CardType { MADA_DEBIT, VISA, MASTERCARD, CREDIT, PREPAID, UNKNOWN }

enum class BalanceType { AVAILABLE, LEDGER, CREDIT_AVAILABLE }

enum class PaymentMethod { CARD, APPLE_PAY, ONLINE, TRANSFER, CASH, SADAD, WALLET, UNKNOWN }

/** A financial institution. [known] = matched by the built-in knowledge base (not a closed list). */
data class Institution(val id: String, val nameAr: String, val nameEn: String, val known: Boolean)

/** A monetary amount in minor units (e.g. halalas) with its ISO currency. */
data class Amount(val minor: Long, val currency: String) {
    override fun toString() = "${Currencies.format(minor, currency)} $currency"
}

/** Text evidence that justifies an extracted field. */
data class Evidence(val field: String, val snippet: String)

/**
 * Structured result of parsing one message. Every field is nullable: when the message does not
 * contain a value, the field is null — the engine never invents data.
 */
data class ParsedMessage(
    val kind: MessageKind,
    val senderId: String,
    val institution: Institution? = null,
    val type: TxType = TxType.UNKNOWN,
    val status: TxStatus = TxStatus.COMPLETED,
    val amount: Amount? = null,
    /** Amount actually debited/credited in SAR when the message states it (foreign purchases). */
    val chargedSar: Amount? = null,
    val fees: Amount? = null,
    val vat: Amount? = null,
    val fxRate: String? = null,
    val merchant: String? = null,
    val beneficiary: String? = null,
    val counterparty: String? = null,
    val occurredAt: LocalDateTime? = null,
    val dateFromMessage: Boolean = false,
    val cardLast4: String? = null,
    val accountSuffix: String? = null,
    /** For outgoing transfers: the destination account digits (may be one of the user's own accounts). */
    val toAccountSuffix: String? = null,
    val cardType: CardType? = null,
    val balance: Amount? = null,
    val balanceType: BalanceType? = null,
    val reference: String? = null,
    val paymentMethod: PaymentMethod? = null,
    val location: String? = null,
    val confidence: Double = 0.0,
    val evidence: List<Evidence> = emptyList(),
    val issues: List<String> = emptyList(),
) {
    /** Amount in SAR to book: explicit SAR charge if present, else the amount if it is in SAR. */
    val bookableSar: Amount?
        get() = chargedSar ?: amount?.takeIf { it.currency == "SAR" }

    val needsReview: Boolean get() = kind == MessageKind.FINANCIAL && confidence < AUTO_RECORD_THRESHOLD

    companion object {
        const val AUTO_RECORD_THRESHOLD = 0.75
    }
}

/** Raw message as received from SMS, notification, share or import. Treated as untrusted data. */
data class RawMessage(
    val sender: String,
    val body: String,
    val receivedAt: LocalDateTime,
    val source: Source = Source.SMS,
) {
    enum class Source { SMS, NOTIFICATION, SHARE, IMPORT }
}
