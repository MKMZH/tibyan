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
fun InstallmentsScreen(onBack: () -> Unit, vm: InstallmentsViewModel = hiltViewModel()) {
    val list by vm.items.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        TopBar("الأقساط", onBack)
        val l = list
        when {
            l == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            l.isEmpty() -> EmptyState(Icons.Filled.EventRepeat, "ما فيه أقساط", "ما لقيت أقساط في آخر 4 أشهر على حسابك الأساسي.")
            else -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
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
            }
        }
    }
}
