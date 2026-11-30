package com.shurimp.weet_remake.service

data class ExpirationTarget(
    val orderId: Long,
    val ptClassId: Long,
    val memberCouponId: Long?,
)