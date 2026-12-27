package app.tibyan.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tibyan.data.toLdt
import app.tibyan.data.toMillis
import app.tibyan.data.db.GoalEntity
import app.tibyan.data.db.ObligationEntity
import app.tibyan.data.db.ObligationKind
import app.tibyan.engine.accounting.BudgetCalculator
import app.tibyan.engine.accounting.BudgetInput
import app.tibyan.ui.PlanningViewModel
import app.tibyan.ui.components.*
import app.tibyan.ui.theme.Gold
import java.math.BigDecimal

internal val obligationNames = mapOf(
    ObligationKind.INSTALLMENT to "قسط", ObligationKind.BILL to "فاتورة", ObligationKind.SUBSCRIPTION to "اشتراك",
    ObligationKind.LOAN to "قرض / تمويل", ObligationKind.BNPL to "تمارا / تابي", ObligationKind.PERSONAL_DEBT_OWED to "دين عليّ",
    ObligationKind.PERSONAL_DEBT_LENT to "سلفة لي عند شخص", ObligationKind.OTHER to "أخرى",
)

/**
 * Planning is about the future only: savings goals, "can I afford it?" and where the current pace leads.
 * Salary settings live in Settings; fixed payments (installments, bills, subscriptions) in «الأقساط».
 */
@Composable
fun PlanningScreen(nav: (String) -> Unit, vm: PlanningViewModel = hiltViewModel()) {
    val snap by vm.snapshot.collectAsStateWithLifecycle()
    val goals by vm.goals.collectAsStateWithLifecycle()
    val forecast by vm.forecast.collectAsStateWithLifecycle()
    var editGoal by remember { mutableStateOf<GoalEntity?>(null) }
    var simAmount by remember { mutableStateOf("") }
    val planState by vm.plan.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()

    Scaffold(topBar = { TopBar("الميزانيات والأهداف") }, containerColor = MaterialTheme.colorScheme.background) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp)) {
            item { PlanCard(planState, settings.savingsReserveMinor, onTarget = { vm.planTarget.value = it }, onReserve = vm::reserveForPlan, nav = nav) }
            item { SectionTitle("أهدافي", "+ هدف جديد") { editGoal = GoalEntity(name = "", targetMinor = 0) } }
            if (goals.isEmpty()) item {
                TCard(onClick = { editGoal = GoalEntity(name = "", targetMinor = 0) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Flag, null, tint = Gold); Spacer(Modifier.width(10.dp))
                        Column { Text("حدّد أول هدف", style = MaterialTheme.typography.titleSmall); Muted("مثل سيارة، سفرة، أو صندوق طوارئ. أقول لك كم تحتاج تحوّش كل شهر.") }
                    }
                }
            } else items(goals.size) { i ->
                val g = goals[i]
                val pct = if (g.targetMinor > 0) g.savedMinor.toFloat() / g.targetMinor else 0f
                TCard(onClick = { editGoal = g }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(g.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        Text(Fmt.ltr("${(pct * 100).toInt()}%"), style = MaterialTheme.typography.titleMedium, color = Gold)
                    }
                    Gap(6)
                    LinearProgressIndicator(progress = { pct.coerceIn(0f, 1f) }, Modifier.fillMaxWidth().height(8.dp), color = Gold)
                    Gap(6)
                    Muted("${money(g.savedMinor)} من ${money(g.targetMinor)}")
                    g.targetDate?.let { td ->
                        val months = java.time.temporal.ChronoUnit.MONTHS.between(java.time.LocalDate.now(app.tibyan.data.RIYADH), td.toLdt().toLocalDate()).coerceAtLeast(1)
                        Muted("تحتاج تحوّش ${money(((g.targetMinor - g.savedMinor).coerceAtLeast(0)) / months)} بالشهر عشان توصله ${td.toLdt().toLocalDate().format(Fmt.date)}")
                    }
                }
                Gap(10)
            }

            item {
                SectionTitle("أقدر أشتري؟")
                TCard {
                    OutlinedTextField(simAmount, { simAmount = it }, Modifier.fillMaxWidth(), label = { Text("كم السعر؟ (ر.س)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    val price = parseSar(simAmount)
                    val b = snap?.budget
                    if (price != null && b != null) {
                        val left = b.freeToSpendMinor - price
                        val daily = if (b.days > 0) left / b.days else left
                        Gap(8)
                        KeyValue("المتبقي حتى الراتب", "${money(b.freeToSpendMinor)} ← ${money(left)}")
                        KeyValue("ميزانيتك اليومية", "${money(b.dailyBudgetMinor)} ← ${money(daily.coerceAtLeast(0))}")
                        Gap(4)
                        when {
                            left < 0 -> Pill("ما يكفي قبل الراتب، ينقصك ${money(-left)}. الأفضل بعد الراتب.", NegativeColor)
                            daily < b.dailyBudgetMinor / 2 -> Pill("تقدر، بس بتصير ميزانيتك اليومية ضيقة.", Gold)
                            else -> Pill("تقدر تشتريه بدون ما يضغط عليك 👍")
                        }
                        forecast?.takeIf { it.monthlyNetMinor > 0 && left < 0 }?.let { f ->
                            Gap(4); Muted("بمعدل توفيرك الحالي تجمع ثمنه خلال ${((price + f.monthlyNetMinor - 1) / f.monthlyNetMinor)} شهر تقريبًا.")
                        }
                        Gap(4); Muted("محاكاة فقط، ما يتسجل شي.")
                    } else if (price != null) Muted("أحتاج الراتب أو رصيدك أول عشان أحسب.")
                }
            }

            item {
                SectionTitle("لو كملت على نفس الصرف")
                TCard {
                    val f = forecast
                    if (f == null) Muted("أحتاج شهرين على الأقل من العمليات عشان أتوقع.")
                    else {
                        KeyValue("متوسط دخلك بالشهر", money(f.monthlyIncomeMinor))
                        KeyValue("متوسط صرفك بالشهر", money(f.monthlyExpenseMinor))
                        HorizontalDivider(Modifier.padding(vertical = 6.dp))
                        val net = f.monthlyNetMinor
                        KeyValue(if (net >= 0) "توفّر بالشهر" else "تصرف أكثر من دخلك بـ", money(kotlin.math.abs(net)))
                        KeyValue("بعد 3 أشهر", (if (net >= 0) "+" else "−") + money(kotlin.math.abs(net * 3)))
                        KeyValue("بعد 6 أشهر", (if (net >= 0) "+" else "−") + money(kotlin.math.abs(net * 6)))
                        Gap(4)
                        Muted(if (net >= 0) "التوقع من شهرك المعتاد في آخر ${f.months} أشهر. كل ما خففت صرفك، يزيد اللي توفره." else "صرفك أكبر من دخلك. شوف «انصحني» في المساعد وش تقدر تخفف.")
                        if (f.oneOffs.isNotEmpty()) {
                            HorizontalDivider(Modifier.padding(vertical = 8.dp))
                            Text("مبالغ كبيرة ما حسبتها في المتوسط", style = MaterialTheme.typography.titleSmall)
                            Muted("أكبر من دخل شهر كامل، فغالبًا مو مصروف متكرر. اضغط عليها وتأكد: إذا كانت تحويل لحسابك أو رقم غلط، استبعدها.")
                            f.oneOffs.take(5).forEach { t ->
                                Row(Modifier.fillMaxWidth().clickable { nav("tx/${t.id}") }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(t.merchant ?: t.beneficiary ?: t.counterparty ?: "عملية", style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                                        Muted(t.occurredAt.toLdt().toLocalDate().format(Fmt.date))
                                    }
                                    Text(money(t.amountMinor), style = MaterialTheme.typography.titleSmall)
                                }
                            }
                        }
                    }
                }
            }
            item { Gap(90) }
        }
    }

    editGoal?.let { g -> GoalDialog(g, onSave = { vm.saveGoal(it); editGoal = null }, onDelete = { vm.deleteGoal(g.id); editGoal = null }, onDismiss = { editGoal = null }) }
}

