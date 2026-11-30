package com.shurimp.weet_remake.service

import com.shurimp.weet_remake.common.AlreadyEnrolledException
import com.shurimp.weet_remake.common.NotFoundException
import com.shurimp.weet_remake.common.OrderInProgressException
import com.shurimp.weet_remake.domain.Orders
import com.shurimp.weet_remake.domain.OrdersState
import com.shurimp.weet_remake.domain.ReservationState
import com.shurimp.weet_remake.repository.MemberCouponRepository
import com.shurimp.weet_remake.repository.MemberRepository
import com.shurimp.weet_remake.repository.OrdersRepository
import com.shurimp.weet_remake.repository.PtClassRepository
import com.shurimp.weet_remake.repository.ReservationRepository
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

@Service
class OrderService(
    private val memberRepository: MemberRepository,
    private val ptClassRepository: PtClassRepository,
    private val memberCouponRepository: MemberCouponRepository,
    private val ordersRepository: OrdersRepository,
    private val reservationRepository: ReservationRepository,
    private val clock: Clock,
) {

    @Transactional
    fun createOrder(memberId: Long, ptClassId: Long, memberCouponId: Long?): CreateOrderResult {
        val now = Instant.now(clock)
        val today = LocalDate.now(clock)

        val member = memberRepository.findByIdOrNull(memberId)
            ?: throw NotFoundException("member not found: $memberId")

        val ptClass = ptClassRepository.findByIdForUpdate(ptClassId)
            ?: throw NotFoundException("ptClass not found: $ptClassId")

        if (reservationRepository.existsByMemberIdAndPtClassIdAndState(memberId, ptClassId, ReservationState.ACTIVE)) {
            throw AlreadyEnrolledException("already enrolled: member=$memberId, ptClass=$ptClassId")
        }

        if (ordersRepository.existsByMemberIdAndPtClassIdAndStateIn(memberId, ptClassId, IN_PROGRESS)) {
            throw OrderInProgressException("order in progress: member=$memberId, ptClass=$ptClassId")
        }

        // 클래스 -> 쿠폰
        val memberCoupon = memberCouponId?.let {
            memberCouponRepository.findByIdForUpdate(it)
                ?: throw NotFoundException("memberCoupon not found: $it")
        }

        memberCoupon?.reserve(today)

        // 할인 계산, 자리 확보는 Orders 생성자가 처리
        val order = ordersRepository.save(
            Orders(
                orderNo = UUID.randomUUID().toString(),
                member = member,
                ptClass = ptClass,
                memberCoupon = memberCoupon,
                orderedAt = now,
            )
        )

        return CreateOrderResult(
            orderNo = order.orderNo,
            orderName = ptClass.title,
            amount = order.totalAmount,
        )
    }

    companion object {
        private val IN_PROGRESS = listOf(OrdersState.PENDING, OrdersState.CONFIRMING)
    }
}