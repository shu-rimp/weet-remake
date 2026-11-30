package com.shurimp.weet_remake.service

import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Instant

@Component
class OrderExpirationScheduler(
    private val orderExpirationService: OrderExpirationService,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Scheduled(fixedDelay = 60_000)
    fun expireOrders() {
        val now = Instant.now(clock)
        val targets = orderExpirationService.findTargets(now, BATCH_SIZE)

        var expired = 0
        for (target in targets) {
            try {
                if (orderExpirationService.expire(target, now)) expired++
            } catch (e: Exception) {
                log.warn("order expiration failed: orderId={}", target.orderId, e)
            }
        }
        if (expired > 0) log.info("expired {} orders", expired)
    }

    companion object {
        private const val BATCH_SIZE = 100
    }
}