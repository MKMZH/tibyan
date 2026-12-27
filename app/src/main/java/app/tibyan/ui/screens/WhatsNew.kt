package app.tibyan.ui.screens

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import app.tibyan.BuildConfig
import app.tibyan.ui.components.*

/** What each version brought, in plain words. Shipped inside the app so it shows offline. */
object ReleaseNotes {
    data class Item(val icon: ImageVector, val text: String)
    data class Version(val code: Int, val name: String, val items: List<Item>)

    val all = listOf(
        Version(49, "0.16.1", listOf(
            Item(Icons.Filled.AccountBalanceWallet, "أيقونة «الميزانيات» صارت محفظة."),
            Item(Icons.Filled.Insights, "تقرير الشهر: المبالغ الكبيرة لمرة وحدة (أكبر من الراتب) تظهر لحالها وما تدخل في مقارنة الشهرين."),
        )),
        Version(48, "0.16.0", listOf(
            Item(Icons.Filled.Palette, "تصميم جديد بالكامل: ألوان أهدأ، بطاقات أنظف، وأرقام أوضح في الوضعين الفاتح والداكن."),
            Item(Icons.Filled.Home, "الرئيسية صارت لوحة مالية: المتبقي، الدخل والمصروفات، صرف اليوم والأسبوع، رسم تطور المصروفات، وأكثر التصنيفات صرفًا."),
            Item(Icons.Filled.Menu, "التنقل صار خمسة أقسام: الرئيسية، العمليات، التحليلات، الميزانيات، المزيد. والمساعد بزر «اسأل تِبيان»."),
            Item(Icons.Filled.ReceiptLong, "العمليات مجمّعة باليوم ومعها مجموع صرف كل يوم."),
        )),
        Version(47, "0.15.1", listOf(
            Item(Icons.Filled.CreditCard, "سداد البطاقة الائتمانية والسحب النقدي صار يظهر بإشارة سالب مثل باقي الخصومات."),
        )),
        Version(46, "0.15.0", listOf(
            Item(Icons.Filled.CreditCard, "تصنيف جديد «سداد بطاقة ائتمانية»: سداد البطاقة من حسابك الرئيسي ينحسب ضمن مصروفاتك."),
            Item(Icons.Filled.House, "تصنيف جديد «إيجار البيت»، وفي خطة الشهر ينحسب من الثابت."),
        )),
        Version(45, "0.14.3", listOf(
            Item(Icons.Filled.CreditCard, "«آخر العمليات» في الرئيسية صارت تعرض عمليات البطاقة الرئيسية بس، مثل صفحة العمليات."),
        )),
        Version(44, "0.14.2", listOf(
            Item(Icons.Filled.CreditCard, "إصلاح: رصيد بطاقة ثانية (مثل الفيزا) كان يدخل في رصيد البطاقة الرئيسية. صار لكل بطاقة حسابها، والرصيد يتصحح لحاله بعد التحديث."),
        )),
        Version(43, "0.14.1", listOf(
            Item(Icons.Filled.CreditCard, "البطاقة الرئيسية اللي تختارها في الإعدادات هي وحدها اللي تظهر عملياتها ورصيدها. بطاقة ثانية في نفس البنك ما تدخل معها."),
        )),
        Version(42, "0.14.0", listOf(
            Item(Icons.Filled.Flag, "خطة الصرف لهذا الشهر في «التخطيط»: اختر كم تبي توفر (500، 1000، أو أي مبلغ) وتعطيك الصرف المقترح لكل بند من صرفك في الشهر اللي راح."),
            Item(Icons.Filled.Insights, "تتابع صرفك على الخطة طول الشهر، وتنبهك إذا تعديت بند."),
            Item(Icons.Filled.Notifications, "أول ما ينزل الراتب يوصلك إشعار فيه خطة الشهر وكم تصرف باليوم."),
        )),
        Version(41, "0.13.1", listOf(
            Item(Icons.Filled.Widgets, "الودجت الكبيرة صارت ممتلئة: خط أكبر ومربعات وأزرار أكبر بدل الفراغات."),
            Item(Icons.Filled.CalendarMonth, "إصلاح: عملية انقرأ تاريخها بيوم بعد وصول الرسالة فما انحسبت في مصروفات اليوم. صار التاريخ ما يتعدى وقت وصول الرسالة، والعمليات القديمة تتصحح لحالها."),
        )),
        Version(40, "0.13.0", listOf(
            Item(Icons.Filled.Widgets, "الودجت الجديدة: تكبر وتصغر وتستغل المساحة، فيها شريط صرف الدورة وباقي اليوم وصرفت اليوم."),
            Item(Icons.Filled.AddCircle, "أزرار سريعة من الودجت: + مصروف، + كاش، + دخل."),
            Item(Icons.Filled.Flag, "المساعد يفهم «أبي أوفر 500 من الراتب الجاي» ويعطيك خطة بالأرقام."),
            Item(Icons.Filled.AutoAwesome, "الذكاء الاصطناعي صار يرد بس على الأسئلة اللي المساعد ما فهمها، بدل ما يغيّر الإجابات الصحيحة."),
            Item(Icons.Filled.CalendarMonth, "«الالتزامات القادمة» في الرئيسية تفتح صفحة الأقساط، وزر «حذف الالتزام» صار واضح."),
        )),
        Version(39, "0.12.3", listOf(
            Item(Icons.Filled.BugReport, "إصلاح: رسائل ساب اللي فيها رقم بين قوسين «(001)» كانت تنقرأ 1 ريال بدل المبلغ الحقيقي."),
            Item(Icons.Filled.Refresh, "العمليات اللي أكدتها تتصحح لحالها، وتعديلاتك عليها تبقى."),
        )),
        Version(38, "0.12.2", listOf(
            Item(Icons.Filled.TrendingUp, "توقّع «لو كملت على نفس الصرف» صار يحسب شهرك المعتاد، وما يتأثر بمبلغ كبير لمرة وحدة."),
            Item(Icons.Filled.Search, "المبالغ الكبيرة اللي ما انحسبت تطلع لك تحت التوقع، وتقدر تفتحها وتتأكد منها."),
        )),
        Version(37, "0.12.1", listOf(
            Item(Icons.Filled.Shield, "الذكاء الاصطناعي صار يشتغل في مكان منفصل، فلو تعطل ما يقفل التطبيق."),
            Item(Icons.Filled.Bolt, "الرد العادي يطلع لك فورًا، وبعدها يحسّنه الذكاء الاصطناعي إذا كان شغّال."),
            Item(Icons.Filled.Memory, "إذا ما اشتغل على معالج الرسوميات، يتحول للمعالج العادي لحاله."),
        )),
        Version(36, "0.12.0", listOf(
            Item(Icons.Filled.AutoAwesome, "ذكاء اصطناعي حقيقي ومجاني يشتغل على جوالك بدون إنترنت (تجريبي). حمّله من الإعدادات ← الذكاء الاصطناعي."),
            Item(Icons.Filled.VerifiedUser, "كل رد يمر على فحص: الأرقام لازم تكون من حساباتك، وإلا يطلع جواب المحرك المضمون."),
            Item(Icons.Filled.BarChart, "رسوم بيانية في «المصروفات»: صرفك يوم بيوم مقابل ميزانيتك، وين راحت فلوسك، وآخر الرواتب."),
        )),
        Version(35, "0.11.1", listOf(
            Item(Icons.Filled.Widgets, "ويدجت جديد: أوضح وأكبر، ويكبر خطه مع حجمه."),
            Item(Icons.Filled.Tune, "إعدادات للويدجت: الشكل (زمردي، داكن، فاتح) ووش يعرض. اضغط عليه ضغطة طويلة واختر «الإعدادات»."),
            Item(Icons.Filled.AddCircle, "زر «+ مصروف» على الويدجت يفتح الإدخال السريع مباشرة."),
            Item(Icons.Filled.Info, "إذا تجاوزت ميزانية اليوم يكتبها لك بوضوح بدل الرقم السالب."),
        )),
        Version(34, "0.11.0", listOf(
            Item(Icons.Filled.Flag, "«التخطيط» صار لأهدافك: تقدّم كل هدف وكم تحوّش بالشهر عشان توصله."),
            Item(Icons.Filled.ShoppingCart, "«أقدر أشتري؟»: اكتب السعر ويقول لك هل يناسبك قبل الراتب."),
            Item(Icons.Filled.TrendingUp, "توقّع وضعك بعد 3 و6 أشهر لو كملت على نفس الصرف."),
            Item(Icons.Filled.EventRepeat, "الأقساط والالتزامات والاشتراكات كلها في صفحة وحدة."),
            Item(Icons.Filled.Settings, "إعدادات الراتب انتقلت للإعدادات."),
        )),
        Version(33, "0.10.0", listOf(
            Item(Icons.Filled.AddCircle, "إدخال سريع من الرئيسية: مصروف، كاش، سحب، دخل أو حوالة بضغطتين."),
            Item(Icons.Filled.AccountBalance, "الرصيد يتحدّث لحاله من رسائل البنك، بدون ما تكتبه."),
            Item(Icons.Filled.NotificationsActive, "إشعار بعد كل عملية وكم باقي لك اليوم، وتنبيه إذا تجاوزت الميزانية، وملخص يومي الساعة 9:30 مساءً."),
            Item(Icons.Filled.Widgets, "ويدجت على شاشة الجوال: المتبقي حتى الراتب وميزانية اليوم."),
            Item(Icons.Filled.EventRepeat, "صفحة الأقساط: كل جهة، القسط الجاي، وكم باقي من التمويل."),
            Item(Icons.Filled.Summarize, "تقرير الشهر اللي راح يطلع لك يوم ينزل الراتب."),
            Item(Icons.Filled.TouchApp, "اضغط ضغطة طويلة على أي عملية لتغيير تصنيفها أو استبعادها."),
            Item(Icons.Filled.MergeType, "التحويل بين حساباتك يطلع سطر واحد بدل سطرين."),
        )),
        Version(32, "0.9.0", listOf(
            Item(Icons.Filled.SystemUpdate, "التحديثات صارت توصلك تلقائيًا من داخل التطبيق."),
            Item(Icons.Filled.AutoAwesome, "مساعد أذكى: يكمّل معك الكلام، يعطيك نصايح من أرقامك، ويشرح المتبقي."),
            Item(Icons.Filled.Category, "تصنيف المتاجر صار تلقائي، وما فيه «أخرى»."),
        )),
        Version(31, "0.8.x", listOf(
            Item(Icons.Filled.CreditCard, "اختيار البطاقة الأساسية، وكل الحسابات تتم على حسابها بس."),
            Item(Icons.Filled.PieChart, "تبويب «المصروفات» في الشريط السفلي، و«حساباتي» انتقل للإعدادات."),
            Item(Icons.Filled.Wallet, "أيقونة جديدة للتطبيق."),
        )),
    )

