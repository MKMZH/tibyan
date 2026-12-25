package app.tibyan.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts WHERE mergedIntoId IS NULL ORDER BY kind, institutionName")
    fun observeActive(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts")
    suspend fun all(): List<AccountEntity>

    @Query("SELECT * FROM accounts WHERE id = :id")
    suspend fun byId(id: Long): AccountEntity?

    @Query("SELECT * FROM accounts WHERE id = :id")
    fun observe(id: Long): Flow<AccountEntity?>

    @Insert suspend fun insert(a: AccountEntity): Long
    @Update suspend fun update(a: AccountEntity)

    @Query("DELETE FROM accounts WHERE confirmed = 0 AND kind != 'CASH' AND id NOT IN (SELECT DISTINCT accountId FROM transactions WHERE accountId IS NOT NULL)")
    suspend fun deleteUnconfirmedUnused()

    /** Only discovered accounts that matter: they report a balance or have at least 3 transactions. */
    @Query(
        """SELECT COUNT(*) FROM accounts a WHERE a.confirmed = 0 AND a.mergedIntoId IS NULL AND a.hidden = 0 AND a.kind != 'CASH'
           AND (a.reportedBalanceMinor IS NOT NULL OR (SELECT COUNT(*) FROM transactions t WHERE t.accountId = a.id) >= 3)"""
    )
    fun observeUnconfirmedCount(): Flow<Int>

    @Query("SELECT accountId AS accountId, COUNT(*) AS n, MAX(occurredAt) AS lastAt FROM transactions WHERE accountId IS NOT NULL GROUP BY accountId")
    fun observeUsage(): Flow<List<AccountUsage>>
}

@Dao
interface TransactionDao {
    @Query("SELECT * FROM transactions WHERE occurredAt >= :from AND occurredAt < :to ORDER BY occurredAt DESC")
    suspend fun between(from: Long, to: Long): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE occurredAt >= :from AND occurredAt < :to ORDER BY occurredAt DESC")
    fun observeBetween(from: Long, to: Long): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions ORDER BY occurredAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<TransactionEntity>>

    @Query(
        """SELECT * FROM transactions
           WHERE (:q = '' OR merchant LIKE '%' || :q || '%' OR beneficiary LIKE '%' || :q || '%' OR counterparty LIKE '%' || :q || '%' OR note LIKE '%' || :q || '%')
             AND (:category IS NULL OR category = :category)
             AND (:accountId IS NULL OR accountId = :accountId)
             AND (:minAmount IS NULL OR amountMinor >= :minAmount)
             AND occurredAt >= :from AND occurredAt < :to
           ORDER BY occurredAt DESC LIMIT :limit"""
    )
    fun search(q: String, category: String?, accountId: Long?, minAmount: Long?, from: Long, to: Long, limit: Int): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE needsReview = 1 AND excluded = 0 ORDER BY occurredAt DESC")
    fun observeNeedsReview(): Flow<List<TransactionEntity>>

    @Query("SELECT COUNT(*) FROM transactions WHERE needsReview = 1 AND excluded = 0")
    fun observeNeedsReviewCount(): Flow<Int>

    @Query("SELECT * FROM transactions WHERE accountId = :accountId ORDER BY occurredAt DESC LIMIT 200")
    fun observeForAccount(accountId: Long): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE id = :id")
    fun observe(id: Long): Flow<TransactionEntity?>

    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun byId(id: Long): TransactionEntity?

    @Query("SELECT * FROM transactions WHERE occurredAt >= :from")
    suspend fun since(from: Long): List<TransactionEntity>

    @Query("SELECT * FROM transactions")
    suspend fun all(): List<TransactionEntity>

    @Insert suspend fun insert(t: TransactionEntity): Long
    @Update suspend fun update(t: TransactionEntity)

    @Query("UPDATE transactions SET accountId = :to WHERE accountId = :from")
    suspend fun reassignAccount(from: Long, to: Long)

