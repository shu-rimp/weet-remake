package com.shurimp.weet_remake.payment

import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Instant

@Component
class PaymentRecoveryScheduler(
    private val paymentRecoveryService: PaymentRecoveryService,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Scheduled(fixedDelay = 60_000)
    fun recoverPayments() {
        val now = Instant.now(clock)
        val targets = paymentRecoveryService.findTargets(now, BATCH_SIZE)

        for (target in targets) {
            try {
                val result = paymentRecoveryService.recover(target)

                if (result != RecoveryResult.SKIPPED) {
                    log.info("payment recovered: orderNo={}, result={}", target.orderNo, result)
                }
            } catch (e: Exception) {
                log.error("payment recovery failed: orderNo={}", target.orderNo, e)
            }
        }

        for (target in paymentRecoveryService.findRefundTargets(now, BATCH_SIZE)) {
            try {
                val result = paymentRecoveryService.recoverRefund(target)

                if (result != RecoveryResult.SKIPPED) {
                    log.info("refund recovered: orderNo={}, result={}", target.orderNo, result)
                }
            } catch (e: Exception) {
                log.error("refund recover failed: orderNo={}", target.orderNo, e)
            }
        }
    }

    companion object {
        private const val BATCH_SIZE = 50
    }
}