package com.nolwidget

import org.junit.Assert.*
import org.junit.Test

class NolNfcTest {
    private fun hex(s: String) = s.replace(" ", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    /** A file whose 32 bits from bit 61 hold [id], with every other bit set. */
    private fun file(id: Long): ByteArray {
        val bits = "1".repeat(61) + id.toString(2).padStart(32, '0') + "111"
        return bits.chunked(8).map { it.toInt(2).toByte() }.toByteArray()
    }

    private fun card(vararg replies: Pair<String, ByteArray>): (ByteArray) -> ByteArray = { sent ->
        replies.firstOrNull { hex(it.first).contentEquals(sent) }?.second ?: hex("919D")
    }

    private val apps = "90 6A 00 00 00"
    private val select = "90 5A 00 00 03 FF FF FF 00"
    private val read = "90 BD 00 00 07 08 00 00 00 0C 00 00 00"

    @Test fun readsTagId() {
        for (order in listOf("784000", "004078")) {
            val c = card(apps to hex("FFFFFF $order 9100"), select to hex("9100"), read to file(412345678) + hex("9100"))
            assertEquals("0412345678", readNolTagId(c))
        }
    }
    @Test fun joinsSplitReplies() {
        val c = card(apps to hex("FFFFFF 91AF"), "90 AF 00 00 00" to hex("784000 9100"),
            select to hex("9100"), read to file(4000000001) + hex("9100"))
        assertEquals("4000000001", readNolTagId(c))
    }
    @Test fun rejectsOtherCards() {
        assertNull(readNolTagId(card(apps to hex("112233 9100"), select to hex("9100"), read to file(5) + hex("9100"))))
        assertNull(readNolTagId { hex("6D00") })
        assertNull(readNolTagId { byteArrayOf() })
    }
    @Test fun rejectsUnreadableNumber() {
        assertNull(readNolTagId(card(apps to hex("784000 9100"), select to hex("9100"), read to hex("91AE"))))
        assertNull(tagIdFromFile(ByteArray(11))); assertNull(tagIdFromFile(ByteArray(12)))
    }
}
