package app.tibyan.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tibyan.BuildConfig
import app.tibyan.data.db.CategoryEntity
import app.tibyan.sms.SmsAccess
import app.tibyan.ui.SettingsViewModel
import app.tibyan.ui.components.*
import app.tibyan.data.toLdt

@Composable
fun SettingsScreen(nav: (String) -> Unit, onBack: () -> Unit, onWiped: () -> Unit, vm: SettingsViewModel = hiltViewModel()) {
    var salaryOpen by remember { mutableStateOf(false) }
    val s by vm.settings.collectAsStateWithLifecycle()
    var wipeOpen by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    Scaffold(topBar = { TopBar("الإعدادات", onBack) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp)) {
            SectionTitle("الملف الشخصي")
            TCard(padding = PaddingValues(14.dp)) {
                var name by remember(s.userName) { mutableStateOf(s.userName ?: "") }
                OutlinedTextField(name, { name = it.take(30) }, Modifier.fillMaxWidth(), label = { Text("اسمك (للتحية في الرئيسية)") }, singleLine = true,
                    trailingIcon = { if (name.trim() != (s.userName ?: "")) TextButton(onClick = { vm.update { it.copy(userName = name.trim().ifBlank { null }) } }) { Text("حفظ") } })
            }
            SectionTitle("الحساب الرئيسي")
            TCard(padding = PaddingValues(14.dp)) {
                val cards by vm.cards.collectAsStateWithLifecycle()
                val options = linkedMapOf("" to "كل الحسابات معًا")
                cards.forEach { c ->
                    options[c.last4] = "${c.institutionName} •••• ${c.last4} (${c.n} عملية)"
                }
                SimplePicker("البطاقة التي تصرف منها", options, s.primaryCard ?: "") { v ->
                    // A reference balance belongs to one account: changing the main account clears it.
                    vm.update { it.copy(primaryCard = v.ifBlank { null }, anchorBalanceMinor = if (v.ifBlank { null } == it.primaryCard) it.anchorBalanceMinor else null, anchorAt = if (v.ifBlank { null } == it.primaryCard) it.anchorAt else null) }
                }
                Gap(6)
                s.anchorBalanceMinor?.let { a ->
                    KeyValue("الرصيد المرجعي", money(a) + (s.anchorAt?.let { " • " + it.toLdt().format(Fmt.short) } ?: ""))
                    TextButton(onClick = { vm.update { it.copy(anchorBalanceMinor = null, anchorAt = null) } }) { Text("مسح الرصيد المرجعي وكتابته من جديد") }
                }
                Gap(6)
                Muted("كل الحسابات في التطبيق (المتبقي حتى الراتب، المصروفات، التصنيفات، المساعد) تتم على حساب هذه البطاقة فقط: ما يدخله وما يخرج منه، ومنه سداد بطاقاتك الائتمانية والتحويل لمحافظك. الحسابات والبطاقات الأخرى لا تدخل في الحساب. لعرض مصروفات بطاقة أخرى اخترها هنا مؤقتًا.")
            }
            SectionTitle("الراتب", "تعديل") { salaryOpen = true }
            TCard {
                KeyValue("يوم الراتب", "${s.payDay}" + if (s.shiftWeekendEarlier) " (الجمعة ← الخميس، السبت ← الأحد)" else "")
                KeyValue("ادخار يُحجز من كل راتب", money(s.savingsReserveMinor))
                KeyValue("مبلغ طوارئ محجوز", money(s.emergencyReserveMinor))
                Muted("المحجوز ما يدخل في «المتبقي للصرف».")
            }
            if (salaryOpen) SalaryDialog(s.payDay, s.shiftWeekendEarlier, s.savingsReserveMinor, s.emergencyReserveMinor, onDismiss = { salaryOpen = false }) { d, sh, sv, em ->
                vm.update { it.copy(payDay = d, shiftWeekendEarlier = sh, savingsReserveMinor = sv, emergencyReserveMinor = em) }
                salaryOpen = false
            }
            SectionTitle("البيانات")
            TCard(padding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) {
                NavRow(Icons.Filled.AccountBalanceWallet, "حساباتي") { nav("accounts") }
                NavRow(Icons.Filled.Sms, "استيراد الرسائل والصلاحيات") { nav("import") }
                NavRow(Icons.Filled.ContentPaste, "إضافة رسالة بنكية يدويًا") { nav("paste") }
                NavRow(Icons.Filled.Category, "التصنيفات") { nav("categories") }
                NavRow(Icons.Filled.School, "القواعد التي تعلمها تِبيان") { nav("rules") }
            }
            SectionTitle("الذكاء الاصطناعي")
            TCard(padding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) {
                NavRow(Icons.Filled.Memory, "مركز الذكاء الاصطناعي") { nav("ai") }
                NavRow(Icons.Filled.Psychology, "ذاكرة المساعد") { nav("memory") }
            }
            SectionTitle("الخصوصية والأمان")
            TCard(padding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) {
                ToggleRow("قفل التطبيق بالبصمة أو رمز الجهاز", s.biometricLock) { v -> vm.update { it.copy(biometricLock = v) } }
                ToggleRow("منع لقطات الشاشة وإخفاء المحتوى في التطبيقات الأخيرة", s.blockScreenshots) { v -> vm.update { it.copy(blockScreenshots = v) } }
                ToggleRow("إخفاء جميع المبالغ", s.hideAmounts) { v -> vm.update { it.copy(hideAmounts = v) } }
                SimplePicker("القفل التلقائي بعد الخروج", mapOf("0" to "فورًا", "60" to "دقيقة", "300" to "5 دقائق"), s.autoLockSeconds.toString()) { v -> vm.update { it.copy(autoLockSeconds = v.toInt()) } }
                Gap(8)
            }
            SectionTitle("الإشعارات")
            TCard(padding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) {
                ToggleRow("إشعار بعد كل عملية (وكم باقي لك اليوم)", s.notifyNewTransactions) { v -> vm.update { it.copy(notifyNewTransactions = v) } }
                ToggleRow("ملخص يومي الساعة 9:30 مساءً", s.notifyDailySummary) { v -> vm.update { it.copy(notifyDailySummary = v) } }
                Muted("الإشعارات لا تعرض المبالغ أو تفاصيل البنك، وتظهر على شاشة القفل كسطر عام فقط.", Modifier.padding(bottom = 10.dp))
            }
            SectionTitle("المظهر")
            TCard(padding = PaddingValues(14.dp)) {
                SimplePicker("الوضع", mapOf("system" to "حسب النظام", "light" to "نهاري", "dark" to "ليلي (AMOLED)"), s.darkMode) { v -> vm.update { it.copy(darkMode = v) } }
            }
            SectionTitle("حول")
            TCard(padding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) {
                NavRow(Icons.Filled.Info, "حول تِبيان وسجل التحديثات") { nav("about") }
                NavRow(Icons.Filled.BugReport, "تقرير تشخيص كامل") { scope.launch { report = vm.diagnosticReport() } }
                NavRow(Icons.Filled.DeleteForever, "حذف جميع البيانات نهائيًا", danger = true) { wipeOpen = true }
            }
            Gap(40)
        }
    }
    report?.let { text ->
        AlertDialog(
            onDismissRequest = { report = null },
            title = { Text("تقرير التشخيص") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Muted("يحتوي المبالغ والتواريخ والمتاجر وآخر 4 أرقام من البطاقات وأسماء البنوك. أسماء الأشخاص مخفية، ولا يحتوي نص الرسائل أو رموز التحقق.")
                    Gap(6)
                    Text(text, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val uri = vm.diagnosticFile(text)
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    ctx.startActivity(Intent.createChooser(send, "مشاركة التقرير").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    report = null
                }) { Text("مشاركة كملف") }
            },
            dismissButton = { TextButton(onClick = { report = null }) { Text("إغلاق") } },
        )
    }
    if (wipeOpen) AlertDialog(
        onDismissRequest = { wipeOpen = false },
        title = { Text("حذف كل البيانات؟") },
        text = { Text("سيتم حذف قاعدة البيانات المشفرة ومفتاح التشفير والإعدادات وذاكرة المساعد. لا يمكن التراجع عن ذلك.") },
        confirmButton = { TextButton(onClick = { wipeOpen = false; vm.wipeAll(onWiped) }) { Text("حذف نهائي", color = NegativeColor) } },
        dismissButton = { TextButton(onClick = { wipeOpen = false }) { Text("إلغاء") } },
    )
}

