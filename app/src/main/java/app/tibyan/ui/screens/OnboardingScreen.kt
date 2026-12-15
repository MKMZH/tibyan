package app.tibyan.ui.screens

import androidx.biometric.BiometricManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import app.tibyan.sms.SmsAccess
import app.tibyan.ui.OnboardingViewModel
import app.tibyan.ui.components.*
import app.tibyan.ui.theme.EmeraldDeep
import app.tibyan.ui.theme.Gold

@Composable
fun OnboardingScreen(requestPermissions: () -> Unit, onDone: () -> Unit, vm: OnboardingViewModel = hiltViewModel()) {
    val appCtx = androidx.compose.ui.platform.LocalContext.current
    var step by remember { mutableIntStateOf(0) }
    val ctx = LocalContext.current
    val bioAvailable = remember {
        BiometricManager.from(ctx).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS
    }
    var bio by remember { mutableStateOf(bioAvailable) }
    var days by remember { mutableIntStateOf(180) }
    var payDay by remember { mutableStateOf("27") }
    var tick by remember { mutableIntStateOf(0) }
    val smsOk = remember(tick) { SmsAccess.canRead(ctx) }
    LaunchedEffect(step) { while (step == 2) { kotlinx.coroutines.delay(1000); tick++ } }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).verticalScroll(rememberScrollState()).padding(24.dp)) {
        Gap(32)
        LinearProgressIndicator(progress = { (step + 1) / 5f }, Modifier.fillMaxWidth(), color = Gold)
        Gap(28)
        when (step) {
            0 -> {
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Brush.linearGradient(listOf(EmeraldDeep, Color(0xFF0E7A61)))).padding(28.dp)) {
                    Column {
                        Text("تِبيان", style = MaterialTheme.typography.displaySmall, color = Color.White)
                        Text("ذكاء يفهم أموالك.", style = MaterialTheme.typography.titleMedium, color = Gold)
                    }
                }
                Gap(20)
                Text("مدير مالي شخصي يقرأ رسائل البنوك، يسجل عملياتك تلقائيًا، ويخبرك كم تستطيع أن تصرف اليوم — دون أن تغادر بياناتك جهازك.", style = MaterialTheme.typography.bodyLarge)
            }
            1 -> {
                Text("خصوصيتك أولًا", style = MaterialTheme.typography.headlineSmall)
                Gap()
                listOf(
                    Icons.Filled.PhoneAndroid to "كل التحليل يتم على هاتفك. لا خوادم ولا API سحابي ولا تحليلات تتبع.",
                    Icons.Filled.Lock to "قاعدة البيانات مشفرة بمفتاح محفوظ في عتاد الجهاز الآمن.",
                    Icons.Filled.Key to "لا نطلب كلمات مرور البنوك أبدًا، ولا نخزن رموز التحقق.",
                    Icons.Filled.Block to "لا ينفذ التطبيق أي تحويل أو دفع.",
                ).forEach { (i, t) -> Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { IconBubble(i, MaterialTheme.colorScheme.primary); Spacer(Modifier.width(12.dp)); Text(t) } }
                Gap()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(bio, { bio = it }, enabled = bioAvailable); Spacer(Modifier.width(10.dp))
                    Text(if (bioAvailable) "قفل التطبيق بالبصمة أو رمز الجهاز" else "لا توجد بصمة أو قفل شاشة مفعّل على الجهاز")
                }
            }
            2 -> {
                Text("صلاحية الرسائل", style = MaterialTheme.typography.headlineSmall)
                Gap()
                Text("يحتاج تِبيان إلى قراءة الرسائل واستقبالها ليتعرف على العمليات البنكية تلقائيًا. تُتجاهل الرسائل الشخصية والإعلانات ورموز التحقق.")
                Gap()
                if (smsOk) Pill("تم منح الصلاحية ✓") else Button(onClick = requestPermissions, Modifier.fillMaxWidth()) { Text("منح الصلاحية") }
                Gap()
                Muted("إذا رفض Android الطلب لأن التطبيق مثبت من ملف APK: معلومات التطبيق ← (⋮) ← «السماح بالإعدادات المقيدة» ثم أعد المحاولة. يمكنك أيضًا المتابعة بدونها وإضافة الرسائل بالمشاركة أو اللصق.")
            }
            3 -> {
                Text("الاستيراد والراتب", style = MaterialTheme.typography.headlineSmall)
                Gap()
                Text("استيراد الرسائل القديمة لفترة:")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                    listOf(30 to "شهر", 90 to "3 أشهر", 180 to "6 أشهر", 365 to "سنة").forEach { (d, l) -> FilterChip(days == d, { days = d }, { Text(l) }) }
                }
                OutlinedTextField(payDay, { payDay = it.filter(Char::isDigit).take(2) }, label = { Text("يوم نزول الراتب في الشهر") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                Muted("يمكن تعديل ذلك لاحقًا. يُكتشف إيداع الراتب من الرسائل تلقائيًا.")
            }
            else -> {
                Text("جاهز", style = MaterialTheme.typography.headlineSmall)
                Gap()
                Text(if (smsOk) "سيبدأ تحليل رسائلك في الخلفية الآن. ستظهر الحسابات المكتشفة والعمليات التي تحتاج مراجعة في الرئيسية، ويمكنك إيقاف الاستيراد واستكماله من الإعدادات." else "يمكنك البدء بإضافة الرسائل يدويًا من الإعدادات، أو منح صلاحية الرسائل لاحقًا.")
            }
        }
        Gap(32)
        Row {
            if (step > 0) TextButton(onClick = { step-- }) { Text("السابق") }
            Spacer(Modifier.weight(1f))
            Button(onClick = {
                when (step) {
                    3 -> { vm.setImportDays(days); payDay.toIntOrNull()?.let { vm.setPayDay(it.coerceIn(1, 31)) }; step++ }
                    4 -> { vm.finish(bio); if (smsOk) vm.startImport(); ReleaseNotes.markSeen(appCtx); onDone() }
                    else -> step++
                }
            }) { Text(if (step == 4) "ابدأ" else "التالي") }
        }
    }
}

@Composable
fun LockScreen(onUnlock: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(EmeraldDeep, Color.Black))).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Filled.Lock, null, tint = Gold, modifier = Modifier.size(56.dp))
        Gap(16)
        Text("تِبيان مقفل", style = MaterialTheme.typography.headlineSmall, color = Color.White)
        Muted("استخدم البصمة أو رمز الجهاز للمتابعة")
        Gap(24)
        Button(onClick = onUnlock) { Text("فتح القفل") }
        Gap(8)
        Text("ذكاء يفهم أموالك.", color = Gold, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge)
    }
}
