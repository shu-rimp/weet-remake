package com.shurimp.weet_remake.payment

data class ConfirmTarget(
    val orderId: Long,
    val ptClassId: Long,
    val memberCouponId: Long?,
)
