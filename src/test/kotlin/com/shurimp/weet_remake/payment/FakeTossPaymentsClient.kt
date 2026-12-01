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

    @Volatile
    var next: (paymentKey: String, orderNo: String, amount: Int) -> TossConfirmResult = ::approve

    /** 기본값은 예외: 조회 결과를 정하지 않은 테스트가 조용히 통과하지 않도록 */
    @Volatile
    var nextLookup: (orderNo: String) -> TossLookupResult = ::lookupNotSet

    override fun confirm(paymentKey: String, orderNo: String, amount: Int): TossConfirmResult {
        calls.incrementAndGet()
        return next(paymentKey, orderNo, amount)
    }

    override fun getPayment(orderNo: String): TossLookupResult {
        lookups.incrementAndGet()
        return nextLookup(orderNo)
    }

    fun reset() {
        calls.set(0)
        lookups.set(0)
        next = ::approve
        nextLookup = ::lookupNotSet
    }

    companion object {
        fun approve(paymentKey: String, orderNo: String, amount: Int) = TossConfirmResult.Success(
            paymentKey = paymentKey,
            totalAmount = amount,
            method = "카드",
            approvedAt = Instant.now(),
            status = "DONE",
        )

        /** 토스 조회 API가 돌려주는 Payment 객체 */
        fun payment(orderNo: String, status: String, amount: Int, failure: TossErrorResponse? = null) =
            TossPaymentResponse(
                paymentKey = "pay_$orderNo",
                orderId = orderNo,
                status = status,
                method = "카드",
                totalAmount = amount,
                approvedAt = if (status in setOf("DONE", "CANCELED")) OffsetDateTime.now() else null,
                failure = failure,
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
