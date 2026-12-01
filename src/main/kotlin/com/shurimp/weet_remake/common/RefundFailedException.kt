package com.shurimp.weet_remake.common

class RefundFailedException(
    val code: String,
    message: String,
) : BusinessException(message)