    private const val PREFS = "tibyan_whats_new"

    /** Versions newer than the last one the user saw; empty for a fresh install (nothing is "new" yet). */
    fun unseen(ctx: Context, onboardingDone: Boolean): List<Version> {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val seen = p.getInt("seen", 0)
        if (seen == 0 && !onboardingDone) { markSeen(ctx); return emptyList() }
        // Upgraded from a version before this screen existed: show this version only.
        val from = if (seen == 0) BuildConfig.VERSION_CODE - 1 else seen
        return all.filter { it.code in (from + 1)..BuildConfig.VERSION_CODE }
    }

    fun markSeen(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("seen", BuildConfig.VERSION_CODE).apply()
}

@Composable
fun WhatsNewDialog(versions: List<ReleaseNotes.Version>, onDone: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDone,
        icon = { Icon(Icons.Filled.Celebration, null) },
        title = { Text(if (versions.size == 1) "وش الجديد في ${versions[0].name}" else "وش الجديد من آخر تحديث") },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
                versions.forEach { v ->
                    if (versions.size > 1) { Text(Fmt.ltr(v.name), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary); Gap(4) }
                    NotesList(v)
                    Gap(10)
                }
            }
        },
        confirmButton = { Button(onClick = onDone) { Text("تمام") } },
    )
}

@Composable
fun NotesList(v: ReleaseNotes.Version) {
    v.items.forEach { i ->
        Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
            Icon(i.icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(10.dp))
            Text(i.text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