@Composable
fun NavRow(icon: ImageVector, title: String, danger: Boolean = false, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = if (danger) NegativeColor else MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(14.dp))
        Text(title, style = MaterialTheme.typography.bodyLarge, color = if (danger) NegativeColor else Color.Unspecified, modifier = Modifier.weight(1f))
        Icon(Icons.Filled.ChevronLeft, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun ToggleRow(title: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(value, onChange)
    }
}

@Composable
fun ImportScreen(onBack: () -> Unit, requestSms: () -> Unit, vm: SettingsViewModel = hiltViewModel()) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val st by vm.importState.collectAsStateWithLifecycle()
    val stats by vm.messageStats.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val canRead = remember(tick) { SmsAccess.canRead(ctx) }
    val canReceive = remember(tick) { SmsAccess.canReceive(ctx) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1500); tick++ } }

    Scaffold(topBar = { TopBar("استيراد الرسائل", onBack) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp)) {
            TCard {
                Text("حالة الصلاحيات", style = MaterialTheme.typography.titleMedium)
                Gap(6)
                KeyValue("قراءة الرسائل القديمة", if (canRead) "ممنوحة ✓" else "غير ممنوحة")
                KeyValue("استقبال الرسائل الجديدة", if (canReceive) "ممنوحة ✓" else "غير ممنوحة")
                if (!canRead || !canReceive) {
                    Gap(6)
                    Button(onClick = requestSms, Modifier.fillMaxWidth()) { Text("طلب صلاحية الرسائل") }
                    Gap(6)
                    Muted("على Android 13 وما بعده قد يمنع النظام صلاحية الرسائل للتطبيقات المثبتة من ملف APK. إن لم تظهر نافذة الطلب أو ظهرت «إعداد مقيد»: افتح معلومات التطبيق ← القائمة (⋮) ← «السماح بالإعدادات المقيدة»، ثم عد واطلب الصلاحية.")
                    TextButton(onClick = {
                        ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }) { Text("فتح معلومات التطبيق") }
                    Muted("البديل دائمًا متاح: «إضافة رسالة بنكية يدويًا» أو مشاركة نص الرسالة مع تِبيان من تطبيق الرسائل.")
                }
            }
            SectionTitle("استيراد الرسائل القديمة")
            TCard {
                SimplePicker("الفترة", mapOf("30" to "آخر شهر", "90" to "آخر 3 أشهر", "180" to "آخر 6 أشهر", "365" to "آخر سنة", "730" to "آخر سنتين"), s.importFromDays.toString()) { v ->
                    vm.update { it.copy(importFromDays = v.toInt()) }
                }
                ToggleRow("المعالجة أثناء الشحن فقط", s.processOnlyWhileCharging) { v -> vm.update { it.copy(processOnlyWhileCharging = v) } }
                Gap(6)
                val running = st?.running == true
                if (running) {
                    val p = st!!
                    Text(if (p.phase == "analyzing") "جاري التحليل…" else "جاري قراءة الرسائل…", style = MaterialTheme.typography.titleSmall)
                    Gap(4)
                    if (p.total > 0) LinearProgressIndicator(progress = { (p.read.toFloat() / p.total).coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
                    else LinearProgressIndicator(Modifier.fillMaxWidth())
                    Muted("قُرئت ${p.read} من ${p.total} • حُللت ${p.processed}")
                    Gap(6)
                    OutlinedButton(onClick = { vm.stopImport() }, Modifier.fillMaxWidth()) { Text("إيقاف (يمكن الاستكمال لاحقًا)") }
                } else {
                    Button(onClick = { vm.startImport() }, Modifier.fillMaxWidth(), enabled = canRead) { Text(if (s.lastImportedSmsDate > 0) "استكمال / تحديث الاستيراد" else "بدء الاستيراد") }
                }
                st?.result?.let { Gap(6); Pill(it) }
            }
            SectionTitle("إعادة التحليل")
            TCard {
                Muted("يتم تلقائيًا بعد كل تحديث للتطبيق. يعيد قراءة كل الرسائل المحفوظة بأحدث نسخة من المحرك. تبقى تعديلاتك وعملياتك اليدوية وحساباتك المؤكدة وما تعلمه التطبيق، وتُحذف الحسابات المكتشفة غير المستخدمة.")
                Gap(6)
                var ask by remember { mutableStateOf(false) }
                OutlinedButton(onClick = { ask = true }, Modifier.fillMaxWidth(), enabled = st?.running != true) { Text("إعادة تحليل كل الرسائل") }
                if (ask) AlertDialog(
                    onDismissRequest = { ask = false },
                    title = { Text("إعادة تحليل كل الرسائل؟") },
                    text = { Text("قد تستغرق دقيقة أو أكثر حسب عدد الرسائل، وتعمل في الخلفية.") },
                    confirmButton = { TextButton(onClick = { ask = false; vm.reanalyze() }) { Text("ابدأ") } },
                    dismissButton = { TextButton(onClick = { ask = false }) { Text("إلغاء") } },
                )
            }
            SectionTitle("مساعدة المطور في تحسين القراءة")
            TCard {
                val scope = rememberCoroutineScope()
                var preview by remember { mutableStateOf<String?>(null) }
                Muted("يجمع صيغ الرسائل التي ما زالت في المراجعة، مع إخفاء كل الأرقام (المبالغ والبطاقات والحسابات). ستراه قبل المشاركة، ويمكنك حذف أي اسم شخص منه.")
                Gap(6)
                OutlinedButton(onClick = { scope.launch { preview = vm.redactedReviewSamples() } }, Modifier.fillMaxWidth()) { Text("تجهيز عينات مخفية الأرقام") }
                preview?.let { text ->
                    AlertDialog(
                        onDismissRequest = { preview = null },
                        title = { Text("معاينة قبل المشاركة") },
                        text = { Column(Modifier.verticalScroll(rememberScrollState())) { Text(text, style = MaterialTheme.typography.bodySmall) } },
                        confirmButton = {
                            TextButton(onClick = {
                                ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "مشاركة العينات").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                preview = null
                            }) { Text("مشاركة") }
                        },
                        dismissButton = { TextButton(onClick = { preview = null }) { Text("إغلاق") } },
                    )
                }
            }
            SectionTitle("إحصائيات المعالجة")
            TCard {
                val names = mapOf("QUEUED" to "بانتظار التحليل", "PROCESSED" to "مالية ومعالجة", "IGNORED" to "غير مالية / رموز تحقق / إعلانات / إشعارات متاجر", "FAILED" to "فشل التحليل")
                if (stats.isEmpty()) Muted("لا توجد رسائل بعد.")
                stats.forEach { KeyValue(names[it.state] ?: it.state, it.n.toString()) }
                Muted("رموز التحقق (OTP) تُحذف نصوصها فورًا ولا تُعرض للمساعد.")
            }
        }
    }
}

