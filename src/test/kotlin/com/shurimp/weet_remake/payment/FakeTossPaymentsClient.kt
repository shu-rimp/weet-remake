package com.shurimp.weet_remake.payment

import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import java.time.Instant
import java.time.OffsetDateTime
import java.util.concurrent.atomic.AtomicInteger

/** 실제 토스 대신 쓰는 가짜 클라이언트. 테스트마다 next / nextLookup으로 다음 결과를 정한다 */
class FakeTossPaymentsClient : TossPaymentsClient {
    val calls = AtomicInteger()
    val lookups = AtomicInteger()
    val cancels = AtomicInteger()

    @Volatile
    var next: (paymentKey: String, orderNo: String, amount: Int) -> TossConfirmResult = ::approve

    /** 기본값은 예외: 조회 결과를 정하지 않은 테스트가 조용히 통과하지 않도록 */
    @Volatile
    var nextLookup: (orderNo: String) -> TossLookupResult = ::lookupNotSet

    /** 취소 요청 시 결제의 orderNo를 알 수 없으므로 paymentKey와 사유만 받는다 */
    @Volatile
    var nextCancel: (paymentKey: String, reason: String) -> TossCancelResult = ::cancelOk

    override fun confirm(paymentKey: String, orderNo: String, amount: Int): TossConfirmResult {
        calls.incrementAndGet()
        return next(paymentKey, orderNo, amount)
    }

    override fun getPayment(orderNo: String): TossLookupResult {
        lookups.incrementAndGet()
        return nextLookup(orderNo)
    }

    override fun cancel(paymentKey: String, reason: String): TossCancelResult {
        cancels.incrementAndGet()
        return nextCancel(paymentKey, reason)
    }

    fun reset() {
        calls.set(0)
        lookups.set(0)
        cancels.set(0)
        next = ::approve
        nextLookup = ::lookupNotSet
        nextCancel = ::cancelOk
    }

    companion object {
        fun approve(paymentKey: String, orderNo: String, amount: Int) = TossConfirmResult.Success(
            paymentKey = paymentKey,
            totalAmount = amount,
            method = "카드",
            approvedAt = Instant.now(),
            status = "DONE",
        )

        /** 토스 조회 API가 돌려주는 Payment 객체. CANCELED면 취소 내역 하나가 담긴다 */
        fun payment(
            orderNo: String,
            status: String,
            amount: Int,
            failure: TossErrorResponse? = null,
            paymentKey: String = "pay_$orderNo",
            cancelReason: String = "고객 요청",
        ) = TossPaymentResponse(
            paymentKey = paymentKey,
            orderId = orderNo,
            status = status,
            method = "카드",
            totalAmount = amount,
            approvedAt = if (status in setOf("DONE", "CANCELED")) OffsetDateTime.now().minusMinutes(1) else null,
            failure = failure,
            cancels = if (status == "CANCELED") {
                listOf(TossCancel(amount, cancelReason, OffsetDateTime.now(), "DONE"))
            } else null,
        )

        /** 취소 성공. 실제 토스처럼 요청한 사유가 cancels[]에 담겨 돌아온다 */
        fun cancelOk(paymentKey: String, reason: String) = TossCancelResult.Success(
            payment("order-from-fake", "CANCELED", 0, paymentKey = paymentKey, cancelReason = reason),
        )

        private fun lookupNotSet(orderNo: String): TossLookupResult =
            error("nextLookup is not set for this test: orderNo=$orderNo")
    }
}

@TestConfiguration
class FakeTossConfig {
    @Bean
    @Primary
    fun fakeTossPaymentsClient() = FakeTossPaymentsClient()
}
