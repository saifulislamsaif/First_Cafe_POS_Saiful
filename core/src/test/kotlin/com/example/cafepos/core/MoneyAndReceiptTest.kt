package com.example.cafepos.core

import com.example.cafepos.core.money.Money
import com.example.cafepos.core.receipt.ReceiptNumber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class MoneyAndReceiptTest {
    @Test fun `percent rounds half-up to the poisha`() {
        assertEquals(4_703L, Money.percentOf(94_050, 500))   // 47.025 -> 47.03
        assertEquals(5_211L, Money.percentOf(104_220, 500))  // 52.11
        assertEquals(11_580L, Money.percentOf(115_800, 1000))
        assertEquals(0L, Money.percentOf(9, 500))            // 0.45 poisha -> 0
        assertEquals(1L, Money.percentOf(10, 500))           // 0.5 poisha -> 1
    }

    @Test fun `payable rounds half-up to whole taka`() {
        assertEquals(109_400L, Money.roundToWholeTaka(109_431))
        assertEquals(34_700L, Money.roundToWholeTaka(34_650))
        assertEquals(34_600L, Money.roundToWholeTaka(34_649))
    }

    @Test fun `format and parse`() {
        assertEquals("1,094.31", Money.format(109_431))
        assertEquals("0.05", Money.format(5))
        assertEquals(109_431L, Money.parse("1,094.31"))
        assertEquals(60_050L, Money.parse("600.5"))
        assertNull(Money.parse("abc"))
        assertNull(Money.parse("1.234"))
    }

    @Test fun `receipt number format`() {
        assertEquals("T1-20261120-0001", ReceiptNumber.format("T1", LocalDate.of(2026, 11, 20), 1))
        assertEquals("T1-20261120-0123", ReceiptNumber.format("T1", LocalDate.of(2026, 11, 20), 123))
    }
}
