package app.tibyan

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.tibyan.data.Categories
import app.tibyan.data.IngestionPipeline
import app.tibyan.data.LedgerRepository
import app.tibyan.data.RIYADH
import app.tibyan.data.SettingsRepository
import app.tibyan.data.db.TibyanDatabase
import app.tibyan.engine.sms.RawMessage
import app.tibyan.ui.HomeViewModel
import app.tibyan.ui.TransactionsViewModel
import app.tibyan.ui.screens.HomeScreen
import app.tibyan.ui.screens.MoreScreen
import app.tibyan.ui.screens.TransactionsScreen
import app.tibyan.ui.theme.TibyanTheme
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.resetMain
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDateTime

/** Renders real screens over a database filled with synthetic messages (saved under build/screens). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h1900dp-xxhdpi", application = android.app.Application::class)
class ScreensRenderTest {
    @get:Rule val rule = androidx.compose.ui.test.junit4.createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun data(): Triple<TibyanDatabase, LedgerRepository, SettingsRepository> = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, TibyanDatabase::class.java).allowMainThreadQueries().build()
        val settings = SettingsRepository(ctx)
        val now = LocalDateTime.now(RIYADH).withHour(12).withMinute(0)
        val pay = now.toLocalDate().minusDays(9)
        settings.update { it.copy(payDay = pay.dayOfMonth, shiftWeekendEarlier = false, savingsReserveMinor = 0, emergencyReserveMinor = 0, userName = "أحمد", primaryCard = null) }
        val ledger = LedgerRepository(db, settings)
        val pipe = IngestionPipeline(db, ledger)
        db.categories().insertAll(Categories.defaults)
        fun dd(x: java.time.LocalDate) = "${x.year % 100}/${x.monthValue}/${x.dayOfMonth}"
        suspend fun feed(body: String, at: LocalDateTime) = pipe.enqueue(RawMessage("AlRajhiBank", body, at, RawMessage.Source.SMS))
        for (m in listOf(pay.minusMonths(1), pay)) feed("إيداع راتب\nالمبلغ: 8,000.00 ريال\nإلى حساب: **7700\n${dd(m)} 01:00", m.atTime(1, 0))
        val shops = listOf("KFC" to 46, "PANDA" to 212, "STARBUCKS" to 24, "ALDREES" to 120, "AMAZON SA" to 159, "HERFY" to 38, "NAHDI" to 64, "JARIR" to 96)
        for (i in 0..40) {
            val d = now.toLocalDate().minusDays((i % 38).toLong())
            val (shop, amt) = shops[i % shops.size]
            feed("شراء PoS\nعبر9001;مدى\nبـSR ${amt + i % 7}\nلـ$shop\n${d.year % 100}/${"%02d".format(d.monthValue)}/${"%02d".format(d.dayOfMonth)} 1${i % 9}:2${i % 6}", d.atTime(10 + i % 9, 20))
        }
        pipe.processQueue()
        settings.update { it.copy(primaryCard = "9001") }
        ledger.snapshot()
        app.tibyan.widget.BudgetWidget.refresh(ctx, ledger, false)
        Triple(db, ledger, settings)
    }

    private fun shot(name: String, dark: Boolean, ready: () -> Boolean = { true }, content: @Composable () -> Unit) {
        rule.setContent { TibyanTheme(if (dark) "dark" else "light") { Surface(color = MaterialTheme.colorScheme.background) { content() } } }
        rule.waitUntil(20_000) { ready() }
        rule.mainClock.advanceTimeBy(2000)
        rule.waitForIdle()
        Thread.sleep(600)
        rule.waitForIdle()
        val root = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(android.graphics.Canvas(bmp))
        val out = File("build/screens").apply { mkdirs() }
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @org.junit.Before fun main() = kotlinx.coroutines.Dispatchers.setMain(kotlinx.coroutines.Dispatchers.Unconfined)
    @org.junit.After fun reset() = kotlinx.coroutines.Dispatchers.resetMain()

    @Test fun homeLight() { val (db, l, s) = data(); val vm = HomeViewModel(db, l, s, ApplicationProvider.getApplicationContext()); shot("home_light", false, { vm.snapshot.value != null }) { HomeScreen({}, {}, vm) } }
    @Test fun homeDark() { val (db, l, s) = data(); val vm = HomeViewModel(db, l, s, ApplicationProvider.getApplicationContext()); shot("home_dark", true, { vm.snapshot.value != null }) { HomeScreen({}, {}, vm) } }
    @Test fun more() { val (db, l, s) = data(); val vm = HomeViewModel(db, l, s, ApplicationProvider.getApplicationContext()); shot("more_light", false) { MoreScreen({}, vm) } }
    @Test fun transactions() { val (db, l, s) = data(); val vm = TransactionsViewModel(db, l, s); shot("tx_dark", true) { TransactionsScreen({}, vm = vm) } }
}
