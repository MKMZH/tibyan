package app.tibyan.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import app.tibyan.data.RIYADH
import app.tibyan.data.db.AccountKind
import app.tibyan.data.db.TransactionEntity
import app.tibyan.data.toLdt
import app.tibyan.data.toMillis
import app.tibyan.data.toLedger
import app.tibyan.ui.TransactionsViewModel
import app.tibyan.ui.TxDetailViewModel
import app.tibyan.ui.components.*
import java.math.BigDecimal
import java.time.LocalDateTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionsScreen(nav: (String) -> Unit, reviewOnly: Boolean = false, focusSearch: Boolean = false, onBack: (() -> Unit)? = null, vm: TransactionsViewModel = hiltViewModel()) {
    LaunchedEffect(reviewOnly) { vm.set { it.copy(reviewOnly = reviewOnly) } }
    val f by vm.filter.collectAsStateWithLifecycle()
    val list by vm.results.collectAsStateWithLifecycle()
    val cats by vm.categories.collectAsStateWithLifecycle()
    val catMap = remember(cats) { cats.associateBy { it.id } }
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    var addOpen by remember { mutableStateOf(false) }
    val primary by vm.primary.collectAsStateWithLifecycle()

    Scaffold(
        topBar = { TopBar(if (reviewOnly) "تحتاج إلى مراجعة" else if (focusSearch) "البحث" else "العمليات", onBack) },
        floatingActionButton = {
            if (!reviewOnly) FloatingActionButton(onClick = { addOpen = true }, containerColor = MaterialTheme.colorScheme.primary) {
                Icon(Icons.Filled.Add, "إضافة عملية يدوية")
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp)) {
            if (!reviewOnly) item {
                OutlinedTextField(
                    f.query, { q -> vm.set { it.copy(query = q) } }, Modifier.fillMaxWidth(),
                    placeholder = { Text("ابحث باسم متجر أو مستفيد أو ملاحظة") },
                    leadingIcon = { Icon(Icons.Filled.Search, null) }, singleLine = true, shape = RoundedCornerShape(16.dp),
                )
                // Clearly labelled filter rows (period / amount / category).
                Gap(10)
                if (primary != null && !reviewOnly) FilterRow("الحساب") {
                    TChip("الحساب الأساسي", !f.allAccounts) { vm.set { it.copy(allAccounts = false) } }
                    TChip("كل الحسابات", f.allAccounts) { vm.set { it.copy(allAccounts = true) } }
                }
                FilterRow("الفترة") {
                    listOf(7 to "أسبوع", 30 to "شهر", 90 to "3 أشهر", 365 to "سنة").forEach { (d, l) ->
                        TChip(l, f.days == d) { vm.set { it.copy(days = d) } }
                    }
                    TChip("فوق 500 ر.س", f.minAmount != null) { vm.set { it.copy(minAmount = if (it.minAmount == null) 50_000 else null) } }
                }
                FilterRow("التصنيف") {
                    TChip("الكل", f.category == null) { vm.set { it.copy(category = null) } }
                    cats.filter { it.id != "income" }.forEach { c ->
                        TChip(c.nameAr, f.category == c.id) { vm.set { it.copy(category = if (it.category == c.id) null else c.id) } }
                    }
                }
            }
            if (list.isEmpty()) item {
                EmptyState(
                    if (reviewOnly) Icons.Filled.TaskAlt else Icons.Filled.SearchOff,
                    if (reviewOnly) "لا توجد عمليات للمراجعة" else "لا توجد نتائج",
                    if (reviewOnly) "كل العمليات المسجلة واضحة." else "جرّب فترة أطول أو كلمة أخرى.",
                )
            }
            if (reviewOnly && list.isNotEmpty()) {
                // Bulk review: grouped by source account, with the main reason, so hundreds of similar
                // items can be approved or excluded in one tap.
                val accNames = accounts.associate { it.id to it.name }
                item { Muted("مجمّعة حسب المصدر. افتح أي عملية للتحقق منها قبل الاعتماد الجماعي.", Modifier.padding(vertical = 8.dp)) }
                list.groupBy { it.accountId }.entries.sortedByDescending { it.value.size }.forEach { (accId, txs) ->
                    item(key = "rg$accId") {
                        var expanded by remember { mutableStateOf(false) }
                        var confirmAsk by remember { mutableStateOf<String?>(null) }
                        TCard(Modifier.padding(bottom = 10.dp)) {
                            Text(accId?.let { accNames[it] } ?: "بدون حساب محدد", style = MaterialTheme.typography.titleMedium)
                            val reasons = txs.flatMap { it.reviewReasons.split(",") }.filter { it.isNotBlank() }
                                .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(2)
                            Muted("${txs.size} عملية • " + reasons.joinToString("، ") { reasonText(it.key) + " (${it.value})" })
                            Row {
                                TextButton(onClick = { confirmAsk = "confirm" }) { Text("اعتماد الكل") }
                                TextButton(onClick = { confirmAsk = "exclude" }) { Text("استبعاد الكل") }
                                Spacer(Modifier.weight(1f))
                                TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "إخفاء" else "عرض") }
                            }
                            if (expanded) txs.take(50).forEach { t -> TxRow(t, catMap) { nav("tx/${t.id}") } }
                        }
                        confirmAsk?.let { action ->
                            AlertDialog(
                                onDismissRequest = { confirmAsk = null },
                                title = { Text(if (action == "confirm") "اعتماد ${txs.size} عملية؟" else "استبعاد ${txs.size} عملية؟") },
                                text = { Text(if (action == "confirm") "ستدخل كل هذه العمليات في حساباتك كما قرأها التطبيق." else "ستبقى في السجل لكنها لن تُحتسب.") },
                                confirmButton = { TextButton(onClick = { if (action == "confirm") vm.confirmAll(txs) else vm.excludeAll(txs); confirmAsk = null }) { Text("تأكيد") } },
                                dismissButton = { TextButton(onClick = { confirmAsk = null }) { Text("إلغاء") } },
                            )
                        }
                    }
                }
            }
            val grouped = if (reviewOnly) emptyMap() else list.groupBy { it.occurredAt.toLdt().toLocalDate() }
            grouped.forEach { (day, txs) ->
                item(key = "h$day") {
                    // Day header with that day's spending (counted operations only).
                    val spent = txs.filter { app.tibyan.engine.accounting.EffectRules.effect(it.toLedger()) == app.tibyan.engine.accounting.Effect.EXPENSE }
                        .sumOf { it.amountMinor + it.feesMinor }
                    Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp, start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(dayLabel(day), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        if (spent > 0) Text("− " + money(spent), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                item(key = "g$day") {
                    TCard(padding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                        txs.forEachIndexed { i, t ->
                            if (i > 0) HorizontalDivider(Modifier.padding(start = 52.dp), color = MaterialTheme.colorScheme.outlineVariant)
                            TxRow(t, catMap, showDate = false) { nav("tx/${t.id}") }
                        }
                    }
                }
            }
            item { Gap(100) }
        }
    }
    if (addOpen) ManualTxDialog(vm, onDismiss = { addOpen = false })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ManualTxDialog(vm: TransactionsViewModel, onDismiss: () -> Unit) {
    val cats by vm.categories.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val ledgerVm: TxDetailHost = hiltViewModel()
    var amount by remember { mutableStateOf("") }
    var merchant by remember { mutableStateOf("") }
    var income by remember { mutableStateOf(false) }
    var category by remember { mutableStateOf("cash") }
    val cash = accounts.firstOrNull { it.kind == AccountKind.CASH }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("عملية يدوية") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Muted("مفيدة للمصروفات النقدية. تُسجل في «${cash?.name ?: "المحفظة النقدية"}».")
                Gap(8)
                OutlinedTextField(amount, { amount = it }, label = { Text("المبلغ (ر.س)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                OutlinedTextField(merchant, { merchant = it }, label = { Text("الجهة أو الوصف") }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) { Switch(income, { income = it }); Spacer(Modifier.width(8.dp)); Text("دخل وليس مصروفًا") }
                if (!income) CategoryPicker(cats, category) { category = it }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val minor = parseSar(amount) ?: return@TextButton
                ledgerVm.addManual(
                    TransactionEntity(
                        accountId = cash?.id, sourceMessageId = null, type = if (income) "CASH_DEPOSIT" else "PURCHASE_POS", status = "COMPLETED",
                        amountMinor = minor, occurredAt = LocalDateTime.now(RIYADH).toMillis(), merchant = merchant.ifBlank { null },
                        category = if (income) "income" else category, paymentMethod = "CASH",
                    )
                )
                onDismiss()
            }) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

/** Small VM so the manual-entry dialog can book through LedgerRepository. */
@dagger.hilt.android.lifecycle.HiltViewModel
class TxDetailHost @javax.inject.Inject constructor(private val ledger: app.tibyan.data.LedgerRepository) : androidx.lifecycle.ViewModel() {
    fun addManual(t: TransactionEntity) {
        viewModelScope.launch { ledger.addManual(t) }
    }
}

fun parseSar(s: String): Long? = runCatching {
    BigDecimal(app.tibyan.engine.sms.TextNormalizer.normalize(s).replace(",", "").trim()).movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact()
}.getOrNull()?.takeIf { it > 0 }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryPicker(cats: List<app.tibyan.data.db.CategoryEntity>, selected: String?, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(open, { open = it }) {
        OutlinedTextField(
            cats.firstOrNull { it.id == selected }?.nameAr ?: "بدون تصنيف", {}, readOnly = true,
            label = { Text("التصنيف") }, modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
        )
        ExposedDropdownMenu(open, { open = false }) {
            cats.forEach { c -> DropdownMenuItem({ Text(c.nameAr) }, { onSelect(c.id); open = false }) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TxDetailScreen(onBack: () -> Unit, vm: TxDetailViewModel = hiltViewModel()) {
    val t by vm.tx.collectAsStateWithLifecycle()
    val audit by vm.audit.collectAsStateWithLifecycle()
    val cats by vm.categories.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val tx = t ?: run { Scaffold(topBar = { TopBar("تفاصيل العملية", onBack) }) { Box(Modifier.padding(it)) }; return }

    var amount by remember(tx.id) { mutableStateOf(BigDecimal.valueOf(tx.amountMinor, 2).toPlainString()) }
    var merchant by remember(tx.id) { mutableStateOf(tx.merchant ?: "") }
    var category by remember(tx.id) { mutableStateOf(tx.category) }
    var type by remember(tx.id) { mutableStateOf(tx.type) }
    var status by remember(tx.id) { mutableStateOf(tx.status) }
    var accountId by remember(tx.id) { mutableStateOf(tx.accountId) }
    var excluded by remember(tx.id) { mutableStateOf(tx.excluded) }
    var note by remember(tx.id) { mutableStateOf(tx.note ?: "") }

    Scaffold(topBar = { TopBar("تفاصيل العملية", onBack) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp)) {
            TCard {
                Text(money(tx.amountMinor), style = MaterialTheme.typography.headlineMedium)
                Muted("${typeNames[tx.type] ?: tx.type} • ${statusNames[tx.status] ?: tx.status} • ${tx.occurredAt.toLdt().format(Fmt.short)}")
                if (tx.needsReview) {
                    Gap(10)
                    Pill("تحتاج إلى مراجعة: ${reasonText(tx.reviewReasons)}", NegativeColor)
                    Gap(10)
                    Button(onClick = { vm.confirm(tx) }, Modifier.fillMaxWidth()) { Text("البيانات صحيحة — اعتمدها") }
                }
                Gap(6)
                KeyValue("الحساب", accounts.firstOrNull { it.id == tx.accountId }?.name)
                KeyValue("البطاقة", tx.cardLast4?.let { "•••• $it" })
                KeyValue("المستفيد", tx.beneficiary)
                KeyValue("المُرسِل", tx.counterparty)
                KeyValue("الرسوم", tx.feesMinor.takeIf { it > 0 }?.let { money(it) })
                KeyValue("المبلغ الأصلي", tx.originalAmountMinor?.let { Fmt.ltr(BigDecimal.valueOf(it, 2).toPlainString() + " " + tx.originalCurrency) })
                KeyValue("الرقم المرجعي", tx.reference)
                KeyValue("الموقع", tx.location)
                KeyValue("درجة الثقة", Fmt.ltr("${(tx.confidence * 100).toInt()}%"))
            }

            SectionTitle("تصحيح البيانات")
            TCard {
                OutlinedTextField(amount, { amount = it }, Modifier.fillMaxWidth(), label = { Text("المبلغ بالريال") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                OutlinedTextField(merchant, { merchant = it }, Modifier.fillMaxWidth(), label = { Text("التاجر / الجهة") }, singleLine = true)
                Gap(6)
                CategoryPicker(cats, category) { category = it }
                Gap(6)
                SimplePicker("نوع العملية", typeNames, type) { type = it }
                Gap(6)
                SimplePicker("الحالة", statusNames, status) { status = it }
                Gap(6)
                SimplePicker("الحساب", accounts.associate { it.id.toString() to it.name }, accountId?.toString()) { accountId = it.toLongOrNull() }
                OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text("ملاحظة") })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(excluded, { excluded = it }); Spacer(Modifier.width(8.dp)); Text("استبعاد من الحسابات")
                }
                Muted("عند تغيير التصنيف، سيتذكر تِبيان هذا المتجر ويطبقه على عملياته القادمة.")
                Gap(8)
                Button(
                    onClick = {
                        val minor = parseSar(amount) ?: tx.amountMinor
                        vm.save(tx, tx.copy(amountMinor = minor, merchant = merchant.ifBlank { null }, category = category, type = type, status = status, accountId = accountId, excluded = excluded, note = note.ifBlank { null }))
                        onBack()
                    },
                    Modifier.fillMaxWidth(),
                ) { Text("حفظ التعديلات") }
            }

            msg?.takeIf { it.isNotBlank() }?.let {
                SectionTitle("الرسالة الأصلية")
                TCard { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
            if (audit.isNotEmpty()) {
                SectionTitle("سجل التعديلات")
                TCard {
                    audit.forEach { a ->
                        Muted("${a.at.toLdt().format(Fmt.short)} • ${if (a.actor == "user") "أنت" else "النظام"} • ${a.field}: ${a.oldValue ?: "—"} ← ${a.newValue ?: "—"}")
                    }
                }
            }
            Gap(40)
        }
    }
}

fun reasonText(codes: String): String = codes.split(",").filter { it.isNotBlank() }.joinToString("، ") {
    when (it) {
        "missing_amount" -> "لم يُعثر على مبلغ"
        "unknown_type" -> "نوع العملية غير واضح"
        "unverified_institution" -> "جهة غير معروفة مسبقًا"
        "sender_is_phone_number" -> "المرسل رقم جوال وليس جهة رسمية"
        "multiple_amounts" -> "أكثر من مبلغ في الرسالة"
        "currency_assumed_sar" -> "العملة غير مذكورة"
        "foreign_amount_without_sar" -> "مبلغ أجنبي دون قيمته بالريال"
        "no_sar_amount" -> "لا يوجد مبلغ بالريال"
        "date_from_received_time" -> "التاريخ من وقت الاستلام"
        "implausible_amount" -> "مبلغ غير منطقي"
        "merchant_notice" -> "إشعار من متجر أو جهة غير بنكية"
        "large_amount" -> "مبلغ كبير (20 ألف أو أكثر)"
        "sar_estimated_fx" -> "المبلغ بالريال تقديري بسعر صرف تقريبي"
        "paired_own_transfer" -> "نقل بين حساباتك"
        "sar_estimated_usd_peg" -> "المبلغ بالريال تقديري بسعر 3.75 للدولار"
        else -> it
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SimplePicker(label: String, options: Map<String, String>, selected: String?, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(open, { open = it }) {
        OutlinedTextField(
            options[selected] ?: "—", {}, readOnly = true, label = { Text(label) },
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
        )
        ExposedDropdownMenu(open, { open = false }) {
            options.forEach { (k, v) -> DropdownMenuItem({ Text(v) }, { onSelect(k); open = false }) }
        }
    }
}


/** A labelled, horizontally scrollable row of filter chips. */
@Composable
fun FilterRow(label: String, content: @Composable RowScope.() -> Unit) {
    Column(Modifier.padding(bottom = 8.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TChip(text: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected, onClick = onClick, label = { Text(text) },
        leadingIcon = if (selected) ({ Icon(Icons.Filled.Check, null, Modifier.size(16.dp)) }) else null,
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primary,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary,
        ),
        border = FilterChipDefaults.filterChipBorder(enabled = true, selected = selected, borderColor = MaterialTheme.colorScheme.outline, borderWidth = 1.dp),
    )
}

/** «اليوم» / «أمس» / weekday and date. */
fun dayLabel(day: java.time.LocalDate): String {
    val today = java.time.LocalDate.now(RIYADH)
    return when (day) {
        today -> "اليوم"
        today.minusDays(1) -> "أمس"
        else -> day.format(Fmt.day)
    }
}
