package app.tibyan.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tibyan.data.RIYADH
import app.tibyan.ui.CardPeriod
import app.tibyan.ui.CardsViewModel
import app.tibyan.ui.components.*
import app.tibyan.data.toLedger
import app.tibyan.data.toLdt
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Spending of one card (or all cards) for a chosen period. */
@Composable
fun CardsScreen(nav: (String) -> Unit, onBack: (() -> Unit)?, vm: CardsViewModel = hiltViewModel()) {
    val cards by vm.cards.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val period by vm.period.collectAsStateWithLifecycle()
    val view by vm.view.collectAsStateWithLifecycle()
    val cats by vm.categories.collectAsStateWithLifecycle()
    var catFilter by remember { mutableStateOf<String?>(null) }
    val primary by vm.primary.collectAsStateWithLifecycle()
    val trend by vm.trend.collectAsStateWithLifecycle()
    val budget by vm.budget.collectAsStateWithLifecycle()

    fun cardLabel(last4: String): String =
        listOfNotNull(cards.firstOrNull { it.last4 == last4 }?.institutionName, "•••• $last4").joinToString(" ")

    Scaffold(topBar = { TopBar("المصروفات", onBack) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(horizontal = 16.dp)) {
            item {
                val p = primary
                if (p != null) {
                    Muted("بطاقتك الأساسية: ${cardLabel(p)} — تغييرها من الإعدادات", Modifier.padding(top = 4.dp, bottom = 6.dp))
                } else FilterRow("البطاقة") {
                    TChip("كل البطاقات", selected == null) { vm.selected.value = null; catFilter = null }
                    cards.forEach { c -> TChip(cardLabel(c.last4), selected == c.last4) { vm.selected.value = c.last4; catFilter = null } }
                }
                FilterRow("الفترة") {
                    CardPeriod.entries.forEach { p -> TChip(p.label, period == p) { vm.period.value = p; catFilter = null } }
                }
            }

            val v = view
            if (cards.isEmpty()) item {
                TCard { EmptyState(Icons.Filled.CreditCard, "لا توجد بطاقات بعد", "تظهر البطاقات تلقائيًا من رسائل البنك التي فيها رقم البطاقة.") }
            } else if (v != null) {
                val s = v.summary
                val reviewCount = v.txs.count { it.needsReview && !it.excluded }
                item {
                    TCard {
                        Muted(
                            ((primary ?: selected)?.let { c -> cardLabel(c) } ?: "كل البطاقات") +
                                " • ${v.from.format(Fmt.date)} – ${v.toExclusive.minusDays(1).format(Fmt.date)}"
                        )
                        Gap(4)
                        Text(money(s.netExpenseMinor), style = MaterialTheme.typography.headlineMedium)
                        Muted("صافي المصروفات بعد الاستردادات")
                        Gap(10)
                        val today = LocalDate.now(RIYADH)
                        val elapsed = ChronoUnit.DAYS.between(v.from, minOf(today.plusDays(1), v.toExclusive)).coerceAtLeast(1)
                        KeyValue("عدد العمليات المحتسبة", s.count.toString())
                        KeyValue("الاستردادات والإلغاءات", s.creditsMinor.takeIf { it > 0 }?.let { money(it) })
                        KeyValue("متوسط الصرف اليومي", money(s.netExpenseMinor / elapsed))
                        if (reviewCount > 0) {
                            Gap(6)
                            Pill("$reviewCount عملية على هذه البطاقة تحتاج مراجعة ولم تُحتسب", NegativeColor)
                        }
                    }
                }

                // Charts: spending per day in this period, share per category, and the last salary cycles.
                val today = LocalDate.now(RIYADH)
                val days = generateSequence(v.from) { it.plusDays(1) }.takeWhile { it.isBefore(minOf(v.toExclusive, today.plusDays(1))) }.toList()
                if (days.size in 2..62) item {
                    val perDay = v.txs.filter { !it.excluded && !it.needsReview && it.status == "COMPLETED" &&
                        app.tibyan.engine.accounting.EffectRules.effect(it.toLedger()).let { e -> e == app.tibyan.engine.accounting.Effect.EXPENSE } }
                        .groupBy { it.occurredAt.toLdt().toLocalDate() }.mapValues { (_, l) -> l.sumOf { it.amountMinor + it.feesMinor } }
                    SectionTitle("صرفك يوم بيوم")
                    TCard {
                        BarChart(
                            days.takeLast(31).map { d -> Bar(if (d.dayOfMonth % 5 == 0 || d == today) "${d.dayOfMonth}" else "", perDay[d] ?: 0, d == today) },
                            guideMinor = budget?.dailyBudgetMinor?.takeIf { it > 0 && period == CardPeriod.CYCLE },
                            guideLabel = budget?.dailyBudgetMinor?.takeIf { it > 0 && period == CardPeriod.CYCLE }?.let { "ميزانيتك اليومية ${money(it)}" },
                            highlightPrefix = "اليوم: ",
                        )
                        Muted("العمود الغامق = اليوم. الأيام اللي تتعدى الخط صرفت فيها أكثر من ميزانيتك.")
                    }
                }

                val slicesSrc = s.byCategory.filterValues { it > 0 }.entries.sortedByDescending { it.value }
                if (slicesSrc.size >= 2) item {
                    val top = slicesSrc.take(5)
                    val rest = slicesSrc.drop(5).sumOf { it.value }
                    val slices = top.map { (id, amt) -> Slice(cats[id]?.nameAr ?: id, amt, androidx.compose.ui.graphics.Color(cats[id]?.color ?: 0xFF9E9E9E)) } +
                        (if (rest > 0) listOf(Slice("الباقي", rest, androidx.compose.ui.graphics.Color(0xFFBDBDBD))) else emptyList())
                    SectionTitle("وين راحت فلوسك")
                    TCard { DonutChart(slices, s.netExpenseMinor) }
                }

                if (trend.size >= 2 && period == CardPeriod.CYCLE) item {
                    SectionTitle("آخر الرواتب")
                    TCard {
                        BarChart(trend.mapIndexed { i, (d, v2) -> Bar(Fmt.monthShort(d), v2, i == trend.lastIndex) }, highlightPrefix = "هذا الشهر حتى الآن: ")
                        val prev = trend[trend.size - 2].second
                        val avg = trend.dropLast(1).map { it.second }.average().toLong()
                        Muted("متوسط الشهور اللي قبل ${money(avg)} • الشهر اللي قبل ${money(prev)}")
                    }
                }

                val byCat = s.byCategory.filterValues { it > 0 }.entries.sortedByDescending { it.value }.take(6)
                if (byCat.isNotEmpty()) item {
                    SectionTitle("حسب التصنيف")
                    Muted("اضغط على تصنيف لعرض عملياته", Modifier.padding(start = 4.dp, bottom = 6.dp))
                    TCard {
                        val max = byCat.first().value.coerceAtLeast(1)
                        byCat.forEach { (id, amount) ->
                            val c = cats[id]
                            val color = c?.let { Color(it.color) } ?: MaterialTheme.colorScheme.primary
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { catFilter = if (catFilter == id) null else id }
                                .background(if (catFilter == id) color.copy(alpha = 0.12f) else Color.Transparent).padding(vertical = 6.dp, horizontal = 4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(c?.nameAr ?: id, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                                    Text(money(amount), style = MaterialTheme.typography.titleSmall)
                                }
                                Gap(4)
                                Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                                    Box(Modifier.fillMaxWidth(amount.toFloat() / max).fillMaxHeight().clip(RoundedCornerShape(4.dp)).background(color))
                                }
                            }
                        }
                    }
                }

                // Shops only: transfers to people, installments and BNPL repayments are not shops.
                val notShops = setOf("transfers", "installments", "cash", "bank_fees", "obligations")
                val notShopTypes = setOf("TRANSFER_OUT", "TRANSFER_IN", "INSTALLMENT", "CASH_WITHDRAWAL", "INTERNAL_TRANSFER", "CREDIT_CARD_PAYMENT", "FEE")
                val topMerchants = v.txs.filter {
                    !it.excluded && !it.needsReview && it.merchant != null && it.category !in notShops && it.type !in notShopTypes &&
                        it.type != "REFUND" && it.type != "REVERSAL" && !Regex("(?i)tabby|tamara|تابي|تمارا").containsMatchIn(it.merchant)
                }.groupBy { app.tibyan.data.Categories.merchantKey(it.merchant!!) }
                    .map { (_, l) -> l.first().merchant!! to l.sumOf { it.amountMinor + it.feesMinor } }
                    .sortedByDescending { it.second }.take(5)
                if (topMerchants.isNotEmpty()) item {
                    SectionTitle("أكثر المتاجر صرفًا")
                    TCard(padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                        topMerchants.forEach { (m, amount) ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(m, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                Spacer(Modifier.width(12.dp))
                                Text(money(amount), style = MaterialTheme.typography.titleSmall)
                            }
                        }
                    }
                }

                val shown = v.txs.filter { catFilter == null || it.category == catFilter }
                item {
                    SectionTitle("العمليات (${shown.size})" + (catFilter?.let { " • ${cats[it]?.nameAr ?: it}" } ?: ""), if (catFilter != null) "عرض الكل" else null) { catFilter = null }
                }
                item {
                    TCard(padding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                        if (shown.isEmpty()) Muted("لا توجد عمليات.", Modifier.padding(12.dp))
                        shown.take(150).forEach { t -> TxRow(t, cats) { nav("tx/${t.id}") } }
                        if (shown.size > 150) Muted("يُعرض أحدث 150 عملية. استخدم «العمليات» للبحث في الباقي.", Modifier.padding(12.dp))
                    }
                }
            }
            item { Gap(40) }
        }
    }
}
