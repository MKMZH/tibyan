package app.tibyan.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore by preferencesDataStore("settings")

data class AppSettings(
    val onboardingDone: Boolean = false,
    val biometricLock: Boolean = true,
    val blockScreenshots: Boolean = true,
    val hideAmounts: Boolean = false,
    val payDay: Int = 27,
    val shiftWeekendEarlier: Boolean = true,
    val savingsReserveMinor: Long = 0,
    val emergencyReserveMinor: Long = 0,
    val lastImportedSmsDate: Long = 0,
    val importFromDays: Int = 180,
    val processOnlyWhileCharging: Boolean = false,
    val notifyNewTransactions: Boolean = true,
    val notifyDailySummary: Boolean = true,
    /** Salary date of the last cycle report shown (once per salary). */
    val lastSalaryReport: String? = null,
    val notificationsShowAmounts: Boolean = false,
    val darkMode: String = "system",
    val autoLockSeconds: Int = 60,
    /** Last 4 digits of the main card; null = all cards. Drives every dashboard/budget/assistant figure. */
    val primaryCard: String? = null,
    /** Optional first name for the greeting on Home. */
    val userName: String? = null,
    /**
     * "salary" (default): salary-to-salary cycle — cash received since the salary − cash paid out since.
     * "auto": running balance when confirmed, else salary. "balance": running balance only.
     */
    val budgetMode: String = "salary",
    /** The one balance the user typed (halalas) and when. Everything after it is added from messages. */
    val anchorBalanceMinor: Long? = null,
    val anchorAt: Long? = null,
    /** App version whose engine last analysed all messages; a newer version re-analyses automatically. */
    val analyzedVersion: Int = 0,
)

@Singleton
class SettingsRepository @Inject constructor(@ApplicationContext private val context: Context) {
    private object K {
        val onboarding = booleanPreferencesKey("onboarding_done")
        val bio = booleanPreferencesKey("biometric_lock")
        val shots = booleanPreferencesKey("block_screenshots")
        val hide = booleanPreferencesKey("hide_amounts")
        val payDay = intPreferencesKey("pay_day")
        val shift = booleanPreferencesKey("shift_weekend")
        val savings = longPreferencesKey("savings_reserve")
        val emergency = longPreferencesKey("emergency_reserve")
        val lastSms = longPreferencesKey("last_imported_sms_date")
        val importDays = intPreferencesKey("import_from_days")
        val charging = booleanPreferencesKey("only_charging")
        val notifyTx = booleanPreferencesKey("notify_tx")
        val notifyDaily = booleanPreferencesKey("notify_daily")
        val lastSalaryReport = stringPreferencesKey("last_salary_report")
        val notifyAmounts = booleanPreferencesKey("notify_amounts")
        val dark = stringPreferencesKey("dark_mode")
        val autoLock = intPreferencesKey("auto_lock")
        val primaryCard = stringPreferencesKey("primary_card")
        val userName = stringPreferencesKey("user_name")
        val budgetMode = stringPreferencesKey("budget_mode_v3")
        val anchorBalance = longPreferencesKey("anchor_balance")
        val anchorAt = longPreferencesKey("anchor_at")
        val analyzedVersion = intPreferencesKey("analyzed_version")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { p -> p.toSettings() }

    suspend fun current(): AppSettings = settings.first()

    private fun Preferences.toSettings() = AppSettings(
        onboardingDone = this[K.onboarding] ?: false,
        biometricLock = this[K.bio] ?: true,
        blockScreenshots = this[K.shots] ?: true,
        hideAmounts = this[K.hide] ?: false,
        payDay = this[K.payDay] ?: 27,
        shiftWeekendEarlier = this[K.shift] ?: true,
        savingsReserveMinor = this[K.savings] ?: 0,
        emergencyReserveMinor = this[K.emergency] ?: 0,
        lastImportedSmsDate = this[K.lastSms] ?: 0,
        importFromDays = this[K.importDays] ?: 180,
        processOnlyWhileCharging = this[K.charging] ?: false,
        notifyNewTransactions = this[K.notifyTx] ?: true,
        notifyDailySummary = this[K.notifyDaily] ?: true,
        lastSalaryReport = this[K.lastSalaryReport],
        notificationsShowAmounts = this[K.notifyAmounts] ?: false,
        darkMode = this[K.dark] ?: "system",
        autoLockSeconds = this[K.autoLock] ?: 60,
        primaryCard = this[K.primaryCard]?.takeIf { it.isNotBlank() },
        userName = this[K.userName]?.takeIf { it.isNotBlank() },
        budgetMode = this[K.budgetMode] ?: "salary",
        anchorBalanceMinor = this[K.anchorBalance],
        anchorAt = this[K.anchorAt],
        analyzedVersion = this[K.analyzedVersion] ?: 0,
    )

    suspend fun update(block: (AppSettings) -> AppSettings) {
        context.dataStore.edit { p ->
            val n = block(p.toSettings())
            p[K.onboarding] = n.onboardingDone
            p[K.bio] = n.biometricLock
            p[K.shots] = n.blockScreenshots
            p[K.hide] = n.hideAmounts
            p[K.payDay] = n.payDay.coerceIn(1, 31)
            p[K.shift] = n.shiftWeekendEarlier
            p[K.savings] = n.savingsReserveMinor.coerceAtLeast(0)
            p[K.emergency] = n.emergencyReserveMinor.coerceAtLeast(0)
            p[K.lastSms] = n.lastImportedSmsDate
            p[K.importDays] = n.importFromDays
            p[K.charging] = n.processOnlyWhileCharging
            p[K.notifyTx] = n.notifyNewTransactions
            p[K.notifyDaily] = n.notifyDailySummary
            if (n.lastSalaryReport != null) p[K.lastSalaryReport] = n.lastSalaryReport else p.remove(K.lastSalaryReport)
            p[K.notifyAmounts] = n.notificationsShowAmounts
            p[K.dark] = n.darkMode
            p[K.autoLock] = n.autoLockSeconds
            p[K.budgetMode] = n.budgetMode
            p[K.analyzedVersion] = n.analyzedVersion
            if (n.anchorBalanceMinor == null || n.anchorAt == null) { p.remove(K.anchorBalance); p.remove(K.anchorAt) }
            else { p[K.anchorBalance] = n.anchorBalanceMinor; p[K.anchorAt] = n.anchorAt }
            if (n.primaryCard == null) p.remove(K.primaryCard) else p[K.primaryCard] = n.primaryCard
            if (n.userName == null) p.remove(K.userName) else p[K.userName] = n.userName
        }
    }

    suspend fun clear() { context.dataStore.edit { it.clear() } }
}
