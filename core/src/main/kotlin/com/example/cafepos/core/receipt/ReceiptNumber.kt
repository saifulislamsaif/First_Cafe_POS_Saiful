package com.example.cafepos.core.receipt

import java.time.LocalDate
import java.time.format.DateTimeFormatter

object ReceiptNumber {
    private val DATE = DateTimeFormatter.ofPattern("yyyyMMdd")

    /** T1-20261120-0001 */
    fun format(terminalId: String, businessDay: LocalDate, sequence: Int): String {
        require(sequence >= 1) { "sequence starts at 1" }
        return "$terminalId-${businessDay.format(DATE)}-${sequence.toString().padStart(4, '0')}"
    }
}
