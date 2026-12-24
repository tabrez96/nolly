package com.nolwidget

/** Pure logic with no Android dependencies, so it runs in plain unit tests. */
const val LOW_BALANCE_FILS = 750L // AED 7.50, the reported minimum for travel

data class Card(
    val id: String,
    val name: String,
    val tagId: String,
    val balanceFils: Long? = null,
    val updatedAt: Long? = null,
) {
    val isLow get() = balanceFils != null && balanceFils < LOW_BALANCE_FILS
}

/** The widget follows the phone: Nothing look on Nothing OS (Nothing and CMF phones), Material elsewhere. */
fun isNothingOs(manufacturer: String, brand: String): Boolean =
    listOf(manufacturer, brand).any { it.equals("Nothing", ignoreCase = true) || it.equals("CMF", ignoreCase = true) }

/** Returns the bare 10 digits, or null if the input is not a tag ID. */
fun normaliseTagId(input: String): String? =
    input.filterNot { it.isWhitespace() || it == '-' }.takeIf { s -> s.length == 10 && s.all { it in '0'..'9' } }

fun formatFils(fils: Long?): String {
    if (fils == null) return "--.--"
    val abs = kotlin.math.abs(fils)
    return (if (fils < 0) "-" else "") + "${abs / 100}.${(abs % 100).toString().padStart(2, '0')}"
}

/** "1,234.5" -> 123450. Null unless the whole string is an amount. */
fun parseFils(amount: String): Long? {
    val m = Regex("""(-?)(\d{1,3}(?:,\d{3})+|\d{1,9})(?:\.(\d{1,2}))?""").matchEntire(amount.trim()) ?: return null
    val (sign, whole, frac) = m.destructured
    val v = whole.replace(",", "").toLong() * 100 + frac.padEnd(2, '0').toLong()
    return if (sign.isEmpty()) v else -v
}

/**
 * Finds the card balance in RTA's result text. Returns null when there is no amount, or when
 * several different ones could be the balance, so the app asks instead of guessing.
 */
fun findBalance(text: String): Long? {
    val number = """-?\d[\d,]*(?:\.\d{1,2})?(?![\d.,]*\d)"""
    val currency = """(?:AED|Dhs?\.?|د\.إ)"""
    // Pending amounts aren't on the card yet, so leave them out. Any words may follow "pending" on its
    // line, but only an amount may follow on the next, so an empty pending field can't hide the real balance.
    val words = """(?:(?!balance|available|none|nil|n/a)(?:[^\d\n-]|(?<=[a-z])-(?=[a-z]))){0,30}"""
    val settled = text.replace(
        Regex("""\bpending(?:\s+balance)?$words\s*(?:$currency\s*)?$number(?:\s*$currency)?""", RegexOption.IGNORE_CASE), "\n")
    fun find(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE).findAll(settled)
        .mapNotNull { parseFils(it.groupValues[1]) }.toSet()
    val labelled = find("""(?<!pending )\bbalance\b[^\d\n-]{0,30}\n?[^\d\n-]{0,20}($number)""")
    if (labelled.isNotEmpty()) return labelled.singleOrNull()
    return find("""$currency\s*($number)""").plus(find("""(?<![\d.,])($number)\s*$currency""")).singleOrNull()
}

/** 5x7 dot-matrix glyphs. Each string is one row. */
object DotFont {
    const val ROWS = 7
    private val glyphs: Map<Char, List<String>> = mapOf(
        '0' to "01110 10001 10011 10101 11001 10001 01110",
        '1' to "00100 01100 00100 00100 00100 00100 01110",
        '2' to "01110 10001 00001 00010 00100 01000 11111",
        '3' to "11111 00010 00100 00010 00001 10001 01110",
        '4' to "00010 00110 01010 10010 11111 00010 00010",
        '5' to "11111 10000 11110 00001 00001 10001 01110",
        '6' to "00110 01000 10000 11110 10001 10001 01110",
        '7' to "11111 00001 00010 00100 01000 01000 01000",
        '8' to "01110 10001 10001 01110 10001 10001 01110",
        '9' to "01110 10001 10001 01111 00001 00010 01100",
        '-' to "000 000 000 111 000 000 000",
        '.' to "0 0 0 0 0 0 1",
        'n' to "00000 00000 10110 11001 10001 10001 10001",
        'o' to "00000 00000 01110 10001 10001 10001 01110",
        'l' to "110 010 010 010 010 010 111",
    ).mapValues { it.value.split(" ") }

    /** One boolean row per dot row; characters are separated by one empty column. */
    fun render(text: String): List<BooleanArray> {
        val gs = text.map { glyphs[it] ?: error("No dot glyph for '$it'") }
        return (0 until ROWS).map { r -> gs.joinToString("0") { it[r] }.map { it == '1' }.toBooleanArray() }
    }
}
