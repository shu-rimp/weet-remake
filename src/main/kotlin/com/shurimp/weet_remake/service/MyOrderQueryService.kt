package com.shurimp.weet_remake.service

import com.shurimp.weet_remake.domain.OrdersState
import com.shurimp.weet_remake.repository.OrdersRepository
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class MyOrderQueryService(
    private val ordersRepository: OrdersRepository,
) {
    /** 결제창을 닫아서 만료된 주문(PENDING, EXPIRED)은 내역에 보여주지 않는다 */
    @Transactional(readOnly = true)
    fun findMyOrders(memberId: Long): List<MyOrderRow> =
        ordersRepository.findMyOrders(memberId, VISIBLE_STATES, PageRequest.of(0, LIMIT))

    companion object {
        private const val LIMIT = 50
        private val VISIBLE_STATES = listOf(
            OrdersState.CONFIRMING,
            OrdersState.PAID,
            OrdersState.REFUNDING,
            OrdersState.REFUNDED,
            OrdersState.FAILED,
        )
    }
}
