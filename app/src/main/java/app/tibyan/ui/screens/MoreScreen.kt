package app.tibyan.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tibyan.ui.HomeViewModel
import app.tibyan.ui.components.*

private data class MoreItem(val icon: ImageVector, val title: String, val sub: String?, val route: String)

/** «المزيد»: everything that is not one of the four main sections, grouped by purpose. */
@Composable
fun MoreScreen(nav: (String) -> Unit, vm: HomeViewModel = hiltViewModel()) {
    val review by vm.reviewCount.collectAsStateWithLifecycle()
    val groups = listOf(
        "المساعد" to listOf(MoreItem(Icons.Filled.AutoAwesome, "اسأل تِبيان", "أسئلة عن صرفك ودخلك بأرقامك", "assistant")),
        "الإدارة المالية" to listOf(
            MoreItem(Icons.Filled.AccountBalance, "البنوك والحسابات والبطاقات", null, "accounts"),
            MoreItem(Icons.Filled.EventRepeat, "الأقساط والاشتراكات والالتزامات", null, "installments"),
            MoreItem(Icons.Filled.Category, "التصنيفات", null, "categories"),
            MoreItem(Icons.Filled.Rule, "قواعد التصنيف", "ما تعلّمه التطبيق من تصحيحاتك", "rules"),
            MoreItem(Icons.Filled.RateReview, "عمليات تحتاج مراجعة", if (review > 0) "$review عملية" else "لا يوجد", "review"),
        ),
        "الرسائل" to listOf(
            MoreItem(Icons.Filled.Sms, "استيراد الرسائل وإعادة التحليل", null, "import"),
            MoreItem(Icons.Filled.ContentPaste, "لصق رسالة بنكية", "لرسالة ما وصلت للتطبيق", "paste"),
        ),
        "الذكاء الاصطناعي" to listOf(
            MoreItem(Icons.Filled.Memory, "مركز الذكاء الاصطناعي", "النموذج على جهازك", "ai"),
            MoreItem(Icons.Filled.Psychology, "ذاكرة المساعد", null, "memory"),
        ),
        "التطبيق" to listOf(
            MoreItem(Icons.Filled.Settings, "الإعدادات", "الراتب، الخصوصية، المظهر، البيانات", "settings"),
            MoreItem(Icons.Filled.Info, "حول تِبيان", null, "about"),
        ),
    )
    Scaffold(topBar = { TopBar("المزيد") }, containerColor = MaterialTheme.colorScheme.background) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            groups.forEach { (title, items) ->
                SectionTitle(title)
                TCard(padding = PaddingValues(vertical = 4.dp)) {
                    items.forEachIndexed { i, it ->
                        if (i > 0) HorizontalDivider(Modifier.padding(start = 64.dp), color = MaterialTheme.colorScheme.outlineVariant)
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { nav(it.route) }.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconBubble(it.icon, MaterialTheme.colorScheme.primary, 36)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(it.title, style = MaterialTheme.typography.titleSmall)
                                it.sub?.let { s -> Muted(s) }
                            }
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            Gap(32)
        }
    }
}
