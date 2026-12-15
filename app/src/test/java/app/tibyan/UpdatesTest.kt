package app.tibyan

import app.tibyan.update.Updates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class UpdatesTest {
    @Test fun parsesManifest() {
        val i = Updates.parse("""{"versionCode":40,"versionName":"0.9.0","apkUrl":"https://github.com/o/r/releases/download/v0.9.0/TIBYAN-0.9.0.apk","sha256":"ab","notes":"x"}""")
        assertEquals(40, i.versionCode); assertEquals("ab", i.sha256)
    }

    @Test fun refusesApkFromAnywhereElse() {
        assertThrows(IllegalArgumentException::class.java) {
            Updates.parse("""{"versionCode":40,"apkUrl":"https://evil.example/x.apk"}""")
        }
    }
}
