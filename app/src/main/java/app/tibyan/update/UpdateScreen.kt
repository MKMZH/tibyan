package app.tibyan.update

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Full-screen, no way around it: the app is unusable until the new version is installed. */
@Composable
fun UpdateRequiredScreen(info: UpdateInfo) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf<Float?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Filled.SystemUpdate, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(16.dp))
            Text("حدّث التطبيق الآن", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))
            Text("نزل إصدار جديد من تِبيان (${info.versionName}). لازم تحدّث عشان تكمل استخدام التطبيق، وبياناتك تبقى مثل ما هي.",
                textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (info.notes.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(info.notes, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(24.dp))
            val p = progress
            if (p != null) {
                LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Text("جاري التحميل… ${(p * 100).toInt()}%")
            } else {
                Button(onClick = {
                    error = null; progress = 0f
                    scope.launch {
                        runCatching { Updates.download(ctx, info) { progress = it } }
                            .onSuccess { progress = null; Updates.install(ctx, it) }
                            .onFailure { progress = null; error = "ما قدرت أحمّل التحديث. تأكد من الإنترنت وحاول مرة ثانية." }
                    }
                }, Modifier.fillMaxWidth().height(52.dp)) { Text("تحديث الآن") }
                TextButton(onClick = {
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(info.apkUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }) { Text("التحميل من المتصفح") }
            }
            error?.let { Spacer(Modifier.height(8.dp)); Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
            Spacer(Modifier.height(12.dp))
            Text("إذا طلب منك أندرويد السماح بتثبيت التطبيقات من تِبيان، وافق مرة وحدة.", style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
