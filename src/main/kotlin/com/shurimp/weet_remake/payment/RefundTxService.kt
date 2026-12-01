package com.shurimp.weet_remake.payment

import com.shurimp.weet_remake.common.NotFoundException
import com.shurimp.weet_remake.domain.OrdersState
import com.shurimp.weet_remake.domain.Payment
import com.shurimp.weet_remake.repository.MemberCouponRepository
import com.shurimp.weet_remake.repository.OrdersRepository
import com.shurimp.weet_remake.repository.PaymentRepository
import com.shurimp.weet_remake.repository.PtClassRepository
import com.shurimp.weet_remake.repository.ReservationRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.LocalDate

@Service
class RefundTxService(
    private val ordersRepository: OrdersRepository,
    private val ptClassRepository: PtClassRepository,
    private val memberCouponRepository: MemberCouponRepository,
    private val reservationRepository: ReservationRepository,
    private val paymentRepository: PaymentRepository,
    private val clock: Clock,
) {

    @Transactional
    fun startRefund(
        memberId: Long,
        orderNo: String,
        reason: String
    ): RefundTarget {
        Payment.validateCancelReason(reason)
        // 주문 -> 예약
        val order = ordersRepository.findByOrderNoForUpdate(orderNo)
            ?: throw NotFoundException("order not found: $orderNo")

        if (order.member.id != memberId) throw NotFoundException("order not found: $orderNo")

        val reservation = reservationRepository.findByOrderIdForUpdate(order.id!!)
            ?: throw NotFoundException("reservation not found: $orderNo")
        reservation.checkRefundable(LocalDate.now(clock))

        order.startRefund() // PAID인지 확인 -> REFUNDING

        val payment = paymentRepository.findByOrderId(order.id!!)!!

        return RefundTarget(
            order.id!!,
            order.ptClass.id!!,
            order.memberCoupon?.id,
            payment.paymentKey
        )
    }

    @Transactional
    fun completeRefund(
        orderId: Long,
        ptClassId: Long,
        memberCouponId: Long?,
        toss: TossPaymentResponse,
    ): Boolean {
        // 클래스 -> 쿠폰 -> 주문 -> 예약
        ptClassRepository.findByIdForUpdate(ptClassId)
        memberCouponId?.let {
            memberCouponRepository.findByIdForUpdate(it)
        }
        val order = ordersRepository.findByIdForUpdate(orderId)!!

        if (order.state != OrdersState.REFUNDING) return false

        val reservation = reservationRepository.findByOrderIdForUpdate(orderId)!!
        val cancel = checkNotNull(toss.cancels?.lastOrNull()) { "canceled payment without cancels: ${toss.orderId}" }

        paymentRepository.findByOrderId(orderId)!!
            .cancel(toss.status, cancel.canceledAt.toInstant(), cancel.cancelReason)

        reservation.cancel() // 자리 반환
        order.refund() // 쿠폰 복구 + REFUNDED

        return true
    }

    @Transactional
    fun revertRefund(orderId: Long): Boolean {
        val order = ordersRepository.findByIdForUpdate(orderId)!!

        if (order.state != OrdersState.REFUNDING) return false
        order.cancelRefund()

        return true
    }
}