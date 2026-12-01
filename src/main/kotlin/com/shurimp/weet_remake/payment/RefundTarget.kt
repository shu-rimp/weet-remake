package com.shurimp.weet_remake.payment

data class RefundTarget(
    val orderId: Long,
    val ptClassId: Long,
    val memberCouponId: Long?,
    val paymentKey: String,
)
