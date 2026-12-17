package app.tibyan.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.tibyan.data.toLdt
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tibyan.ui.HomeViewModel
import app.tibyan.ui.components.*
import app.tibyan.ui.theme.EmeraldDeep
import app.tibyan.ui.theme.Gold
import app.tibyan.ui.theme.LocalHideAmounts
import java.time.temporal.ChronoUnit

@Composable
fun HomeScreen(nav: (String) -> Unit, onToggleHide: () -> Unit, vm: HomeViewModel = hiltViewModel()) {
    val snap by vm.snapshot.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    val review by vm.reviewCount.collectAsStateWithLifecycle()
    val unconfirmed by vm.unconfirmedAccounts.collectAsStateWithLifecycle()
    val queued by vm.queued.collectAsStateWithLifecycle()
    val cats by vm.categories.collectAsStateWithLifecycle()
    val hidden = LocalHideAmounts.current
    var breakdown by remember { mutableStateOf(false) }
    var balanceAsk by remember { mutableStateOf(false) }
    var balanceInput by remember { mutableStateOf("") }
    var balanceMsg by remember { mutableStateOf<String?>(null) }
    val mainCards by vm.mainCards.collectAsStateWithLifecycle()
    val primary by vm.primaryCard.collectAsStateWithLifecycle()
    var pickMain by remember { mutableStateOf(false) }
    var quick by remember { mutableStateOf<QuickKind?>(null) }
    val launched by QuickLaunch.pending.collectAsStateWithLifecycle()
    LaunchedEffect(launched) { launched?.let { quick = it; QuickLaunch.pending.value = null } }
    val report by vm.cycleReport.collectAsStateWithLifecycle()
    quick?.let { k -> QuickEntryDialog(k, onDismiss = { quick = null }) }
    // After the first import: ask once which card the user spends from.
    LaunchedEffect(primary, mainCards.size, queued) { if (primary == null && mainCards.isNotEmpty() && queued == 0) pickMain = true }
    if (pickMain && primary == null) {
        AlertDialog(
            onDismissRequest = { pickMain = false },
            title = { Text("حدّد بطاقتك الأساسية") },
            text = {
                Column {
                    Muted("اختر البطاقة التي تصرف منها عادةً. سيحسب التطبيق ما يدخل حسابها وما يخرج منه فقط، ولن يخلط معها بطاقاتك الأخرى.")
                    Gap(8)
                    mainCards.forEach { c ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { vm.choosePrimary(c.last4); pickMain = false }
                                .padding(vertical = 12.dp, horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Filled.CreditCard, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(c.institutionName, style = MaterialTheme.typography.titleSmall)
                                Muted(Fmt.ltr("•••• ${c.last4}") + " • ${c.n} عملية")
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { pickMain = false }) { Text("لاحقًا") } },
        )
    }

    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentPadding = PaddingValues(16.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("تِبيان", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                    Muted(snap?.today?.format(Fmt.day) ?: "")
                }
                IconButton(onClick = { nav("search") }) { Icon(Icons.Filled.Search, "بحث") }
                IconButton(onClick = onToggleHide) { Icon(if (hidden) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, "إخفاء المبالغ") }
                IconButton(onClick = { nav("settings") }) { Icon(Icons.Filled.Settings, "الإعدادات") }
            }
            Gap()
        }

        if (primary == null && mainCards.isNotEmpty()) item {
            TCard(onClick = { pickMain = true }, padding = PaddingValues(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.CreditCard, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("حدّد بطاقتك الأساسية", style = MaterialTheme.typography.titleSmall)
                        Muted("ليحسب التطبيق حساب راتبك فقط دون بطاقاتك الأخرى")
                    }
                }
            }
            Gap()
        }

        item {
            val s = snap
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp))
                    .background(Brush.linearGradient(listOf(EmeraldDeep, Color(0xFF0E7A61))))
                    .clickable { breakdown = true }
                    .padding(22.dp)
            ) {
                Column {
                    Text(
                        "المتبقي للصرف حتى الراتب" +
                            (s?.primaryCard?.let { " • بطاقة ${Fmt.ltr("•••• $it")}" } ?: ""),
                        color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelLarge,
                    )
                    Gap(6)
                    val b = s?.budget
                    Text(
                        when {
                            s == null -> "…"
                            b == null && s.mode == "balance" -> "أكّد أرصدتك"
                            b == null -> "لم يُكتشف الراتب"
                            else -> money(b.freeToSpendMinor)
                        },
                        style = MaterialTheme.typography.displaySmall, color = Color.White,
                    )
                    if (s != null && b == null) Text("اضغط لمعرفة السبب", color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.labelMedium)
                    if (s?.salaryMinor != null && s.salaryDate != null)
                        Text(
                            "راتب ${money(s.salaryMinor, false)} نزل ${s.salaryDate.format(Fmt.date)}" +
                                (s.carryOverMinor?.let { " • من الدورة السابقة ${money(it, false)}" } ?: ""),
                            color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.labelMedium,
                        )
                    if (b?.isDeficit == true) Text(
                        "عجز: المصروفات والالتزامات أكبر من المتوفر بـ ${money(b.deficitMinor)}",
                        color = Color(0xFFFFB4A9), style = MaterialTheme.typography.titleSmall,
                    )
                    if (s != null && !s.anchored) {
                        Gap(8)
                        Surface(shape = RoundedCornerShape(50), color = Color.White.copy(alpha = 0.16f), modifier = Modifier.clickable { balanceAsk = true }) {
                            Text("✎ اكتب رصيدك مرة واحدة ليشمل المتبقي من الشهر الماضي", color = Color.White, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                        }
                    }
                    if (s?.anchorFromSms == true) Text("✓ الرصيد محدّث تلقائيًا من رسالة البنك", color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.labelMedium)
                    balanceMsg?.let { Gap(4); Text(it, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelMedium) }
                    Gap(16)
                    Row {
                        HeroStat("الميزانية اليومية", b?.let { money(it.dailyBudgetMinor, false) } ?: "—", Modifier.weight(1f))
                        HeroStat("المتبقي لليوم", b?.let { money(it.remainingTodayMinor, false) } ?: "—", Modifier.weight(1f))
                        HeroStat(
                            "حتى الراتب",
                            s?.let { "${ChronoUnit.DAYS.between(it.today, it.nextPayDate)} يوم" } ?: "—",
                            Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        if (review > 0 || queued > 0) item {
            Gap()
            if (review > 0) Banner(Icons.Filled.RateReview, "$review عملية تحتاج إلى مراجعة", "لن تُحتسب حتى تؤكدها") { nav("review") }
            if (queued > 0) Banner(Icons.Filled.Sync, "جاري تحليل $queued رسالة", "يتم التحليل على جهازك فقط") {}
        }

        item {
            Gap(12)
            QuickEntryRow { quick = it }
            Gap(4)
        }

        item {
            Gap()
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Tile("مصروفات اليوم", snap?.let { money(it.todaySpentMinor, false) } ?: "—", Icons.Filled.Today, Modifier.weight(1f))
                Tile("مصروفات الدورة", snap?.let { money(it.cycleSummary.netExpenseMinor, false) } ?: "—", Icons.Filled.CalendarMonth, Modifier.weight(1f), sub = snap?.let { "منذ ${it.cycleStart.format(Fmt.date)} ←" }, onClick = { nav("cards") })
            }
            Gap()
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Tile(
                    "الرصيد المؤكد", snap?.liquidMinor?.let { money(it, false) } ?: "غير معروف", Icons.Filled.AccountBalanceWallet, Modifier.weight(1f),
                    sub = snap?.let { "${it.liquidAccounts} حساب" },
                )
                Tile("أقساط الدورة", snap?.let { money(it.cycleSummary.byCategory["installments"] ?: 0L, false) } ?: "—", Icons.Filled.EventNote, Modifier.weight(1f), sub = "التفاصيل ←", onClick = { nav("installments") })
            }
        }

        report?.let { r ->
            item {
                Gap()
                TCard {
                    Text("تقرير الشهر اللي راح", style = MaterialTheme.typography.titleMedium)
                    Muted("${r.from.format(Fmt.date)} – ${r.to.minusDays(1).format(Fmt.date)}")
                    Gap(6)
                    Text(r.text, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        snap?.cycleSummary?.byCategory?.filterValues { it > 0 }?.maxByOrNull { it.value }?.let { top ->
            item {
                SectionTitle("ملاحظة ذكية")
                TCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBubble(Icons.Filled.AutoAwesome, Gold)
                        Spacer(Modifier.width(12.dp))
                        val total = snap!!.cycleSummary.expenseMinor.coerceAtLeast(1)
                        Text(
                            "«${cats[top.key]?.nameAr ?: top.key}» هو أكبر بند في هذه الدورة بنسبة ${Fmt.ltr("${top.value * 100 / total}%")} من مصروفاتك.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }

        snap?.upcomingObligations?.takeIf { it.isNotEmpty() }?.let { list ->
            item {
                SectionTitle("الالتزامات القادمة", "الكل") { nav("installments") }
                TCard(onClick = { nav("installments") }) {
                    list.take(3).forEach { (o, d) ->
                        Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(o.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                            Column(horizontalAlignment = Alignment.End) {
                                Text(money(o.installmentMinor), style = MaterialTheme.typography.titleSmall)
                                Muted(d.format(Fmt.date))
                            }
                        }
                    }
                }
            }
        }

        item { SectionTitle("آخر العمليات", "عرض الكل") { nav("transactions") } }
        if (recent.isEmpty()) item {
            TCard { EmptyState(Icons.Filled.Inbox, "لا توجد عمليات بعد", "ابدأ استيراد الرسائل من الإعدادات، أو شارك رسالة بنكية مع تِبيان.") }
        } else item {
            TCard(padding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                recent.forEach { t -> TxRow(t, cats) { nav("tx/${t.id}") } }
            }
        }
        item { Gap(90) }
    }

    if (balanceAsk) AlertDialog(
        onDismissRequest = { balanceAsk = false },
        title = { Text("كم رصيدك الآن؟") },
        text = {
            Column {
                Muted("اكتب الرصيد المتاح كما يظهر في تطبيق البنك لحسابك الجاري. مرة واحدة فقط: بعدها يتحدث تلقائيًا مع كل رسالة (الراتب، المشتريات، الحوالات، الأقساط).")
                Gap(8)
                OutlinedTextField(balanceInput, { balanceInput = it }, singleLine = true, label = { Text("الرصيد (ر.س)") },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal))
                Gap(4)
                Muted("ستُجمع حساباتك الجارية في نفس البنك في حساب واحد. البطاقات الائتمانية تبقى منفصلة.")
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val v = app.tibyan.ui.screens.parseSar(balanceInput) ?: if (balanceInput.trim() == "0") 0L else null
                if (v != null) { vm.setCurrentBalance(v) { balanceMsg = it }; balanceAsk = false; balanceInput = "" }
            }) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = { balanceAsk = false }) { Text("إلغاء") } },
    )

    if (breakdown) snap?.let { sn ->
        AlertDialog(
            onDismissRequest = { breakdown = false },
            title = { Text("من أين جاء هذا الرقم؟") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                  if (true) {
                    Text("كيف حُسب المتبقي", style = MaterialTheme.typography.titleSmall)
                    sn.carryOverMinor?.let { KeyValue("من الدورة السابقة", money(it)) }
                    KeyValue("الراتب", sn.salaryMinor?.let { money(it) + " • " + sn.salaryDate!!.format(Fmt.date) } ?: "لم يُكتشف في هذه الدورة")
                    KeyValue("+ كل ما دخل منذ الراتب", money(sn.cashInMinor))
                    KeyValue("− كل ما خرج منذ الراتب", money(sn.cashOutMinor))
                    KeyValue("− التزامات غير مسددة", money(sn.unpaidObligationsMinor))
                    KeyValue("− ادخار وطوارئ", money(sn.savingsReservedMinor))
                    KeyValue("= المتبقي للصرف", sn.budget?.let { money(it.freeToSpendMinor) } ?: "—")
                    KeyValue("الدورة", "${sn.cycleStart.format(Fmt.date)} ← ${sn.nextPayDate.format(Fmt.date)}")
                    Gap(6)
                    Muted(if (sn.anchored) "يتحدث تلقائيًا مع كل رسالة. «ما خرج» يشمل المشتريات والحوالات والأقساط وسداد البطاقات؛ مشتريات البطاقة الائتمانية تُحسب عند سدادها." else "لم تكتب رصيدك بعد، لذلك لا يُعرف المتبقي من الشهر الماضي. اكتبه مرة واحدة من الزر في البطاقة الخضراء.")
                  } else {
                    Text("أرصدة محتسبة", style = MaterialTheme.typography.titleSmall)
                    if (sn.countedAccounts.isEmpty()) Muted("لا يوجد. أكّد رصيد حساب واحد على الأقل من «حساباتي».")
                    sn.countedAccounts.forEach { a ->
                        KeyValue(a.name, money(sn.runningBalances[a.id] ?: a.reportedBalanceMinor ?: 0) + " (أُكّد ${money(a.reportedBalanceMinor ?: 0)}" + (a.reportedBalanceAt?.let { " في " + it.toLdt().format(Fmt.short) } ?: "") + " + العمليات بعده)")
                    }
                    sn.budget?.let { b ->
                        HorizontalDivider(Modifier.padding(vertical = 6.dp))
                        KeyValue("المجموع", money(sn.liquidMinor ?: 0))
                        KeyValue("− التزامات غير مسددة", money(sn.unpaidObligationsMinor))
                        KeyValue("− ادخار وطوارئ", money(sn.savingsReservedMinor))
                        KeyValue("= المتاح للصرف", money(b.freeToSpendMinor))
                    }
                    if (sn.uncountedAccounts.isNotEmpty()) {
                        Gap()
                        Text("أرصدة غير محتسبة", style = MaterialTheme.typography.titleSmall)
                        sn.uncountedAccounts.forEach { (a, why) -> KeyValue(a.name, money(a.reportedBalanceMinor ?: 0) + " — " + why) }
                    }
                  }
                }
            },
            confirmButton = { TextButton(onClick = { breakdown = false; nav("accounts") }) { Text("مراجعة الحسابات") } },
            dismissButton = { TextButton(onClick = { breakdown = false }) { Text("إغلاق") } },
        )
    }
}

@Composable
private fun HeroStat(label: String, value: String, modifier: Modifier) {
    Column(modifier) {
        Text(label, color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall)
        Text(value, color = Color.White, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Tile(label: String, value: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, sub: String? = null, onClick: (() -> Unit)? = null) {
    // Same fixed height for every tile, with or without a second line.
    TCard(modifier.height(150.dp), onClick = onClick, padding = PaddingValues(16.dp)) {
        IconBubble(icon, MaterialTheme.colorScheme.primary, 34)
        Gap(10)
        Muted(label)
        Text(value, style = MaterialTheme.typography.titleMedium)
        sub?.let { Muted(it) }
    }
}

@Composable
private fun Banner(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, onClick: () -> Unit) {
    TCard(Modifier.padding(bottom = 8.dp), onClick = onClick, padding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBubble(icon, Gold, 36)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Muted(sub)
            }
        }
    }
}
