package com.shurimp.weet_remake.payment

import java.time.OffsetDateTime

data class TossPaymentResponse(
    val paymentKey: String,
    val orderId: String,
    val status: String,
    val method: String?,
    val totalAmount: Int,
    val approvedAt: OffsetDateTime?, // "2026-11-30T10:00:00+09:00", 승인되지 않은 결제는 null
    val failure: TossErrorResponse?,
    val cancels: List<TossCancel>? = null
) {
    fun toSuccess() =
        TossConfirmResult.Success(
            paymentKey = paymentKey,
            totalAmount = totalAmount,
            method = method,
            approvedAt = checkNotNull(approvedAt) {
                "approved payment without approvedAt: $orderId"
            }.toInstant(),
            status = status,
        )
}
