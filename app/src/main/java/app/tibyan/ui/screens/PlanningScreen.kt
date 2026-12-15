package app.tibyan.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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

private val obligationNames = mapOf(
    ObligationKind.INSTALLMENT to "قسط", ObligationKind.BILL to "فاتورة", ObligationKind.SUBSCRIPTION to "اشتراك",
    ObligationKind.LOAN to "قرض / تمويل", ObligationKind.BNPL to "تمارا / تابي", ObligationKind.PERSONAL_DEBT_OWED to "دين عليّ",
    ObligationKind.PERSONAL_DEBT_LENT to "سلفة لي عند شخص", ObligationKind.OTHER to "أخرى",
)

@Composable
fun PlanningScreen(nav: (String) -> Unit, vm: PlanningViewModel = hiltViewModel()) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val snap by vm.snapshot.collectAsStateWithLifecycle()
    val obligations by vm.obligations.collectAsStateWithLifecycle()
    val goals by vm.goals.collectAsStateWithLifecycle()
    val recurring by vm.recurring.collectAsStateWithLifecycle()
    var editOb by remember { mutableStateOf<ObligationEntity?>(null) }
    var editGoal by remember { mutableStateOf<GoalEntity?>(null) }
    var salaryOpen by remember { mutableStateOf(false) }
    var simAmount by remember { mutableStateOf("") }

    Scaffold(topBar = { TopBar("التخطيط المالي") }, containerColor = MaterialTheme.colorScheme.background) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp)) {
            item {
                SectionTitle("دورة الراتب والميزانية", "تعديل") { salaryOpen = true }
                TCard {
                    val sn = snap
                    KeyValue("يوم الراتب", "${s.payDay}" + if (s.shiftWeekendEarlier) " (الجمعة ← الخميس، السبت ← الأحد)" else "")
                    KeyValue("بداية الدورة الحالية", sn?.cycleStart?.format(Fmt.date))
                    KeyValue("الراتب القادم", sn?.nextPayDate?.format(Fmt.date))
                    KeyValue("الرصيد السائل المؤكد", sn?.liquidMinor?.let { money(it) } ?: "غير معروف")
                    KeyValue("− التزامات غير مسددة", sn?.let { money(it.unpaidObligationsMinor) })
                    KeyValue("− الادخار", money(s.savingsReserveMinor))
                    KeyValue("− الطوارئ", money(s.emergencyReserveMinor))
                    HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    KeyValue("= المتاح للصرف", sn?.budget?.let { money(it.freeToSpendMinor) } ?: "—")
                    KeyValue("÷ الأيام المتبقية", sn?.budget?.days?.toString())
                    KeyValue("= الميزانية اليومية", sn?.budget?.let { money(it.dailyBudgetMinor) } ?: "—")
                    sn?.let {
                        KeyValue("مصروفات هذه الدورة", money(it.cycleSummary.netExpenseMinor))
                        KeyValue("دخل هذه الدورة", money(it.cycleSummary.incomeMinor))
                    }
                }
            }

            item {
                SectionTitle("محاكي قرار شراء")
                TCard {
                    OutlinedTextField(simAmount, { simAmount = it }, Modifier.fillMaxWidth(), label = { Text("المبلغ (ر.س)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    val price = parseSar(simAmount)
                    val sn = snap
                    if (price != null && sn?.budget != null && sn.liquidMinor != null) {
                        val after = BudgetCalculator.compute(
                            BudgetInput(sn.liquidMinor - price, sn.unpaidObligationsMinor, s.savingsReserveMinor, s.emergencyReserveMinor, 0, sn.budget.days, sn.todaySpentMinor)
                        )
                        Gap(8)
                        KeyValue("الرصيد قبل / بعد", "${money(sn.liquidMinor)} ← ${money(sn.liquidMinor - price)}")
                        KeyValue("المتاح للصرف بعد الشراء", money(after.freeToSpendMinor))
                        KeyValue("الميزانية اليومية", "${money(sn.budget.dailyBudgetMinor)} ← ${money(after.dailyBudgetMinor)}")
                        KeyValue("الأيام حتى الراتب", sn.budget.days.toString())
                        if (after.isDeficit) Pill("يسبب عجزًا بقيمة ${money(after.deficitMinor)} — الأنسب بعد الراتب", NegativeColor)
                        else Pill("ممكن دون المساس بالالتزامات والادخار")
                        Gap(4)
                        Muted("محاكاة فقط — لا يُسجل شيء في سجلك المالي.")
                    } else if (price != null) Muted("أكّد رصيد حساباتك أولًا لإجراء المحاكاة.")
                }
            }

            item { SectionTitle("الالتزامات والأقساط والديون", "إضافة") { editOb = ObligationEntity(name = "", kind = ObligationKind.INSTALLMENT, installmentMinor = 0) } }
            if (obligations.isEmpty()) item { TCard { Muted("أضف أقساطك وفواتيرك الثابتة ليحجزها تِبيان من الراتب تلقائيًا ويربط رسائل سدادها بها.") } }
            else item {
                TCard {
                    obligations.forEach { o ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(o.name, style = MaterialTheme.typography.titleSmall)
                                Muted(listOfNotNull(obligationNames[o.kind], o.dueDay?.let { "يوم $it" }, o.remainingCount?.let { "متبقي $it" }).joinToString(" • "))
                                o.totalMinor?.takeIf { it > 0 }?.let { total ->
                                    Gap(4)
                                    LinearProgressIndicator(progress = { (o.paidMinor.toFloat() / total).coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
                                    Muted("مسدد ${money(o.paidMinor)} من ${money(total)}")
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            Column(horizontalAlignment = Alignment.End) {
                                Text(money(o.installmentMinor), style = MaterialTheme.typography.titleSmall)
                                TextButton(onClick = { editOb = o }) { Text("تعديل") }
                            }
                        }
                    }
                }
            }

            item { SectionTitle("أهداف الادخار", "إضافة") { editGoal = GoalEntity(name = "", targetMinor = 0) } }
            if (goals.isEmpty()) item { TCard { Muted("حدد هدفًا مثل شراء سيارة أو صندوق طوارئ. المبالغ المحجوزة لا تُعد مدخرات فعلية حتى تؤكدها.") } }
            else item {
                TCard {
                    goals.forEach { g ->
                        val pct = if (g.targetMinor > 0) g.savedMinor.toFloat() / g.targetMinor else 0f
                        Column(Modifier.padding(vertical = 8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(g.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                                TextButton(onClick = { editGoal = g }) { Text("تحديث") }
                            }
                            LinearProgressIndicator(progress = { pct.coerceIn(0f, 1f) }, Modifier.fillMaxWidth(), color = Gold)
                            Muted("${money(g.savedMinor)} من ${money(g.targetMinor)} • ${Fmt.ltr("${(pct * 100).toInt()}%")}" +
                                (g.targetDate?.let { td ->
                                    val months = java.time.temporal.ChronoUnit.MONTHS.between(java.time.LocalDate.now(app.tibyan.data.RIYADH), td.toLdt().toLocalDate()).coerceAtLeast(1)
                                    " • المطلوب شهريًا ${money(((g.targetMinor - g.savedMinor).coerceAtLeast(0)) / months)}"
                                } ?: ""))
                        }
                    }
                }
            }

            item { SectionTitle("الاشتراكات والمدفوعات الدورية المكتشفة") }
            if (recurring.isEmpty()) item { TCard { Muted("تظهر هنا بعد تكرار الدفع لنفس الجهة مرتين على الأقل.") } }
            else item {
                TCard {
                    KeyValue("التكلفة السنوية التقديرية", money(recurring.sumOf { it.annualCostMinor }))
                    recurring.forEach { r ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(r.label, style = MaterialTheme.typography.titleSmall)
                                Muted("كل ${r.intervalDays} يوم • التجديد المتوقع ${r.nextExpected.format(Fmt.date)}" + if (r.priceChanged) " • تغيّر السعر" else "")
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(money(r.lastMinor), style = MaterialTheme.typography.titleSmall)
                                if (!r.confirmed) Pill("محتمل", Gold)
                            }
                        }
                    }
                }
            }
            item { Gap(90) }
        }
    }

    editOb?.let { o -> ObligationDialog(o, onSave = { vm.saveObligation(it); editOb = null }, onArchive = { vm.archiveObligation(o.id); editOb = null }, onDismiss = { editOb = null }) }
    editGoal?.let { g -> GoalDialog(g, onSave = { vm.saveGoal(it); editGoal = null }, onDelete = { vm.deleteGoal(g.id); editGoal = null }, onDismiss = { editGoal = null }) }
    if (salaryOpen) SalaryDialog(s.payDay, s.shiftWeekendEarlier, s.savingsReserveMinor, s.emergencyReserveMinor, onDismiss = { salaryOpen = false }) { d, sh, sv, em ->
        vm.updateSettings { it.copy(payDay = d, shiftWeekendEarlier = sh, savingsReserveMinor = sv, emergencyReserveMinor = em) }
        salaryOpen = false
    }
}

private fun dec(m: Long) = if (m == 0L) "" else BigDecimal.valueOf(m, 2).stripTrailingZeros().toPlainString()

@Composable
private fun ObligationDialog(o: ObligationEntity, onSave: (ObligationEntity) -> Unit, onArchive: () -> Unit, onDismiss: () -> Unit) {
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
                if (o.id != 0L) TextButton(onClick = onArchive) { Text("إنهاء/أرشفة") }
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
private fun SalaryDialog(day: Int, shift: Boolean, savings: Long, emergency: Long, onDismiss: () -> Unit, onSave: (Int, Boolean, Long, Long) -> Unit) {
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
