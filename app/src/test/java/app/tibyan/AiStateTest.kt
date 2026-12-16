package app.tibyan

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.tibyan.ai.AiState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A model process that dies mid-answer: GPU first, then CPU, then the model is switched off. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class AiStateTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()

    @Test fun crashesFallBackThenDisable() {
        AiState.reset(ctx)
        AiState.begin(ctx, "GPU"); AiState.end(ctx); AiState.noteCrashIfAny(ctx)
        assertFalse(AiState.gpuCrashed(ctx))                 // finished normally: nothing recorded

        AiState.begin(ctx, "GPU"); AiState.noteCrashIfAny(ctx)   // died during a GPU answer
        assertTrue(AiState.gpuCrashed(ctx)); assertFalse(AiState.disabled(ctx))

        AiState.begin(ctx, "CPU"); AiState.noteCrashIfAny(ctx)   // and again on the CPU
        assertTrue(AiState.disabled(ctx))

        AiState.reset(ctx)                                    // «إعادة المحاولة»
        assertFalse(AiState.disabled(ctx))
    }
}
