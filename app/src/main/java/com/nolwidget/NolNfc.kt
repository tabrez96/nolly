package com.nolwidget

import android.app.Activity
import android.nfc.NfcAdapter
import android.nfc.tech.IsoDep
import java.io.IOException

private const val OK = 0x9100
private const val MORE = 0x91AF

/**
 * Reads the tag ID from a nol card (MIFARE DESFire). Returns null if it is not a nol card.
 * Only the openly readable card number is used; the balance is locked with RTA's keys.
 */
fun readNolTagId(transceive: (ByteArray) -> ByteArray): String? {
    fun send(command: Int, vararg data: Int): ByteArray? {
        var frame = byteArrayOf(0x90.toByte(), command.toByte(), 0, 0)
        if (data.isNotEmpty()) frame += byteArrayOf(data.size.toByte()) + data.map { it.toByte() }
        frame += 0
        var out = byteArrayOf()
        repeat(16) {
            val r = transceive(frame)
            if (r.size < 2) return null
            out += r.copyOf(r.size - 2)
            when (((r[r.size - 2].toInt() and 0xff) shl 8) or (r[r.size - 1].toInt() and 0xff)) {
                OK -> return out
                MORE -> frame = byteArrayOf(0x90.toByte(), 0xAF.toByte(), 0, 0, 0)
                else -> return null
            }
        }
        return null
    }
    // nol cards carry application 0x4078; accept either byte order.
    val apps = send(0x6A) ?: return null
    val isNol = apps.toList().chunked(3).any { it == listOf<Byte>(0x78, 0x40, 0) || it == listOf<Byte>(0, 0x40, 0x78) }
    if (!isNol) return null
    send(0x5A, 0xFF, 0xFF, 0xFF) ?: return null // select the application holding the card number
    val file = send(0xBD, 8, 0, 0, 0, 12, 0, 0) ?: return null // first 12 bytes of file 8
    return tagIdFromFile(file)
}

/** The tag ID is the 32-bit number starting at bit 61. */
fun tagIdFromFile(file: ByteArray): String? {
    if (file.size < 12) return null
    var n = 0L
    for (bit in 61 until 93) n = (n shl 1) or ((file[bit / 8].toLong() shr (7 - bit % 8)) and 1)
    return if (n == 0L) null else n.toString().padStart(10, '0')
}

sealed interface Tap {
    data class Nol(val tagId: String) : Tap
    data object NotNol : Tap
    data object Lost : Tap
}

/** Takes over NFC while the activity is in front, so other apps don't open when a card is near. */
fun Activity.startNfc(onTap: (Tap) -> Unit) {
    NfcAdapter.getDefaultAdapter(this)?.enableReaderMode(this, { tag ->
        val tap = try {
            IsoDep.get(tag)?.use { card ->
                card.connect()
                card.timeout = 2000
                readNolTagId(card::transceive)
            }?.let { Tap.Nol(it) } ?: Tap.NotNol
        } catch (e: IOException) {
            Tap.Lost
        } catch (e: SecurityException) { // the tag was swapped or moved mid-read
            Tap.Lost
        }
        runOnUiThread { onTap(tap) }
    }, NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK, null)
}

fun Activity.stopNfc() { NfcAdapter.getDefaultAdapter(this)?.disableReaderMode(this) }
