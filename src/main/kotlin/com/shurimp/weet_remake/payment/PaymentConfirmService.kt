package com.shurimp.weet_remake.payment

import com.shurimp.weet_remake.common.PaymentFailedException
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

@Service
class PaymentConfirmService(
    private val paymentTxService: PaymentTxService,
    private val tossPaymentsClient: TossPaymentsClient,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun confirm(
        memberId: Long,
        paymentKey: String,
        orderNo: String,
        amount: Int
    ): ConfirmPaymentResult {
        val target = paymentTxService.startConfirm(memberId, orderNo, amount)
        val result = tossPaymentsClient.confirm(paymentKey, orderNo, amount)

        return when (result) {
            is TossConfirmResult.Success -> {
                try {
                    paymentTxService.completeSuccess(target, result)
                    ConfirmPaymentResult.PAID
                } catch (e: Exception) {
                    log.error("payment approved but failed to save: orderNo={}, paymentKey={}", orderNo, result.paymentKey, e)
                    ConfirmPaymentResult.CONFIRMING
                }
            }
            is TossConfirmResult.Failure -> {
                paymentTxService.completeFailure(target, result.message)
                throw PaymentFailedException(result.code, result.message)
            }
            is TossConfirmResult.Unknown -> {
                log.warn("toss confirm result unknown: orderNo={}", orderNo, result.cause)
                ConfirmPaymentResult.CONFIRMING
            }
        }
    }
}