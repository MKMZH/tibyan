package app.tibyan.di

import android.content.Context
import app.tibyan.data.Categories
import app.tibyan.data.db.AccountEntity
import app.tibyan.data.db.AccountKind
import app.tibyan.data.db.TibyanDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides @Singleton
    fun database(@ApplicationContext context: Context): TibyanDatabase {
        val db = TibyanDatabase.build(context)
        // Seed built-in categories and the cash wallet once (idempotent).
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            db.categories().insertAll(Categories.defaults)
            if (db.accounts().all().none { it.kind == AccountKind.CASH }) {
                db.accounts().insert(
                    AccountEntity(
                        institutionId = "cash", institutionName = "النقد", institutionKnown = true,
                        kind = AccountKind.CASH, name = "المحفظة النقدية", confirmed = true,
                    )
                )
            }
        }
        return db
    }
}
