package com.shurimp.weet_remake.payment

sealed class TossLookupResult {
    data class Found(val payment: TossPaymentResponse) : TossLookupResult()
    data object NotFound : TossLookupResult()
    data class Unknown(val cause: Throwable) : TossLookupResult()
}