@Composable
fun PasteScreen(onBack: () -> Unit, initial: String = "", vm: SettingsViewModel = hiltViewModel()) {
    var sender by remember { mutableStateOf("") }
    var text by remember { mutableStateOf(initial) }
    var result by remember { mutableStateOf<String?>(null) }
    Scaffold(topBar = { TopBar("إضافة رسالة بنكية", onBack) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp)) {
            Muted("الصق نص الرسالة كما وصل من البنك. يُحلل على جهازك بالمحرك نفسه، ويمر بمنع التكرار.")
            Gap()
            OutlinedTextField(sender, { sender = it }, Modifier.fillMaxWidth(), label = { Text("اسم المرسل (اختياري، مثل AlRajhiBank)") }, singleLine = true)
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().heightIn(min = 160.dp), label = { Text("نص الرسالة") })
            Gap()
            Button(onClick = {
                vm.importText(sender, text) { added -> result = if (added) "تمت المعالجة. راجع «العمليات» أو «تحتاج إلى مراجعة»." else "هذه الرسالة أُضيفت من قبل." }
            }, Modifier.fillMaxWidth(), enabled = text.isNotBlank()) { Text("تحليل وإضافة") }
            result?.let { Gap(); Pill(it) }
        }
    }
}

@Composable
fun RulesScreen(onBack: () -> Unit, vm: SettingsViewModel = hiltViewModel()) {
    val rules by vm.rules.collectAsStateWithLifecycle()
    val cats by vm.categories.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var exportText by remember { mutableStateOf<String?>(null) }
    var importOpen by remember { mutableStateOf(false) }
    var importInput by remember { mutableStateOf("") }
    var importResult by remember { mutableStateOf<String?>(null) }
    Scaffold(topBar = { TopBar("ما تعلمه تِبيان", onBack) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp)) {
            TCard {
                Text("تصنيف كل المتاجر", style = MaterialTheme.typography.titleMedium)
                Gap(4)
                Muted("١) جهّز قائمة المتاجر غير المصنفة (أسماء فقط، بلا مبالغ أو أرقام بطاقات) وأرسلها. ٢) الصق الرد هنا، فتُطبَّق التصنيفات على كل العمليات السابقة والقادمة.")
                Gap(8)
                Button(onClick = { scope.launch { exportText = vm.unclassifiedList() } }, Modifier.fillMaxWidth()) { Text("تجهيز قائمة المتاجر غير المصنفة") }
                OutlinedButton(onClick = { importOpen = true }, Modifier.fillMaxWidth()) { Text("لصق قواعد التصنيف") }
                importResult?.let { Gap(6); Pill(it) }
            }
            Gap()
            Muted("كلما صححت تصنيف متجر، يحفظ تِبيان قاعدة محلية ويطبقها على العمليات القادمة. يمكنك حذف أي قاعدة.")
            Gap()
            if (rules.isEmpty()) TCard { Muted("لا توجد قواعد بعد.") }
            else TCard(padding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) {
                rules.forEach { r ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(r.displayName, style = MaterialTheme.typography.titleSmall)
                            Muted("← ${cats.firstOrNull { it.id == r.category }?.nameAr ?: r.category}")
                        }
                        IconButton(onClick = { vm.deleteRule(r.id) }) { Icon(Icons.Filled.Delete, "حذف") }
                    }
                }
            }
        }
    }
    exportText?.let { text ->
        AlertDialog(
            onDismissRequest = { exportText = null },
            title = { Text("معاينة القائمة") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { Text(text, style = MaterialTheme.typography.bodySmall) } },
            confirmButton = {
                TextButton(onClick = {
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "مشاركة القائمة").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    exportText = null
                }) { Text("مشاركة") }
            },
            dismissButton = { TextButton(onClick = { exportText = null }) { Text("إغلاق") } },
        )
    }
    if (importOpen) AlertDialog(
        onDismissRequest = { importOpen = false },
        title = { Text("لصق قواعد التصنيف") },
        text = {
            Column {
                Muted("كل سطر: اسم المتجر => التصنيف")
                OutlinedTextField(importInput, { importInput = it }, Modifier.fillMaxWidth().heightIn(min = 180.dp), placeholder = { Text("PANDA => grocery") })
            }
        },
        confirmButton = {
            TextButton(onClick = {
                scope.launch {
                    val r = vm.importRules(importInput)
                    importResult = "طُبّقت ${r.applied} قاعدة" + (if (r.unknownCategory.isNotEmpty()) " • تصنيفات غير معروفة: ${r.unknownCategory.take(3).joinToString("، ")}" else "")
                    importOpen = false; importInput = ""
                }
            }, enabled = importInput.isNotBlank()) { Text("تطبيق") }
        },
        dismissButton = { TextButton(onClick = { importOpen = false }) { Text("إلغاء") } },
    )
}

