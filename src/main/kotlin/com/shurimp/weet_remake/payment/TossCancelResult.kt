package com.shurimp.weet_remake.payment

sealed class TossCancelResult {
    data class Success(val payment: TossPaymentResponse) : TossCancelResult()
    data class Failure(val code: String, val message: String) : TossCancelResult()
    data class Unknown(val cause: Throwable) : TossCancelResult()
}