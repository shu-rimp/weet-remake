package com.shurimp.weet_remake.payment

data class RecoveryTarget(
    val orderId: Long,
    val orderNo: String,
    val ptClassId: Long,
    val memberCouponId: Long?,
) {
    fun toConfirmTarget() = ConfirmTarget(orderId, ptClassId, memberCouponId)
}