@Composable
fun CategoriesScreen(onBack: () -> Unit, vm: SettingsViewModel = hiltViewModel()) {
    val cats by vm.categories.collectAsStateWithLifecycle()
    var edit by remember { mutableStateOf<CategoryEntity?>(null) }
    var mergeFrom by remember { mutableStateOf<CategoryEntity?>(null) }
    Scaffold(
        topBar = { TopBar("التصنيفات", onBack) },
        floatingActionButton = {
            FloatingActionButton(onClick = { edit = CategoryEntity("custom_${System.currentTimeMillis()}", "", "", 0xFF0B5D4B, "more", builtIn = false, sortOrder = 999) }) { Icon(Icons.Filled.Add, "إضافة") }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp)) {
            TCard(padding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) {
                cats.forEach { c ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconBubble(categoryIcon(c.icon), Color(c.color), 34)
                        Spacer(Modifier.width(12.dp))
                        Text(c.nameAr, Modifier.weight(1f))
                        TextButton(onClick = { edit = c }) { Text("تعديل") }
                        TextButton(onClick = { mergeFrom = c }) { Text("دمج") }
                    }
                }
            }
            Gap(90)
        }
    }
    edit?.let { c ->
        var name by remember(c.id) { mutableStateOf(c.nameAr) }
        var color by remember(c.id) { mutableStateOf(c.color) }
        val palette = listOf(0xFF0B5D4B, 0xFFC9A55A, 0xFFE07A5F, 0xFF3A86FF, 0xFF8338EC, 0xFFE63946, 0xFF2A9D8F, 0xFFF77F00, 0xFF6C757D)
        AlertDialog(
            onDismissRequest = { edit = null },
            title = { Text(if (c.nameAr.isEmpty()) "تصنيف جديد" else "تعديل التصنيف") },
            text = {
                Column {
                    OutlinedTextField(name, { name = it }, label = { Text("الاسم") }, singleLine = true)
                    Gap(8)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        palette.forEach { p ->
                            Box(Modifier.size(28.dp).clickable { color = p }) { IconBubble(if (p == color) Icons.Filled.Check else Icons.Filled.Circle, Color(p), 28) }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { if (name.isNotBlank()) vm.saveCategory(c.copy(nameAr = name.trim(), nameEn = c.nameEn.ifBlank { name.trim() }, color = color)); edit = null }) { Text("حفظ") } },
            dismissButton = { TextButton(onClick = { edit = null }) { Text("إلغاء") } },
        )
    }
    mergeFrom?.let { from ->
        AlertDialog(
            onDismissRequest = { mergeFrom = null },
            title = { Text("دمج «${from.nameAr}» في:") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { cats.filter { it.id != from.id }.forEach { to -> TextButton(onClick = { vm.mergeCategory(from, to.id); mergeFrom = null }) { Text(to.nameAr) } } } },
            confirmButton = {}, dismissButton = { TextButton(onClick = { mergeFrom = null }) { Text("إلغاء") } },
        )
    }
}

