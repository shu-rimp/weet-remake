package com.shurimp.weet_remake.domain

enum class OrdersState {
    PENDING,
    CONFIRMING,
    PAID,
    REFUNDING,
    FAILED,
    EXPIRED,
    REFUNDED,
    ;
}
