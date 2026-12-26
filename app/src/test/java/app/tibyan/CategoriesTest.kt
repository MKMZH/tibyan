package app.tibyan

import app.tibyan.data.Categories
import app.tibyan.engine.sms.TxType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CategoriesTest {
    private fun g(m: String) = Categories.guess(m, TxType.PURCHASE_POS)

    @Test fun ownersMerchantsNeverOther() {
        val cases = mapOf(
            "Sample Top Markets" to "grocery", "THE SAMPLE CLOCK" to "cafes", "shawerma sample" to "restaurants", "MY SAMPLE MEDIC" to "health",
            "PETROSAMPLE" to "fuel", "Sample Home Gallery" to "home", "EXPRESS FOOD" to "restaurants", "amwaj sample market" to "grocery",
            "Fahad Sample" to "shopping", "SAMEER NASER" to "shopping", "SALON SAMPLE" to "personal_care", "Sample Grill" to "restaurants",
            "sample statio" to "education", "Najm Altareeq Sample" to "fuel", "Brand New Unknown Shop" to "shopping", "مطعم الرياض" to "restaurants",
            "بقالة النور" to "grocery", "صيدلية الدواء" to "health", "حلاق الشباب" to "personal_care", "SAMPLE ALIKHTIYAR" to "shopping",
        )
        cases.forEach { (m, c) -> assertEquals(m, c, g(m)) }
        assertEquals("shopping", Categories.guess(null, TxType.PURCHASE_ONLINE))
    }

    @Test fun rentAndCardCategoriesExist() {
        assertTrue(Categories.defaults.any { it.id == "rent" && it.nameAr == "إيجار البيت" })
        assertTrue(Categories.defaults.any { it.id == "credit_card" && it.nameAr == "سداد بطاقة ائتمانية" })
        assertEquals("rent", Categories.guess("EJAR PLATFORM", TxType.BILL_PAYMENT))
    }
}
