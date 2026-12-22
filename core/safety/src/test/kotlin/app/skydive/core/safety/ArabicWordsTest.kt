package app.skydive.core.safety

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ArabicWordsTest {
    @Test
    fun `finds risk words with the parts Arabic attaches to them`() {
        for (label in listOf("تابع للدفع", "بالدفع", "والشراء", "احذفها", "وإرسال", "للحذف", "فادفع", "إرساله")) {
            assertNotNull(label, RiskWords.find(label))
        }
        for (label in listOf("أضف المزيد", "رجوع", "الإعدادات", "بحث")) {
            assertNull(label, RiskWords.find(label))
        }
    }
}
