package com.shurimp.weet_remake.payment

import java.time.OffsetDateTime

data class TossCancel(
    val cancelAmount: Int,
    val cancelReason: String,
    val canceledAt: OffsetDateTime,
    val cancelStatus: String,
)
