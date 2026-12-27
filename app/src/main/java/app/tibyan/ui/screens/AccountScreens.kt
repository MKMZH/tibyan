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
import app.tibyan.data.db.AccountEntity
import app.tibyan.data.db.AccountKind
import app.tibyan.data.toLdt
import app.tibyan.ui.AccountsViewModel
import app.tibyan.ui.components.*
import app.tibyan.ui.theme.Gold
import java.math.BigDecimal

val kindNames = mapOf(
    AccountKind.BANK to "حساب بنكي", AccountKind.CREDIT_CARD to "بطاقة ائتمانية", AccountKind.WALLET to "محفظة رقمية",
    AccountKind.CASH to "نقد", AccountKind.BNPL to "دفع آجل", AccountKind.DEBT to "دين", AccountKind.ASSET to "أصل",
)

fun kindIcon(k: AccountKind) = when (k) {
    AccountKind.BANK -> Icons.Filled.AccountBalance
    AccountKind.CREDIT_CARD -> Icons.Filled.CreditCard
    AccountKind.WALLET -> Icons.Filled.Wallet
    AccountKind.CASH -> Icons.Filled.Payments
    AccountKind.BNPL -> Icons.Filled.Schedule
    AccountKind.DEBT -> Icons.Filled.MoneyOff
    AccountKind.ASSET -> Icons.Filled.AccountBalanceWallet
}

@Composable
fun AccountsScreen(nav: (String) -> Unit, onBack: (() -> Unit)? = null, vm: AccountsViewModel = hiltViewModel()) {
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val usage by vm.usage.collectAsStateWithLifecycle()
    Scaffold(topBar = {
        TopBar("حساباتي", onBack)
    }, containerColor = MaterialTheme.colorScheme.background) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp)) {
            val visible = accounts.filter { !it.hidden }
            item {
                Muted("لكل بنك أو محفظة حساب جارٍ واحد يُنظَّم تلقائيًا، والبطاقات الائتمانية منفصلة لأنها دَين. مصروفات بطاقتك في تبويب «المصروفات».")
            }
            if (visible.size <= 1) item {
                TCard { EmptyState(Icons.Filled.AccountBalance, "لم تُكتشف حسابات بعد", "يكتشف تِبيان البنوك والبطاقات تلقائيًا من الرسائل بعد الاستيراد.") }
            }
            // One card per bank; cash wallet last.
            visible.groupBy { it.institutionId }.entries
                .sortedWith(compareBy({ it.key == "cash" }, { -it.value.sumOf { a -> usage[a.id]?.n ?: 0 } }))
                .forEach { (instId, list) ->
                    item(key = "bank_$instId") {
                        var showRare by remember { mutableStateOf(false) }
                        var askMerge by remember { mutableStateOf(false) }
                        fun main(a: AccountEntity) = a.confirmed || a.kind == AccountKind.CASH || a.reportedBalanceMinor != null || (usage[a.id]?.n ?: 0) >= 3
                        val (mainList, rare) = list.partition(::main)
                        Gap(12)
                        TCard(padding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(list.first().institutionName, style = MaterialTheme.typography.titleMedium)
                                    Muted("${list.size} رقم مكتشف • ${list.sumOf { usage[it.id]?.n ?: 0 }} عملية")
                                }

                            }
                            mainList.forEach { a -> AccountRow(a, usage[a.id]?.n ?: 0) { nav("account/${a.id}") } }
                            if (rare.isNotEmpty()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(onClick = { showRare = !showRare }) { Text(if (showRare) "إخفاء الأرقام النادرة" else "أرقام نادرة (${rare.size})") }
                                    Spacer(Modifier.weight(1f))
                                    TextButton(onClick = { vm.hideAll(rare) }) { Text("إخفاؤها كلها") }
                                }
                                if (showRare) rare.forEach { a -> AccountRow(a, usage[a.id]?.n ?: 0) { nav("account/${a.id}") } }
                            }
                        }
                        if (askMerge) AlertDialog(
                            onDismissRequest = { askMerge = false },
                            title = { Text("دمج الحسابات الجارية في حساب واحد؟") },
                            text = { Text("تُدمج الحسابات الجارية لـ${list.first().institutionName} في حساب واحد (البطاقات الائتمانية تبقى منفصلة)، وتبقى أرقام البطاقات محفوظة للتعرف على الرسائل القادمة ولشاشة مصروفات البطاقات. إذا كان لديك فعلًا حسابان منفصلان في هذا البنك فلا تدمج، وأكّد كل واحد على حدة.") },
                            confirmButton = { TextButton(onClick = { vm.mergeBank(list); askMerge = false }) { Text("دمج") } },
                            dismissButton = { TextButton(onClick = { askMerge = false }) { Text("إلغاء") } },
                        )
                    }
                }
            item {
                Gap()
                Muted("الأرصدة تُؤخذ من آخر رسالة بنكية ذكرت الرصيد، أو مما تؤكده أنت. الحد الائتماني المتاح لا يُحتسب كمال سائل.")
                Gap(90)
            }
        }
    }
}

@Composable
private fun AccountRow(a: AccountEntity, txCount: Int = 0, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp).let { it }, verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onClick, contentPadding = PaddingValues(0.dp), modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                IconBubble(kindIcon(a.kind), if (a.confirmed) MaterialTheme.colorScheme.primary else Gold)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(a.name, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                    Muted(
                        listOfNotNull(
                            kindNames[a.kind],
                            "$txCount عملية",

                            a.reportedBalanceAt?.let { "آخر تحديث ${it.toLdt().format(Fmt.short)}" },
                        ).joinToString(" • ")
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(a.reportedBalanceMinor?.let { money(it) } ?: "—", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                    if (a.balanceType == "CREDIT_AVAILABLE") Muted("حد متاح")
                }
            }
        }
    }
}

