package com.shurimp.weet_remake.payment

import java.time.Instant

sealed class TossConfirmResult {

    /** 승인 */
    data class Success(
        val paymentKey: String,
        val totalAmount: Int,
        val method: String?,
        val approvedAt: Instant,
        val status: String,
    ) : TossConfirmResult()

    /** 실패 */
    data class Failure(
        val code: String,
        val message: String,
    ) : TossConfirmResult()

    /** 알 수 없음(타임아웃, 서버 에러, 네트워크 오류 등) */
    data class Unknown(
        val cause: Throwable,
    ) : TossConfirmResult()
}