    @Query("UPDATE transactions SET accountId = :to WHERE accountId = :from AND cardLast4 = :card")
    suspend fun reassignCard(from: Long, to: Long, card: String)

    @Query("UPDATE transactions SET category = :category, updatedAt = :now WHERE merchant = :merchant AND manual = 0")
    suspend fun recategorizeMerchant(merchant: String, category: String, now: Long = System.currentTimeMillis())

    @Query("SELECT COUNT(*) FROM transactions")
    fun observeCount(): Flow<Int>

    @Query(
        """SELECT cardLast4 AS last4, COUNT(*) AS n, MAX(occurredAt) AS lastAt, MAX(accountId) AS accountId
           FROM transactions WHERE cardLast4 IS NOT NULL AND excluded = 0
           GROUP BY cardLast4 ORDER BY lastAt DESC"""
    )
    fun observeCards(): Flow<List<CardStat>>

    @Query(
        """SELECT t.cardLast4 AS last4, a.institutionId AS institutionId, a.institutionName AS institutionName,
                  COUNT(*) AS n, SUM(CASE WHEN t.type LIKE 'PURCHASE%' THEN 1 ELSE 0 END) AS purchases, MAX(t.occurredAt) AS lastAt
           FROM transactions t JOIN accounts a ON a.id = t.accountId
           WHERE t.cardLast4 IS NOT NULL AND t.excluded = 0
           GROUP BY t.cardLast4, a.institutionId"""
    )
    fun observeCardUsage(): Flow<List<CardUsage>>

    @Query(
        """SELECT t.cardLast4 AS last4, a.institutionId AS institutionId, a.institutionName AS institutionName,
                  COUNT(*) AS n, SUM(CASE WHEN t.type LIKE 'PURCHASE%' THEN 1 ELSE 0 END) AS purchases, MAX(t.occurredAt) AS lastAt
           FROM transactions t JOIN accounts a ON a.id = t.accountId
           WHERE t.cardLast4 IS NOT NULL GROUP BY t.cardLast4, a.institutionId"""
    )
    suspend fun cardUsage(): List<CardUsage>

    @Query("UPDATE transactions SET cardLast4 = NULL WHERE cardLast4 = :card AND accountId IN (SELECT id FROM accounts WHERE institutionId != :ownerInstitution)")
    suspend fun detachForeignCard(card: String, ownerInstitution: String)

    @Query("SELECT * FROM transactions WHERE (:card IS NULL OR cardLast4 = :card) AND occurredAt >= :from AND occurredAt < :to ORDER BY occurredAt DESC")
    fun observeByCard(card: String?, from: Long, to: Long): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE sourceMessageId = :messageId AND manual = 1 LIMIT 1")
    suspend fun manualForMessage(messageId: Long): TransactionEntity?

    /** Removes automatically booked rows; rows the user created or edited (manual = 1) are kept. */
    @Query("DELETE FROM transactions WHERE manual = 0")
    suspend fun deleteAutomatic()

    @Query("DELETE FROM audit_log WHERE transactionId NOT IN (SELECT id FROM transactions)")
    suspend fun deleteOrphanAudit()
}

@Dao
interface MessageDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(m: MessageEntity): Long

    @Query("SELECT * FROM messages WHERE state = 'QUEUED' ORDER BY receivedAt LIMIT :limit")
    suspend fun queued(limit: Int): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE id = :id")
    suspend fun byId(id: Long): MessageEntity?

    @Update suspend fun update(m: MessageEntity)

    @Query(
        """SELECT m.sender AS sender, m.body AS body, t.reviewReasons AS reasons FROM messages m
           JOIN transactions t ON t.sourceMessageId = m.id
           WHERE t.needsReview = 1 AND t.excluded = 0 AND m.body != '' ORDER BY t.occurredAt DESC LIMIT 2000"""
    )
    suspend fun reviewSamples(): List<ReviewSample>

    @Query("UPDATE messages SET state = 'QUEUED', kind = 'PENDING', error = NULL")
    suspend fun requeueAll()

    @Query("SELECT COUNT(*) FROM messages WHERE state = 'QUEUED'")
    fun observeQueued(): Flow<Int>

    @Query("SELECT state, COUNT(*) AS n FROM messages GROUP BY state")
    fun observeStats(): Flow<List<StateCount>>
}