@Composable
fun MemoryScreen(onBack: () -> Unit, vm: SettingsViewModel = hiltViewModel()) {
    val mem by vm.memory.collectAsStateWithLifecycle()
    Scaffold(topBar = { TopBar("ذاكرة المساعد", onBack) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp)) {
            Muted("ما يحفظه المساعد محليًا عنك. عادات الإنفاق والتصنيفات تُحسب مباشرة من بياناتك ولا تُخزن هنا.")
            Gap()
            if (mem.isEmpty()) TCard { Muted("الذاكرة فارغة.") }
            else TCard(padding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) {
                mem.forEach { m ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(m.text, Modifier.weight(1f))
                        IconButton(onClick = { vm.deleteMemory(m.id) }) { Icon(Icons.Filled.Delete, "حذف") }
                    }
                }
            }
            Gap()
            OutlinedButton(onClick = { vm.clearMemory() }, Modifier.fillMaxWidth()) { Text("مسح ذاكرة المساعد بالكامل") }
        }
    }
}

@Composable
fun AiCenterScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val am = ctx.getSystemService(android.app.ActivityManager::class.java)
    val mi = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
    var installed by remember { mutableStateOf(app.tibyan.ai.LocalModel.installed(ctx)) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var msg by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf(false) }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("تحميل الذكاء الاصطناعي") },
        text = { Text("بيتحمّل نموذج ${app.tibyan.ai.LocalModel.NAME} (${app.tibyan.ai.LocalModel.SIZE_LABEL}) من Hugging Face. يُفضّل تكون على واي فاي. بعد التحميل يشتغل بدون إنترنت ولا يطلع أي شي من جوالك.") },
        confirmButton = {
            TextButton(onClick = {
                confirm = false; progress = 0f; msg = null
                scope.launch {
                    runCatching { app.tibyan.ai.LocalModel.download(ctx) { progress = it } }
                        .onSuccess { installed = true; msg = "تم التحميل ✓ جرّب تسأل المساعد أي سؤال." }
                        .onFailure { msg = "انقطع التحميل. اضغط مرة ثانية ويكمل من حيث وقف." }
                    progress = null
                }
            }) { Text("تحميل") }
        },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("إلغاء") } },
    )
    Scaffold(topBar = { TopBar("الذكاء الاصطناعي", onBack) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp)) {
            TCard {
                Text("مساعد بالذكاء الاصطناعي على جوالك (تجريبي)", style = MaterialTheme.typography.titleMedium)
                Gap(6)
                Muted("يخلي المساعد يفهم أي سؤال ويرد بكلام طبيعي. يشتغل بدون إنترنت، والأرقام كلها تجي من حساباتك مو من النموذج.")
                Gap(8)
                var crashed by remember { mutableStateOf(app.tibyan.ai.AiState.disabled(ctx)) }
                KeyValue("الحالة", when { !installed -> "غير مثبّت"; crashed -> "متوقف ⚠️"; else -> "مثبّت ✓" })
                if (installed && crashed) {
                    Gap(4)
                    Muted("النموذج ما قدر يشتغل على جوالك (انقفل مرتين)، فوقّفناه والتطبيق يستخدم المساعد العادي. التطبيق نفسه ما يتأثر.")
                    TextButton(onClick = { app.tibyan.ai.AiState.reset(ctx); crashed = false; msg = "جرّب تسأل المساعد مرة ثانية." }) { Text("إعادة المحاولة") }
                } else if (installed && app.tibyan.ai.AiState.gpuCrashed(ctx)) {
                    Muted("يشتغل على المعالج العادي لأن معالج الرسوميات ما نجح، فبيكون أبطأ شوي.")
                }
                KeyValue("النموذج", app.tibyan.ai.LocalModel.NAME)
                KeyValue("الحجم", app.tibyan.ai.LocalModel.SIZE_LABEL)
                KeyValue("ذاكرة الجهاز", Fmt.ltr("${mi.totalMem / (1024 * 1024 * 1024)} GB"))
                Gap(10)
                val p = progress
                when {
                    p != null -> { LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth()); Gap(4); Muted("جاري التحميل… ${(p * 100).toInt()}%") }
                    installed -> OutlinedButton(onClick = { app.tibyan.ai.LocalModel.delete(ctx); installed = false; msg = "انحذف النموذج ورجع المساعد للوضع العادي." }, modifier = Modifier.fillMaxWidth()) { Text("حذف النموذج") }
                    else -> Button(onClick = { confirm = true }, modifier = Modifier.fillMaxWidth()) { Text("تحميل (${app.tibyan.ai.LocalModel.SIZE_LABEL})") }
                }
                msg?.let { Gap(6); Muted(it) }
            }
            SectionTitle("الضمانات")
            TCard {
                Muted("• النموذج ما يحسب الأرقام: كل رقم يجي من المحرك المحاسبي، والنموذج يصيغ الكلام بس.\n• كل رد يمر على فحص: إذا فيه رقم مو من حساباتك، أو قال «تقدر» بدون سعر، أو اقترح قرض، ينرفض ويطلع لك جواب المحرك.\n• مجاني ومفتوح المصدر (رخصة Apache-2.0).\n• نص الرسائل البنكية ورموز التحقق ما توصل للنموذج.\n• إذا تأخر أو فشل، يطلع لك جواب المحرك العادي.\n• الرد ياخذ عدة ثواني ويستهلك بطارية أكثر وقت التشغيل.")
            }
        }
    }
}

@Composable
fun AboutScreen(onBack: () -> Unit) {
    Scaffold(topBar = { TopBar("حول تِبيان", onBack) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp)) {
            TCard {
                Text("تِبيان | TIBYAN", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                Muted("ذكاء يفهم أموالك.")
                Gap()
                KeyValue("الإصدار", Fmt.ltr(BuildConfig.VERSION_NAME))
                KeyValue("الخصوصية", "كل البيانات على جهازك، مشفرة بـ SQLCipher ومفتاح في Android Keystore. لا تحليلات خارجية ولا إعلانات.")
                KeyValue("الخط", "IBM Plex Sans Arabic — رخصة SIL OFL 1.1")
            }
            SectionTitle("سجل التحديثات")
            ReleaseNotes.all.forEach { v ->
                TCard {
                    Text(Fmt.ltr(v.name), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    Gap(4)
                    NotesList(v)
                }
                Gap()
            }
        }
    }
}
