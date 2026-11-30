package com.shurimp.weet_remake.payment

interface TossPaymentsClient {

    fun confirm(paymentKey: String, orderNo: String, amount: Int): TossConfirmResult
}