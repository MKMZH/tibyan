package app.tibyan.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.tibyan.data.LedgerRepository
import app.tibyan.data.db.TibyanDatabase
import app.tibyan.data.db.TransactionEntity
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class QuickEditViewModel @Inject constructor(db: TibyanDatabase, private val ledger: LedgerRepository) : ViewModel() {
    val categories = db.categories().observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Same as editing on the details screen: the shop is remembered for its next purchases. */
    fun setCategory(t: TransactionEntity, category: String) = viewModelScope.launch { ledger.edit(t, t.copy(category = category)) }
    fun toggleExcluded(t: TransactionEntity) = viewModelScope.launch { ledger.edit(t, t.copy(excluded = !t.excluded), learn = false) }
}

/** Long-press menu on a transaction: change its category in one tap, or leave it out of the figures. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickEditDialog(t: TransactionEntity, onDismiss: () -> Unit, onOpen: () -> Unit, vm: QuickEditViewModel = hiltViewModel()) {
    val cats by vm.categories.collectAsStateWithLifecycle()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t.merchant ?: t.beneficiary ?: t.counterparty ?: "تعديل سريع") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Muted("اختر التصنيف (يُطبق على عمليات هذا المتجر القادمة)")
                Gap(8)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    cats.forEach { c ->
                        FilterChip(selected = c.id == t.category, onClick = { vm.setCategory(t, c.id); onDismiss() }, label = { Text(c.nameAr) })
                    }
                }
                Gap(10)
                OutlinedButton(onClick = { vm.toggleExcluded(t); onDismiss() }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (t.excluded) "إرجاعها للحسابات" else "استبعادها من الحسابات")
                }
            }
        },
        confirmButton = { TextButton(onClick = { onDismiss(); onOpen() }) { Text("كل التفاصيل") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } },
    )
}
