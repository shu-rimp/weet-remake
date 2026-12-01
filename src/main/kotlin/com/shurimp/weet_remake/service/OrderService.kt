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
import java.security.SecureRandom
import java.time.format.DateTimeFormatter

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
        val order = Orders(
            orderNo = newOrderNo(today),
            member = member,
            ptClass = ptClass,
            memberCoupon = memberCoupon,
            orderedAt = now,
        )

        // 토스가 거절할 금액이면 주문을 만들지 않는다 (예외로 롤백되어 자리와 쿠폰 선점도 취소됨)
        require(order.totalAmount >= Orders.MINIMUM_PAYMENT_AMOUNT) {
            "totalAmount must be at least ${Orders.MINIMUM_PAYMENT_AMOUNT}: ${order.totalAmount}"
        }
        ordersRepository.save(order)

        return CreateOrderResult(
            orderNo = order.orderNo,
            orderName = ptClass.title,
            amount = order.totalAmount,
        )
    }

    /** 주문 취소시 만료를 기다리지 않고 바로 취소 */
    @Transactional
    fun cancelPending(memberId: Long, orderNo: String) {
        val target = ordersRepository.findCancelTarget(orderNo, memberId)
            ?: throw NotFoundException("order not found: $orderNo")

        ptClassRepository.findByIdForUpdate(target.ptClassId)
        target.memberCouponId?.let {
            memberCouponRepository.findByIdForUpdate(it)
        }
        val order = ordersRepository.findByIdForUpdate(target.orderId)!!

        if (order.state != OrdersState.PENDING) return
        order.fail(Orders.USER_CANCEL)
    }

    companion object {
        private val IN_PROGRESS = listOf(OrdersState.PENDING, OrdersState.CONFIRMING)

        private val ORDER_DATE = DateTimeFormatter.ofPattern("yyMMdd")
        /** Crockford Base32: 사람이 읽고 불러줄 때 헷갈리는 I, L, O, U를 뺀 32글자 */
        private const val ORDER_NO_CHARS = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
        private const val ORDER_NO_RANDOM_LENGTH = 8
        private val random = SecureRandom()

        /**
         * 주문번호 예: 261201-7KQ3M9XA (주문일 + 무작위 8자리)
         * - 사용자에게 보여주고 문의할 때 불러줄 수 있는 길이. 토스 orderId 규칙(영문, 숫자, -, _ 6~64자)도 지킨다
         * - 무작위 부분이 32^8(약 1조) 가지라 하루 주문 수로는 겹칠 일이 거의 없고,
         *   겹치더라도 uk_orders_order_no가 막아서 409로 끝난다 (다시 주문하면 새 번호)
         * - 순번이 아니라서 다른 사람의 주문번호를 추측할 수 없다
         */
        private fun newOrderNo(today: LocalDate): String {
            val randomPart = (1..ORDER_NO_RANDOM_LENGTH)
                .map { ORDER_NO_CHARS[random.nextInt(ORDER_NO_CHARS.length)] }
                .joinToString("")
            return "${today.format(ORDER_DATE)}-$randomPart"
        }
    }
}