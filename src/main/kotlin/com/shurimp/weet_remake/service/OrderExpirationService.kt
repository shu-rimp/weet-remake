package com.shurimp.weet_remake.service

import com.shurimp.weet_remake.domain.OrdersState
import com.shurimp.weet_remake.repository.MemberCouponRepository
import com.shurimp.weet_remake.repository.OrdersRepository
import com.shurimp.weet_remake.repository.PtClassRepository
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Service
class OrderExpirationService(
    private val ordersRepository: OrdersRepository,
    private val ptClassRepository: PtClassRepository,
    private val memberCouponRepository: MemberCouponRepository,
) {
    @Transactional(readOnly = true)
    fun findTargets(now: Instant, limit: Int): List<ExpirationTarget> =
        ordersRepository.findExpirationTargets(OrdersState.PENDING, now, PageRequest.of(0, limit))

    @Transactional
    fun expire(target: ExpirationTarget, now: Instant): Boolean {
        // 락 순서: 클래스 -> 쿠폰 -> 주문(주문 생성과 동일)
        ptClassRepository.findByIdForUpdate(target.ptClassId)
        target.memberCouponId?.let {
            memberCouponRepository.findByIdForUpdate(it)
        }
        val order = ordersRepository.findByIdForUpdate(target.orderId) ?: return false

        // 조회 후 결제가 시작된 경우
        if (order.state != OrdersState.PENDING) return false

        order.expire(now) // 쿠폰 release + 자리 release + 상태 EXPIRED

        return true
    }
}