package com.example.first_cafe_pos_saiful

/** Device/terminal configuration. Not catalog data: these describe this till, not the menu. */
object AppConfig {
    /** Prefix of local receipt numbers: T1-yyyyMMdd-0001. */
    const val TERMINAL_ID = "T1"

    /** After this many failed uploads an order becomes FAILED. */
    const val MAX_SYNC_ATTEMPTS = 5

    const val SYNC_BACKOFF_SECONDS = 10L
}
