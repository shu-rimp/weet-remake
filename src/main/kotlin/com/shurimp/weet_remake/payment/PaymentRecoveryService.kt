package com.shurimp.weet_remake.payment

import com.shurimp.weet_remake.domain.OrdersState
import com.shurimp.weet_remake.repository.OrdersRepository
import org.slf4j.LoggerFactory
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Duration
import java.time.Instant

@Service
class PaymentRecoveryService(
    private val ordersRepository: OrdersRepository,
    private val paymentTxService: PaymentTxService,
    private val tossPaymentsClient: TossPaymentsClient,
    private val refundTxService: RefundTxService,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Transactional(readOnly = true)
    fun findTargets(now: Instant, limit: Int): List<RecoveryTarget> =
        ordersRepository.findRecoveryTargets(
            OrdersState.CONFIRMING,
            now.minus(STALE_AFTER),
            PageRequest.of(0, limit)
        )

    fun recover(target: RecoveryTarget): RecoveryResult {
        val payment = when (val result = tossPaymentsClient.getPayment(target.orderNo)) {
            is TossLookupResult.Found -> result.payment
            TossLookupResult.NotFound -> return fail(target, "payment not found")
            is TossLookupResult.Unknown -> {
                log.warn("toss lookup failed: orderNo={}", target.orderNo, result.cause)
                return RecoveryResult.SKIPPED
            }
        }
        check(payment.orderId == target.orderNo) { "orderId mismatch: ${payment.orderId} != ${target.orderNo}" }

        return when (payment.status) {
            "DONE" -> {
                paymentTxService.completeSuccess(target.toConfirmTarget(), payment.toSuccess())
                RecoveryResult.PAID
            }
            "ABORTED", "EXPIRED", "CANCELED" ->
                fail(target, payment.failure?.message ?: "toss status: ${payment.status}")
            else -> { // IN_PROGRESS: 토스가 EXPIRED로 바꿀 때까지 스킵
                log.warn("payment not recoverable yet: orderNo={}, status={}", target.orderNo, payment.status)
                RecoveryResult.SKIPPED
            }
        }
    }

    @Transactional(readOnly = true)
    fun findRefundTargets(now: Instant, limit: Int): List<RecoveryTarget> =
        ordersRepository.findRecoveryTargets(
            OrdersState.REFUNDING,
            now.minus(STALE_AFTER),
            PageRequest.of(0, limit)
        )

    fun recoverRefund(target: RecoveryTarget): RecoveryResult {
        val payment = when (val result = tossPaymentsClient.getPayment(target.orderNo)) {
            is TossLookupResult.Found -> result.payment
            else -> {
                log.warn("cannot lookup refunding payment: orderNo={}, result={}", target.orderNo, result)
                return RecoveryResult.SKIPPED
            }
        }

        check(payment.orderId == target.orderNo) { "orderId mismatch: ${payment.orderId} != ${target.orderNo}" }
        return when (payment.status) {
            "CANCELED" -> {
                refundTxService.completeRefund(target.orderId, target.ptClassId, target.memberCouponId, payment)
                RecoveryResult.REFUNDED
            }
            "DONE" -> { // 취소가 안됨. 돈이 그대로이므로 PAID로 되돌림
                refundTxService.revertRefund(target.orderId)
                RecoveryResult.REVERTED
            }
            else -> {
                log.warn("refund not recoverable: orderNo={}, status={}", target.orderNo, payment.status)
                RecoveryResult.SKIPPED
            }
        }
    }

    private fun fail(target: RecoveryTarget, reason: String): RecoveryResult {
        paymentTxService.completeFailure(target.toConfirmTarget(), reason)

        return RecoveryResult.FAILED
    }

    companion object {
        val STALE_AFTER = Duration.ofMinutes(2)
    }
}