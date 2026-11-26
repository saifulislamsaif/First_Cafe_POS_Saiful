package com.example.cafepos.core.money

/**
 * All money is a [Long] number of poisha (1 BDT = 100 poisha). Never Double.
 * Percentages are basis points (1000 bp = 10%, 500 bp = 5%).
 */
object Money {
    const val POISHA_PER_TAKA = 100L
    private const val BP_DENOMINATOR = 10_000L

    fun taka(whole: Long): Long = whole * POISHA_PER_TAKA

    /** amount x bp / 10000, rounded half-up to the nearest poisha. Amount must be >= 0. */
    fun percentOf(amountPoisha: Long, basisPoints: Int): Long {
        require(amountPoisha >= 0) { "amount must not be negative: $amountPoisha" }
        require(basisPoints >= 0) { "basis points must not be negative: $basisPoints" }
        return Math.addExact(Math.multiplyExact(amountPoisha, basisPoints.toLong()), BP_DENOMINATOR / 2) / BP_DENOMINATOR
    }

    /** Rounds half-up to whole taka; result is still in poisha (a multiple of 100). */
    fun roundToWholeTaka(amountPoisha: Long): Long {
        require(amountPoisha >= 0) { "amount must not be negative: $amountPoisha" }
        return (amountPoisha + POISHA_PER_TAKA / 2) / POISHA_PER_TAKA * POISHA_PER_TAKA
    }

    /** 109431 -> "1,094.31" */
    fun format(amountPoisha: Long): String {
        val negative = amountPoisha < 0
        val abs = Math.abs(amountPoisha)
        val taka = abs / POISHA_PER_TAKA
        val poisha = abs % POISHA_PER_TAKA
        val grouped = taka.toString().reversed().chunked(3).joinToString(",").reversed()
        return (if (negative) "-" else "") + grouped + "." + poisha.toString().padStart(2, '0')
    }

    fun formatBdt(amountPoisha: Long): String = format(amountPoisha) + " BDT"

    /** Parses "1094", "1,094.31", "600.5" into poisha. Returns null for invalid input. */
    fun parse(text: String): Long? {
        val t = text.trim().replace(",", "")
        if (t.isEmpty()) return null
        val match = Regex("""^(\d+)(?:\.(\d{1,2}))?$""").matchEntire(t) ?: return null
        val whole = match.groupValues[1].toLongOrNull() ?: return null
        val frac = match.groupValues[2].padEnd(2, '0').ifEmpty { "00" }.toLong()
        return whole * POISHA_PER_TAKA + frac
    }
}