data class AccountUsage(val accountId: Long, val n: Int, val lastAt: Long)

data class CardUsage(val last4: String, val institutionId: String, val institutionName: String, val n: Int, val purchases: Int, val lastAt: Long)

/** A card with its owning bank (where it is actually used to buy). */
data class OwnedCard(val last4: String, val institutionId: String, val institutionName: String, val n: Int, val lastAt: Long)

fun List<CardUsage>.owners(): List<OwnedCard> = groupBy { it.last4 }.map { (card, rows) ->
    // Purchases weigh far more than mentions in other banks' top-up / transfer messages.
    val owner = rows.maxBy { it.purchases * 10 + it.n }
    OwnedCard(card, owner.institutionId, owner.institutionName, owner.n, owner.lastAt)
}.sortedByDescending { it.n }

data class CardStat(val last4: String, val n: Int, val lastAt: Long, val accountId: Long?)

data class ReviewSample(val sender: String, val body: String, val reasons: String)

data class StateCount(val state: String, val n: Int)

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories WHERE mergedInto IS NULL ORDER BY sortOrder, nameAr")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories")
    suspend fun all(): List<CategoryEntity>

    @Upsert suspend fun upsert(c: CategoryEntity)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertAll(c: List<CategoryEntity>)

    @Query("UPDATE transactions SET category = :to WHERE category = :from")
    suspend fun moveTransactions(from: String, to: String)
}

@Dao
interface RuleDao {
    @Query("SELECT * FROM merchant_rules ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<MerchantRuleEntity>>

    @Query("SELECT * FROM merchant_rules")
    suspend fun all(): List<MerchantRuleEntity>

    @Upsert suspend fun upsert(r: MerchantRuleEntity)

    @Query("DELETE FROM merchant_rules WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM merchant_rules WHERE merchantKey = :key")
    suspend fun byKey(key: String): MerchantRuleEntity?
}

@Dao
interface AuditDao {
    @Insert suspend fun insert(a: AuditEntity)

    @Query("SELECT * FROM audit_log WHERE transactionId = :txId ORDER BY at DESC")
    fun observeFor(txId: Long): Flow<List<AuditEntity>>

    @Query("SELECT DISTINCT field FROM audit_log WHERE transactionId = :txId AND actor = 'user'")
    suspend fun userEditedFields(txId: Long): List<String>
}

@Dao
interface PlanningDao {
    @Query("SELECT * FROM obligations WHERE active = 1 ORDER BY dueDay")
    fun observeObligations(): Flow<List<ObligationEntity>>

    @Query("SELECT * FROM obligations WHERE active = 1")
    suspend fun activeObligations(): List<ObligationEntity>

    @Upsert suspend fun upsertObligation(o: ObligationEntity)

    @Query("UPDATE obligations SET active = 0 WHERE id = :id")
    suspend fun archiveObligation(id: Long)

    @Query("SELECT * FROM goals ORDER BY createdAt")
    fun observeGoals(): Flow<List<GoalEntity>>

    @Upsert suspend fun upsertGoal(g: GoalEntity)

    @Query("DELETE FROM goals WHERE id = :id")
    suspend fun deleteGoal(id: Long)

    @Query("SELECT * FROM assistant_memory ORDER BY createdAt DESC")
    fun observeMemory(): Flow<List<AssistantMemoryEntity>>

    @Insert suspend fun insertMemory(m: AssistantMemoryEntity)

    @Query("DELETE FROM assistant_memory WHERE id = :id")
    suspend fun deleteMemory(id: Long)

    @Query("DELETE FROM assistant_memory")
    suspend fun clearMemory()
}