/** «خطة الصرف لهذا الشهر»: last cycle's spending, trimmed so the chosen saving fits, followed live. */
@Composable
internal fun PlanCard(state: Pair<Long, app.tibyan.data.LedgerRepository.SpendingPlan?>?, reserved: Long, onTarget: (Long) -> Unit, onReserve: (Long) -> Unit, nav: (String) -> Unit) {
    val target = state?.first ?: 50_000L
    val p = state?.second
    var custom by remember { mutableStateOf("") }
    var all by remember { mutableStateOf(false) }
    SectionTitle("خطة الصرف لهذا الشهر")
    TCard {
        Muted("مبنية على صرفك في الشهر اللي راح. اختر كم تبي توفر:")
        Gap(6)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf(50_000L, 100_000L, 200_000L).forEach { v ->
                FilterChip(selected = target == v, onClick = { custom = ""; onTarget(v) }, label = { Text(money(v).replace(".00", "")) })
            }
        }
        OutlinedTextField(custom, { custom = it; parseSar(it)?.let(onTarget) }, Modifier.fillMaxWidth(), label = { Text("مبلغ آخر (ر.س)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
        Gap(8)
        if (p == null) { Muted("أحتاج الراتب وشهر كامل من العمليات قبله عشان أبني الخطة."); return@TCard }
        KeyValue("دخلك (الراتب)", money(p.incomeMinor))
        KeyValue("صرفك الشهر اللي راح", money(p.lastSpentMinor))
        KeyValue("اصرف هذا الشهر بحدود", money(p.planTotalMinor))
        KeyValue("للصرف اليومي (بدون الثابت)", money(p.dailyFlexibleMinor))
        Gap(6)
        when {
            p.lastSpentMinor + p.targetMinor <= p.incomeMinor ->
                Pill("لو صرفت مثل الشهر اللي راح توفر ${money(p.targetMinor)}" + if (p.extraMinor > 0) " ويزيد لك ${money(p.extraMinor)} 👍" else " 👍")
            p.reachesTarget -> Pill("توفر ${money(p.targetMinor)} لو التزمت بالأرقام اللي تحت.", Gold)
            else -> Pill("الهدف كبير على صرفك الحالي. أقصى توفير واقعي ${money(p.reachableMinor)} بدون ما تخفف الأساسيات أكثر.", NegativeColor)
        }
        Gap(10)
        Text("حسب البند", style = MaterialTheme.typography.titleSmall)
        Muted("الشهر اللي راح ← المقترح • والشريط يبيّن صرفك من بداية هذا الشهر")
        val shown = if (all) p.lines else p.lines.take(8)
        shown.forEach { l ->
            Gap(8)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(l.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                Muted(l.kind.label); Spacer(Modifier.width(8.dp))
                Text(if (l.planMinor == l.lastMinor) money(l.planMinor) else "${money(l.lastMinor)} ← ${money(l.planMinor)}", style = MaterialTheme.typography.bodyMedium,
                    color = if (l.planMinor < l.lastMinor) Gold else MaterialTheme.colorScheme.onSurface)
            }
            if (l.planMinor > 0) {
                val r = l.spentNowMinor.toFloat() / l.planMinor
                Gap(3)
                LinearProgressIndicator(progress = { r.coerceIn(0f, 1f) }, Modifier.fillMaxWidth().height(5.dp), color = if (r > 1f) NegativeColor else MaterialTheme.colorScheme.primary)
                if (r > 1f) Muted("تعديت المقترح بـ ${money(l.spentNowMinor - l.planMinor)}")
            }
        }
        if (p.lines.size > 8) TextButton(onClick = { all = !all }) { Text(if (all) "أقل" else "كل البنود (${p.lines.size})") }
        if (p.oneOffs.isNotEmpty()) { Gap(4); Muted("ما حسبت ${p.oneOffs.size} مبلغ كبير لمرة وحدة (أكبر من الراتب).") }
        Gap(8)
        if (reserved == p.targetMinor) Pill("محجوز ${money(reserved)} من كل راتب، وينخصم من المتبقي تلقائيًا ✓")
        else Button(onClick = { onReserve(p.targetMinor) }, Modifier.fillMaxWidth()) { Text("احجز ${money(p.targetMinor)} من كل راتب") }
        Muted("الحجز ينقص «المتبقي للصرف» عشان ميزانيتك اليومية تمشي على الخطة.")
    }
}

private fun dec(m: Long) = if (m == 0L) "" else BigDecimal.valueOf(m, 2).stripTrailingZeros().toPlainString()

@Composable
internal fun ObligationDialog(o: ObligationEntity, onSave: (ObligationEntity) -> Unit, onArchive: () -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(o.name) }
    var kind by remember { mutableStateOf(o.kind) }
    var amount by remember { mutableStateOf(dec(o.installmentMinor)) }
    var total by remember { mutableStateOf(o.totalMinor?.let(::dec) ?: "") }
    var paid by remember { mutableStateOf(dec(o.paidMinor)) }
    var day by remember { mutableStateOf(o.dueDay?.toString() ?: "") }
    var remaining by remember { mutableStateOf(o.remainingCount?.toString() ?: "") }
    var keyword by remember { mutableStateOf(o.matchKeyword ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (o.id == 0L) "التزام جديد" else "تعديل الالتزام") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(name, { name = it }, label = { Text("الاسم (مثل: قسط السيارة)") }, singleLine = true)
                SimplePicker("النوع", obligationNames.mapKeys { it.key.name }, kind.name) { kind = ObligationKind.valueOf(it) }
                OutlinedTextField(amount, { amount = it }, label = { Text("قيمة القسط / الدفعة") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                OutlinedTextField(day, { day = it.filter(Char::isDigit).take(2) }, label = { Text("يوم الاستحقاق في الشهر") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                OutlinedTextField(total, { total = it }, label = { Text("المبلغ الإجمالي (اختياري)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                OutlinedTextField(paid, { paid = it }, label = { Text("المسدد حتى الآن") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                OutlinedTextField(remaining, { remaining = it.filter(Char::isDigit) }, label = { Text("عدد الأقساط المتبقية (اختياري)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                OutlinedTextField(keyword, { keyword = it }, label = { Text("كلمة الربط بالرسائل (مثل: تمارا، عبداللطيف جميل)") }, singleLine = true)
                Muted("عند وصول رسالة سداد تحتوي هذه الكلمة وبمبلغ قريب من القسط، تُربط بهذا الالتزام تلقائيًا.")
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val a = parseSar(amount) ?: return@TextButton
                if (name.isBlank()) return@TextButton
                onSave(o.copy(name = name.trim(), kind = kind, installmentMinor = a, totalMinor = parseSar(total), paidMinor = parseSar(paid) ?: 0,
                    dueDay = day.toIntOrNull()?.coerceIn(1, 31), remainingCount = remaining.toIntOrNull(), matchKeyword = keyword.trim().ifBlank { null }))
            }) { Text("حفظ") }
        },
        dismissButton = {
            Row {
                if (o.id != 0L) TextButton(onClick = onArchive) { Text("حذف الالتزام", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text("إلغاء") }
            }
        },
    )
}

@Composable
private fun GoalDialog(g: GoalEntity, onSave: (GoalEntity) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(g.name) }
    var target by remember { mutableStateOf(dec(g.targetMinor)) }
    var saved by remember { mutableStateOf(dec(g.savedMinor)) }
    var months by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (g.id == 0L) "هدف جديد" else g.name) },
        text = {
            Column {
                OutlinedTextField(name, { name = it }, label = { Text("اسم الهدف") }, singleLine = true)
                OutlinedTextField(target, { target = it }, label = { Text("المبلغ المطلوب") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                OutlinedTextField(saved, { saved = it }, label = { Text("المبلغ المدخر فعليًا") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                OutlinedTextField(months, { months = it.filter(Char::isDigit) }, label = { Text("خلال كم شهر؟ (اختياري)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val t = parseSar(target) ?: return@TextButton
                val td = months.toLongOrNull()?.let { java.time.LocalDate.now(app.tibyan.data.RIYADH).plusMonths(it).atStartOfDay().toMillis() } ?: g.targetDate
                onSave(g.copy(name = name.ifBlank { "هدف" }, targetMinor = t, savedMinor = parseSar(saved) ?: 0, targetDate = td))
            }) { Text("حفظ") }
        },
        dismissButton = {
            Row {
                if (g.id != 0L) TextButton(onClick = onDelete) { Text("حذف") }
                TextButton(onClick = onDismiss) { Text("إلغاء") }
            }
        },
    )
}

@Composable
internal fun SalaryDialog(day: Int, shift: Boolean, savings: Long, emergency: Long, onDismiss: () -> Unit, onSave: (Int, Boolean, Long, Long) -> Unit) {
    var d by remember { mutableStateOf(day.toString()) }
    var sh by remember { mutableStateOf(shift) }
    var sv by remember { mutableStateOf(dec(savings)) }
    var em by remember { mutableStateOf(dec(emergency)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إعدادات الراتب والحجوزات") },
        text = {
            Column {
                OutlinedTextField(d, { d = it.filter(Char::isDigit).take(2) }, label = { Text("يوم نزول الراتب") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) { Switch(sh, { sh = it }); Spacer(Modifier.width(8.dp)); Text("إذا وافق الجمعة يُقدَّم للخميس، وإذا وافق السبت يُؤخَّر للأحد") }
                OutlinedTextField(sv, { sv = it }, label = { Text("مبلغ الادخار المحجوز لهذه الدورة") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                OutlinedTextField(em, { em = it }, label = { Text("احتياطي الطوارئ المحجوز") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(d.toIntOrNull()?.coerceIn(1, 31) ?: day, sh, parseSar(sv) ?: 0, parseSar(em) ?: 0) }) { Text("حفظ") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}
