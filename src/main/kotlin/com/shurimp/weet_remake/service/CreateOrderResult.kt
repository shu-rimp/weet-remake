package com.shurimp.weet_remake.service

data class CreateOrderResult(
    val orderNo: String,
    val orderName: String,
    val amount: Int,
)