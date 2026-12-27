package app.tibyan.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.tibyan.data.db.CategoryEntity
import app.tibyan.data.db.TransactionEntity
import app.tibyan.data.toLdt
import app.tibyan.engine.accounting.Effect
import app.tibyan.engine.accounting.EffectRules
import app.tibyan.data.toLedger
import app.tibyan.ui.theme.LocalHideAmounts
import app.tibyan.ui.theme.Negative
import app.tibyan.ui.theme.Positive
import java.math.BigDecimal
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.format.DateTimeFormatter
import java.util.Locale

object Fmt {
    private val df = DecimalFormat("#,##0.00", DecimalFormatSymbols(Locale.US))
    private val df0 = DecimalFormat("#,##0", DecimalFormatSymbols(Locale.US))
    /** LTR isolate so digits and separators keep their order inside Arabic text. */
    const val LRI = '\u2066'
    const val PDI = '\u2069'
    fun ltr(s: String) = "$LRI$s$PDI"
    fun sar(minor: Long, hide: Boolean, decimals: Boolean = true): String {
        if (hide) return "•••• ر.س"
        val v = BigDecimal.valueOf(minor, 2)
        return ltr((if (decimals) df else df0).format(v)) + " ر.س"
    }
    val day: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale("ar"))
    val short: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM • HH:mm", Locale("ar"))
    val date: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale("ar"))
    val time: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
    private val month: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM", Locale("ar"))
    /** Short month name for chart labels (the month the salary cycle started). */
    fun monthShort(d: java.time.LocalDate): String = d.format(month)
}

@Composable
fun money(minor: Long, decimals: Boolean = true) = Fmt.sar(minor, LocalHideAmounts.current, decimals)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopBar(title: String, onBack: (() -> Unit)? = null, actions: @Composable () -> Unit = {}) {
    CenterAlignedTopAppBar(
        title = { Text(title, style = MaterialTheme.typography.titleMedium) },
        navigationIcon = {
            if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع") }
        },
        actions = { actions() },
        colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = MaterialTheme.colorScheme.background),
    )
}

@Composable
fun TCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, padding: PaddingValues = PaddingValues(18.dp), content: @Composable ColumnScope.() -> Unit) {
    // Flat card with a hairline border (light) / slightly raised surface (dark): calm, no heavy shadows.
    val shape = RoundedCornerShape(app.tibyan.ui.theme.AppRadius.l.dp)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        color = MaterialTheme.colorScheme.surface,
        shape = shape,
        border = androidx.compose.foundation.BorderStroke(1.dp, app.tibyan.ui.theme.LocalMoney.current.border),
    ) {
        Column(Modifier.padding(padding), content = content)
    }
}

@Composable
fun SectionTitle(text: String, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 10.dp, start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        if (action != null && onAction != null) {
            // 48dp touch target.
            Text(action, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onAction).padding(horizontal = 10.dp, vertical = 12.dp))
        }
    }
}

@Composable
fun Muted(text: String, modifier: Modifier = Modifier) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)

@Composable
fun IconBubble(icon: ImageVector, tint: Color, size: Int = 40) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(tint.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size((size * 0.5).dp))
    }
}

fun categoryIcon(name: String?): ImageVector = when (name) {
    "restaurant" -> Icons.Filled.Restaurant
    "coffee" -> Icons.Filled.LocalCafe
    "cart" -> Icons.Filled.ShoppingCart
    "bag" -> Icons.Filled.ShoppingBag
    "checkroom" -> Icons.Filled.Checkroom
    "health" -> Icons.Filled.LocalHospital
    "school" -> Icons.Filled.School
    "home" -> Icons.Filled.Home
    "bolt" -> Icons.Filled.Bolt
    "water" -> Icons.Filled.WaterDrop
    "wifi" -> Icons.Filled.Wifi
    "phone" -> Icons.Filled.PhoneAndroid
    "fuel" -> Icons.Filled.LocalGasStation
    "car" -> Icons.Filled.DirectionsCar
    "shield" -> Icons.Filled.Shield
    "taxi" -> Icons.Filled.LocalTaxi
    "flight" -> Icons.Filled.Flight
    "celebration" -> Icons.Filled.Celebration
    "games" -> Icons.Filled.SportsEsports
    "subscriptions" -> Icons.Filled.Subscriptions
    "gift" -> Icons.Filled.CardGiftcard
    "volunteer" -> Icons.Filled.VolunteerActivism
    "receipt" -> Icons.Filled.Receipt
    "account_balance" -> Icons.Filled.AccountBalance
    "fee" -> Icons.Filled.Percent
    "calendar" -> Icons.Filled.CalendarMonth
    "swap" -> Icons.Filled.SwapHoriz
    "cash" -> Icons.Filled.Payments
    "income" -> Icons.Filled.SouthWest
    "spa" -> Icons.Filled.Spa
    "house" -> Icons.Filled.House
    "credit_card" -> Icons.Filled.CreditCard
    else -> Icons.Filled.MoreHoriz
}

