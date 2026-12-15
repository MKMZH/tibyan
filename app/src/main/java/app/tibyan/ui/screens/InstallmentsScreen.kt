package app.tibyan.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EventRepeat
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.tibyan.data.LedgerRepository
import app.tibyan.ui.components.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class InstallmentsViewModel @Inject constructor(private val ledger: LedgerRepository) : ViewModel() {
    val items = MutableStateFlow<List<LedgerRepository.Installment>?>(null)
    init { viewModelScope.launch { items.value = ledger.installments() } }
}

/** Every installment the main account pays (financing, Tabby, Tamara…), what is next and when. */
@Composable
fun InstallmentsScreen(onBack: () -> Unit, vm: InstallmentsViewModel = hiltViewModel(), plan: app.tibyan.ui.PlanningViewModel = hiltViewModel()) {
    val list by vm.items.collectAsStateWithLifecycle()
    val obligations by plan.obligations.collectAsStateWithLifecycle()
    val recurring by plan.recurring.collectAsStateWithLifecycle()
    var editOb by remember { mutableStateOf<app.tibyan.data.db.ObligationEntity?>(null) }
    editOb?.let { o -> ObligationDialog(o, onSave = { plan.saveObligation(it); editOb = null }, onArchive = { plan.archiveObligation(o.id); editOb = null }, onDismiss = { editOb = null }) }
    Column(Modifier.fillMaxSize()) {
        TopBar("الأقساط والالتزامات", onBack)
        val l = list
        when {
            l == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            else -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (l.isEmpty()) item { TCard { Muted("ما لقيت أقساط في آخر 4 أشهر على حسابك الأساسي.") } }
                else item {
                    TCard {
                        Muted("مجموع الأقساط الشهرية تقريبًا")
                        Text(money(l.sumOf { it.lastMinor }), style = MaterialTheme.typography.headlineSmall)
                        val due = l.filter { !it.paidThisCycle && it.nextDue != null }
                        Muted(if (due.isEmpty()) "كل أقساط هذا الشهر انسددت 👍" else "باقي ${due.size} قسط هذا الشهر بمجموع ${money(due.sumOf { it.lastMinor })}")
                    }
                }
                items(l) { i ->
                    TCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(i.name, style = MaterialTheme.typography.titleMedium)
                                Muted("آخر دفعة ${i.lastAt.format(Fmt.date)}" + if (i.paidThisCycle) " ✓ انسدد هذا الشهر" else "")
                            }
                            Text(money(i.lastMinor), style = MaterialTheme.typography.titleMedium)
                        }
                        i.nextDue?.let { Muted("القسط الجاي تقريبًا: ${it.format(Fmt.date)}") }
                        i.remainingMinor?.let { Muted(if (it == 0L) "خلص التمويل 🎉" else "المتبقي حسب رسالة البنك: ${money(it)}") }
                    }
                }
                item { Muted("التواريخ تقديرية من مواعيد الدفعات السابقة.") }

                item { SectionTitle("التزامات تضيفها بنفسك", "+ إضافة") { editOb = app.tibyan.data.db.ObligationEntity(name = "", kind = app.tibyan.data.db.ObligationKind.INSTALLMENT, installmentMinor = 0) } }
                if (obligations.isEmpty()) item { TCard { Muted("مثل إيجار أو قسط ما تجيك عنه رسالة. التطبيق يحجز مبلغه من المتبقي لين ينسدد.") } }
                else items(obligations) { o ->
                    TCard(onClick = { editOb = o }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(o.name, style = MaterialTheme.typography.titleSmall)
                                Muted(listOfNotNull(obligationNames[o.kind], o.dueDay?.let { "يوم $it" }).joinToString(" • "))
                            }
                            Text(money(o.installmentMinor), style = MaterialTheme.typography.titleSmall)
                        }
                    }
                }

                item { SectionTitle("الاشتراكات المكتشفة") }
                if (recurring.isEmpty()) item { TCard { Muted("تطلع هنا إذا تكررت الدفعة لنفس الجهة مرتين.") } }
                else item {
                    TCard {
                        KeyValue("تكلفتها بالسنة تقريبًا", money(recurring.sumOf { it.annualCostMinor }))
                        recurring.forEach { r ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(r.label, style = MaterialTheme.typography.titleSmall)
                                    Muted("كل ${r.intervalDays} يوم • التجديد ${r.nextExpected.format(Fmt.date)}")
                                }
                                Text(money(r.lastMinor), style = MaterialTheme.typography.titleSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}
