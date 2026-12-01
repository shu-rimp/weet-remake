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
        val targets = paymentRecoveryService.findTargets(Instant.now(clock), BATCH_SIZE)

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
    }

    companion object {
        private const val BATCH_SIZE = 50
    }
}