val typeNames = mapOf(
    "PURCHASE_POS" to "شراء نقاط بيع", "PURCHASE_ONLINE" to "شراء إلكتروني", "PURCHASE_INTERNATIONAL" to "شراء دولي",
    "SALARY" to "راتب", "DEPOSIT" to "إيداع", "TRANSFER_IN" to "حوالة واردة", "TRANSFER_OUT" to "حوالة صادرة",
    "INTERNAL_TRANSFER" to "تحويل بين حساباتي", "CASH_WITHDRAWAL" to "سحب نقدي", "CASH_DEPOSIT" to "إيداع نقدي",
    "BILL_PAYMENT" to "سداد فاتورة", "INSTALLMENT" to "قسط", "SUBSCRIPTION" to "اشتراك", "FEE" to "رسوم بنكية",
    "REFUND" to "استرداد", "REVERSAL" to "إلغاء عملية", "CREDIT_CARD_PAYMENT" to "سداد بطاقة ائتمانية",
    "BALANCE_ONLY" to "رسالة رصيد", "UNKNOWN" to "غير محدد",
)
val statusNames = mapOf("COMPLETED" to "مكتملة", "PENDING" to "معلقة", "DECLINED" to "مرفوضة", "REVERSED" to "ملغاة")

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun TxRow(t: TransactionEntity, categories: Map<String, CategoryEntity>, showDate: Boolean = true, onClick: () -> Unit) {
    var quickEdit by remember { mutableStateOf(false) }
    if (quickEdit) QuickEditDialog(t, onDismiss = { quickEdit = false }, onOpen = onClick)
    val cat = t.category?.let { categories[it] }
    val effect = EffectRules.effect(t.toLedger().copy(excluded = t.excluded))
    val ownIn = t.type == "INTERNAL_TRANSFER" && t.reviewReasons.contains("own_in")
    val ownOut = t.type == "INTERNAL_TRANSFER" && (t.reviewReasons.contains("own_out") || (t.cardLast4 != null && t.merchant != null))
    val sign = when {
        ownIn -> "+"; ownOut -> "−"
        // Card repayment and ATM withdrawal: money leaves the account even though it is not a new purchase.
        t.type == "CREDIT_CARD_PAYMENT" || t.type == "CASH_WITHDRAWAL" -> if (effect == Effect.NONE) "" else "−"
        else -> when (effect) { Effect.INCOME, Effect.EXPENSE_CREDIT -> "+"; Effect.EXPENSE -> "−"; else -> "" }
    }
    val color = when (effect) {
        Effect.INCOME, Effect.EXPENSE_CREDIT -> app.tibyan.ui.theme.LocalMoney.current.income
        Effect.NONE -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.onSurface
    }
    Row(
        Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = { quickEdit = true }).padding(horizontal = 4.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBubble(categoryIcon(cat?.icon), cat?.let { Color(it.color) } ?: MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            val who = t.merchant ?: t.beneficiary ?: t.counterparty
            Text(
                when {
                    t.type == "INTERNAL_TRANSFER" && t.cardLast4 != null && t.merchant != null -> "شحن محفظة ${t.merchant}"
                    ownIn -> "تحويل وارد من حسابك"
                    ownOut -> "تحويل إلى حسابك"
                    who == null -> typeNames[t.type] ?: t.type
                    t.type == "TRANSFER_OUT" -> "حوالة إلى $who"
                    t.type == "TRANSFER_IN" -> "حوالة من $who"
                    else -> who
                },
                style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            val sub = buildList {
                cat?.let { add(it.nameAr) }
                add(t.occurredAt.toLdt().format(if (showDate) Fmt.short else Fmt.time))
                if (t.status != "COMPLETED") add(statusNames[t.status] ?: t.status)
                if (t.needsReview) add("تحتاج مراجعة")
                if (t.excluded) add("مستبعدة")
            }.joinToString(" • ")
            Muted(sub)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                (if (sign.isNotEmpty()) "$sign " else "") + money(t.amountMinor),
                style = MaterialTheme.typography.titleSmall, color = color, fontWeight = FontWeight.SemiBold,
            )
            if (t.originalCurrency != null && t.originalAmountMinor != null) {
                Muted(Fmt.ltr(BigDecimal.valueOf(t.originalAmountMinor, 2).toPlainString() + " " + t.originalCurrency))
            }
        }
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, body: String) {
    Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        IconBubble(icon, MaterialTheme.colorScheme.primary, 64)
        Text(title, style = MaterialTheme.typography.titleMedium)
        Muted(body)
    }
}

@Composable
fun Pill(text: String, color: Color = MaterialTheme.colorScheme.primary) {
    Box(Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.12f)).padding(horizontal = 10.dp, vertical = 4.dp)) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = color)
    }
}

@Composable
fun KeyValue(k: String, v: String?) {
    if (v.isNullOrBlank()) return
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Muted(k, Modifier.weight(0.4f))
        Text(v, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(0.6f))
    }
}

@Composable
fun Gap(h: Int = 12) = Spacer(Modifier.height(h.dp))

val NegativeColor = Negative
