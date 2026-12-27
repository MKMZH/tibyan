package app.tibyan

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.tibyan.ui.screens.ReleaseNotes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class WhatsNewTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private fun setSeen(v: Int) = ctx.getSharedPreferences("tibyan_whats_new", Context.MODE_PRIVATE).edit().putInt("seen", v).commit()

    @Test fun freshInstallSeesNothing() {
        setSeen(0)
        assertTrue(ReleaseNotes.unseen(ctx, onboardingDone = false).isEmpty())
    }

    @Test fun upgradeShowsEveryMissedVersionOnceThenNothing() {
        setSeen(31)
        assertEquals(listOf(49, 48, 47, 46, 45, 44, 43, 42, 41, 40, 39, 38, 37, 36, 35, 34, 33, 32), ReleaseNotes.unseen(ctx, true).map { it.code })
        ReleaseNotes.markSeen(ctx)
        assertTrue(ReleaseNotes.unseen(ctx, true).isEmpty())
    }

    @Test fun currentVersionHasNotes() {
        assertTrue(ReleaseNotes.all.any { it.code == BuildConfig.VERSION_CODE && it.items.isNotEmpty() })
    }
}
