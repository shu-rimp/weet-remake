package com.shurimp.weet_remake.payment

import java.time.OffsetDateTime

data class TossPaymentResponse(
    val paymentKey: String,
    val orderId: String,
    val status: String,
    val method: String?,
    val totalAmount: Int,
    val approvedAt: OffsetDateTime, // "2026-11-30T10:00:00+09:00"
)
