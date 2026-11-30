package com.shurimp.weet_remake.common

class PaymentFailedException(
    val code: String,
    message: String,
) : BusinessException(message)