package app.tibyan.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class AccountKind { BANK, CREDIT_CARD, WALLET, CASH, BNPL, DEBT, ASSET }

@Entity(tableName = "accounts", indices = [Index("institutionId")])
data class AccountEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val institutionId: String,
    val institutionName: String,
    val institutionKnown: Boolean,
    val kind: AccountKind,
    val name: String,
    val cardLast4: String? = null,
    val accountSuffix: String? = null,
    val reportedBalanceMinor: Long? = null,
    val reportedBalanceAt: Long? = null,
    /** AVAILABLE, LEDGER or CREDIT_AVAILABLE (credit limit is never counted as cash). */
    val balanceType: String? = null,
    /** User confirmed the auto-discovered account. */
    val confirmed: Boolean = false,
    /** When merged, transactions point to [mergedIntoId]; this row stays for card matching. */
    val mergedIntoId: Long? = null,
    val hidden: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "transactions",
    indices = [Index("occurredAt"), Index("accountId"), Index("category"), Index("needsReview"), Index("merchant"), Index("reference")],
)
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val accountId: Long?,
    val sourceMessageId: Long?,
    val type: String,
    val status: String,
    val amountMinor: Long,
    val feesMinor: Long = 0,
    val originalAmountMinor: Long? = null,
    val originalCurrency: String? = null,
    val occurredAt: Long,
    val merchant: String? = null,
    val beneficiary: String? = null,
    val counterparty: String? = null,
    val category: String? = null,
    val reference: String? = null,
    val cardLast4: String? = null,
    val paymentMethod: String? = null,
    val location: String? = null,
    val confidence: Double = 1.0,
    val needsReview: Boolean = false,
    val reviewReasons: String = "",
    /** Duplicates, superseded pending holds etc. stay in the ledger for audit but are not counted. */
    val excluded: Boolean = false,
    val linkedToId: Long? = null,
    val note: String? = null,
    val manual: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

/**
 * Every message that reached the engine. OTP messages are stored with an empty body (hash only) so they
 * are skipped next time and never shown to the assistant.
 */
@Entity(tableName = "messages", indices = [Index(value = ["fingerprint"], unique = true), Index("state")])
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fingerprint: String,
    val sender: String,
    val body: String,
    val receivedAt: Long,
    val source: String,
    val kind: String = "PENDING",
    /** QUEUED -> PROCESSED / IGNORED / FAILED */
    val state: String = "QUEUED",
    val error: String? = null,
)

@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey val id: String,
    val nameAr: String,
    val nameEn: String,
    val color: Long,
    val icon: String,
    val builtIn: Boolean = true,
    val mergedInto: String? = null,
    val sortOrder: Int = 0,
)

/** Learned from user corrections: "merchant X is category Y". Editable and deletable. */
@Entity(tableName = "merchant_rules", indices = [Index(value = ["merchantKey"], unique = true)])
data class MerchantRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val merchantKey: String,
    val displayName: String,
    val category: String,
    val createdAt: Long = System.currentTimeMillis(),
    val hits: Int = 0,
)

@Entity(tableName = "audit_log", indices = [Index("transactionId")])
data class AuditEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val transactionId: Long,
    val field: String,
    val oldValue: String?,
    val newValue: String?,
    val actor: String,
    val at: Long = System.currentTimeMillis(),
)

enum class ObligationKind { INSTALLMENT, BILL, SUBSCRIPTION, LOAN, BNPL, PERSONAL_DEBT_OWED, PERSONAL_DEBT_LENT, OTHER }

@Entity(tableName = "obligations")
data class ObligationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val kind: ObligationKind,
    val installmentMinor: Long,
    val totalMinor: Long? = null,
    val paidMinor: Long = 0,
    val dueDay: Int? = null,
    val remainingCount: Int? = null,
    val endDate: Long? = null,
    /** Text matched against merchant/beneficiary/institution to auto-link payments. */
    val matchKeyword: String? = null,
    val lastPaidAt: Long? = null,
    val active: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "goals")
data class GoalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val targetMinor: Long,
    /** Only money the user confirmed as actually saved. */
    val savedMinor: Long = 0,
    val targetDate: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

/** Facts the user chose to let the assistant remember. Fully viewable/deletable. */
@Entity(tableName = "assistant_memory")
data class AssistantMemoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    val createdAt: Long = System.currentTimeMillis(),
)
