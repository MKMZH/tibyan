package app.tibyan

import app.tibyan.ai.AiGuard
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Replies actually produced by the model during testing, and whether they may be shown. */
class AiGuardTest {
    private val facts = "المتبقي للصرف حتى الراتب 240.00 ر.س لمدة 12 يوم. متوسط صرفك الشهري 7,100.00 ر.س. أكبر بند: «الأقساط» بـ 4,462.00 ر.س."

    @Test fun keepsFaithfulReplies() {
        assertTrue(AiGuard.accept("باقي لك 240 ر.س لين الراتب بعد 12 يوم، وهذا مبلغ قليل. كم سعر السفر؟", facts, "هل اقدر اسافر؟"))
        assertTrue(AiGuard.accept("أكبر بنودك «الأقساط» بـ 4,462 ر.س.", facts, "وش اكثر شي اصرف عليه؟"))
    }

    @Test fun rejectsInventedNumbers() =
        assertFalse(AiGuard.accept("تقدر توفر 1000 ر.س إذا صرفت في 7 أيام فقط.", facts, "كيف اوفر 1000 ريال؟".replace("1000", "ألف")))

    @Test fun rejectsYesWithoutAPrice() =
        assertFalse(AiGuard.accept("نعم، يمكنك أن تسافر الشهر الجاي.", facts, "هل اقدر اسافر الشهر الجاي؟"))

    @Test fun rejectsLoanAdvice() =
        assertFalse(AiGuard.accept("باقي لك 240 ر.س. هل تريد أن تطلب قسطًا الآن؟", facts, "هل اقدر اسافر؟"))

    @Test fun rejectsEnglish() =
        assertFalse(AiGuard.accept("Hello! It seems like your message might be missing.", facts, "ليش؟"))
}
