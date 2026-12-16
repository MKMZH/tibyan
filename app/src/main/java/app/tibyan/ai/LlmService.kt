package app.tibyan.ai

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig

/**
 * Runs the language model in its own process (":llm", see the manifest). If the native runtime crashes or
 * Android kills this process for memory, the app's process is untouched.
 */
class LlmService : Service() {
    companion object {
        const val MSG_ASK = 1
        const val MSG_RESULT = 2
        /** Small context window: the prompts are short, and it keeps memory use well below the limit. */
        private const val MAX_TOKENS = 1024

        private val SYSTEM = """
            أنت «تِبيان»، مساعد مالي يكلّم المستخدم بلهجة سعودية بسيطة وبصيغة المخاطَب (أنت/صرفت/عندك).
            قواعد صارمة:
            1) استخدم فقط الأرقام الموجودة في «المعلومات». لا تخترع رقمًا أو تاريخًا أو تكلفة.
            2) لا تقل «نعم تقدر» أو «لا ما تقدر» إلا إذا كانت المعلومات تحتوي السعر والمتبقي معًا. إذا ما فيه سعر، اذكر المتبقي واسأله كم التكلفة.
            3) إذا المتبقي قليل أو فيه عجز، انصحه بالحذر بوضوح. لا تقترح قرضًا أو قسطًا أو تمويلًا أبدًا.
            4) جملتين إلى ثلاث فقط. بدون مقدمات.
        """.trimIndent()
        private const val EX_Q = "المعلومات:\nالمتبقي للصرف حتى الراتب 240.00 ر.س لمدة 12 يوم.\nالسؤال: هل أقدر أشتري جوال؟"
        private const val EX_A = "باقي لك 240 ر.س لين الراتب بعد 12 يوم، وهذا مبلغ قليل. كم سعر الجوال؟ أحسب لك هل يناسبك أو الأفضل تنتظر الراتب."
    }

    private lateinit var thread: HandlerThread
    private lateinit var messenger: Messenger
    private var engine: Engine? = null

    override fun onCreate() {
        super.onCreate()
        thread = HandlerThread("llm").apply { start() }
        messenger = Messenger(object : Handler(thread.looper) {
            override fun handleMessage(msg: Message) {
                if (msg.what != MSG_ASK) return
                val text = runCatching { answer(msg.data.getString("q").orEmpty(), msg.data.getString("facts").orEmpty()) }.getOrNull()
                runCatching { msg.replyTo?.send(Message.obtain(null, MSG_RESULT).apply { data = Bundle().apply { putString("text", text) } }) }
            }
        })
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onDestroy() {
        runCatching { engine?.close() }; engine = null
        thread.quitSafely()
        super.onDestroy()
    }

    private fun answer(question: String, facts: String): String? {
        val backend = if (AiState.gpuCrashed(this)) "CPU" else "GPU"
        // Recorded before touching native code: if this process dies now, the app sees it next time.
        AiState.begin(this, backend)
        val e = engine ?: Engine(
            EngineConfig(
                modelPath = LocalModel.file(this).path,
                backend = if (backend == "GPU") Backend.GPU() else Backend.CPU(),
                maxNumTokens = MAX_TOKENS,
                cacheDir = cacheDir.path,
            )
        ).also { it.initialize(); engine = it }
        val cfg = ConversationConfig(
            systemInstruction = Contents.of(SYSTEM),
            initialMessages = listOf(com.google.ai.edge.litertlm.Message.user(EX_Q), com.google.ai.edge.litertlm.Message.model(EX_A)),
        )
        val out = e.createConversation(cfg).use { conv ->
            // Thinking off: a short direct reply, and much faster on a phone.
            conv.sendMessage("المعلومات:\n$facts\nالسؤال: $question", extraContext = mapOf("enable_thinking" to false))
                .contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text }
                .replace(Regex("(?s)<think>.*?</think>"), "").trim()
        }
        AiState.end(this)
        return out
    }
}