@Composable
fun AccountDetailScreen(id: Long, nav: (String) -> Unit, onBack: () -> Unit, vm: AccountsViewModel = hiltViewModel()) {
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val cats by vm.categories.collectAsStateWithLifecycle()
    val a = accounts.firstOrNull { it.id == id }
    val txs by remember(id) { vm.txFor(id) }.collectAsStateWithLifecycle(emptyList())
    if (a == null) { Scaffold(topBar = { TopBar("الحساب", onBack) }) { Box(Modifier.padding(it)) }; return }

    var name by remember(a.id) { mutableStateOf(a.name) }
    var balance by remember(a.id) { mutableStateOf(a.reportedBalanceMinor?.let { BigDecimal.valueOf(it, 2).toPlainString() } ?: "") }
    var kind by remember(a.id) { mutableStateOf(a.kind) }
    var mergeOpen by remember { mutableStateOf(false) }

    Scaffold(topBar = { TopBar(a.name, onBack) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp)) {
            TCard {
                Muted(a.institutionName + if (!a.institutionKnown) " (جهة مكتشفة تلقائيًا)" else "")
                Text(a.reportedBalanceMinor?.let { money(it) } ?: "الرصيد غير معروف", style = MaterialTheme.typography.headlineMedium)
                if (a.reportedBalanceAt != null) Muted("هذا الرصيد عند ${a.reportedBalanceAt.toLdt().format(Fmt.short)}، ويُحدَّث في الرئيسية تلقائيًا بكل عملية بعده.")
                Muted(
                    when (a.balanceType) {
                        "AVAILABLE" -> "رصيد متاح من رسالة البنك"
                        "LEDGER" -> "رصيد من رسالة البنك"
                        "CREDIT_AVAILABLE" -> "حد ائتماني متاح — لا يُحتسب كمال سائل"
                        "MANUAL" -> "رصيد أكدته يدويًا"
                        else -> "لم يُذكر رصيد في الرسائل بعد"
                    }
                )
                val income = txs.filter { !it.excluded && it.type in listOf("SALARY", "DEPOSIT", "TRANSFER_IN", "CASH_DEPOSIT") }.sumOf { it.amountMinor }
                val spend = txs.filter { !it.excluded && !it.needsReview && it.status == "COMPLETED" && it.type.startsWith("PURCHASE") }.sumOf { it.amountMinor + it.feesMinor }
                Gap(8)
                KeyValue("مجموع الدخل (آخر 200 عملية)", money(income))
                KeyValue("مجموع المشتريات (آخر 200 عملية)", money(spend))
                KeyValue("البطاقة", a.cardLast4?.let { "•••• $it" })
                KeyValue("الحساب", a.accountSuffix?.let { "•••• $it" })
            }
            SectionTitle("تعديل الحساب")
            TCard {
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("الاسم") }, singleLine = true)
                OutlinedTextField(balance, { balance = it }, Modifier.fillMaxWidth(), label = { Text("تأكيد الرصيد الحالي (ر.س)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                Gap(6)
                SimplePicker("النوع", kindNames.mapKeys { it.key.name }, kind.name) { kind = AccountKind.valueOf(it) }
                Gap(10)
                Button(onClick = {
                    val newBal = parseSar(balance) ?: if (balance.trim() == "0") 0 else null
                    val balChanged = newBal != null && newBal != a.reportedBalanceMinor
                    vm.update(
                        a.copy(
                            name = name.ifBlank { a.name }, kind = kind, confirmed = true,
                            reportedBalanceMinor = newBal ?: a.reportedBalanceMinor,
                            reportedBalanceAt = if (balChanged) System.currentTimeMillis() else a.reportedBalanceAt,
                            balanceType = if (balChanged) "MANUAL" else a.balanceType,
                        )
                    )
                }, Modifier.fillMaxWidth()) { Text(if (a.confirmed) "حفظ" else "تأكيد الحساب") }
                Row {
                    TextButton(onClick = { mergeOpen = true }) { Text("دمج مع حساب آخر") }
                    TextButton(onClick = { vm.update(a.copy(hidden = true)); onBack() }) { Text("إخفاء") }
                }
                Muted("الدمج مفيد عندما تتبع عدة بطاقات حسابًا واحدًا. تنتقل العمليات ويبقى ربط البطاقة.")
            }
            SectionTitle("آخر العمليات")
            TCard(padding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                if (txs.isEmpty()) Muted("لا توجد عمليات.")
                txs.take(30).forEach { t -> TxRow(t, cats) { nav("tx/${t.id}") } }
            }
            Gap(40)
        }
    }
    if (mergeOpen) AlertDialog(
        onDismissRequest = { mergeOpen = false },
        title = { Text("دمج «${a.name}» في:") },
        text = {
            Column {
                accounts.filter { it.id != a.id }.forEach { other ->
                    TextButton(onClick = { vm.merge(a, other); mergeOpen = false; onBack() }) { Text(other.name) }
                }
            }
        },
        confirmButton = {}, dismissButton = { TextButton(onClick = { mergeOpen = false }) { Text("إلغاء") } },
    )
}
