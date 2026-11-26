package com.example.first_cafe_pos_saiful.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.cafepos.core.pricing.CouponStatus
import com.example.cafepos.core.pricing.PriceBreakdown

@Composable
fun AmountRow(label: String, amount: String, bold: Boolean = false, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, Modifier.weight(1f), fontWeight = if (bold) FontWeight.Bold else null, style = MaterialTheme.typography.bodyMedium)
        Text(amount, fontWeight = if (bold) FontWeight.Bold else null, style = MaterialTheme.typography.bodyMedium)
    }
}

/** The full breakdown the brief asks for: each line, P1, P2, subtotal, discount, VAT, payable. */
@Composable
fun BreakdownView(b: PriceBreakdown, showLines: Boolean = true) {
    Column(Modifier.fillMaxWidth()) {
        if (showLines) {
            b.lines.forEach { l ->
                AmountRow("${l.description}  ${money(l.unitPrice)} x ${l.quantity}" + if (l.freeUnits > 0) "  (${l.freeUnits} free)" else "", money(l.lineTotal))
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
        }
        AmountRow("Lines total", money(b.linesTotal))
        b.promotions.forEach { p -> AmountRow("${p.id} ${p.name}", "-" + money(p.amount)) }
        AmountRow("Subtotal", money(b.subtotal), bold = true)
        val discountLabel = b.discount?.let { "Discount ${it.id} ${it.name}" } ?: "Discount"
        AmountRow(discountLabel, "-" + money(b.discountAmount))
        couponNote(b)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary) }
        AmountRow("Discounted subtotal", money(b.discountedSubtotal))
        AmountRow("VAT ${b.vatBasisPoints / 100.0}%", money(b.vat))
        AmountRow("Total (exact)", money(b.totalExact))
        AmountRow("Rounding", money(b.roundingAdjustment))
        AmountRow("PAYABLE", money(b.payable) + " BDT", bold = true)
    }
}

private fun couponNote(b: PriceBreakdown): String? = when (b.couponStatus) {
    CouponStatus.NONE -> null
    CouponStatus.APPLIED -> "Coupon ${b.couponCode} applied"
    CouponStatus.NOT_BEST -> "Coupon ${b.couponCode} valid, but ${b.discount?.id} is larger (only one discount applies)"
    CouponStatus.EXPIRED -> "Coupon ${b.couponCode} rejected: expired"
    CouponStatus.INVALID -> "Coupon ${b.couponCode} not recognised"
}
