package app.tibyan.ai

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.resume

/**
 * Optional on-device language model. It never decides a number: the accounting engine computes every
 * figure, and the model only rewrites that answer as natural Arabic. Nothing leaves the phone; the only
 * network use is the one-time model download from Hugging Face when the user taps it.
 *
 * The model runs in a separate process ([LlmService], ":llm"), so a crash or an out-of-memory kill there
 * never closes the app: the assistant simply keeps the engine's answer. Crashes are remembered per backend
 * ([AiState]): GPU first, then CPU, then the model is switched off until the user retries.
 */
object LocalModel {
    const val NAME = "Qwen3.5 2B (Apache-2.0)"
    const val URL = "https://huggingface.co/litert-community/Qwen3.5-2B/resolve/main/Qwen3.5-2B_int8.litertlm"
    const val SIZE_LABEL = "حوالي 2 جيجا"
    /** The first answer also loads the model into memory, which can take a while on the CPU. */
    private const val TIMEOUT_MS = 120_000L

    fun file(ctx: Context) = File(ctx.filesDir, "models/assistant.litertlm")
    fun installed(ctx: Context) = file(ctx).let { it.exists() && it.length() > 1_000_000_000 }
    fun usable(ctx: Context) = installed(ctx) && !AiState.disabled(ctx)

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
        AiState.reset(ctx)
    }

    fun delete(ctx: Context) {
        ctx.stopService(Intent(ctx, LlmService::class.java))
        file(ctx).delete(); File(file(ctx).path + ".part").delete(); AiState.reset(ctx)
    }

    /**
     * Asks the model (in its own process) to answer [question] using only [facts]. Returns null on any
     * failure, a crash of the model process, a timeout, or when [AiGuard] rejects the reply.
     */
    suspend fun rephrase(ctx: Context, question: String, facts: String): String? {
        if (!usable(ctx)) return null
        AiState.noteCrashIfAny(ctx)        // a previous attempt that never finished = the process died
        if (AiState.disabled(ctx)) return null
        val reply = withTimeoutOrNull(TIMEOUT_MS) { ask(ctx, question, facts) }
        if (reply == null) AiState.noteCrashIfAny(ctx)
        return reply?.takeIf { AiGuard.accept(it, facts, question) }
    }

    private suspend fun ask(ctx: Context, question: String, facts: String): String? = suspendCancellableCoroutine { cont ->
        val app = ctx.applicationContext
        var done = false
        lateinit var conn: ServiceConnection
        fun finish(v: String?) {
            if (done) return
            done = true
            runCatching { app.unbindService(conn) }
            if (cont.isActive) cont.resume(v)
        }
        val replies = Messenger(object : Handler(Looper.getMainLooper()) {
            override fun handleMessage(msg: Message) { if (msg.what == LlmService.MSG_RESULT) finish(msg.data.getString("text")) }
        })
        conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                runCatching {
                    Messenger(binder).send(Message.obtain(null, LlmService.MSG_ASK).apply {
                        data = Bundle().apply { putString("q", question); putString("facts", facts) }
                        replyTo = replies
                    })
                }.onFailure { finish(null) }
            }
            // The model process died (crash or killed for memory): give up, the app keeps running.
            override fun onServiceDisconnected(name: ComponentName?) = finish(null)
            override fun onBindingDied(name: ComponentName?) = finish(null)
        }
        // Waive priority: under memory pressure Android sacrifices the model process, never the app.
        if (!app.bindService(Intent(app, LlmService::class.java), conn, Context.BIND_AUTO_CREATE or Context.BIND_WAIVE_PRIORITY)) finish(null)
        cont.invokeOnCancellation { if (!done) { done = true; runCatching { app.unbindService(conn) } } }
    }
}

/**
 * What happened to earlier attempts, kept in a small file (shared by both processes): which backend was
 * starting or answering when the model process last died. GPU crash → use CPU; CPU crash too → off.
 */
object AiState {
    private fun f(ctx: Context) = File(ctx.filesDir, "models/ai_state")
    private fun read(ctx: Context): MutableMap<String, String> =
        runCatching { f(ctx).readLines().mapNotNull { l -> l.split("=", limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap().toMutableMap() }
            .getOrDefault(mutableMapOf())
    private fun write(ctx: Context, m: Map<String, String>) = runCatching { f(ctx).parentFile?.mkdirs(); f(ctx).writeText(m.entries.joinToString("\n") { "${it.key}=${it.value}" }) }

    @Synchronized fun begin(ctx: Context, backend: String) = write(ctx, read(ctx).apply { put("attempt", backend) })
    @Synchronized fun end(ctx: Context) = write(ctx, read(ctx).apply { remove("attempt") })
    @Synchronized fun noteCrashIfAny(ctx: Context) {
        val m = read(ctx); val b = m.remove("attempt") ?: return
        m["crashed_$b"] = "1"; write(ctx, m)
    }
    fun gpuCrashed(ctx: Context) = read(ctx)["crashed_GPU"] == "1"
    fun disabled(ctx: Context) = read(ctx).let { it["crashed_GPU"] == "1" && it["crashed_CPU"] == "1" }
    fun reset(ctx: Context) { runCatching { f(ctx).delete() } }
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
