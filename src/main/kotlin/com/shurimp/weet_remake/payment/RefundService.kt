package com.shurimp.weet_remake.payment

import com.shurimp.weet_remake.common.RefundFailedException
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

@Service
class RefundService(
    private val refundTxService: RefundTxService,
    private val tossPaymentsClient: TossPaymentsClient,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun refund(
            memberId: Long,
            orderNo: String,
            reason: String,
        ): RefundResult {
        val target = refundTxService.startRefund(memberId, orderNo, reason)

        return when (val result = tossPaymentsClient.cancel(target.paymentKey, reason)) {
            is TossCancelResult.Success -> try {
                refundTxService.completeRefund(
                    target.orderId,
                    target.ptClassId,
                    target.memberCouponId,
                    result.payment
                )
                RefundResult.REFUNDED
            } catch (e: Exception) {
                log.error("payment canceled but failed to save: orderNo={}", orderNo, e)
                RefundResult.REFUNDING
            }
            is TossCancelResult.Failure -> {
                refundTxService.revertRefund(target.orderId)
                throw RefundFailedException(result.code, result.message)
            }
            is TossCancelResult.Unknown -> {
                log.warn("toss cancel result unknown: orderNo={}", orderNo, result.cause)
                RefundResult.REFUNDING
            }
        }
    }
}