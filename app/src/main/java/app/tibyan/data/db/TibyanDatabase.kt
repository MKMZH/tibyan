package app.tibyan.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import app.tibyan.security.KeyManager
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

class Converters {
    @TypeConverter fun kindToString(k: AccountKind) = k.name
    @TypeConverter fun stringToKind(s: String) = AccountKind.valueOf(s)
    @TypeConverter fun oKindToString(k: ObligationKind) = k.name
    @TypeConverter fun stringToOKind(s: String) = ObligationKind.valueOf(s)
}

@Database(
    entities = [
        AccountEntity::class, TransactionEntity::class, MessageEntity::class, CategoryEntity::class,
        MerchantRuleEntity::class, AuditEntity::class, ObligationEntity::class, GoalEntity::class,
        AssistantMemoryEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class TibyanDatabase : RoomDatabase() {
    abstract fun accounts(): AccountDao
    abstract fun transactions(): TransactionDao
    abstract fun messages(): MessageDao
    abstract fun categories(): CategoryDao
    abstract fun rules(): RuleDao
    abstract fun audit(): AuditDao
    abstract fun planning(): PlanningDao

    companion object {
        const val NAME = "tibyan.db"

        /**
         * SQLCipher-encrypted database. Future schema changes must ship explicit migrations — destructive
         * migration is intentionally not enabled so user data survives updates.
         */
        fun build(context: Context): TibyanDatabase {
            System.loadLibrary("sqlcipher")
            val factory = SupportOpenHelperFactory(KeyManager.databasePassphrase(context))
            return Room.databaseBuilder(context, TibyanDatabase::class.java, NAME)
                .openHelperFactory(factory)
                .build()
        }
    }
}
