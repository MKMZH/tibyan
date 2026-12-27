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
import app.tibyan.ui.theme.LocalMoney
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

    val userName by vm.userName.collectAsStateWithLifecycle()
    val trend by vm.trend.collectAsStateWithLifecycle()
    val range by vm.range.collectAsStateWithLifecycle()
    val mc = LocalMoney.current

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
        // ── Header: greeting, privacy, search, settings ─────────────────────────────────────────────
        item {
            Row(Modifier.padding(top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    val hour = java.time.LocalTime.now(app.tibyan.data.RIYADH).hour
                    val hello = when (hour) { in 4..11 -> "صباح الخير"; in 12..16 -> "مساء النور"; else -> "مساء الخير" }
                    Text(hello + (userName?.let { "، $it" } ?: ""), style = MaterialTheme.typography.titleLarge)
                    Muted(snap?.today?.format(Fmt.day) ?: "")
                }
                IconButton(onClick = onToggleHide) { Icon(if (hidden) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, if (hidden) "إظهار المبالغ" else "إخفاء المبالغ") }
                IconButton(onClick = { nav("search") }) { Icon(Icons.Filled.Search, "بحث") }
                IconButton(onClick = { nav("settings") }) { Icon(Icons.Filled.Settings, "الإعدادات") }
            }
        }

        if (primary == null && mainCards.isNotEmpty()) item {
            TCard(onClick = { pickMain = true }, padding = PaddingValues(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBubble(Icons.Filled.CreditCard, MaterialTheme.colorScheme.primary, 36)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("حدّد بطاقتك الأساسية", style = MaterialTheme.typography.titleSmall)
                        Muted("ليحسب التطبيق حساب راتبك فقط دون بطاقاتك الأخرى")
                    }
                }
            }
            Gap()
        }

        // ── Main card: what is left to spend until salary ──────────────────────────────────────────
        item {
            val s = snap
            val b = s?.budget
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(mc.hero)
                    .clickable(onClickLabel = "تفاصيل الحساب") { breakdown = true }.padding(22.dp)
            ) {
                val on = mc.heroText
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("المتبقي للصرف حتى الراتب", color = on.copy(alpha = 0.78f), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                        s?.primaryCard?.let { Text(Fmt.ltr("•••• $it"), color = on.copy(alpha = 0.6f), style = MaterialTheme.typography.labelMedium) }
                    }
                    Gap(6)
                    Text(
                        when {
                            s == null -> "…"
                            b == null && s.mode == "balance" -> "أكّد أرصدتك"
                            b == null -> "لم يُكتشف الراتب"
                            else -> money(b.freeToSpendMinor)
                        },
                        style = MaterialTheme.typography.displaySmall, color = on,
                    )
                    if (s != null && b == null) Text("اضغط لمعرفة السبب", color = on.copy(alpha = 0.7f), style = MaterialTheme.typography.labelMedium)
                    if (b?.isDeficit == true) Text("عجز بـ ${money(b.deficitMinor)}: الالتزامات أكبر من المتوفر", color = Color(0xFFFFB4B6), style = MaterialTheme.typography.labelLarge)
                    // Spending of this cycle against what came in.
                    if (s != null && s.cashInMinor > 0) {
                        Gap(14)
                        val used = (s.cashOutMinor.toFloat() / s.cashInMinor).coerceIn(0f, 1f)
                        LinearProgressIndicator(
                            progress = { used }, Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                            color = if (used > 0.9f) Color(0xFFFFB4B6) else Color(0xFF7FE0C6), trackColor = on.copy(alpha = 0.18f), drawStopIndicator = {},
                        )
                        Gap(6)
                        Text("صرفت ${Fmt.ltr("${(used * 100).toInt()}%")} من دخل الدورة", color = on.copy(alpha = 0.7f), style = MaterialTheme.typography.labelMedium)
                    }
                    Gap(16)
                    Row {
                        HeroStat("الدخل", s?.let { money(it.cycleSummary.incomeMinor, false) } ?: "—", Modifier.weight(1f))
                        HeroStat("المصروفات", s?.let { money(it.cycleSummary.netExpenseMinor, false) } ?: "—", Modifier.weight(1f))
                        HeroStat("حتى الراتب", s?.let { "${ChronoUnit.DAYS.between(it.today, it.nextPayDate)} يوم" } ?: "—", Modifier.weight(1f))
                    }
                    if (s != null && !s.anchored) {
                        Gap(12)
                        Surface(shape = RoundedCornerShape(50), color = on.copy(alpha = 0.14f), modifier = Modifier.clickable { balanceAsk = true }) {
                            Text("اكتب رصيدك مرة وحدة ليشمل المتبقي من الشهر الماضي", color = on, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                        }
                    }
                    if (s?.anchorFromSms == true) { Gap(8); Text("الرصيد من آخر رسالة للبنك", color = on.copy(alpha = 0.6f), style = MaterialTheme.typography.labelSmall) }
                    balanceMsg?.let { Gap(4); Text(it, color = on.copy(alpha = 0.8f), style = MaterialTheme.typography.labelMedium) }
                }
            }
        }

        if (review > 0 || queued > 0) item {
            Gap()
            if (review > 0) Banner(Icons.Filled.RateReview, "$review عملية تحتاج مراجعة", "ما تنحسب لين تأكدها") { nav("review") }
            if (queued > 0) Banner(Icons.Filled.Sync, "جاري تحليل $queued رسالة", "التحليل على جهازك فقط") {}
        }

        // ── Quick numbers ──────────────────────────────────────────────────────────────────────────
        item {
            Gap(12)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Stat("صرف اليوم", snap?.let { money(it.todaySpentMinor, false) } ?: "—", Modifier.weight(1f))
                Stat("المتاح لليوم", snap?.budget?.let { money(it.remainingTodayMinor.coerceAtLeast(0), false) } ?: "—", Modifier.weight(1f),
                    warn = (snap?.budget?.remainingTodayMinor ?: 0) < 0)
            }
            Gap(10)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Stat("صرف آخر 7 أيام", trend?.let { money(it.weekMinor, false) } ?: "—", Modifier.weight(1f))
                Stat("الميزانية اليومية", snap?.budget?.let { money(it.dailyBudgetMinor, false) } ?: "—", Modifier.weight(1f))
            }
            Gap(12)
            QuickEntryRow { quick = it }
        }

        // ── Trend ──────────────────────────────────────────────────────────────────────────────────
        trend?.let { tr ->
            item {
                SectionTitle("تطور المصروفات")
                TCard {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        app.tibyan.ui.HomeViewModel.Range.entries.forEach { r ->
                            FilterChip(selected = range == r, onClick = { vm.range.value = r }, label = { Text(r.label) })
                        }
                    }
                    Gap(10)
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(money(tr.totalMinor, false), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                        if (tr.previousMinor > 0) {
                            val ch = ((tr.totalMinor - tr.previousMinor) * 100 / tr.previousMinor).toInt()
                            Text(
                                (if (ch > 0) "أعلى " else if (ch < 0) "أقل " else "نفس ") + (if (ch != 0) Fmt.ltr("${kotlin.math.abs(ch)}%") + " " else "") + "من الفترة اللي قبلها",
                                style = MaterialTheme.typography.labelMedium, color = if (ch > 10) mc.expense else if (ch < 0) mc.income else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Muted("متوسط يومي ${money(tr.avgDailyMinor, false)}")
                    Gap(10)
                    BarChart(tr.bars, height = 120, highlightPrefix = "اليوم: ")
                }
            }
        }

        // ── Smart note ─────────────────────────────────────────────────────────────────────────────
        snap?.cycleSummary?.byCategory?.filterValues { it > 0 }?.maxByOrNull { it.value }?.let { top ->
            item {
                Gap(16)
                TCard(padding = PaddingValues(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBubble(Icons.Filled.AutoAwesome, MaterialTheme.colorScheme.tertiary, 36)
                        Spacer(Modifier.width(12.dp))
                        val total = snap!!.cycleSummary.expenseMinor.coerceAtLeast(1)
                        Text(
                            "«${cats[top.key]?.nameAr ?: top.key}» أكبر بند في هذه الدورة: ${Fmt.ltr("${top.value * 100 / total}%")} من مصروفاتك.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }

        // ── Top categories ─────────────────────────────────────────────────────────────────────────
        snap?.cycleSummary?.let { cs ->
            val top = cs.byCategory.filterValues { it > 0 }.entries.sortedByDescending { it.value }.take(5)
            if (top.isNotEmpty()) item {
                SectionTitle("أكثر التصنيفات صرفًا", "التحليلات") { nav("cards") }
                TCard(padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                    val total = cs.expenseMinor.coerceAtLeast(1)
                    top.forEach { (id, v) ->
                        val c = cats[id]
                        val tint = c?.let { Color(it.color) } ?: MaterialTheme.colorScheme.primary
                        Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconBubble(categoryIcon(c?.icon), tint, 34)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Row {
                                    Text(c?.nameAr ?: id, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 1)
                                    Text(money(v, false), style = MaterialTheme.typography.titleSmall)
                                }
                                Gap(6)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    LinearProgressIndicator(progress = { v.toFloat() / total }, Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(3.dp)),
                                        color = tint, trackColor = MaterialTheme.colorScheme.surfaceVariant, drawStopIndicator = {})
                                    Spacer(Modifier.width(8.dp))
                                    Muted(Fmt.ltr("${v * 100 / total}%"))
                                }
                            }
                        }
                    }
                }
            }
        }

        report?.let { r ->
            item {
                SectionTitle("تقرير الشهر اللي راح")
                TCard {
                    Muted("${r.from.format(Fmt.date)} – ${r.to.minusDays(1).format(Fmt.date)}")
                    Gap(6)
                    Text(r.text, style = MaterialTheme.typography.bodyMedium)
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
            TCard { EmptyState(Icons.Filled.Inbox, "ما فيه عمليات للحين", "استورد رسائلك من «المزيد ← استيراد الرسائل»، أو شارك رسالة بنكية مع تِبيان.") }
        } else item {
            TCard(padding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                recent.take(5).forEachIndexed { i, t ->
                    if (i > 0) HorizontalDivider(Modifier.padding(start = 52.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    TxRow(t, cats) { nav("tx/${t.id}") }
                }
            }
        }
        item { Gap(96) }
    }
        // The assistant: always one tap away, without covering the numbers at the top.
        ExtendedFloatingActionButton(
            onClick = { nav("assistant") },
            icon = { Icon(Icons.Filled.AutoAwesome, null) },
            text = { Text("اسأل تِبيان") },
            containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.align(Alignment.BottomStart).padding(16.dp),
        )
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
    val on = LocalMoney.current.heroText
    Column(modifier) {
        Text(label, color = on.copy(alpha = 0.65f), style = MaterialTheme.typography.labelSmall)
        Text(value, color = on, style = MaterialTheme.typography.titleSmall, maxLines = 1)
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier, warn: Boolean = false) {
    TCard(modifier, padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
        Muted(label)
        Gap(2)
        Text(value, style = MaterialTheme.typography.titleMedium, color = if (warn) LocalMoney.current.expense else MaterialTheme.colorScheme.onSurface, maxLines = 1)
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
