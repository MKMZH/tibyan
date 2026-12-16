package app.tibyan.ai

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Message
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Optional on-device language model. It never decides a number: the accounting engine computes every
 * figure, and the model only rewrites that answer as natural Arabic and answers free-form questions using
 * the facts it is given. Nothing leaves the phone; the only network use is the one-time model download
 * from Hugging Face when the user taps it.
 */
object LocalModel {
    const val NAME = "Qwen3.5 2B (Apache-2.0)"
    const val URL = "https://huggingface.co/litert-community/Qwen3.5-2B/resolve/main/Qwen3.5-2B_int8.litertlm"
    const val SIZE_LABEL = "حوالي 2 جيجا"

    private val lock = Mutex()
    private var engine: Engine? = null

    fun file(ctx: Context) = File(ctx.filesDir, "models/assistant.litertlm")
    fun installed(ctx: Context) = file(ctx).let { it.exists() && it.length() > 1_000_000_000 }

    /** Downloads the model (resumable) into private storage. [progress] gets 0..1. */
    suspend fun download(ctx: Context, progress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val out = file(ctx); out.parentFile?.mkdirs()
        val part = File(out.path + ".part")
        var u = URL(URL)
        var c: HttpURLConnection
        var hops = 0
        while (true) {
            c = (u.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false; connectTimeout = 15_000; readTimeout = 60_000
                if (part.exists()) setRequestProperty("Range", "bytes=${part.length()}-")
            }
            if (c.responseCode in 300..399 && hops++ < 6) { u = URL(u, c.getHeaderField("Location")); require(u.protocol == "https"); c.disconnect(); continue }
            break
        }
        val append = c.responseCode == 206
        if (c.responseCode !in listOf(200, 206)) error("http ${c.responseCode}")
        val total = (if (append) part.length() else 0L) + c.contentLengthLong
        var done = if (append) part.length() else 0L
        c.inputStream.use { input ->
            java.io.FileOutputStream(part, append).use { o ->
                val buf = ByteArray(256 * 1024)
                while (true) { val n = input.read(buf); if (n < 0) break; o.write(buf, 0, n); done += n; if (total > 0) progress(done.toFloat() / total) }
            }
        }
        check(part.renameTo(out))
    }

    fun delete(ctx: Context) { close(); file(ctx).delete(); File(file(ctx).path + ".part").delete() }

    /** GPU (much faster on the S24 Ultra), falling back to the CPU if the GPU path cannot start. */
    private fun open(ctx: Context): Engine {
        val path = file(ctx).path
        return runCatching { Engine(EngineConfig(modelPath = path, backend = Backend.GPU(), cacheDir = ctx.cacheDir.path)).also { it.initialize() } }
            .getOrElse { Engine(EngineConfig(modelPath = path, backend = Backend.CPU(), cacheDir = ctx.cacheDir.path)).also { it.initialize() } }
    }

    fun close() { runCatching { engine?.close() }; engine = null }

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

    /**
     * Asks the model to answer [question] using only [facts] (the engine's own answer and figures).
     * Returns null on any failure, or when [AiGuard] rejects the reply, so the caller shows the engine's text.
     */
    suspend fun rephrase(ctx: Context, question: String, facts: String): String? = withContext(Dispatchers.Default) {
        if (!installed(ctx)) return@withContext null
        runCatching {
            lock.withLock {
                val e = engine ?: open(ctx).also { engine = it }
                val cfg = ConversationConfig(
                    systemInstruction = Contents.of(SYSTEM),
                    initialMessages = listOf(Message.user(EX_Q), Message.model(EX_A)),
                )
                e.createConversation(cfg).use { conv ->
                    // Thinking off: a short direct reply, and much faster on a phone.
                    conv.sendMessage("المعلومات:\n$facts\nالسؤال: $question", extraContext = mapOf("enable_thinking" to false))
                        .contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text }
                        .replace(Regex("(?s)<think>.*?</think>"), "").trim()
                }
            }
        }.getOrNull()?.takeIf { AiGuard.accept(it, facts, question) }
    }
}

/** Rejects model replies that could mislead: new numbers, a "yes you can" without a price, loan advice, English. */
object AiGuard {
    private fun nums(t: String): Set<String> {
        val ascii = t.map { c -> if (c in '٠'..'٩') '0' + (c - '٠') else c }.joinToString("")
        return Regex("\\d[\\d,]*(?:\\.\\d+)?").findAll(ascii).map { it.value.replace(",", "").replace(Regex("\\.0+$"), "") }.toSet()
    }

    fun accept(reply: String, facts: String, question: String): Boolean {
        if (reply.isBlank() || reply.length > 400) return false
        if ((nums(reply) - nums(facts) - nums(question)).isNotEmpty()) return false
        if (Regex("(نعم|أكيد|اكيد)[،,]?\\s*(تقدر|يمكنك|تستطيع)|يمكنك أن").containsMatchIn(reply) && !Regex("تقدر|يكفي").containsMatchIn(facts)) return false
        if (Regex("قرض|تستلف|سلفة|تمويل جديد|تطلب قسط|قسطًا").containsMatchIn(reply)) return false
        if (Regex("[A-Za-z]{4,}").containsMatchIn(reply.replace(Regex("\\b[A-Z0-9 ]{2,}\\b"), "")) &&
            !Regex("[A-Za-z]{4,}").containsMatchIn(facts)) return false
        return true
    }
}
