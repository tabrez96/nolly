package com.nolwidget

import org.junit.Assert.*
import org.junit.Test

class LogicTest {
    @Test fun tagIds() {
        assertEquals("0412345678", normaliseTagId(" 0412 345-678 "))
        assertNull(normaliseTagId("041234567"))
        assertNull(normaliseTagId("04123456789"))
        assertNull(normaliseTagId("04123A5678"))
    }
    @Test fun amounts() {
        assertEquals(123450L, parseFils("1,234.5"))
        assertEquals(705L, parseFils("7.05"))
        assertEquals(-250L, parseFils("-2.50"))
        assertEquals(0L, parseFils("0"))
        listOf("", "abc", "1,23", "1.234", "AED 5").forEach { assertNull(it, parseFils(it)) }
        assertEquals("7.05", formatFils(705)); assertEquals("-0.50", formatFils(-50)); assertEquals("--.--", formatFils(null))
    }
    @Test fun findsBalance() {
        assertEquals(2350L, findBalance("nol tag ID 0412345678\nCard Balance\nAED 23.50\nExpiry 12/05/2029"))
        assertEquals(2350L, findBalance("Available balance: 23.50 AED"))
        assertEquals(2350L, findBalance("Pending balance: AED 10.00\nCard balance: AED 23.50"))
        assertEquals(123400L, findBalance("AED 1,234"))
        assertEquals(500L, findBalance("5.00 Dhs"))
    }
    @Test fun ignoresPendingAmounts() {
        listOf("Pending balance: AED 10.00", "Pending balance: 10.00 AED", "Pending balance\n\nAED 10.00", "AED pending 10.00",
            "Pending top-up to be added: AED 10.00")
            .forEach { assertNull(it, findBalance(it)) }
        assertEquals(2350L, findBalance("Card Balance\n\nAED 23.50\n\nPending balance\n\nAED 10.00"))
        listOf("Pending balance: None\nCard balance: 23.50", "Pending balance: None\nAvailable: AED 23.50",
            "Pending balance: -\nAvailable: AED 23.50", "Pending balance\nAvailable\nAED 23.50", "Pending: None Available: AED 23.50")
            .forEach { assertEquals(it, 2350L, findBalance(it)) }
    }
    @Test fun refusesToGuess() {
        assertNull(findBalance("Something went wrong !!"))
        assertNull(findBalance("No record for tag 0412345678"))
        assertNull(findBalance("AED 10.00 and AED 20.00"))
    }
    @Test fun lowBalance() {
        val c = Card("1", "a", "0412345678")
        assertFalse(c.isLow); assertTrue(c.copy(balanceFils = 749).isLow); assertFalse(c.copy(balanceFils = 750).isLow)
    }
    @Test fun themeFollowsPhone() {
        assertTrue(isNothingOs("Nothing", "Nothing"))
        assertTrue(isNothingOs("Nothing", "CMF"))
        assertFalse(isNothingOs("samsung", "samsung"))
    }
    @Test fun dotFont() {
        val rows = DotFont.render("-0123456789.nol")
        assertEquals(7, rows.size); assertEquals(1, rows.map { it.size }.toSet().size)
    }
}
