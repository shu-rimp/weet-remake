package com.shurimp.weet_remake.service

import com.shurimp.weet_remake.domain.OrdersState
import com.shurimp.weet_remake.domain.PtClassType
import java.time.Instant

/** 내 결제 내역 한 줄 */
data class MyOrderRow(
    val orderNo: String,
    val classTitle: String,
    val classType: PtClassType,
    val originalAmount: Int,
    val discountAmount: Int,
    val totalAmount: Int,
    val state: OrdersState,
    val orderedAt: Instant,
    val paidAt: Instant?,
    val canceledAt: Instant?,
)
