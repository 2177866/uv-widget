package pro.alyakin.uvindex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SunTest {
    @Test fun colorFollowsWhoScale() {
        assertEquals(0xFF4CAF50.toInt(), Sun.color(2.9))
        assertEquals(0xFFFDD835.toInt(), Sun.color(3.0))
        assertEquals(0xFFFB8C00.toInt(), Sun.color(6.0))
        assertEquals(0xFFE53935.toInt(), Sun.color(8.0))
        assertEquals(0xFF8E24AA.toInt(), Sun.color(11.0))
    }

    @Test fun adviceGrowsWithUv() {
        assertEquals("🕶", Sun.adviceEmoji(1.0))
        assertEquals("🕶 🧴 👒", Sun.adviceEmoji(3.0))
        assertEquals("🕶 🧴 👒 ⛱", Sun.adviceEmoji(6.0))
        assertEquals("🕶 🧴 👒 ⛱ 🏠", Sun.adviceEmoji(8.0))
    }

    @Test fun protectionWindowCoversHoursWithUvAtLeast3() {
        val hourly = List(24) { h -> if (h in 9..16) 5.0 else 1.0 }
        assertEquals(9 to 17, Sun.protectionWindow(hourly))
        assertNull(Sun.protectionWindow(List(24) { 2.9 }))
    }

    @Test fun burnMinutesNeedsSkinTypeAndUv() {
        assertNull(Sun.burnMinutes(8.0, 0))   // тип кожи не выбран
        assertNull(Sun.burnMinutes(0.5, 2))   // UV слишком низкий
        // Тип II: MED 250 Дж/м², UV 8 → 250 / (8 × 0,025 × 60) ≈ 21 мин
        assertEquals(21, Sun.burnMinutes(8.0, 2))
    }

    @Test fun reapplyIsCappedAt2HoursAndAtLeast15Minutes() {
        assertEquals(120, Sun.reapplyMinutes(8.0, 0, 30))   // без типа кожи — стандартные 2 часа
        assertEquals(120, Sun.reapplyMinutes(8.0, 2, 0))    // без крема — 2 часа
        assertEquals(120, Sun.reapplyMinutes(8.0, 2, 50))   // 21 × 25 = 525 → не больше 120
        assertEquals(42, Sun.reapplyMinutes(8.0, 2, 4))     // 21 × 2 = 42
        assertEquals(15, Sun.reapplyMinutes(11.0, 1, 2))    // слишком мало → не меньше 15
    }

    @Test
    fun currentUvHasOneDecimalAndWholeValuesHaveNone() {
        val saved = java.util.Locale.getDefault()
        java.util.Locale.setDefault(java.util.Locale.US)
        try {
            assertEquals("0", Sun.formatUv(0.0))
            assertEquals("0", Sun.formatUv(0.04))
            assertEquals("5.3", Sun.formatUv(5.27))
            assertEquals("10.9", Sun.formatUv(10.94))
            assertEquals("11", Sun.formatUv(10.96))
            assertEquals("11", Sun.formatUv(11.0))
            assertEquals("12.4", Sun.formatUv(12.4))
        } finally {
            java.util.Locale.setDefault(saved)
        }
    }
}
