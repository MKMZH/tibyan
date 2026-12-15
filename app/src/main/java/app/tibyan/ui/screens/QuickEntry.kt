package app.tibyan.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.tibyan.data.LedgerRepository
import app.tibyan.data.db.AccountEntity
import app.tibyan.data.db.AccountKind
import app.tibyan.data.db.TibyanDatabase
import app.tibyan.data.db.TransactionEntity
import app.tibyan.ui.components.*
import app.tibyan.data.RIYADH
import app.tibyan.data.toMillis
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import javax.inject.Inject

/** Set when the widget's quick-add button opens the app; Home shows the dialog and clears it. */
object QuickLaunch { val pending = kotlinx.coroutines.flow.MutableStateFlow<QuickKind?>(null) }

/** The kinds of money movement the user can add by hand in two taps. */
enum class QuickKind(val label: String, val icon: ImageVector, val hint: String) {
    EXPENSE("مصروف", Icons.Filled.ShoppingBag, "دفعت من حسابك ولم تصل رسالة (يُخصم من المتبقي)."),
    CASH("كاش", Icons.Filled.Payments, "صرفت من الكاش اللي معك (لا يُخصم مرة ثانية من المتبقي لأن السحب انحسب)."),
    WITHDRAW("سحب", Icons.Filled.LocalAtm, "سحبت كاش من الصراف ولم تصل رسالة (يُخصم من المتبقي)."),
    INCOME("دخل", Icons.Filled.SouthWest, "دخل حسابك مبلغ ولم تصل رسالة (يُضاف للمتبقي)."),
    TRANSFER("حوالة", Icons.Filled.SwapHoriz, "حوّلت لشخص من حسابك (يُخصم من المتبقي)."),
}

@HiltViewModel
class QuickEntryViewModel @Inject constructor(private val db: TibyanDatabase, private val ledger: LedgerRepository) : ViewModel() {
    val categories = db.categories().observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun save(kind: QuickKind, minor: Long, what: String, category: String?, daysAgo: Int, done: () -> Unit) = viewModelScope.launch {
        val account = if (kind == QuickKind.CASH) cashAccount() else mainAccount()
        val (type, cat) = when (kind) {
            QuickKind.EXPENSE -> "PURCHASE_POS" to (category ?: "shopping")
            QuickKind.CASH -> "PURCHASE_POS" to (category ?: "cash")
            QuickKind.WITHDRAW -> "CASH_WITHDRAWAL" to "cash"
            QuickKind.INCOME -> "DEPOSIT" to "income"
            QuickKind.TRANSFER -> "TRANSFER_OUT" to "transfers"
        }
        val at = LocalDateTime.now(RIYADH).minusDays(daysAgo.toLong())
        ledger.addManual(
            TransactionEntity(
                accountId = account?.id, sourceMessageId = null, type = type, status = "COMPLETED", amountMinor = minor,
                occurredAt = at.toMillis(), merchant = what.ifBlank { null }?.takeIf { kind != QuickKind.TRANSFER },
                beneficiary = what.ifBlank { null }?.takeIf { kind == QuickKind.TRANSFER },
                category = cat, paymentMethod = if (kind == QuickKind.CASH) "CASH" else null,
            )
        )
        done()
    }

    /** The main account (the main card's bank), so a manual row counts in "remaining until salary". */
    private suspend fun mainAccount(): AccountEntity? {
        val sc = ledger.scope()
        val all = db.accounts().all().filter { it.mergedIntoId == null }
        return all.firstOrNull { it.id in sc.accountIds && it.kind == AccountKind.BANK }
            ?: all.firstOrNull { it.kind == AccountKind.BANK } ?: cashAccount()
    }

    private suspend fun cashAccount(): AccountEntity? = db.accounts().all().firstOrNull { it.kind == AccountKind.CASH }
}

/** Row of one-tap buttons on Home. */
@Composable
fun QuickEntryRow(onPick: (QuickKind) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        QuickKind.entries.forEach { k ->
            FilledTonalButton(onClick = { onPick(k) }, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
                Icon(k.icon, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("+ ${k.label}")
            }
        }
    }
}

@Composable
fun QuickEntryDialog(kind: QuickKind, onDismiss: () -> Unit, vm: QuickEntryViewModel = hiltViewModel()) {
    val cats by vm.categories.collectAsStateWithLifecycle()
    var amount by remember { mutableStateOf("") }
    var what by remember { mutableStateOf("") }
    var category by remember { mutableStateOf<String?>(null) }
    var daysAgo by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(kind.icon, null) },
        title = { Text("إضافة ${kind.label}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Muted(kind.hint)
                Gap(8)
                OutlinedTextField(
                    amount, { amount = it; error = false }, label = { Text("المبلغ (ر.س)") }, isError = error,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth(),
                    supportingText = if (error) ({ Text("اكتب مبلغ صحيح") }) else null,
                )
                if (kind != QuickKind.WITHDRAW) OutlinedTextField(
                    what, { what = it },
                    label = { Text(if (kind == QuickKind.TRANSFER) "لمن؟" else if (kind == QuickKind.INCOME) "من وين؟" else "وين صرفت؟") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                if (kind == QuickKind.EXPENSE || kind == QuickKind.CASH) { Gap(6); CategoryPicker(cats.filter { it.id !in setOf("income", "transfers") }, category) { category = it } }
                Gap(6)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("متى؟")
                    TChip("اليوم", daysAgo == 0) { daysAgo = 0 }
                    TChip("أمس", daysAgo == 1) { daysAgo = 1 }
                    TChip("قبل يومين", daysAgo == 2) { daysAgo = 2 }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val minor = parseSar(amount)
                if (minor == null) { error = true; return@TextButton }
                vm.save(kind, minor, what.trim(), category, daysAgo, onDismiss)
            }) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}
